// SafeChat relay server — zero dependencies (Node 18+).
// The server only ever sees ciphertext for messages, photos, statuses and calls.
// It stores accounts, public keys, relays encrypted messages, queues them for
// offline users and stores encrypted media blobs.
'use strict';
const http = require('http');
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

const PORT = parseInt(process.env.PORT || '8080', 10);
const DATA = process.env.DATA_DIR || path.join(__dirname, 'data');
const GOOGLE_CLIENT_ID = process.env.GOOGLE_CLIENT_ID || '';      // Web client ID from Google Cloud
const BREVO_API_KEY = process.env.BREVO_API_KEY || '';            // email codes via Brevo (free: 300/day)
const RESEND_API_KEY = process.env.RESEND_API_KEY || '';          // or via Resend (free: 100/day)
const MAIL_FROM = process.env.MAIL_FROM || 'SafeChat <no-reply@example.com>';
// TURN (coturn with use-auth-secret): relays call audio/video when a direct path is blocked
const TURN_SECRET = process.env.TURN_SECRET || '';
const TURN_URLS = (process.env.TURN_URLS || '').split(',').map((s) => s.trim()).filter(Boolean); // e.g. turn:turn.example.com:3478?transport=udp,turns:turn.example.com:443?transport=tcp
// or Cloudflare Realtime TURN (free 1,000 GB/month, works on port 443 over TLS: best for blocked networks)
const CF_TURN_KEY_ID = process.env.CF_TURN_KEY_ID || '';
const CF_TURN_API_TOKEN = process.env.CF_TURN_API_TOKEN || '';
// Push (Firebase Cloud Messaging HTTP v1) — wakes the app when it is closed. Free.
const FCM_SA = (() => {
  try {
    const file = process.env.FCM_SERVICE_ACCOUNT || path.join(DATA, 'firebase.json'); // drop the key file into DATA_DIR
    const raw = process.env.FCM_SERVICE_ACCOUNT_JSON || (fs.existsSync(file) ? fs.readFileSync(file, 'utf8') : '');
    return raw ? JSON.parse(raw) : null;
  } catch (e) { console.log('[push] bad service account:', e.message); return null; }
})();
const STUN_URLS = (process.env.STUN_URLS || 'stun:stun.l.google.com:19302').split(',').map((s) => s.trim()).filter(Boolean);
const MAX_MEDIA = 25 * 1024 * 1024;
const MAX_AVATAR = 2 * 1024 * 1024;
const MAX_WS_FRAME = 1024 * 1024;
const MEDIA_TTL_MS = 30 * 24 * 3600 * 1000;
const QUEUE_MAX = 5000;

for (const d of ['media', 'queue', 'avatars']) fs.mkdirSync(path.join(DATA, d), { recursive: true });

// ---------------- store ----------------
const USERS_FILE = path.join(DATA, 'users.json');
let users = {};
try { users = JSON.parse(fs.readFileSync(USERS_FILE, 'utf8')); } catch (_) {}
let saveTimer = null;
function saveUsers(now) {
  const write = () => { saveTimer = null; const t = USERS_FILE + '.tmp'; fs.writeFileSync(t, JSON.stringify(users)); fs.renameSync(t, USERS_FILE); };
  if (now) { if (saveTimer) clearTimeout(saveTimer); return write(); }
  if (!saveTimer) saveTimer = setTimeout(write, 500);
}
const sha256 = (s) => crypto.createHash('sha256').update(s).digest('hex');
const tokenIndex = new Map(), emailIndex = new Map(), googleIndex = new Map(), inviteIndex = new Map();
const emailHashIndex = new Map(); // sha256('e:' + email) -> username (phone contacts matching)
function indexUser(u, r) {
  if (r.tokenHash) tokenIndex.set(r.tokenHash, u);
  if (r.email) { emailIndex.set(r.email, u); emailHashIndex.set(sha256('e:' + r.email), u); }
  if (r.googleSub) googleIndex.set(r.googleSub, u);
  if (r.inviteCode) inviteIndex.set(r.inviteCode, u);
}
function unindexUser(r) {
  tokenIndex.delete(r.tokenHash); emailIndex.delete(r.email); if (r.email) emailHashIndex.delete(sha256('e:' + r.email)); googleIndex.delete(r.googleSub); inviteIndex.delete(r.inviteCode);
}
for (const [u, r] of Object.entries(users)) indexUser(u, r);

// groups (membership lives here; messages stay end-to-end encrypted, the sender encrypts one copy per member)
const GROUPS_FILE = path.join(DATA, 'groups.json');
let groups = {};
try { groups = JSON.parse(fs.readFileSync(GROUPS_FILE, 'utf8')); } catch (_) {}
let gTimer = null;
function saveGroups() {
  if (gTimer) return;
  gTimer = setTimeout(() => { gTimer = null; const t = GROUPS_FILE + '.tmp'; fs.writeFileSync(t, JSON.stringify(groups)); fs.renameSync(t, GROUPS_FILE); }, 300);
}
const userGroups = new Map(); const gInviteIndex = new Map();
function indexGroup(g) {
  for (const u of g.members) { if (!userGroups.has(u)) userGroups.set(u, new Set()); userGroups.get(u).add(g.id); }
  if (g.invite) gInviteIndex.set(g.invite, g.id);
}
function reindexGroups() { userGroups.clear(); gInviteIndex.clear(); for (const g of Object.values(groups)) indexGroup(g); }
reindexGroups();
const sharesGroup = (a, b) => { const s = userGroups.get(a); if (!s) return false; for (const id of s) if (groups[id] && groups[id].members.includes(b)) return true; return false; };
const MAX_GROUP = 256;

// offline queues
const queues = new Map(); const dirtyQueues = new Set();
const qFile = (u) => path.join(DATA, 'queue', u + '.json');
function getQueue(u) {
  if (!queues.has(u)) { let q = []; try { q = JSON.parse(fs.readFileSync(qFile(u), 'utf8')); } catch (_) {} queues.set(u, q); }
  return queues.get(u);
}
setInterval(flushQueues, 1000).unref();
function flushQueues() {
  for (const u of dirtyQueues) {
    const q = queues.get(u) || [];
    if (q.length === 0 || !users[u]) { try { fs.unlinkSync(qFile(u)); } catch (_) {} }
    else fs.writeFileSync(qFile(u), JSON.stringify(q));
  }
  dirtyQueues.clear();
}

// ---------------- helpers ----------------
const USERNAME_RE = /^[a-z0-9_]{3,20}$/;
const EMAIL_RE = /^[^\s@]{1,64}@[^\s@]{1,190}\.[^\s@]{2,}$/;
const B64_RE = /^[A-Za-z0-9+/=_-]{16,8192}$/;

function send(res, code, obj, headers = {}) {
  const isBuf = Buffer.isBuffer(obj);
  res.writeHead(code, { 'Content-Type': isBuf ? 'application/octet-stream' : 'application/json', 'Cache-Control': 'no-store', ...headers });
  res.end(isBuf ? obj : JSON.stringify(obj));
}
function readBody(req, limit) {
  return new Promise((resolve, reject) => {
    const chunks = []; let n = 0;
    req.on('data', (c) => { n += c.length; if (n > limit) { reject(new Error('too large')); req.destroy(); } else chunks.push(c); });
    req.on('end', () => resolve(Buffer.concat(chunks))); req.on('error', reject);
  });
}
const readJson = async (req, limit = 64 * 1024) => JSON.parse((await readBody(req, limit)).toString('utf8') || '{}');
function authUser(req) {
  const m = (req.headers['authorization'] || '').match(/^Bearer ([A-Za-z0-9_-]{20,})$/);
  return m ? tokenIndex.get(sha256(m[1])) || null : null;
}
function hashPassword(pw, salt = crypto.randomBytes(16).toString('hex')) {
  return { salt, hash: crypto.scryptSync(pw, salt, 32, { N: 16384, r: 8, p: 1 }).toString('hex') };
}
function checkPassword(pw, r) {
  if (!r.passHash) return false;
  const h = crypto.scryptSync(pw, r.salt, 32, { N: 16384, r: 8, p: 1 });
  return crypto.timingSafeEqual(h, Buffer.from(r.passHash, 'hex'));
}
const newInvite = () => crypto.randomBytes(9).toString('base64url');

// rate limiting (per IP + action)
const hits = new Map();
function limited(key, max, windowMs) {
  const now = Date.now();
  const arr = (hits.get(key) || []).filter((t) => now - t < windowMs);
  arr.push(now); hits.set(key, arr);
  return arr.length > max;
}
const ipOf = (req) => (req.headers['x-forwarded-for'] || req.socket.remoteAddress || '').split(',')[0].trim();

/** can `viewer` find / see / message `target`? */
function canSee(viewer, target) {
  const t = users[target];
  if (!t) return false;
  if (viewer === target) return true;
  if (t.blocked && t.blocked.includes(viewer)) return false;
  return !t.private || (t.allow || []).includes(viewer) || sharesGroup(viewer, target);
}
function allow(owner, other) {
  const r = users[owner]; if (!r) return;
  r.allow = r.allow || [];
  if (!r.allow.includes(other)) { r.allow.push(other); saveUsers(); }
}
function publicProfile(u, viewer) {
  const r = users[u];
  return {
    username: u, name: r.name, about: r.about || '', encKey: r.encKey, signKey: r.signKey,
    avatarV: r.avatarV || 0, private: !!r.private,
  };
}
function myProfile(u) {
  const r = users[u];
  return { ...publicProfile(u, u), email: r.email || '', google: !!r.googleSub, hideLastSeen: !!r.hideLastSeen, inviteCode: r.inviteCode, hasPassword: !!r.passHash };
}
function validName(s) { return String(s || '').trim().slice(0, 40); }

function newSession(u) {
  const r = users[u];
  if (r.tokenHash) tokenIndex.delete(r.tokenHash);
  const token = crypto.randomBytes(32).toString('base64url');
  r.tokenHash = sha256(token); tokenIndex.set(r.tokenHash, u);
  // a new login replaces the old device: close its sockets
  const set = clients.get(u); if (set) for (const c of [...set]) c.close(4001);
  saveUsers(true);
  return token;
}
function createUser(b, extra) {
  const username = String(b.username || '').toLowerCase();
  if (!USERNAME_RE.test(username)) throw new HttpError(400, 'Username: 3-20 characters, a-z 0-9 _');
  if (users[username]) throw new HttpError(409, 'Username is taken');
  if (!B64_RE.test(b.encKey || '') || !B64_RE.test(b.signKey || '')) throw new HttpError(400, 'Bad keys');
  const r = {
    name: validName(b.name) || username, about: 'Hey there! I am using SafeChat.', private: !!b.private,
    hideLastSeen: false, inviteCode: newInvite(), allow: [], blocked: [], encKey: b.encKey, signKey: b.signKey,
    created: Date.now(), lastSeen: Date.now(), ...extra,
  };
  users[username] = r; indexUser(username, r);
  return username;
}
class HttpError extends Error { constructor(code, msg, extra) { super(msg); this.code = code; this.extra = extra; } }

async function verifyGoogle(idToken) {
  if (!GOOGLE_CLIENT_ID) throw new HttpError(501, 'Google sign-in is not set up on this server');
  const r = await fetch('https://oauth2.googleapis.com/tokeninfo?id_token=' + encodeURIComponent(idToken));
  if (!r.ok) throw new HttpError(401, 'Google sign-in failed');
  const j = await r.json();
  if (j.aud !== GOOGLE_CLIENT_ID || (j.email_verified !== 'true' && j.email_verified !== true)) throw new HttpError(401, 'Google sign-in failed');
  return { sub: j.sub, email: String(j.email || '').toLowerCase(), name: j.name || '' };
}

/** short-lived TURN credentials from Cloudflare Realtime (STUN + TURN over UDP/TCP/TLS-443) */
async function cloudflareIce() {
  const base = 'https://rtc.live.cloudflare.com/v1/turn/keys/' + encodeURIComponent(CF_TURN_KEY_ID) + '/credentials/';
  const opts = { method: 'POST', headers: { authorization: 'Bearer ' + CF_TURN_API_TOKEN, 'content-type': 'application/json' }, body: JSON.stringify({ ttl: 6 * 3600 }) };
  let r = await fetch(base + 'generate-ice-servers', opts);
  if (r.status === 404) r = await fetch(base + 'generate', opts);
  if (!r.ok) throw new Error('HTTP ' + r.status);
  const j = await r.json();
  const list = Array.isArray(j.iceServers) ? j.iceServers : [j.iceServers];
  return list.filter((x) => x && x.urls).map((x) => ({ ...x, urls: Array.isArray(x.urls) ? x.urls : [x.urls] }));
}

let fcmTok = { v: '', exp: 0 };
async function fcmAccess() {
  if (fcmTok.v && Date.now() < fcmTok.exp) return fcmTok.v;
  const now = Math.floor(Date.now() / 1000);
  const b64 = (o) => Buffer.from(JSON.stringify(o)).toString('base64url');
  const head = b64({ alg: 'RS256', typ: 'JWT' });
  const claims = b64({ iss: FCM_SA.client_email, scope: 'https://www.googleapis.com/auth/firebase.messaging', aud: FCM_SA.token_uri || 'https://oauth2.googleapis.com/token', iat: now, exp: now + 3600 });
  const sig = crypto.createSign('RSA-SHA256').update(head + '.' + claims).sign(FCM_SA.private_key).toString('base64url');
  const r = await fetch(FCM_SA.token_uri || 'https://oauth2.googleapis.com/token', {
    method: 'POST', headers: { 'content-type': 'application/x-www-form-urlencoded' },
    body: 'grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer&assertion=' + head + '.' + claims + '.' + sig,
  });
  const j = await r.json();
  if (!j.access_token) throw new Error('token: ' + JSON.stringify(j).slice(0, 200));
  fcmTok = { v: j.access_token, exp: Date.now() + (j.expires_in - 120) * 1000 };
  return fcmTok.v;
}
const lastPush = new Map();
function pushWake(user, kind) {
  const r = users[user];
  if (!r || !r.fcm) return false;
  if (!FCM_SA) { console.log('[push] ' + kind + ' -> ' + user); return true; }   // logged only (tests / not configured)
  const key = user + ':' + kind, now = Date.now();
  if (kind === 'msg' && now - (lastPush.get(key) || 0) < 10e3) return true;
  lastPush.set(key, now);
  (async () => {
    try {
      const at = await fcmAccess();
      const res = await fetch('https://fcm.googleapis.com/v1/projects/' + FCM_SA.project_id + '/messages:send', {
        method: 'POST', headers: { authorization: 'Bearer ' + at, 'content-type': 'application/json' },
        body: JSON.stringify({ message: { token: r.fcm, data: { t: 'wake', k: kind }, android: { priority: 'HIGH', ttl: kind === 'call' ? '30s' : '86400s' } } }),
      });
      if (res.status === 404 || res.status === 400) {
        const t = await res.text();
        if (/UNREGISTERED|INVALID_ARGUMENT/.test(t) && users[user]) { delete users[user].fcm; saveUsers(); }
      }
    } catch (e) { console.log('[push] error', e.message); }
  })();
  return true;
}
// call signals waiting for a woken-up device (30s)
const pendingSig = new Map(); // user -> [{env, exp}]

const resetCodes = new Map(); // email -> {hash, exp, tries}
const signupCodes = new Map(); // email -> {hash, exp, tries}
const loginCodes = new Map(); // email -> {hash, exp, tries}
// email codes: at most 5 per email per day, and one per minute
const CODES_PER_DAY = 5, CODE_GAP = 60e3;
const codeSends = new Map(); // email -> [timestamps]
/** login with email or username -> [username, email] */
function loginTarget(id) {
  const s = String(id || '').trim().toLowerCase().replace(/^@/, '');
  if (s.includes('@')) return [emailIndex.get(s), s];
  const r = users[s];
  return r && r.email ? [s, r.email] : [undefined, ''];
}
/** sh***05@gmail.com */
function maskEmail(e) {
  const [n, d] = String(e).split('@');
  if (!d) return '';
  return (n.length <= 2 ? n[0] + '*' : n.slice(0, 2) + '***' + n.slice(-2)) + '@' + d;
}
function codeQuota(email) {
  const now = Date.now();
  const list = (codeSends.get(email) || []).filter((t) => now - t < 24 * 3600e3);
  codeSends.set(email, list);
  const wait = list.length ? Math.max(0, Math.ceil((list[list.length - 1] + CODE_GAP - now) / 1000)) : 0;
  return { left: CODES_PER_DAY - list.length, wait };
}
function takeCode(email) {
  const q = codeQuota(email);
  if (q.left <= 0) throw new HttpError(429, 'You can get 5 codes a day. Try again tomorrow.', { left: 0, wait: 0 });
  if (q.wait > 0) throw new HttpError(429, `Wait ${q.wait}s before asking for a new code.`, { left: q.left, wait: q.wait });
  codeSends.get(email).push(Date.now());
  return { left: q.left - 1, wait: CODE_GAP / 1000 };
}
async function sendMail(to, subject, text) {
  if (BREVO_API_KEY) {
    const m = MAIL_FROM.match(/^\s*(.*?)\s*<([^>]+)>\s*$/);
    const sender = m ? { name: m[1] || 'SafeChat', email: m[2] } : { name: 'SafeChat', email: MAIL_FROM.trim() };
    const r = await fetch('https://api.brevo.com/v3/smtp/email', {
      method: 'POST', headers: { 'api-key': BREVO_API_KEY, 'content-type': 'application/json', accept: 'application/json' },
      body: JSON.stringify({ sender, to: [{ email: to }], subject, textContent: text }),
    });
    if (!r.ok) console.error('mail failed', r.status, await r.text());
    return;
  }
  if (!RESEND_API_KEY) { console.log(`[mail to ${to}] ${subject}: ${text}`); return; }
  const r = await fetch('https://api.resend.com/emails', {
    method: 'POST', headers: { authorization: 'Bearer ' + RESEND_API_KEY, 'content-type': 'application/json' },
    body: JSON.stringify({ from: MAIL_FROM, to: [to], subject, text }),
  });
  if (!r.ok) console.error('mail failed', r.status, await r.text());
}

function deleteAccount(u) {
  const r = users[u]; if (!r) return;
  const set = clients.get(u); if (set) for (const c of [...set]) c.close(4002);
  unindexUser(r); delete users[u];
  queues.set(u, []); dirtyQueues.add(u);
  try { fs.unlinkSync(path.join(DATA, 'avatars', u + '.jpg')); } catch (_) {}
  for (const g of Object.values(groups)) if (g.members.includes(u)) leaveGroup(g, u);
  for (const o of Object.values(users)) {
    if (o.allow) o.allow = o.allow.filter((x) => x !== u);
    if (o.blocked) o.blocked = o.blocked.filter((x) => x !== u);
  }
  saveUsers(true);
}

function groupView(g) {
  return { id: g.id, name: g.name, desc: g.desc || '', owner: g.owner, admins: g.admins, members: g.members, avatarV: g.avatarV || 0,
    invite: g.invite, created: g.created, v: g.v };
}
/** tell every (and every former) member's phones to re-sync this group */
function pokeGroup(g, extra = []) {
  for (const u of new Set([...g.members, ...extra])) deliver(u, { t: 'group', id: g.id });
}
function leaveGroup(g, u) {
  g.members = g.members.filter((x) => x !== u); g.admins = g.admins.filter((x) => x !== u);
  if (!g.members.length) { delete groups[g.id]; reindexGroups(); saveGroups(); return; }
  if (!g.admins.length) g.admins = [g.members[0]];
  if (g.owner === u) g.owner = g.admins[0];
  g.v = (g.v || 0) + 1; reindexGroups(); saveGroups();
  pokeGroup(g, [u]);
}
function needGroup(id, me, admin) {
  const g = groups[id];
  if (!g || !g.members.includes(me)) throw new HttpError(404, 'Group not found');
  if (admin && !g.admins.includes(me)) throw new HttpError(403, 'Only admins can do that');
  return g;
}
/** people I may add: they exist, haven't blocked me, and I can see them */
function addable(me, list) {
  return [...new Set(list.map(String))].filter((u) => users[u] && u !== me && canSee(me, u));
}

// ---------------- HTTP API ----------------
const server = http.createServer(async (req, res) => {
  try {
    const url = new URL(req.url, 'http://x');
    const p = url.pathname, ip = ipOf(req);
    let m;

    if (p === '/health') return send(res, 200, { ok: true });

    // invite landing page (link opens the app)
    if ((m = p.match(/^\/g\/([A-Za-z0-9_-]{6,20})$/))) {
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
      return res.end(`<!doctype html><meta name=viewport content="width=device-width"><title>SafeChat group</title><body style="font-family:sans-serif;text-align:center;padding:40px"><h2>SafeChat</h2><p>Open this group invite in the SafeChat app.</p><a href="safechat://group/${m[1]}" style="display:inline-block;padding:14px 24px;background:#000;color:#fff;border-radius:24px;text-decoration:none">Join group</a></body>`);
    }
    if ((m = p.match(/^\/i\/([A-Za-z0-9_-]{6,20})$/))) {
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
      return res.end(`<!doctype html><meta name=viewport content="width=device-width"><title>SafeChat invite</title><body style="font-family:sans-serif;text-align:center;padding:40px"><h2>SafeChat</h2><p>Open this invite in the SafeChat app.</p><a href="safechat://invite/${m[1]}" style="display:inline-block;padding:14px 24px;background:#00A884;color:#fff;border-radius:24px;text-decoration:none">Open in SafeChat</a><p style="color:#666">Invite code: <b>${m[1]}</b></p></body>`);
    }

    // public app settings (Google sign-in client id: not a secret)
    if (p === '/api/config' && req.method === 'GET') return send(res, 200, { google: GOOGLE_CLIENT_ID });

    if (p === '/api/check' && req.method === 'GET') {
      const u = String(url.searchParams.get('u') || '').toLowerCase();
      if (limited('chk:' + ip, 60, 60e3)) throw new HttpError(429, 'Too many requests');
      return send(res, 200, { valid: USERNAME_RE.test(u), available: USERNAME_RE.test(u) && !users[u] });
    }

    // step 1 of sign-up: email a 6-digit code (the account is only created with that code)
    if (p === '/api/signup/start' && req.method === 'POST') {
      if (limited('code:' + ip, 8, 3600e3)) throw new HttpError(429, 'Too many codes requested, try later');
      const b = await readJson(req);
      const email = String(b.email || '').trim().toLowerCase();
      if (!EMAIL_RE.test(email)) throw new HttpError(400, 'Enter a valid email');
      if (emailIndex.has(email)) throw new HttpError(409, 'An account with this email already exists');
      const u = String(b.username || '').toLowerCase();
      if (u && (!USERNAME_RE.test(u) || users[u])) throw new HttpError(409, 'Username is taken');
      const quota = takeCode('signup:' + email);
      const code = String(crypto.randomInt(0, 1e6)).padStart(6, '0');
      signupCodes.set(email, { hash: sha256(code), exp: Date.now() + 15 * 60e3, tries: 0 });
      await sendMail(email, 'Your SafeChat verification code', `Your SafeChat verification code is ${code}\nIt expires in 15 minutes. If you didn't try to create an account, ignore this email.`);
      return send(res, 200, { ok: true, ...quota });
    }

    // step 2: create the account with the emailed code
    if (p === '/api/signup' && req.method === 'POST') {
      if (limited('reg:' + ip, 10, 3600e3)) throw new HttpError(429, 'Too many sign-ups, try later');
      const b = await readJson(req);
      const email = String(b.email || '').trim().toLowerCase();
      if (!EMAIL_RE.test(email)) throw new HttpError(400, 'Enter a valid email');
      if (String(b.password || '').length < 8) throw new HttpError(400, 'Password must be at least 8 characters');
      if (emailIndex.has(email)) throw new HttpError(409, 'An account with this email already exists');
      const sc = signupCodes.get(email);
      if (!sc || sc.exp < Date.now() || sc.tries >= 5) throw new HttpError(400, 'Code expired, request a new one');
      if (sha256(String(b.code || '')) !== sc.hash) { sc.tries++; throw new HttpError(400, 'Wrong code'); }
      const { salt, hash } = hashPassword(String(b.password));
      const u = createUser({ ...b, private: false }, { email, salt, passHash: hash });
      signupCodes.delete(email);
      return send(res, 200, { token: newSession(u), profile: myProfile(u) });
    }

    if (p === '/api/login' && req.method === 'POST') {
      if (limited('login:' + ip, 20, 600e3)) throw new HttpError(429, 'Too many attempts, wait a few minutes');
      const b = await readJson(req);
      const [u, email] = loginTarget(b.email);
      if (!u || !checkPassword(String(b.password || ''), users[u])) throw new HttpError(401, 'Wrong email, username or password');
      // step 2: a code to the account's email (new phone / after logout)
      const quota = takeCode('login:' + email);
      const code = String(crypto.randomInt(0, 1e6)).padStart(6, '0');
      loginCodes.set(email, { hash: sha256(code), exp: Date.now() + 15 * 60e3, tries: 0 });
      await sendMail(email, 'Your SafeChat login code', `Your SafeChat login code is ${code}\nIt expires in 15 minutes. If this wasn't you, change your password.`);
      return send(res, 200, { needCode: true, sentTo: maskEmail(email), ...quota });
    }

    if (p === '/api/login/verify' && req.method === 'POST') {
      if (limited('lverify:' + ip, 30, 600e3)) throw new HttpError(429, 'Too many attempts, wait a few minutes');
      const b = await readJson(req);
      const [u, email] = loginTarget(b.email);
      const lc = loginCodes.get(email);
      if (!lc || !u || lc.exp < Date.now() || lc.tries >= 5) throw new HttpError(400, 'Code expired, request a new one');
      if (sha256(String(b.code || '')) !== lc.hash) { lc.tries++; throw new HttpError(400, 'Wrong code'); }
      if (!B64_RE.test(b.encKey || '') || !B64_RE.test(b.signKey || '')) throw new HttpError(400, 'Bad keys');
      loginCodes.delete(email);
      Object.assign(users[u], { encKey: b.encKey, signKey: b.signKey });
      return send(res, 200, { token: newSession(u), profile: myProfile(u) });
    }

    if (p === '/api/google' && req.method === 'POST') {
      if (limited('login:' + ip, 20, 600e3)) throw new HttpError(429, 'Too many attempts, wait a few minutes');
      const b = await readJson(req);
      const g = await verifyGoogle(String(b.idToken || ''));
      let u = googleIndex.get(g.sub) || (g.email && emailIndex.get(g.email));
      if (u) {
        if (!B64_RE.test(b.encKey || '') || !B64_RE.test(b.signKey || '')) throw new HttpError(400, 'Bad keys');
        Object.assign(users[u], { encKey: b.encKey, signKey: b.signKey, googleSub: g.sub });
        googleIndex.set(g.sub, u);
        return send(res, 200, { token: newSession(u), profile: myProfile(u) });
      }
      if (!b.username) throw new HttpError(404, 'Choose a username', { needUsername: true, email: g.email, name: g.name });
      u = createUser({ ...b, private: false, name: b.name || g.name }, { email: g.email, googleSub: g.sub });
      return send(res, 200, { token: newSession(u), profile: myProfile(u) });
    }

    if (p === '/api/forgot' && req.method === 'POST') {
      if (limited('forgot:' + ip, 20, 3600e3)) throw new HttpError(429, 'Too many requests, try later');
      const email = String((await readJson(req)).email || '').trim().toLowerCase();
      if (!EMAIL_RE.test(email)) throw new HttpError(400, 'Enter a valid email');
      const quota = takeCode('reset:' + email);
      const u = emailIndex.get(email);
      if (u) {
        const code = String(crypto.randomInt(0, 1e6)).padStart(6, '0');
        resetCodes.set(email, { hash: sha256(code), exp: Date.now() + 15 * 60e3, tries: 0 });
        await sendMail(email, 'Your SafeChat reset code', `Your SafeChat password reset code is ${code}\nIt expires in 15 minutes. If you didn't ask for this, ignore this email.`);
      }
      return send(res, 200, { ok: true, ...quota }); // same answer either way (no account probing)
    }

    // step 2 of reset: check the code before asking for the new password
    if (p === '/api/reset/verify' && req.method === 'POST') {
      if (limited('rverify:' + ip, 30, 600e3)) throw new HttpError(429, 'Too many attempts, wait a few minutes');
      const b = await readJson(req);
      const email = String(b.email || '').trim().toLowerCase();
      const rc = resetCodes.get(email);
      if (!rc || rc.exp < Date.now() || rc.tries >= 5) throw new HttpError(400, 'Code expired, request a new one');
      if (sha256(String(b.code || '')) !== rc.hash) { rc.tries++; throw new HttpError(400, 'Wrong code'); }
      return send(res, 200, { ok: true });
    }

    if (p === '/api/reset' && req.method === 'POST') {
      const b = await readJson(req);
      const email = String(b.email || '').trim().toLowerCase();
      const rc = resetCodes.get(email);
      if (!rc || rc.exp < Date.now() || rc.tries >= 5) throw new HttpError(400, 'Code expired, request a new one');
      if (sha256(String(b.code || '')) !== rc.hash) { rc.tries++; throw new HttpError(400, 'Wrong code'); }
      if (String(b.password || '').length < 8) throw new HttpError(400, 'Password must be at least 8 characters');
      const u = emailIndex.get(email); if (!u) throw new HttpError(400, 'Account not found');
      const { salt, hash } = hashPassword(String(b.password));
      Object.assign(users[u], { salt, passHash: hash });
      resetCodes.delete(email); saveUsers(true);
      return send(res, 200, { ok: true });
    }

    if ((m = p.match(/^\/api\/avatar\/([a-z0-9_]{3,20})$/)) && req.method === 'GET') {
      const me = authUser(req); if (!me) throw new HttpError(401, 'unauthorized');
      if (!canSee(me, m[1]) || !users[m[1]].avatarV) throw new HttpError(404, 'not found');
      return send(res, 200, fs.readFileSync(path.join(DATA, 'avatars', m[1] + '.jpg')), { 'Content-Type': 'image/jpeg' });
    }

    const me = authUser(req);
    if (p.startsWith('/api/') && !me) throw new HttpError(401, 'unauthorized');

    if (p === '/api/me' && req.method === 'GET') return send(res, 200, myProfile(me));

    if (p === '/api/push' && req.method === 'POST') {
      const b = await readJson(req, 4096), tok = String(b.token || '');
      if (tok && tok.length > 4000) throw new HttpError(400, 'bad token');
      for (const [u, r] of Object.entries(users)) if (u !== me && tok && r.fcm === tok) delete r.fcm;
      if (tok) users[me].fcm = tok; else delete users[me].fcm;
      saveUsers();
      return send(res, 200, { ok: true, push: !!FCM_SA });
    }

    if (p === '/api/turn' && req.method === 'GET') {
      if (CF_TURN_KEY_ID && CF_TURN_API_TOKEN) {
        try { return send(res, 200, { iceServers: await cloudflareIce() }); } catch (e) { console.error('cloudflare turn', e.message); }
      }
      const servers = [{ urls: STUN_URLS }];
      if (TURN_SECRET && TURN_URLS.length) {
        const username = Math.floor(Date.now() / 1000 + 6 * 3600) + ':' + me; // valid 6 hours
        const credential = crypto.createHmac('sha1', TURN_SECRET).update(username).digest('base64');
        servers.push({ urls: TURN_URLS, username, credential });
      }
      return send(res, 200, { iceServers: servers });
    }

    if (p === '/api/profile' && req.method === 'POST') {
      const b = await readJson(req, 8192), r = users[me];
      if ('name' in b) r.name = validName(b.name) || r.name;
      if ('about' in b) r.about = String(b.about || '').slice(0, 140);
      if ('private' in b) r.private = !!b.private;
      if ('hideLastSeen' in b) r.hideLastSeen = !!b.hideLastSeen;
      saveUsers();
      return send(res, 200, myProfile(me));
    }

    if (p === '/api/avatar' && req.method === 'POST') {
      const buf = await readBody(req, MAX_AVATAR);
      if (buf.length < 100 || buf[0] !== 0xff || buf[1] !== 0xd8) throw new HttpError(400, 'JPEG only');
      fs.writeFileSync(path.join(DATA, 'avatars', me + '.jpg'), buf);
      users[me].avatarV = Date.now(); saveUsers();
      return send(res, 200, { avatarV: users[me].avatarV });
    }

    if (p === '/api/invite/reset' && req.method === 'POST') {
      const r = users[me]; inviteIndex.delete(r.inviteCode);
      r.inviteCode = newInvite(); inviteIndex.set(r.inviteCode, me); saveUsers();
      return send(res, 200, { inviteCode: r.inviteCode });
    }
    if ((m = p.match(/^\/api\/invite\/([A-Za-z0-9_-]{6,20})$/)) && req.method === 'GET') {
      if (limited('inv:' + me, 30, 600e3)) throw new HttpError(429, 'Too many requests');
      const u = inviteIndex.get(m[1]);
      if (!u) throw new HttpError(404, 'This invite link is not valid any more');
      if (users[u].blocked && users[u].blocked.includes(me)) throw new HttpError(404, 'This invite link is not valid any more');
      allow(u, me); // invite holder may now find and message this user
      return send(res, 200, publicProfile(u, me));
    }

    if ((m = p.match(/^\/api\/users\/([a-z0-9_]{3,20})$/)) && req.method === 'GET') {
      if (limited('look:' + me, 120, 600e3)) throw new HttpError(429, 'Too many requests');
      if (!canSee(me, m[1])) throw new HttpError(404, 'not found');
      return send(res, 200, publicProfile(m[1], me));
    }

    // ---------- groups ----------
    if (p === '/api/groups' && req.method === 'GET') {
      return send(res, 200, { groups: [...(userGroups.get(me) || [])].map((id) => groups[id]).filter(Boolean).map(groupView) });
    }
    if (p === '/api/groups' && req.method === 'POST') {
      if (limited('gnew:' + me, 30, 3600e3)) throw new HttpError(429, 'Too many requests');
      const b = await readJson(req, 16 * 1024);
      const name = String(b.name || '').trim().slice(0, 60);
      if (!name) throw new HttpError(400, 'Group name needed');
      const members = [me, ...addable(me, Array.isArray(b.members) ? b.members.slice(0, MAX_GROUP) : [])];
      const id = crypto.randomBytes(9).toString('base64url');
      const g = groups[id] = { id, name, desc: '', owner: me, admins: [me], members, invite: newInvite(), created: Date.now(), v: 1 };
      indexGroup(g); saveGroups();
      for (const u of members) if (u !== me) { allow(u, me); }
      pokeGroup(g);
      return send(res, 200, groupView(g));
    }
    if ((m = p.match(/^\/api\/groups\/join\/([A-Za-z0-9_-]{6,20})$/))) {
      const id = gInviteIndex.get(m[1]), g = id && groups[id];
      if (!g) throw new HttpError(404, 'This group link is not valid any more');
      if (req.method === 'GET') return send(res, 200, { id: g.id, name: g.name, count: g.members.length, member: g.members.includes(me) });
      if (req.method === 'POST') {
        if (!g.members.includes(me)) {
          if (g.members.length >= MAX_GROUP) throw new HttpError(400, 'This group is full');
          g.members.push(me); g.v++; indexGroup(g); saveGroups(); pokeGroup(g);
        }
        return send(res, 200, groupView(g));
      }
    }
    if ((m = p.match(/^\/api\/groups\/([A-Za-z0-9_-]{12})(?:\/([a-z]+))?$/))) {
      const id = m[1], act = m[2] || '';
      if (req.method === 'GET' && !act) return send(res, 200, groupView(needGroup(id, me)));
      if (req.method !== 'POST') throw new HttpError(405, 'method');
      const b = await readJson(req, 16 * 1024);
      if (act === 'leave') { leaveGroup(needGroup(id, me), me); return send(res, 200, { ok: true }); }
      if (act === '') {
        const g = needGroup(id, me, true);
        if (typeof b.name === 'string' && b.name.trim()) g.name = b.name.trim().slice(0, 60);
        if (typeof b.desc === 'string') g.desc = b.desc.slice(0, 500);
        g.v++; saveGroups(); pokeGroup(g);
        return send(res, 200, groupView(g));
      }
      const g = needGroup(id, me, true);
      if (act === 'add') {
        const add = addable(me, Array.isArray(b.users) ? b.users.slice(0, MAX_GROUP) : []).filter((u) => !g.members.includes(u));
        if (g.members.length + add.length > MAX_GROUP) throw new HttpError(400, 'This group is full');
        g.members.push(...add); g.v++; indexGroup(g); saveGroups(); pokeGroup(g);
        return send(res, 200, { ...groupView(g), added: add });
      }
      if (act === 'remove') {
        const u = String(b.user || '');
        if (!g.members.includes(u) || u === me) throw new HttpError(400, 'Not in this group');
        if (u === g.owner) throw new HttpError(403, "The group creator can't be removed");
        leaveGroup(g, u);
        return send(res, 200, groupView(g));
      }
      if (act === 'admin') {
        const u = String(b.user || '');
        if (!g.members.includes(u)) throw new HttpError(400, 'Not in this group');
        g.admins = g.admins.filter((x) => x !== u); if (b.on) g.admins.push(u);
        if (!g.admins.length) g.admins = [me];
        g.v++; saveGroups(); pokeGroup(g);
        return send(res, 200, groupView(g));
      }
      if (act === 'invite') {
        gInviteIndex.delete(g.invite); g.invite = newInvite(); gInviteIndex.set(g.invite, g.id); g.v++; saveGroups();
        return send(res, 200, groupView(g));
      }
      throw new HttpError(404, 'not found');
    }

    // phone contacts: which of these (hashed) emails are on SafeChat? Only public accounts are returned.
    if (p === '/api/contacts/match' && req.method === 'POST') {
      if (limited('match:' + me, 30, 3600e3)) throw new HttpError(429, 'Too many requests');
      const b = await readJson(req, 256 * 1024);
      const hashes = Array.isArray(b.hashes) ? b.hashes.slice(0, 3000) : [];
      const found = [];
      for (const h of hashes) {
        if (typeof h !== 'string') continue;
        const u = emailHashIndex.get(h);
        if (!u || u === me) continue;
        const r = users[u];
        if (!r || r.private || (r.blocked || []).includes(me)) continue;
        found.push({ hash: h, ...publicProfile(u, me) });
      }
      return send(res, 200, { users: found });
    }

    if (p === '/api/block' && req.method === 'POST') {
      const b = await readJson(req, 1024), r = users[me];
      const who = String(b.user || '');
      r.blocked = (r.blocked || []).filter((x) => x !== who);
      if (b.on) r.blocked.push(who);
      saveUsers();
      return send(res, 200, { blocked: r.blocked });
    }

    if (p === '/api/account' && req.method === 'DELETE') {
      const b = await readJson(req, 1024), r = users[me];
      if (r.passHash && !checkPassword(String(b.password || ''), r)) throw new HttpError(401, 'Wrong password');
      if (!r.passHash && b.confirm !== me) throw new HttpError(400, 'Type your username to confirm');
      deleteAccount(me);
      return send(res, 200, { ok: true });
    }

    if (p === '/api/media' && req.method === 'POST') {
      const buf = await readBody(req, MAX_MEDIA);
      const id = crypto.randomBytes(18).toString('base64url');
      fs.writeFileSync(path.join(DATA, 'media', id), buf);
      return send(res, 200, { id });
    }
    if ((m = p.match(/^\/api\/media\/([A-Za-z0-9_-]{24})$/)) && req.method === 'GET') {
      const f = path.join(DATA, 'media', m[1]);
      if (!fs.existsSync(f)) throw new HttpError(404, 'gone');
      return send(res, 200, fs.readFileSync(f));
    }

    throw new HttpError(404, 'not found');
  } catch (e) {
    if (e instanceof HttpError) return send(res, e.code, { error: e.message, ...(e.extra || {}) });
    if (e.message === 'too large') return send(res, 413, { error: 'File is too large' });
    if (e instanceof SyntaxError) return send(res, 400, { error: 'Bad JSON' });
    console.error(e);
    return send(res, 500, { error: 'Server error' });
  }
});

setInterval(() => {
  const dir = path.join(DATA, 'media');
  for (const f of fs.readdirSync(dir)) {
    const fp = path.join(dir, f);
    try { if (Date.now() - fs.statSync(fp).mtimeMs > MEDIA_TTL_MS) fs.unlinkSync(fp); } catch (_) {}
  }
}, 24 * 3600e3).unref();

// ---------------- minimal WebSocket (RFC 6455) ----------------
const clients = new Map();  // username -> Set<Conn>
const watchers = new Map(); // username -> Set<Conn> watching their presence
const GUID = '258EAFA5-E914-47DA-95CA-C5AB0DC85B11';

class Conn {
  constructor(socket, user) {
    this.socket = socket; this.user = user; this.buf = Buffer.alloc(0); this.frag = []; this.alive = true; this.watching = new Set(); this.dead = false;
    socket.on('data', (d) => this.onData(d));
    socket.on('close', () => this.cleanup());
    socket.on('error', () => this.cleanup());
  }
  onData(d) {
    this.buf = Buffer.concat([this.buf, d]);
    while (true) {
      if (this.buf.length < 2) return;
      const b0 = this.buf[0], b1 = this.buf[1];
      const fin = (b0 & 0x80) !== 0, op = b0 & 0x0f, masked = (b1 & 0x80) !== 0;
      let len = b1 & 0x7f, off = 2;
      if (len === 126) { if (this.buf.length < 4) return; len = this.buf.readUInt16BE(2); off = 4; }
      else if (len === 127) { if (this.buf.length < 10) return; len = Number(this.buf.readBigUInt64BE(2)); off = 10; }
      if (len > MAX_WS_FRAME) return this.close(1009);
      if (!masked) return this.close(1002);
      if (this.buf.length < off + 4 + len) return;
      const mask = this.buf.subarray(off, off + 4);
      const payload = Buffer.from(this.buf.subarray(off + 4, off + 4 + len));
      for (let i = 0; i < payload.length; i++) payload[i] ^= mask[i & 3];
      this.buf = this.buf.subarray(off + 4 + len);
      this.alive = true;
      if (op === 0x8) return this.close(1000);
      if (op === 0x9) { this.raw(0xA, payload); continue; }
      if (op === 0xA) continue;
      this.frag.push(payload);
      if (this.frag.reduce((a, b) => a + b.length, 0) > MAX_WS_FRAME) return this.close(1009);
      if (fin) { const msg = Buffer.concat(this.frag).toString('utf8'); this.frag = []; let o; try { o = JSON.parse(msg); } catch (_) { continue; } handle(this, o); }
    }
  }
  raw(op, payload) {
    if (this.socket.destroyed) return;
    const len = payload.length; let head;
    if (len < 126) head = Buffer.from([0x80 | op, len]);
    else if (len < 65536) { head = Buffer.alloc(4); head[0] = 0x80 | op; head[1] = 126; head.writeUInt16BE(len, 2); }
    else { head = Buffer.alloc(10); head[0] = 0x80 | op; head[1] = 127; head.writeBigUInt64BE(BigInt(len), 2); }
    this.socket.write(Buffer.concat([head, payload]));
  }
  sendJson(o) { this.raw(0x1, Buffer.from(JSON.stringify(o))); }
  close(code) { const b = Buffer.alloc(2); b.writeUInt16BE(code); this.raw(0x8, b); this.socket.end(); this.cleanup(); }
  cleanup() {
    if (this.dead) return; this.dead = true;
    for (const t of this.watching) { const s = watchers.get(t); if (s) { s.delete(this); if (!s.size) watchers.delete(t); } }
    const set = clients.get(this.user);
    if (set) {
      set.delete(this);
      if (set.size === 0) {
        clients.delete(this.user);
        if (users[this.user]) { users[this.user].lastSeen = Date.now(); saveUsers(); }
        announcePresence(this.user);
      }
    }
  }
}

function deliver(user, obj) {
  const set = clients.get(user); if (!set) return false;
  for (const c of set) c.sendJson(obj);
  return true;
}
function presenceOf(u, viewer) {
  const r = users[u];
  if (!r || !canSee(viewer, u)) return { t: 'presence', user: u, online: false, lastSeen: null };
  return { t: 'presence', user: u, online: clients.has(u), lastSeen: r.hideLastSeen ? null : r.lastSeen };
}
function announcePresence(u) {
  const s = watchers.get(u); if (!s) return;
  for (const c of s) c.sendJson(presenceOf(u, c.user));
}

function handle(conn, o) {
  const me = conn.user;
  if (!users[me]) return conn.close(4002);
  switch (o.t) {
    case 'ping': return conn.sendJson({ t: 'pong', ts: Date.now() });
    case 'msg': {
      if (typeof o.id !== 'string' || o.id.length > 64 || typeof o.c !== 'string') return conn.sendJson({ t: 'err', id: o.id, error: 'bad msg' });
      const tr = users[o.to];
      if (tr && tr.blocked && tr.blocked.includes(me)) return conn.sendJson({ t: 'sent', id: o.id, ts: Date.now() }); // silently dropped
      if (!canSee(me, o.to)) return conn.sendJson({ t: 'err', id: o.id, error: 'cannot message this user' });
      allow(me, o.to); // so they can reply even if I'm private
      const env = { t: 'msg', id: o.id, from: me, c: o.c, ts: Date.now() };
      const q = getQueue(o.to);
      if (q.length >= QUEUE_MAX) return conn.sendJson({ t: 'err', id: o.id, error: 'recipient queue full' });
      q.push(env); dirtyQueues.add(o.to);
      if (!deliver(o.to, env)) pushWake(o.to, 'msg');
      return conn.sendJson({ t: 'sent', id: o.id, ts: env.ts });
    }
    case 'gmsg': {
      // one encrypted copy per member: { g, id, cs: { user: cipher } }
      const g = groups[o.g];
      if (typeof o.id !== 'string' || o.id.length > 64 || !o.cs || typeof o.cs !== 'object') return conn.sendJson({ t: 'err', id: o.id, error: 'bad msg' });
      if (!g || !g.members.includes(me)) return conn.sendJson({ t: 'err', id: o.id, error: 'not in this group' });
      const ts = Date.now();
      for (const [u, c] of Object.entries(o.cs).slice(0, MAX_GROUP)) {
        if (u === me || typeof c !== 'string' || !g.members.includes(u)) continue;
        const tr = users[u];
        if (!tr || (tr.blocked && tr.blocked.includes(me))) continue;
        const env = { t: 'msg', id: o.id, from: me, c, ts, g: g.id };
        const q = getQueue(u);
        if (q.length >= QUEUE_MAX) continue;
        q.push(env); dirtyQueues.add(u);
        if (!deliver(u, env)) pushWake(u, 'msg');
      }
      return conn.sendJson({ t: 'sent', id: o.id, ts, g: g.id });
    }
    case 'gsig': {
      // group call signalling to one member of a shared group
      const g = groups[o.g];
      if (!g || !g.members.includes(me) || !g.members.includes(o.to) || typeof o.c !== 'string') return;
      const tr = users[o.to]; if (!tr || (tr.blocked && tr.blocked.includes(me))) return;
      const env = { t: 'sig', from: me, c: o.c, g: g.id };
      if (!deliver(o.to, env)) {
        const now = Date.now(), list = (pendingSig.get(o.to) || []).filter((x) => x.exp > now);
        if (list.length < 200) list.push({ env, exp: now + 30e3 });
        pendingSig.set(o.to, list);
        pushWake(o.to, 'call');
      }
      return;
    }
    case 'ack': {
      const ids = new Set(Array.isArray(o.ids) ? o.ids.slice(0, 500) : []);
      const keep = [];
      for (const env of getQueue(me)) {
        if (ids.has(env.id)) deliver(env.from, { t: 'delivered', id: env.id, by: me }); else keep.push(env);
      }
      queues.set(me, keep); dirtyQueues.add(me);
      return;
    }
    case 'read':
      if (canSee(me, o.to) && Array.isArray(o.ids)) deliver(o.to, { t: 'read', ids: o.ids.slice(0, 500), by: me });
      return;
    case 'typing':
      if (canSee(me, o.to) && canSee(o.to, me)) deliver(o.to, { t: 'typing', from: me, on: !!o.on });
      return;
    case 'sub': {
      // watch online / last seen of these users
      for (const u of (Array.isArray(o.users) ? o.users.slice(0, 500) : [])) {
        if (typeof u !== 'string' || !users[u]) continue;
        if (!watchers.has(u)) watchers.set(u, new Set());
        watchers.get(u).add(conn); conn.watching.add(u);
        conn.sendJson(presenceOf(u, me));
      }
      return;
    }
    case 'sig': {
      if (!canSee(me, o.to) || typeof o.c !== 'string') return;
      const env = { t: 'sig', from: me, c: o.c };
      if (deliver(o.to, env)) return;
      if (!users[o.to] || !users[o.to].fcm || (users[o.to].blocked || []).includes(me)) return conn.sendJson({ t: 'sig-offline', to: o.to });
      const now = Date.now(), list = (pendingSig.get(o.to) || []).filter((x) => x.exp > now);
      if (list.length < 200) list.push({ env, exp: now + 30e3 });
      pendingSig.set(o.to, list);
      pushWake(o.to, 'call');
      return;
    }
  }
}

server.on('upgrade', (req, socket) => {
  const url = new URL(req.url, 'http://x');
  const key = req.headers['sec-websocket-key'];
  const user = authUser(req);
  if (url.pathname !== '/ws' || !key || !user) { socket.end('HTTP/1.1 401 Unauthorized\r\n\r\n'); return; }
  const accept = crypto.createHash('sha1').update(key + GUID).digest('base64');
  socket.write('HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: ' + accept + '\r\n\r\n');
  socket.setNoDelay(true);
  const conn = new Conn(socket, user);
  const wasOnline = clients.has(user);
  if (!wasOnline) clients.set(user, new Set());
  clients.get(user).add(conn);
  conn.sendJson({ t: 'hello', user, ts: Date.now() });
  for (const env of getQueue(user)) conn.sendJson(env);
  const ps = pendingSig.get(user);
  if (ps) { pendingSig.delete(user); const now = Date.now(); for (const x of ps) if (x.exp > now) conn.sendJson(x.env); }
  if (!wasOnline) announcePresence(user);
});

setInterval(() => {
  for (const set of clients.values()) for (const c of [...set]) {
    if (!c.alive) { c.socket.destroy(); c.cleanup(); continue; }
    c.alive = false; c.raw(0x9, Buffer.alloc(0));
  }
}, 30e3).unref();

const shutdown = () => { flushQueues(); saveUsers(true); process.exit(0); };
process.on('SIGTERM', shutdown); process.on('SIGINT', shutdown);
server.listen(PORT, () => console.log('SafeChat relay on :' + PORT + (FCM_SA ? ' (push on)' : '')));
