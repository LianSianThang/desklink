# DeskLink

DeskLink is a self-hosted, AnyDesk-style remote desktop system:

- a **native Windows host** that shares the screen and accepts mouse, keyboard, app and power commands;
- a **Node.js relay** that connects the two sides without router port forwarding;
- a **native Android client** built with Kotlin and Jetpack Compose for phones and tablets.

Accounts own devices. A phone can see and control only PCs registered by the same account. The relay is also a practical API project: the REST API and WebSocket protocol are documented in Swagger UI.

```
   Android phone / tablet                 Relay (VPS or LAN)                 Windows PC
  ┌──────────────────────┐              ┌──────────────────────┐           ┌────────────────────┐
  │ DeskLink Android app │  HTTPS/WSS   │ Express REST API     │    WSS    │ DeskLinkPc.exe     │
  │ Compose UI           │ ───────────► │ Accounts + devices   │ ◄──────── │ screen capture     │
  │ touch → mouse/keys   │              │ JPEG frame relay     │           │ input + app launch │
  │ JPEG frames          │ ◄─────────── │ Swagger at /docs     │ ────────► │ power commands     │
  └──────────────────────┘              └──────────────────────┘           └────────────────────┘
```

The PC and phone only make outbound connections to the relay, so neither needs a public IP or an open router port.

## Ready-to-run builds

The `dist/` folder contains the two release artifacts:

| File | What it is |
| --- | --- |
| `dist/DeskLinkPc.exe` | Self-contained Windows host. The native capture/input helper is embedded, so no side files are needed. |
| `dist/DeskLink-1.0.0.apk` | Debug-signed Android app, ready to install on Android 8.0+ (minSdk 26). |

The Windows executable is not code-signed, so SmartScreen may ask for confirmation (**More info → Run anyway**). The APK is debug-signed; enable "Install unknown apps" for the browser or file manager you use to open it.

## Highlights

- Live screen sharing over one WebSocket, with JPEG frames and a binary header.
- Native Android UI with responsive phone/tablet layouts, immersive session chrome, sheets for apps, keyboard, quality and power, and gesture-based mouse control.
- Native Windows app with account sign-in, device registration, a visible approval prompt, DPAPI-protected credentials and a diagnostics log.
- Account-scoped device ownership enforced on every route and WebSocket.
- Remote app discovery/launch and power actions: lock, sleep, restart, shut down, sign out, cancel shutdown.
- Password-free device sessions for account-owned PCs; host approval is still required by default.
- Swagger UI and an OpenAPI 3 document for every REST route.
- A 20-check end-to-end test suite covering auth, ownership, approval, streaming, input and power commands.

## Requirements

- **Relay:** Node.js 20 or newer.
- **Windows host:** Windows 10/11. The prebuilt executable runs on the .NET Framework 4.8 that ships with Windows. Building from source uses the built-in .NET Framework compiler, so no Visual Studio or NuGet is needed.
- **Android:** Android 8.0 (API 26) or newer.
- **Building Android:** Android Studio with its bundled JDK and Android SDK 37.

## Quick start

### 1. Start the relay

```powershell
npm install
npm run server
```

The server listens on port `8080` by default and prints its URLs and a generated admin key. On first run it creates `data/server.json`; set `ADMIN_KEY` before starting if you want to choose the key yourself:

```powershell
$env:ADMIN_KEY = "replace-with-a-long-random-key"
npm run server
```

Useful URLs:

- API root: `http://localhost:8080/`
- Swagger UI: `http://localhost:8080/docs`
- OpenAPI document: `http://localhost:8080/openapi.json`
- Health: `http://localhost:8080/api/health`
- LAN URL for the phone: printed at startup, for example `http://192.168.1.20:8080`

### 2. Start the Windows host

Run the prebuilt app:

```powershell
.\dist\DeskLinkPc.exe
```

Or build it from source:

```powershell
npm run build:pc
.\pc-app\bin\DeskLinkPc.exe
```

In the app:

1. Enter the relay address (for example `http://192.168.1.20:8080` or your HTTPS domain).
2. Sign in, or choose **Create account**.
3. Give this PC a name and keep **Ask before every connection** enabled.
4. Click **Register this PC**.

The PC is now online on the relay and appears in the Android app signed in to the same account. Settings, credentials and logs live in `%APPDATA%\DeskLink`. The embedded helper is unpacked to `%APPDATA%\DeskLink\bin` on first launch.

### 3. Connect from Android

Install the APK from `dist/`, or build it:

```powershell
cd android
.\gradlew.bat :app:assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

On first launch:

1. Enter the relay address. The emulator default is `http://10.0.2.2:8080` (which reaches the development PC's localhost); on a real phone use the PC's LAN address or your HTTPS relay URL.
2. Sign in with the same account as the PC app.
3. The PC appears as **Online**. Tap **Connect**.
4. Approve the connection on the PC. The live screen appears on the phone.

No router port forwarding is involved: both apps connect outbound to the relay.

## Using the Android client

The session opens in immersive mode with a compact dark chrome. It hides after about nine seconds, or as soon as you touch the remote screen. Tap the **Controls** pill at the top to bring it back.

| Gesture / control | Action |
| --- | --- |
| Tap | Left click at that point |
| Hold 0.5 s | Press and drag; haptic feedback marks the grab |
| Two-finger tap | Right click |
| Two-finger drag | Scroll the PC window |
| Pinch | Zoom the local view (up to 400%) |
| Drag while zoomed | Pan the local view instead of moving the cursor |
| **Apps** | Search Start Menu apps and launch one on the PC |
| **Keys** | Type text, send special keys and use sticky Ctrl/Alt/Shift/Win modifiers |
| **Quality** | Switch data saver / balanced / sharp presets and choose a monitor |
| **Power** | Lock, sleep, restart, shut down, sign out or cancel a pending shutdown |
| **Back** | Close a sheet, reveal hidden chrome, or open the disconnect confirmation — never drops the session silently |

Disconnecting stops the stream immediately; the PC keeps running. If the phone loses its connection, the host keeps the session alive for `CLIENT_GRACE_MS` (60 seconds by default) so the app can reconnect.

## Using the Windows host

The PC app shows:

- **This PC** — registration state, relay status and device address.
- **Connection approval** — a prompt whenever the phone asks to connect, with the requesting device name.
- **Active session** — a live indicator and an **End session** button.
- **Activity** — registration, connection, approval and input events.
- **Account** — the signed-in email and a **Sign out** action.

The PC never accepts inbound connections, so it works behind NAT and firewalls. The app must stay running to host; closing it takes the device offline.

## How a session works

1. Both apps sign in to the relay and receive account tokens. The PC registers a device; the account owns it.
2. The Android app calls `GET /api/devices` and selects one.
3. `POST /api/sessions` with the `deviceId` creates a pending session. The relay asks the PC app to approve it.
4. After approval, the phone opens `/ws/client` with the session token and receives frames over the same socket. Input travels back over that socket.
5. The relay enforces ownership, approval, session TTLs and one session per PC.

The REST API is still available for automation and learning; Swagger UI lets you try every route by hand.

### WebSocket protocol

- **Agent:** `/ws/agent`, first message `{"type":"auth","agentKey":"ag_..."}`.
- **Client:** `/ws/client`, first message `{"type":"auth","sessionId":"...","token":"st_..."}`.
- **Frames (server → client):** one binary message: `uint32 LE headerLength`, a UTF-8 JSON header `{seq,w,h,ts,fps,cursor:{x,y}}`, then JPEG bytes. Coordinates are normalized 0–1.
- **Input (client → server → PC):** `{"type":"input","input":{...}}` using the same command objects as `POST /api/sessions/{id}/input`.
- **Control:** `{"type":"control","control":{"action":"quality","fps":15,"width":1280,"quality":55}}`, `{"action":"monitor","index":1}`, `{"action":"release-all"}`, or `{"action":"disconnect"}`.
- **Session state (server → both):** `{"type":"session-state","status":"active|ended|denied","session":{...}}`.

Terminal close codes are `4000` (replaced), `4003` (denied) and `4004` (wrong endpoint/token). The Android client reconnects with exponential backoff and pings the relay every 20 seconds.

## API at a glance

Swagger UI at `/docs` has the full schemas and examples.

| Method | Path | Auth | Purpose |
| --- | --- | --- | --- |
| `GET` | `/api/health` | — | Liveness and counters |
| `GET` | `/api/info` | — | Capabilities and WebSocket endpoints |
| `POST` | `/api/auth/register` | — | Create an account |
| `POST` | `/api/auth/login` | — | Sign in and receive an account token |
| `GET` | `/api/auth/me` | Account | Current account and owned devices |
| `POST` | `/api/auth/logout` | Account | Revoke all account tokens |
| `GET` | `/api/devices` | Account | List owned devices |
| `POST` | `/api/devices` | Account | Register a PC, returns its agent key once |
| `GET` | `/api/devices/{id}` | Account / Agent / Admin | Device state and current session |
| `PATCH` | `/api/devices/{id}` | Account / Agent / Admin | Rename or toggle approval |
| `DELETE` | `/api/devices/{id}` | Account / Admin | Sign out and remove a device |
| `GET` | `/api/agents` | Admin | List all PCs (legacy/admin view) |
| `POST` | `/api/agents` | Admin | Register a legacy address/password PC |
| `GET` | `/api/agents/{address}` | Admin / Agent | One PC |
| `PATCH` | `/api/agents/{address}` | Admin / Agent | Rename, change approval or password |
| `DELETE` | `/api/agents/{address}` | Admin | Remove a PC |
| `GET` | `/api/sessions` | Account | Pending and active sessions for the account |
| `POST` | `/api/sessions` | Account or address/password | Request control of a PC |
| `GET` | `/api/sessions/{id}` | Session / Agent / Admin | Session status |
| `POST` | `/api/sessions/{id}/decision` | Agent / Admin | Approve or deny |
| `DELETE` | `/api/sessions/{id}` | Session / Agent / Admin | End the session |
| `GET` | `/api/sessions/{id}/snapshot` | Session / Agent / Admin | Latest frame as JPEG |
| `POST` | `/api/sessions/{id}/input` | Session / Agent / Admin | One mouse/keyboard command |
| `POST` | `/api/sessions/{id}/system` | Session / Agent / Admin | Lock, sleep, restart, shut down |
| `GET` | `/api/sessions/{id}/apps` | Session / Agent / Admin | Launchable apps |
| `POST` | `/api/sessions/{id}/apps/launch` | Session / Agent / Admin | Launch an app |

Errors use one envelope:

```json
{ "error": { "code": "AGENT_OFFLINE", "message": "The PC is offline. Start DeskLink on it first." } }
```

## Server configuration

Most settings are environment variables; some are also saved in `data/server.json`.

| Variable | Default | Meaning |
| --- | --- | --- |
| `PORT` | `8080` | HTTP/HTTPS listen port |
| `HOST` | `0.0.0.0` | Listen address; use `127.0.0.1` behind a reverse proxy |
| `DATA_DIR` | `./data` | Stores `server.json` (admin key, auth secret) and `audit.jsonl` |
| `ADMIN_KEY` | generated | Admin bearer token; overrides the saved key |
| `PUBLIC_URL` | — | Public base URL advertised by `/api/info` |
| `TRUST_PROXY` | off | Set to `1` behind Caddy/nginx so client IPs are correct |
| `PENDING_TTL_MS` | `60000` | How long a connection request waits for approval |
| `SESSION_IDLE_TTL_MS` | `7200000` | End a session after this much inactivity (2 h) |
| `SESSION_MAX_TTL_MS` | `43200000` | Hard session limit (12 h) |
| `CLIENT_GRACE_MS` | `60000` | Reconnect window after the phone drops |
| `MAX_FRAME_BYTES` | `4194304` | Reject larger frames before relaying (4 MB) |
| `TLS_KEY_PATH`, `TLS_CERT_PATH` | — | Serve HTTPS directly instead of using a proxy |
| `NODE_ENV` | — | `production` hides the admin key from startup logs |

## Data and security

- **Account tokens** are HMAC-signed, valid for 30 days, and revoked by sign-out or a password change. The PC and Android apps store them securely (DPAPI on Windows, Keystore-backed AES/GCM on Android).
- **Device keys** are shown once and stored only as hashes on the relay.
- **Ownership is enforced server-side.** Listing, reading, updating or connecting to a device checks the account that owns it; Swagger examples cannot bypass this.
- **Approval is on by default.** The PC app shows a visible prompt and the person at the PC decides. Disable it only on unattended machines you control.
- **Use HTTPS on the internet.** The relay terminates TLS and can see screen contents, input and tokens. Caddy, nginx, Cloudflare Tunnel or Tailscale Funnel all work; plain HTTP is only for a trusted LAN.
- **Rate limiting** protects account login and legacy address/password requests. Sessions are held in memory and expire automatically.
- **Audit log:** registration, login, session lifecycle and commands are appended to `data/audit.jsonl`.
- **No end-to-end encryption.** The relay is trusted. Self-host it if that matters.
- **Unsigned builds.** Verify the source and build your own binaries if you need a signed distribution.

## Testing

Run the end-to-end suite (it starts its own relay on a free port and cleans up):

```powershell
npm test
```

It covers 20 checks: health/docs, admin auth, legacy agent registration, WebSocket approval and streaming, snapshot/input/app/system relaying, account registration, device ownership isolation, account sessions, login throttling and token revocation.

Build checks:

```powershell
npm run build:pc          # Windows host -> pc-app\bin\DeskLinkPc.exe
cd android
.\gradlew.bat :app:assembleDebug
```

## Console agent (optional)

The `agent/` folder contains the original Node.js console agent. It is useful for API experiments and is still used by the smoke suite. The native PC app is the recommended host.

```powershell
node agent/index.js register --server http://localhost:8080 --admin-key <ADMIN_KEY> --name "Test PC" --password "a-strong-password"
npm run agent
```

For a safe dry run with a separate data directory and port:

```powershell
$env:DATA_DIR = "C:\Users\You\AppData\Local\Temp\desklink-test-data"
$env:PORT = "8099"
$env:ADMIN_KEY = "test-admin-key-123"
npm run server
```

```powershell
node agent/index.js register --server http://localhost:8099 --admin-key test-admin-key-123 --name "Test PC" --password "test-password-123" --config C:\Users\You\AppData\Local\Temp\agent-test.json
node agent/index.js --config C:\Users\You\AppData\Local\Temp\agent-test.json --dry-run
```

Dry run streams the real screen but logs `[dry-run]` instead of moving the mouse, typing, opening apps or changing power state.

## Deploying the relay on a VPS

1. Point a DNS record such as `remote.example.com` at the VPS and install Node.js 20+.
2. Copy the project to `/opt/desklink`, then run `npm ci --omit=dev`.
3. Run the relay as a service (`/etc/systemd/system/desklink.service`):

   ```ini
   [Unit]
   Description=DeskLink relay
   After=network.target

   [Service]
   Type=simple
   User=desklink
   Group=desklink
   WorkingDirectory=/opt/desklink
   Environment=NODE_ENV=production
   Environment=HOST=127.0.0.1
   Environment=PORT=8080
   Environment=TRUST_PROXY=1
   Environment=PUBLIC_URL=https://remote.example.com
   ExecStart=/usr/bin/node server/index.js
   Restart=always
   NoNewPrivileges=true
   PrivateTmp=true
   ProtectSystem=strict
   ReadWritePaths=/opt/desklink/data

   [Install]
   WantedBy=multi-user.target
   ```

   ```bash
   sudo systemctl daemon-reload
   sudo systemctl enable --now desklink
   ```

4. Put Caddy in front for HTTPS and WebSocket proxying (`/etc/caddy/Caddyfile`):

   ```
   remote.example.com {
       reverse_proxy 127.0.0.1:8080
   }
   ```

   ```bash
   sudo systemctl reload caddy
   ```

5. Read the generated admin key with `sudo cat /opt/desklink/data/server.json`.
6. On the Windows PC, run `DeskLinkPc.exe`, enter `https://remote.example.com`, sign in and register the PC.
7. On Android, enter the same URL and sign in with the same account.

Allow only ports 80 and 443 through the VPS firewall; keep 8080 on loopback.

## Project layout

```
server/              Express relay, accounts, devices, sessions, Swagger, OpenAPI
  index.js           HTTP routes, Swagger mount, startup
  realtime.js        WebSocket relay, approval state machine, frame/input routing
  openapi.js         OpenAPI 3 document
  store.js           Accounts, hashed keys/passwords, audit log
  auth.js            Bearer-token middleware for account/agent/session/admin roles
  accountTokens.js   Signed account tokens and revocation
  validate.js        Input and system-command validation
pc-app/              Native Windows host (C# WinForms)
  src/Domain         Models and interfaces
  src/Application    Account, host, session and capture orchestration
  src/Infrastructure Relay API/WebSocket, capture, input, DPAPI settings
  src/Presentation   Login, host window and controls
  build.js           Builds the single executable with the embedded helper
android/             Native Android client (Kotlin, Jetpack Compose, clean architecture)
  core/designsystem  Drizzle-styled components and theme
  core/network       REST client, WebSocket session socket
  core/storage       Keystore-backed preferences
  domain/            Models and repository contracts
  data/              Repository implementations
  presentation/      Auth, devices and session screens
agent/               Optional console agent + RemoteHelper.cs (capture/input)
tests/smoke.js       End-to-end REST/WebSocket test suite
dist/                DeskLinkPc.exe + DeskLink-1.0.0.apk
docs/API-LESSONS.md  Guided API tour and protocol notes
```

## Troubleshooting

| Symptom | Fix |
| --- | --- |
| Phone shows a device as offline | Start the PC app and sign in. Confirm both apps use the same relay URL and account. |
| `AGENT_OFFLINE` when connecting | The PC is not connected to the relay. Check the PC app status card and its log in `%APPDATA%\DeskLink\pc-app.log`. |
| Emulator cannot reach the relay | Use `http://10.0.2.2:<port>`; `10.0.2.2` is the host machine's loopback from the Android emulator. |
| Real phone cannot reach the relay | Use the PC's LAN IP (not `localhost`), allow the port in Windows Firewall, and make sure both devices are on the same network. For the internet, use HTTPS. |
| Stream connects but stays black | The helper must be able to capture the desktop. Rebuild with `npm run build:pc`, and check the PC log for capture errors. |
| Touch lands in the wrong place | Tap **Quality → Fit** (or the reset view action in the help sheet) to clear zoom/pan, then tap again. |
| Text does not reach the PC | Open **Keys**, tap the text field, type, then **Send text**. Confirm the PC window you want has focus. |
| Session ends after the phone sleeps | Reconnect within `CLIENT_GRACE_MS` (60 s by default), or request a new session. |
| SmartScreen blocks the PC app | The release executable is unsigned; use **More info → Run anyway** after verifying where it came from. |
| Android refuses to install the APK | Allow installs from unknown apps for the file manager or browser you used, then open the APK again. |

## Limitations

- The host is Windows-only; capture uses GDI through the embedded helper.
- The Android client is the only mobile client; the old browser viewer has been removed.
- One active or pending session per PC at a time.
- Audio, file transfer, simultaneous multi-monitor streaming and unattended service installation are not implemented.
- Sessions and frames are held in memory and are not recorded.
- The relay must be reachable by both sides; there is no NAT hole punching.
- The prebuilt binaries are unsigned debug builds.

See `docs/API-LESSONS.md` for the API design rationale, the WebSocket byte layout and hands-on Swagger exercises.
