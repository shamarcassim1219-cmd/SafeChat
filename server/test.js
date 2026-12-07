// End-to-end test of the relay: node test.js (server must be running on :8080)
const BASE = process.env.BASE || 'http://127.0.0.1:8080';
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const rnd = () => Math.random().toString(36).slice(2, 8);
const KEY = 'A'.repeat(40);
async function req(method, p, body, token) {
  const r = await fetch(BASE + p, {
    method, headers: { 'content-type': 'application/json', ...(token ? { authorization: 'Bearer ' + token } : {}) },
    body: body === undefined ? undefined : body instanceof Uint8Array ? body : JSON.stringify(body),
  });
  const ct = r.headers.get('content-type') || '';
  return [r.status, ct.includes('json') ? await r.json() : new Uint8Array(await r.arrayBuffer())];
}
function ws(token) {
  const s = new WebSocket(BASE.replace('http', 'ws') + '/ws', { headers: { authorization: 'Bearer ' + token } });
  s.inbox = []; s.onmessage = (e) => s.inbox.push(JSON.parse(e.data));
  s.j = (o) => s.send(JSON.stringify(o));
  return new Promise((res, rej) => { s.onopen = () => res(s); s.onerror = rej; });
}
// the server prints codes to its log when no mail key is set; the test reads that log
const fs = require('fs');
async function codeFor(email) {
  await sleep(100);
  const lines = fs.readFileSync(process.env.LOG || '/tmp/srv.log', 'utf8').split('\n').filter((l) => l.includes('[mail to ' + email + ']'));
  return lines.at(-1).match(/(\d{6})/)[1];
}
const assert = (c, m) => { if (!c) { console.error('FAIL', m); process.exit(1); } console.log('ok  ', m); };

(async () => {
  const a = 'a_' + rnd(), b = 'b_' + rnd(), c = 'c_' + rnd();
  const ea = a + '@test.com', eb = b + '@test.com';

  let [s, r] = await req('GET', '/api/check?u=' + a);
  assert(r.available, 'username available');
  [s, r] = await req('POST', '/api/signup', { email: ea, password: 'password1', username: a, name: 'Alice', encKey: KEY, signKey: KEY });
  assert(s === 400, 'signup without email code rejected');
  [s] = await req('POST', '/api/signup/start', { email: ea, username: a });
  assert(s === 200, 'verification code sent');
  [s] = await req('POST', '/api/signup', { email: ea, code: '000000x', password: 'password1', username: a, encKey: KEY, signKey: KEY });
  assert(s === 400, 'wrong code rejected');
  [s, r] = await req('POST', '/api/signup', { email: ea, code: await codeFor(ea), password: 'password1', username: a, name: 'Alice', encKey: KEY, signKey: KEY });
  assert(s === 200 && r.token && r.profile.inviteCode && !r.profile.private, 'signup A with code (public by default)');
  let ta = r.token;
  [s] = await req('POST', '/api/signup/start', { email: 'x' + ea, username: a });
  assert(s === 409, 'duplicate username rejected');
  await req('POST', '/api/signup/start', { email: eb });
  [s, r] = await req('POST', '/api/signup', { email: eb, code: await codeFor(eb), password: 'password2', username: b, name: 'Bob', private: true, encKey: KEY, signKey: KEY });
  assert(s === 200 && !r.profile.private, 'signup ignores privacy (set later in settings)');
  const tb = r.token, invite = r.profile.inviteCode;
  [s, r] = await req('POST', '/api/profile', { private: true }, tb);
  assert(r.private, 'B goes private in settings');
  await req('POST', '/api/signup/start', { email: c + '@t.com' });
  [s, r] = await req('POST', '/api/signup', { email: c + '@t.com', code: await codeFor(c + '@t.com'), password: 'password3', username: c, encKey: KEY, signKey: KEY });
  const tc = r.token;

  [s] = await req('POST', '/api/login', { email: a, password: 'nope', encKey: KEY, signKey: KEY });
  assert(s === 401, 'wrong password rejected');
  [s, r] = await req('POST', '/api/login', { email: ea, password: 'password1', encKey: 'B'.repeat(40), signKey: KEY });
  assert(s === 200 && r.needCode && !r.token, 'login asks for an email code');
  assert(r.sentTo && r.sentTo.endsWith('@test.com') && !r.sentTo.includes(a), 'code email is masked');
  [s] = await req('POST', '/api/login/verify', { email: ea, code: '000000', encKey: 'B'.repeat(40), signKey: KEY });
  assert(s === 400, 'wrong login code rejected');
  [s, r] = await req('POST', '/api/login/verify', { email: '@' + a.toUpperCase(), code: await codeFor(ea), encKey: 'B'.repeat(40), signKey: KEY });
  assert(s === 200 && r.token, 'login A with code (new keys)'); ta = r.token;

  [s] = await req('GET', '/api/users/' + b, undefined, ta);
  assert(s === 404, 'private user B hidden from search');
  [s, r] = await req('GET', '/api/invite/' + invite, undefined, ta);
  assert(s === 200 && r.username === b, 'A finds B with invite link');
  [s] = await req('GET', '/api/users/' + b, undefined, ta);
  assert(s === 200, 'after invite, A can see B');
  [s] = await req('GET', '/api/users/' + b, undefined, tc);
  assert(s === 404, 'C still cannot see B');
  [s, r] = await req('GET', '/api/users/' + a, undefined, tb);
  assert(s === 200 && r.encKey === 'B'.repeat(40), 'public user A visible, new key');

  // messaging + presence + typing
  const wa = await ws(ta), wb = await ws(tb); await sleep(150);
  wa.j({ t: 'sub', users: [b] }); await sleep(100);
  assert(wa.inbox.some((m) => m.t === 'presence' && m.user === b && m.online), 'A sees B online');
  wa.j({ t: 'msg', id: 'm1', to: b, c: 'Y2lwaGVy' }); await sleep(150);
  assert(wb.inbox.some((m) => m.t === 'msg' && m.id === 'm1'), 'A -> B message');
  wb.j({ t: 'ack', ids: ['m1'] }); wb.j({ t: 'read', to: a, ids: ['m1'] }); wb.j({ t: 'typing', to: a, on: true }); await sleep(150);
  assert(wa.inbox.some((m) => m.t === 'delivered'), 'delivered receipt');
  assert(wa.inbox.some((m) => m.t === 'read'), 'read receipt');
  assert(wa.inbox.some((m) => m.t === 'typing' && m.from === b), 'typing indicator');
  wb.close(); await sleep(200);
  assert(wa.inbox.some((m) => m.t === 'presence' && m.user === b && !m.online && m.lastSeen), 'B offline + last seen');

  const wc = await ws(tc); await sleep(100);
  wc.j({ t: 'msg', id: 'm2', to: b, c: 'eA==' }); await sleep(150);
  assert(wc.inbox.some((m) => m.t === 'err' && m.id === 'm2'), 'C cannot message private B');

  // block
  await req('POST', '/api/block', { user: a, on: true }, tb);
  wa.j({ t: 'msg', id: 'm3', to: b, c: 'eA==' }); await sleep(150);
  const wb2 = await ws(tb); await sleep(150);
  assert(!wb2.inbox.some((m) => m.id === 'm3'), 'blocked user messages dropped');

  // push wake + queued call signal
  await req('POST', '/api/block', { user: a, on: false }, tb);
  [s, r] = await req('POST', '/api/push', { token: 'fcm-token-b' }, tb);
  assert(s === 200 && r.ok, 'push token saved');
  wb2.close(); await sleep(200);
  wa.inbox.length = 0;
  wa.j({ t: 'sig', to: b, c: 'b2ZmZXI=' }); await sleep(150);
  assert(!wa.inbox.some((m) => m.t === 'sig-offline'), 'call to sleeping B is held, not refused');
  wa.j({ t: 'msg', id: 'm4', to: b, c: 'eA==' }); await sleep(150);
  const logp = fs.readFileSync(process.env.LOG || '/tmp/srv.log', 'utf8');
  assert(logp.includes('[push] call -> ' + b) && logp.includes('[push] msg -> ' + b), 'B woken by push');
  const wb3 = await ws(tb); await sleep(150);
  assert(wb3.inbox.some((m) => m.t === 'sig' && m.from === a) && wb3.inbox.some((m) => m.id === 'm4'), 'woken B gets call signal + message');
  wb3.close();
  await req('POST', '/api/push', { token: '' }, tb);
  wa.inbox.length = 0;
  wa.j({ t: 'sig', to: b, c: 'b2ZmZXI=' }); await sleep(150);
  assert(wa.inbox.some((m) => m.t === 'sig-offline'), 'no push token -> offline');

  // profile + avatar
  [s, r] = await req('POST', '/api/profile', { about: 'Busy', hideLastSeen: true }, ta);
  assert(r.about === 'Busy' && r.hideLastSeen, 'profile update');
  const jpg = new Uint8Array(500); jpg[0] = 0xff; jpg[1] = 0xd8;
  [s, r] = await req('POST', '/api/avatar', jpg, ta);
  assert(s === 200 && r.avatarV, 'avatar upload');
  [s, r] = await req('GET', '/api/avatar/' + a, undefined, tc);
  assert(s === 200 && r.length === 500, 'avatar download');

  // media
  const blob = new Uint8Array(200000).map((_, i) => i % 251);
  [s, r] = await req('POST', '/api/media', blob, ta);
  const [, back] = await req('GET', '/api/media/' + r.id, undefined, tb);
  assert(back.length === blob.length && back[777] === blob[777], 'encrypted media round trip');

  // phone contacts matching (hashed emails, public accounts only)
  const crypto = require('crypto'); const eh = (e) => crypto.createHash('sha256').update('e:' + e).digest('hex');
  [s, r] = await req('POST', '/api/contacts/match', { hashes: [eh(ea), eh(eb), eh('nobody@x.com')] }, tc);
  assert(s === 200 && r.users.length === 1 && r.users[0].username === a, 'contact match finds public A, hides private B');

  // groups
  [s, r] = await req('POST', '/api/groups', { name: 'Family', members: [b, c, 'nobody_x'] }, ta);
  assert(s === 200 && r.members.length === 3 && r.admins[0] === a, 'A creates group with B + C');
  const gid = r.id, ginv = r.invite;
  [s] = await req('GET', '/api/users/' + b, undefined, tc);
  assert(s === 200, 'group members can see each other (C sees private B)');
  const ga = await ws(ta), gb = await ws(tb), gc = await ws(tc); await sleep(150);
  gc.j({ t: 'gmsg', g: gid, id: 'gm1', cs: { [a]: 'YQ==', [b]: 'Yg==', zz: 'eA==' } }); await sleep(150);
  assert(ga.inbox.some((m) => m.id === 'gm1' && m.g === gid && m.c === 'YQ==') && gb.inbox.some((m) => m.id === 'gm1' && m.c === 'Yg=='), 'group message fan-out');
  assert(gc.inbox.some((m) => m.t === 'sent' && m.id === 'gm1'), 'group message sent ack');
  [s] = await req('POST', '/api/groups/' + gid, { name: 'X' }, tc);
  assert(s === 403, 'only admins rename');
  [s, r] = await req('POST', '/api/groups/' + gid + '/remove', { user: c }, ta);
  assert(s === 200 && !r.members.includes(c), 'admin removes C');
  await sleep(100);
  assert(gc.inbox.some((m) => m.t === 'group' && m.id === gid), 'removed member told to re-sync');
  gc.j({ t: 'gmsg', g: gid, id: 'gm2', cs: { [a]: 'YQ==' } }); await sleep(150);
  assert(gc.inbox.some((m) => m.t === 'err' && m.id === 'gm2'), 'removed member cannot post');
  [s, r] = await req('GET', '/api/groups/join/' + ginv, undefined, tc);
  assert(s === 200 && r.name === 'Family', 'group invite preview');
  [s, r] = await req('POST', '/api/groups/join/' + ginv, undefined, tc);
  assert(s === 200 && r.members.includes(c), 'join with group link');
  gb.j({ t: 'gsig', g: gid, to: c, c: 'b2Zm' }); await sleep(150);
  assert(gc.inbox.some((m) => m.t === 'sig' && m.g === gid && m.from === b), 'group call signal');
  [s] = await req('POST', '/api/groups/' + gid + '/leave', undefined, tc);
  [s, r] = await req('GET', '/api/groups', undefined, tc);
  assert(s === 200 && r.groups.length === 0, 'C left the group');
  ga.close(); gb.close(); gc.close();

  // forgot password (code is printed in server log when no mail key)
  [s] = await req('POST', '/api/forgot', { email: ea });
  assert(s === 200, 'forgot password request');
  [s] = await req('POST', '/api/reset', { email: ea, code: '000000x', password: 'newpassword' });
  assert(s === 400, 'wrong reset code rejected');
  [s, r] = await req('POST', '/api/forgot', { email: ea });
  assert(s === 429 && r.wait > 0 && r.left === 4, 'second code within a minute refused (4 left today)');
  [s] = await req('POST', '/api/reset/verify', { email: ea, code: '123' });
  assert(s === 400, 'reset verify: wrong code');
  const rcode = (await (async () => { await sleep(50); return fs.readFileSync(process.env.LOG || '/tmp/srv.log', 'utf8'); })())
    .split('\n').filter((l) => l.includes('[mail to ' + ea + '] Your SafeChat reset code')).at(-1).match(/(\d{6})/)[1];
  [s] = await req('POST', '/api/reset/verify', { email: ea, code: rcode });
  assert(s === 200, 'reset verify: right code');
  [s] = await req('POST', '/api/reset', { email: ea, code: rcode, password: 'newpassword1' });
  assert(s === 200, 'password reset');
  [s, r] = await req('POST', '/api/login', { email: ea, password: 'newpassword1', encKey: 'B'.repeat(40), signKey: KEY });
  assert((s === 200 && r.needCode) || (s === 429 && r.wait > 0), 'login with new password accepted (code step or resend wait)');

  [s, r] = await req('GET', '/api/turn', undefined, ta);
  assert(s === 200 && r.iceServers.length >= 1, 'ice servers');
  if (process.env.TURN_SECRET) assert(r.iceServers[1].username.endsWith(':' + a) && r.iceServers[1].credential, 'turn credentials');

  // delete account
  [s] = await req('DELETE', '/api/account', { password: 'bad' }, tc);
  assert(s === 401, 'delete needs password');
  [s] = await req('DELETE', '/api/account', { password: 'password3' }, tc);
  assert(s === 200, 'account deleted');
  [s] = await req('GET', '/api/me', undefined, tc);
  assert(s === 401, 'old token dead');
  [s, r] = await req('GET', '/api/check?u=' + c);
  assert(r.available, 'username free again');
  console.log('ALL PASSED'); process.exit(0);
})();
