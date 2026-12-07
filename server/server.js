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
function indexUser(u, r) {
  if (r.tokenHash) tokenIndex.set(r.tokenHash, u);
  if (r.email) emailIndex.set(r.email, u);
  if (r.googleSub) googleIndex.set(r.googleSub, u);
  if (r.inviteCode) inviteIndex.set(r.inviteCode, u);
}
function unindexUser(r) {
  tokenIndex.delete(r.tokenHash); emailIndex.delete(r.email); googleIndex.delete(r.googleSub); inviteIndex.delete(r.inviteCode);
}
for (const [u, r] of Object.entries(users)) indexUser(u, r);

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
  return !t.private || (t.allow || []).includes(viewer);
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

const resetCodes = new Map(); // email -> {hash, exp, tries}
const signupCodes = new Map(); // email -> {hash, exp, tries}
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
  for (const o of Object.values(users)) {
    if (o.allow) o.allow = o.allow.filter((x) => x !== u);
    if (o.blocked) o.blocked = o.blocked.filter((x) => x !== u);
  }
  saveUsers(true);
}

// ---------------- HTTP API ----------------
const server = http.createServer(async (req, res) => {
  try {
    const url = new URL(req.url, 'http://x');
    const p = url.pathname, ip = ipOf(req);
    let m;

    if (p === '/health') return send(res, 200, { ok: true });

    // invite landing page (link opens the app)
    if ((m = p.match(/^\/i\/([A-Za-z0-9_-]{6,20})$/))) {
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
      return res.end(`<!doctype html><meta name=viewport content="width=device-width"><title>SafeChat invite</title><body style="font-family:sans-serif;text-align:center;padding:40px"><h2>SafeChat</h2><p>Open this invite in the SafeChat app.</p><a href="safechat://invite/${m[1]}" style="display:inline-block;padding:14px 24px;background:#00A884;color:#fff;border-radius:24px;text-decoration:none">Open in SafeChat</a><p style="color:#666">Invite code: <b>${m[1]}</b></p></body>`);
    }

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
      const code = String(crypto.randomInt(0, 1e6)).padStart(6, '0');
      signupCodes.set(email, { hash: sha256(code), exp: Date.now() + 15 * 60e3, tries: 0 });
      await sendMail(email, 'Your SafeChat verification code', `Your SafeChat verification code is ${code}\nIt expires in 15 minutes. If you didn't try to create an account, ignore this email.`);
      return send(res, 200, { ok: true });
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
      const u = emailIndex.get(String(b.email || '').trim().toLowerCase());
      if (!u || !checkPassword(String(b.password || ''), users[u])) throw new HttpError(401, 'Wrong email or password');
      if (!B64_RE.test(b.encKey || '') || !B64_RE.test(b.signKey || '')) throw new HttpError(400, 'Bad keys');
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
      if (limited('forgot:' + ip, 5, 3600e3)) throw new HttpError(429, 'Too many requests, try later');
      const email = String((await readJson(req)).email || '').trim().toLowerCase();
      const u = emailIndex.get(email);
      if (u) {
        const code = String(crypto.randomInt(0, 1e6)).padStart(6, '0');
        resetCodes.set(email, { hash: sha256(code), exp: Date.now() + 15 * 60e3, tries: 0 });
        await sendMail(email, 'Your SafeChat reset code', `Your SafeChat password reset code is ${code}\nIt expires in 15 minutes. If you didn't ask for this, ignore this email.`);
      }
      return send(res, 200, { ok: true }); // same answer either way (no account probing)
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
      deliver(o.to, env);
      return conn.sendJson({ t: 'sent', id: o.id, ts: env.ts });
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
      if (!deliver(o.to, { t: 'sig', from: me, c: o.c })) conn.sendJson({ t: 'sig-offline', to: o.to });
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
server.listen(PORT, () => console.log('SafeChat relay on :' + PORT));
