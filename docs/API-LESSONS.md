# DeskLink API lessons

This is a guided tour of the DeskLink API: why it is shaped the way it is, how the pieces fit together, and a set of Swagger UI exercises you can run against your own server. It assumes you have read the quick start in the README and have a server (and ideally an agent) running.

The goal is not just "here are the endpoints". It is to show how a small real API makes decisions about resources, status codes, authentication, validation, streaming, and errors — and how to explore all of that from Swagger UI.

---

## 1. Start with the resource model

Before writing routes, describe the nouns:

| Resource | Lifetime | Owner | Key facts |
| --- | --- | --- | --- |
| **Agent** | Permanent until deleted | Server admin | One registered PC. Has a nine-digit public address, a hashed control password, and a hashed agent key. |
| **Session** | Short-lived, in memory | Created by a viewer, approved by the PC | One viewer controlling one PC. Has a status, a bearer token, and TTLs. |
| **Frame** | Ephemeral | Produced by the agent | A JPEG plus a JSON header. Never stored long-term; only the latest frame is kept for snapshots. |
| **Command** | Fire-and-forget | Viewer | Input, control, app launch, or system action. Delivered asynchronously to the agent. |

That model produces a clean split:

- **REST** for things with a clear request/response and a durable result: register a PC, create a session, approve it, fetch a snapshot, list apps.
- **WebSocket** for things that are continuous or low-latency: frames, mouse moves, keystrokes, stats.
- **REST that returns `202 Accepted`** for commands that are forwarded to the PC: input, system, launch. The server has accepted the command, but the PC has not necessarily executed it yet.

A useful rule: if the response can honestly say "done", return `200`/`201`. If it can only say "queued", return `202`. If it cannot proceed because a dependency is missing, return `503`.

---

## 2. The three-token auth model

DeskLink deliberately uses three different bearer tokens instead of one universal key.

| Scheme | Prefix / source | Given to | Can do |
| --- | --- | --- | --- |
| `AdminKey` | `data/server.json` (or `ADMIN_KEY`) | You, the server operator | Register/list/delete PCs, approve any session, inspect everything |
| `AgentKey` | Returned **once** by `POST /api/agents` | The PC agent's `config.json` | Identify the PC on `/ws/agent`; read/patch its own record; approve or deny its own sessions |
| `SessionToken` | Returned by `POST /api/sessions` | The phone/viewer for that session only | Read that session, send input, take snapshots, list/launch apps, end it |

Lessons to take away:

1. **Scope tokens to the smallest useful resource.** A session token cannot register agents, list other agents, or approve itself. If a phone is lost, ending the session revokes its access without touching the PC's credentials.
2. **Return secrets once.** The agent key appears only in the registration response. The server stores a SHA-256 hash. If it is lost, re-register the PC.
3. **Hash passwords, not just compare strings.** Control passwords use `scrypt` with a random salt and a timing-safe comparison.
4. **A password is not a session.** The phone sends the control password once to create a session, then uses the session token. The password never needs to be stored on the phone.
5. **Separate "who is the PC" from "who is the viewer".** The agent authenticates its WebSocket with the agent key; the viewer authenticates its WebSocket with the session token. The relay never confuses the two.

The endpoints that accept either an admin or an agent key (`GET/PATCH /api/agents/{address}`) are an intentional convenience for the PC's own agent, not a weakening of the admin role: the agent key only resolves to its own address.

### Swagger UI and multiple schemes

Swagger UI stores one credential per security scheme. When an operation lists alternatives (`AdminKey` **or** `AgentKey` **or** `SessionToken`), Swagger sends the first credential it has for that operation — it cannot send all three at once. So:

- Authorize `AdminKey` when working with agent registration and listing.
- Authorize `AgentKey` when approving or denying a session.
- Authorize `SessionToken` when taking snapshots or sending input.

If a call unexpectedly returns `401`, check which scheme is authorized and whether the token belongs to that exact resource.

---

## 3. The life of a session

```
POST /api/sessions
  address + password
        │
        ▼
   ┌─────────┐   agent.requireApproval   ┌─────────┐
   │ pending │ ──────── true ───────────►│ waiting │
   └─────────┘                           └────┬────┘
        │ false (auto-approve)                │ POST /decision {accept:true}
        │                                     ▼
        └──────────────────────────────► ┌────────┐
                                         │ active │
                                         └────┬───┘
                                              │ DELETE /api/sessions/{id}
                                              │ or PC disconnects
                                              │ or TTL expires
                                              ▼
                                          ┌───────┐
                                          │ ended │
                                          └───────┘
```

Important behaviors:

- **One live session per PC.** A second request while one is pending or active is rejected. This avoids two viewers fighting over the mouse.
- **Pending requests expire** after `PENDING_TTL_MS` (60 s by default) if nobody approves.
- **Only the host side can decide.** `POST /api/sessions/{id}/decision` accepts the agent key or the server admin key; the viewer's session token gets `403 HOST_ONLY`. The viewer must not be able to approve itself.
- **Approval is a state change, not a new object.** The same session moves from `pending` to `active`.
- **The WebSocket is where the viewer learns about the transition.** The REST response to `POST /api/sessions` may say `pending`; the already-open viewer socket later receives `{ "type": "session-state", "status": "active" }`.
- **Ending is idempotent.** Calling `DELETE` on an already-ended session returns `200` with the ended session rather than `404`. Cleanup endpoints should be safe to retry.

`POST /api/sessions` returns `201 Created`, even when the session is only pending. A new resource (the session) was created; its status is a property of that resource.

---

## 4. Status codes used here, and why

| Code | Used for | Example |
| --- | --- | --- |
| `200 OK` | A synchronous read or a completed state change | Health, session status, approve, end |
| `201 Created` | A new persistent resource | Register a PC, create a session |
| `202 Accepted` | Forwarded to the PC; completion is asynchronous | Input, system command, app launch |
| `400 Bad Request` | The request is syntactically valid JSON but semantically wrong | `x` outside `0..1`, missing `confirm` |
| `401 Unauthorized` | No token, wrong token, or wrong address/password | Bad admin key, bad login |
| `403 Forbidden` | Authenticated, but not allowed for this resource | Viewer trying to approve its own session |
| `404 Not Found` | The addressed resource does not exist | Unknown session id or PC address |
| `409 Conflict` | The resource exists but is in the wrong state | Snapshot on a non-active session |
| `413 Payload Too Large` | JSON body over 64 KB | Oversized request |
| `429 Too Many Requests` | Rate limit hit; includes `Retry-After` | Five failed logins |
| `503 Service Unavailable` | A dependency is missing, retry may work | PC offline, frame not captured yet |
| `500 Internal Server Error` | A bug; details are not leaked to the client | Unexpected exception |

Two distinctions worth internalizing:

- **401 vs 403.** 401 means "I don't know who you are (or your credentials are bad)." 403 means "I know who you are, and you still can't do this."
- **404 vs 503.** A missing session id is 404. A real session whose PC happens to be offline is 503. The resource exists; its dependency does not.

The server sets `Cache-Control: no-store` on API responses so tokens and screen data do not linger in caches.

---

## 5. One error envelope

Every REST error has the same shape:

```json
{
  "error": {
    "code": "INVALID_INPUT",
    "message": "mouse.move needs x and y between 0 and 1.",
    "details": "..."
  }
}
```

A stable `code` is for programs; `message` is for humans. Clients should branch on `code`, not on the prose. Known codes include:

`ADMIN_REQUIRED`, `AGENT_KEY_INVALID`, `AUTH_REQUIRED`, `SESSION_TOKEN_INVALID`, `SESSION_NOT_FOUND`, `HOST_ONLY`, `AGENT_NOT_FOUND`, `AGENT_OFFLINE`, `INVALID_CREDENTIALS`, `LOGIN_LOCKED`, `INVALID_ADDRESS`, `PASSWORD_REQUIRED`, `INVALID_INPUT`, `INVALID_SYSTEM_COMMAND`, `INVALID_APP`, `INVALID_PATH`, `SESSION_NOT_ACTIVE`, `FRAME_NOT_READY`, `NAME_REQUIRED`, `INVALID_NAME`, `INVALID_PASSWORD`, `INVALID_APPROVAL`, `NO_CHANGES`, `ACCEPT_REQUIRED`, `NOT_FOUND`, `INVALID_JSON`, `BODY_TOO_LARGE`, `INTERNAL_ERROR`.

Malformed JSON is caught by Express's body parser and normalized to `INVALID_JSON`; oversized bodies become `BODY_TOO_LARGE`. That means clients never have to parse Express's HTML error pages.

---

## 6. Validation is part of the contract

Validation lives in `server/validate.js` and is enforced on both REST and WebSocket input.

Examples:

- Mouse coordinates are normalized `0..1`; the agent maps them to physical pixels on the selected display. This keeps the client independent of resolution and monitor layout.
- Mouse buttons are a whitelist: `left`, `right`, `middle`.
- Wheel deltas are bounded; text is length-limited; hotkeys are arrays of virtual-key codes.
- System actions are a whitelist: `lock`, `sleep`, `restart`, `shutdown`, `logoff`, `cancel-shutdown`.
- Destructive system actions require `confirm: true`. This is a deliberate second gate, separate from authentication, so a stray click cannot shut down a PC.
- `delaySeconds` is bounded (0–600) so a viewer cannot schedule a shutdown months in the future.
- Unknown apps can only be launched by path when the agent explicitly enables `allowAnyApp`.

The lesson: **validate at the trust boundary and again at the executor.** The server validates what the phone sends; the agent still treats commands defensively because it is the component with real mouse and power access.

---

## 7. Rate limiting and auditability

`POST /api/sessions` is the one unauthenticated, password-guessing surface, so it gets a simple in-memory limiter:

- Key: `client IP + PC address`.
- Window: 10 minutes.
- Threshold: 5 failures.
- Lockout: 5 minutes, returned as `429 LOGIN_LOCKED` with a `Retry-After` header.
- A successful login clears the counter.

This is intentionally per-process and in-memory: enough for a single relay, not a distributed cluster. At scale you would move it to Redis and add per-agent and per-IP budgets.

Every important event is appended to `data/audit.jsonl`: registrations, auth failures, session creation/approval/end, and commands. Audit entries are JSON lines so they can be shipped to a log system later.

---

## 8. Why REST and WebSocket coexist

A common beginner mistake is to push everything through a WebSocket, or everything through polling. DeskLink uses both on purpose:

**Use REST when:**

- The caller needs a definite answer now (create a session, approve it, list apps).
- The operation is naturally request/response.
- You want it to appear in Swagger UI and be testable with `curl`.
- The result must survive a dropped socket (session status).

**Use WebSocket when:**

- Data is continuous and high-frequency (screen frames, mouse moves).
- Latency matters more than per-message acknowledgment.
- The server needs to push unsolicited events (approval, stats, notices, session end).

Both paths share the same session state and validation. The WebSocket is not a second API with different rules; it is a transport for the parts that need to be realtime.

---

## 9. WebSocket handshake

### Viewer (`/ws/client`)

```json
{ "type": "auth", "sessionId": "a1b2c3...", "token": "st_a1b2c3..." }
```

The server replies:

```json
{
  "type": "auth.ok",
  "session": { "id": "a1b2c3...", "status": "pending" },
  "agent": { "name": "My PC", "address": "123456789", "displays": [], "apps": [] }
}
```

A viewer may connect while the session is still pending; that is how it waits for approval without polling. It cannot send input until the session is active.

Messages the viewer can send:

| Message | Purpose |
| --- | --- |
| `{ "type": "input", "input": { ... } }` | One mouse/keyboard command |
| `{ "type": "control", "control": { "action": "quality", ... } }` | Change fps/width/quality |
| `{ "type": "control", "control": { "action": "monitor", "index": 1 } }` | Switch display |
| `{ "type": "control", "control": { "action": "release-all" } }` | Release held keys/buttons |
| `{ "type": "ping", "t": 123 }` | Latency probe |

Messages the viewer receives:

| Message | Purpose |
| --- | --- |
| `session-state` | Pending → active → ended transitions |
| `stats` | fps, dimensions, bitrate |
| `notice` | Human-readable info/warning from the PC |
| `input-error` | A command was rejected |
| `error` | Protocol or session error |
| `pong` | Reply to `ping` |
| binary | A JPEG frame with a JSON header |

### Agent (`/ws/agent`)

```json
{
  "type": "auth",
  "agentKey": "ag_...",
  "protocol": 1,
  "version": "1.0.0",
  "hostname": "DESKTOP-1",
  "requireApproval": true,
  "apps": [{ "id": "notepad", "name": "Notepad" }],
  "displays": [{ "index": 0, "width": 1920, "height": 1080, "primary": true }]
}
```

The agent then receives `session-request`, `session-state`, `input`, `control`, `system`, and `launch` messages, and can send `stats`, `apps`, `displays`, `notice`, `pong`, and binary frames.

If the agent reconnects, any previous session is ended: the old viewer was talking to a process that no longer exists. The agent is the authority on whether the screen is still being shared.

### Close codes

| Code | Meaning |
| --- | --- |
| `4000` | Replaced by a newer connection (same agent or same viewer) |
| `4001` | Authentication timeout |
| `4002` | Protocol violation (binary before auth, non-JSON, oversized message) |
| `4003` | Session denied or ended by the server |
| `4004` | Wrong endpoint, missing/invalid token, or unknown session |

**Lesson:** close codes are part of the API. The client should distinguish "reconnect, my network blipped" (abnormal `1006`, server restart) from "stop, this session is over" (`4000`, `4003`, `4004`). DeskLink's browser client treats those three as terminal and only auto-reconnects after abnormal or network closes.

---

## 10. The binary frame format

Frames are sent as one WebSocket binary message:

```
┌────────────────────┬─────────────────────────┬──────────────────┐
│ uint32 LE          │ UTF-8 JSON header       │ JPEG bytes       │
│ headerLength       │ (headerLength bytes)    │ (rest of message)│
└────────────────────┴─────────────────────────┴──────────────────┘
```

Header example:

```json
{
  "seq": 1234,
  "w": 1280,
  "h": 800,
  "ts": 1796275000123,
  "fps": 14.2,
  "displayIndex": 0,
  "cursor": { "x": 0.42, "y": 0.73 }
}
```

Why not send JSON with base64 JPEG? Because base64 inflates the payload by about 33% and forces the client to decode a giant string. A tiny binary header plus raw JPEG keeps latency and CPU low. The 4-byte length prefix lets the client parse the header without scanning for a delimiter, and works for any JPEG size.

Parsing sketch:

```js
const view = new DataView(buffer);
const headerLength = view.getUint32(0, true);
const header = JSON.parse(new TextDecoder().decode(new Uint8Array(buffer, 4, headerLength)));
const jpeg = new Blob([new Uint8Array(buffer, 4 + headerLength)], { type: 'image/jpeg' });
const bitmap = await createImageBitmap(jpeg);
```

The cursor is normalized to the selected display, so the phone can draw a pointer even when the JPEG is scaled. `seq` lets the client drop out-of-order frames after a reconnect.

Snapshot uses the same JPEG body but plain HTTP:

```
GET /api/sessions/{id}/snapshot
200 OK
Content-Type: image/jpeg
X-Frame-Seq: 1234
```

This is a good example of offering a simple fallback for environments where WebSockets are blocked, and of exposing the same data through two transports without duplicating the capture pipeline.

---

## 11. Hands-on Swagger labs

Open `http://localhost:8080/docs` (or your server's `/docs`). Swagger UI is preconfigured with `tryItOutEnabled`, so request bodies are editable immediately.

### Lab 1 — Read without auth

1. Expand **Meta → GET /api/health** and press **Try it out → Execute**.
2. Observe `200`, the JSON body, and the response headers (`cache-control: no-store`).
3. Expand **GET /api/info** and execute it. Note the advertised WebSocket paths.

**Lesson:** public discovery endpoints should expose capabilities, not secrets. Compare what `/api/info` reveals with what `/api/agents` requires.

### Lab 2 — Authorize as admin

1. Open `data/server.json` and copy `adminKey`.
2. Press **Authorize**, paste the key into **AdminKey**, press **Authorize**, then **Close**.
3. Run **GET /api/agents**. You should see your registered PCs.

**Lesson:** bearer auth in Swagger is global once authorized; the lock icons show which operations will send it.

### Lab 3 — Register a PC and read the response contract

1. Expand **POST /api/agents**, press **Try it out**.
2. Send:

   ```json
   { "name": "Swagger PC", "password": "swagger-password-123", "requireApproval": true }
   ```

3. Observe `201`, the nine-digit `address`, and the `agentKey`.
4. Copy the `agentKey` immediately — it is returned only once.
5. Run **GET /api/agents/{address}** with the new address.

**Lesson:** a creation endpoint returns the created representation plus any one-time secret. The `Location` header is not required for this API, but the resource is immediately addressable.

### Lab 4 — See a 401 and a 403

1. Press **Authorize → Logout** for AdminKey, then run **GET /api/agents**. Expect `401 ADMIN_REQUIRED`.
2. Re-authorize as admin.
3. Create a session and try **POST /api/sessions/{id}/decision** while authorized with the *session token*. Expect `403 HOST_ONLY`.

**Lesson:** 401 and 403 are different failures. Swagger shows the exact error envelope for both.

### Lab 5 — Create a session against a live agent

1. Start the agent (not dry-run is fine; dry-run is safer).
2. **POST /api/sessions** with the agent's address and password:

   ```json
   { "address": "123456789", "password": "swagger-password-123", "clientName": "Swagger lab" }
   ```

3. Observe `201`, `status: "pending"` (if approval is on), `token`, and `ws: "/ws/client"`.
4. If approval is on, authorize as **AgentKey** and call **POST /api/sessions/{id}/decision** with `{ "accept": true, "reason": "Swagger lab" }`.
5. Call **GET /api/sessions/{id}** and confirm `status: "active"`.

**Lesson:** the creation response describes the resource at creation time. State transitions arrive later, over REST or the socket.

### Lab 6 — Fetch a snapshot

1. With an active session, authorize **SessionToken** and run **GET /api/sessions/{id}/snapshot**.
2. Swagger UI may offer the JPEG as a download rather than rendering it inline. Check the response headers: `Content-Type: image/jpeg` and `X-Frame-Seq`.
3. Try it before any frame arrives to see `503 FRAME_NOT_READY`.

**Lesson:** `503` here means "retry shortly", not "the session is broken".

### Lab 7 — Send input

1. **POST /api/sessions/{id}/input** with:

   ```json
   { "type": "mouse.move", "x": 0.5, "y": 0.5 }
   ```

2. Observe `202 Accepted` and `{ "queued": true }`.
3. Try `x: 2`. Observe `400 INVALID_INPUT`.
4. Try `{ "type": "text", "text": "Hello from Swagger" }` and watch the PC (or the dry-run log).

**Lesson:** `202` is honest — the server queued the command, the PC may apply it a few milliseconds later.

### Lab 8 — System commands need confirmation

1. Send `{ "action": "lock" }` without `confirm`. Expect `400 INVALID_SYSTEM_COMMAND`.
2. Send `{ "action": "lock", "confirm": true }`. Expect `202`.
3. With a dry-run agent, check the log for `[dry-run] system command: lock`.

**Lesson:** authentication answers "may this viewer act?" Confirmation answers "did they mean this destructive action?" Both are necessary.

### Lab 9 — Observe rate limiting

Only do this against a test PC.

1. Send five `POST /api/sessions` requests with a wrong password.
2. The sixth request — even with the correct password — returns `429 LOGIN_LOCKED` and a `Retry-After` header.
3. Wait five minutes or restart the test server to clear it.

**Lesson:** rate limiting is part of the API contract, not just an operational detail. Clients should surface `Retry-After`.

### Lab 10 — Clean up idempotently

1. **DELETE /api/sessions/{id}** and observe `200` with `status: "ended"`.
2. Call it again. Observe `200` again, not `404`.

**Lesson:** cleanup endpoints should be retry-safe. A dropped response should not force the client to guess.

---

## 12. cURL equivalents

```bash
# Health
curl http://localhost:8080/api/health

# Register a PC
curl -X POST http://localhost:8080/api/agents \
  -H "Authorization: Bearer $ADMIN_KEY" \
  -H "Content-Type: application/json" \
  -d '{"name":"CLI PC","password":"cli-password-123","requireApproval":true}'

# Create a session
curl -X POST http://localhost:8080/api/sessions \
  -H "Content-Type: application/json" \
  -d '{"address":"123456789","password":"cli-password-123","clientName":"curl"}'

# Approve (as the agent)
curl -X POST http://localhost:8080/api/sessions/$SESSION_ID/decision \
  -H "Authorization: Bearer $AGENT_KEY" \
  -H "Content-Type: application/json" \
  -d '{"accept":true}'

# Send input (as the viewer)
curl -X POST http://localhost:8080/api/sessions/$SESSION_ID/input \
  -H "Authorization: Bearer $SESSION_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"type":"key.press","vk":13}'

# Snapshot to a file
curl -H "Authorization: Bearer $SESSION_TOKEN" \
  -o screen.jpg http://localhost:8080/api/sessions/$SESSION_ID/snapshot

# End the session
curl -X DELETE -H "Authorization: Bearer $SESSION_TOKEN" \
  http://localhost:8080/api/sessions/$SESSION_ID
```

PowerShell's `curl` is `Invoke-WebRequest`; use `curl.exe` if you want the real tool, or run the commands from Git Bash/WSL.

---

## 13. Design trade-offs and things to try next

Deliberate simplifications in this project:

- **In-memory sessions and rate limits.** Simple and fast, but a restart clears them and multiple server instances would not share them. Next step: Redis for session state and rate-limit counters.
- **One relay, no TURN.** The PC and phone both connect outbound to the server, which is enough for this topology. A peer-to-peer or media-server design would need TURN/STUN and a different security model.
- **JPEG over WebSocket.** Easy to implement and debug, works everywhere. A production system would use a video codec (H.264/VP9/AV1), adaptive bitrate, and possibly WebRTC.
- **Text clipboard only.** File transfer and image clipboard are separate features with their own size and safety limits.
- **Single active session per PC.** Prevents input races, simplifies the agent, and matches the "remote help" use case.
- **No end-to-end encryption.** TLS protects transit; the relay can see frames and input. Self-hosting is the mitigation.

Exercises that build on the existing design:

1. Add `GET /api/sessions` (admin) with pagination and filtering by status.
2. Add `POST /api/agents/{address}/rotate-key` that returns a new agent key once and invalidates the old one.
3. Add per-session frame-rate statistics to `/api/sessions/{id}`.
4. Add an `Idempotency-Key` header to `POST /api/sessions` so retries do not create duplicate requests.
5. Add ETags to agent reads, then use `If-Match` on `PATCH` for optimistic concurrency.
6. Replace the in-memory limiter with a Redis sliding window and add `RateLimit-*` headers.
7. Add a second display stream and let the viewer switch monitors without reconnecting.
8. Add signed, short-lived snapshot URLs so an `<img>` tag can display a frame without a bearer header.

Each one is small enough to implement and large enough to teach a real API design lesson.
