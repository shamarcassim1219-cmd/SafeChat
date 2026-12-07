# SafeChat — v0.3

End-to-end encrypted chat + photos, auto server switching ekka.

## v0.6 aluth dewal
- Files (PDF, docs, zip…) + videos yawanna puluwan (max 25 MB), tap karala download / open
- Chat eka athule search (contact info → Search), Chats tab eke search eken messages hoyanna
- Star messages (long-press → Star), Settings → Starred messages
- Link previews, emoji panel, emoji witharak nam loku emoji
- Push wake-up (Firebase) — app eka close karath messages / calls enawa

## Push (Firebase, free) — setup
1. https://console.firebase.google.com → Add project → Android app → package `com.shamar.safechat`
2. `google-services.json` download karala `android/app/` folder ekata dala GitHub ekata push karanna
3. Project settings → Service accounts → Generate new private key → JSON eka
4. E JSON eka Termux phone eke `~/safechat-data/firebase.json` widihata dala server eka restart karanna
   (log eke `(push on)` penawa)

Firebase nathuwath app eka vada — background service eken.

## v0.3 aluth dewal

- **iOS style UI** eka okkoma screens valata (tab bar: Status · Calls · Chats · Settings)
- **Voice + video calls** (WebRTC, end-to-end encrypted):
  - normal phone call ekak vage: voice call eke sound eka **earpiece** eken, phone eka kanata thiyaddi **screen eka off** venava (proximity sensor)
  - Bluetooth / wired headset connect velā nam auto-ma eken
  - lock screen ekata **incoming call** eka ring venava (ringtone + vibration), Accept / Decline
  - Wi-Fi ↔ mobile data maru unath call eka **drop novī "Reconnecting…"** velā aye connect venava (ICE restart)
  - connection quality badge (Excellent / Good / Poor), speaker, mute, camera on/off, flip camera
  - call history (Missed rathu paatin), offline kenekta call kaloth "missed call" ekak yanava
- **Message actions** (long-press): ❤️ reactions, Reply, Copy, Forward, Delete for me, **Delete for everyone** (paya 48 athulatha)

## Calls sandaha TURN (vadagath)

**Lesima vidiya: Cloudflare Realtime TURN (free, masekata 1,000 GB).** VPS ekak ona naha, port 443 eke TLS haraha vada karana nisa block karana networks valata hondai.

1. Cloudflare dashboard → **Realtime** → **TURN Server** → **Create** → `safechat`
2. **Turn Token ID** saha **API Token** copy karaganna
3. Server eke (`termux-start.sh` hari `safechat.service`):
   ```
   CF_TURN_KEY_ID=...
   CF_TURN_API_TOKEN=...
   ```

### Nathnam: oyaage coturn server eka

Network deka athara direct connect venna bari velāvata (mobile data, office Wi-Fi, block karapu networks) call eka TURN server eka haraha yanava.
Eke penne encrypted packets vitharai.

```bash
sudo apt install -y coturn
# /etc/turnserver.conf
listening-port=3478
tls-listening-port=5349
use-auth-secret
static-auth-secret=OYAAGE_LONG_RANDOM_SECRET
realm=turn.example.com
cert=/etc/letsencrypt/live/turn.example.com/fullchain.pem
pkey=/etc/letsencrypt/live/turn.example.com/privkey.pem
fingerprint
no-cli
sudo systemctl enable --now coturn
```

Server eke (`deploy/safechat.service`):

```
Environment=TURN_SECRET=OYAAGE_LONG_RANDOM_SECRET
Environment=TURN_URLS=turn:turn.example.com:3478?transport=udp,turns:turn.example.com:5349?transport=tcp
```

Firewall eke 3478 (UDP/TCP), 5349 (TCP) saha 49152-65535 (UDP) open karanna.
Block venna amaru networks valata: venama IP ekak thiyena VPS ekaka coturn eka **443** port eke run karala `turns:turn.example.com:443?transport=tcp` danna. Ethakota call eka normal HTTPS traffic vage pennanava.

## v0.2 (Stage A) aluth dewal

- Login: email + password, **Continue with Google**, **Forgot password** (email eken 6-digit code ekak)
- Sign up: username (available da kiyala live check) + **email verification code** (code eka dammama vitharai account eka hadenne). Public / Private eka Settings eken
- Private nam search eke penne naha. Invite link / QR code eken vitharai add venna puluvan
- Settings: profile photo, name, about, private toggle, last seen show/hide, invite link + QR (share / copy / reset), log out, **delete account**
- Server list eka app eke penne naha. `Config.kt` eke danna; app eka silent vidiyata vegavathma ekata connect venava
- Tabs: **Chats / Status / Calls**. Status (text + photo, paya 24, E2EE), call history (calls Stage D eke)
- Chat eke typing…, online, last seen

## Setup (aluth)

1. `android/app/src/main/java/com/shamar/safechat/Config.kt` eke `SERVERS` saha `GOOGLE_WEB_CLIENT_ID` danna.
2. Server eke environment variables (`deploy/safechat.service` eke `Environment=` lines):
   - `GOOGLE_CLIENT_ID` = Google Cloud → APIs & Services → Credentials → OAuth client ID (Web application)
   - Android eka sandaha ema project eke **Android** OAuth client ekakuth hadanna (package `com.shamar.safechat` + oyaage signing key eke SHA-1)
   - `BREVO_API_KEY` + `MAIL_FROM` = sign up / reset code emails yavanna (brevo.com free: dawasakata 300). Brevo → Senders, Domains → oyaage domain eka verify karanna (DNS records), SMTP & API → API key. `RESEND_API_KEY` ekath vada (free: dawasakata 100). Key ekak nathnam code eka server log eke penvanava.

## Ilagga stages

- **Stage B:** reply, forward, delete for everyone, reactions, voice notes, disappearing messages
- **Stage C:** group chats, block / mute / archive (server eke block danatamath thiyenava)
- **Ilagga:** voice notes, disappearing messages, group chats + group calls, mute / archive

## Folder eka

```
server/      Relay server (Node.js, dependency ekakvath naha)
  server.js  API + WebSocket + offline queue + encrypted media
  test.js    Server test (node test.js)
android/     Android app (Kotlin + Jetpack Compose)
deploy/      Caddy + systemd files
.github/     GitHub Actions -> APK build
```

## Me phase eke thiyena dewal

- Username eken register (phone number / SMS ona naha)
- 1-to-1 chat, WhatsApp vage UI (dark), ✓ sent, ✓✓ delivered, blue ✓✓ read
- Photos (phone eke ma compress + encrypt karala yavanava)
- Offline messages: server eka encrypted vidiyata thiyagena, online unama denava
- Notifications (background connection eka foreground service ekak haraha)
- **Auto server switch:** server list eke hama ekakama speed eka balala vegavathma ekata connect venava.
  Ping eka 8s athulatha enne nathnam reconnect venava. 60s ekakata sarayak, current eka slow (>600ms) nam
  saha vena ekak 40% vadiya vegavath nam ekata maru venava.
- **Safety number:** chat eke ⋮ → Verify. Dennage phone dekema number eka samana nam MITM ekak naha.
  Kenekge key eka venas unoth chat eke ⚠ warning ekak penvanava.

## Encryption eka (kohomada vada karanne)

- Hama phone ekakma key pairs dekak hadanava (private keys phone eken eliyata yanne naha, Android Keystore eken protect karala):
  - X25519 (HPKE) — oyaata messages encrypt karanna
  - Ed25519 — oyaa yavana hama message ekakma sign karanna
- Message = HPKE(recipient key, { message, Ed25519 signature }). Google Tink library eka use karanne (crypto eka api liyuve naha).
- Photo = AES-256-GCM, aluth random key ekak. Key eka encrypted message eka athule yanava.
- Server ekata penne: kauda kauta yavanne, kawadda, kochchara size da. Content eka penne naha.

**Danata thiyena limits (Phase 5 eke hadanava):** forward secrecy naha (Signal ratchet eke vage).
Phone eka hora unoth parana messages decrypt karanna puluvan. Ekata passe libsignal ekata upgrade karanna puluvan.

## 1. Server eka deploy karanna

Oracle Cloud "Always Free" VM ekak (free) hari $5 VPS ekak hondai. Domain ekakata free DuckDNS name ekak gannath puluvan.

```bash
# VPS eke (Ubuntu)
sudo apt install -y nodejs caddy
sudo useradd -r safechat
sudo mkdir -p /opt/safechat/data && sudo cp -r server /opt/safechat/
sudo chown -R safechat /opt/safechat
sudo cp deploy/safechat.service /etc/systemd/system/
sudo systemctl enable --now safechat

# HTTPS (port 443) — Caddyfile.main eke domain eka venas karala:
sudo cp deploy/Caddyfile.main /etc/caddy/Caddyfile
sudo systemctl reload caddy
```

Test: `https://chat.oyaage-domain.com/health` open karama `{"ok":true}` penna ona.

## 2. Edge servers (vena ratavala, auto-switch ekata)

Vena VPS ekaka (Singapore, Mumbai, Frankfurt vage) Caddy vitharak install karala `deploy/Caddyfile.edge` danna.
Eva main server ekata encrypted traffic forward karanava vitharai. App eke Settings → Servers ekata hama address ekakma danna:

```
https://chat.example.com
https://sg.example.com
https://in.example.com
```

Hama ekakma port 443 HTTPS nisa, network ekata penne normal web traffic vage.

## 3. APK eka build karanna

Me folder eka GitHub repo ekakata push karanna. Actions → "Build APK" → artifact eken `SafeChat-apk` download karanna.
Termux eken:

```bash
cd ~/safechat && git add -A && git commit -m "SafeChat phase 1" && git push origin main
```

Release ekata kalin `android/app/build.gradle.kts` eke debug signing eka venuvata oyaage keystore eka danna.

## 4. Test karanna

Phone dekaka install karala, username dekak register karala (server address ekama), ⊕ green button → username → chat.

## Ilagga phases

- **Phase 2:** Voice + video calls (WebRTC, TURN over TLS 443, E2EE)
- **Phase 3:** Group chats, voice notes, FCM push (foreground notification eka nathuva)
- **Phase 4:** Blocking-resistant transport (QUIC / CDN fronting fallbacks), signed remote server list
- **Phase 5:** Signal ratchet (forward secrecy), multi-device, backups

## Legal

UAE vage ratavala licence nathi VoIP ekak VPN haraha use kirima naduvalata hethu venna puluvan.
App eka use karana kenage ratē neethi balanna.
