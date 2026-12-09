'use strict';

const assert = require('assert');
const fs = require('fs');
const os = require('os');
const path = require('path');
const net = require('net');
const { spawn } = require('child_process');
const WebSocket = require('ws');
const { Store } = require('../server/store');

const ROOT = path.resolve(__dirname, '..');
const ADMIN_KEY = 'smoke-admin-key-0123456789';
const PASSWORD = 'smoke-password-123';

const results = [];

function log(message) {
  console.log(message);
}

async function step(name, fn) {
  const started = Date.now();
  try {
    await fn();
    results.push({ name, ok: true });
    console.log(`  PASS  ${name} (${Date.now() - started} ms)`);
  } catch (error) {
    results.push({ name, ok: false, error });
    console.log(`  FAIL  ${name}`);
    throw error;
  }
}

function delay(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function waitFor(condition, timeoutMs = 6000, label = 'condition') {
  const deadline = Date.now() + timeoutMs;
  let lastError;
  while (Date.now() < deadline) {
    try {
      const value = await condition();
      if (value) return value;
    } catch (error) {
      lastError = error;
    }
    await delay(100);
  }
  throw new Error(`Timed out waiting for ${label}${lastError ? `: ${lastError.message}` : ''}`);
}

function getFreePort() {
  return new Promise((resolve, reject) => {
    const server = net.createServer();
    server.on('error', reject);
    server.listen(0, '127.0.0.1', () => {
      const { port } = server.address();
      server.close(() => resolve(port));
    });
  });
}

async function apiRequest(base, options = {}) {
  const { method = 'GET', token, body, path: pathname } = options;
  const headers = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const response = await fetch(`${base}${pathname}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body)
  });
  const contentType = response.headers.get('content-type') || '';
  let payload;
  if (contentType.includes('application/json')) {
    payload = await response.json().catch(() => null);
  } else if (contentType.startsWith('image/') || contentType.includes('application/octet-stream')) {
    payload = Buffer.from(await response.arrayBuffer());
  } else {
    payload = await response.text();
  }
  return { status: response.status, headers: response.headers, body: payload };
}

class Socket {
  constructor(url) {
    this.url = url;
    this.ws = null;
    this.messages = [];
    this.binary = [];
    this.waiters = [];
  }

  open() {
    return new Promise((resolve, reject) => {
      const ws = new WebSocket(this.url);
      this.ws = ws;
      const timer = setTimeout(() => reject(new Error(`WebSocket open timed out: ${this.url}`)), 5000);
      ws.on('open', () => {
        clearTimeout(timer);
        resolve();
      });
      ws.on('error', (error) => {
        clearTimeout(timer);
        reject(error);
      });
      ws.on('message', (data, isBinary) => {
        if (isBinary) {
          this.binary.push(data);
          this.flushWaiters();
          return;
        }
        let message;
        try {
          message = JSON.parse(data.toString());
        } catch {
          return;
        }
        this.messages.push(message);
        this.flushWaiters();
      });
      ws.on('close', () => this.flushWaiters());
    });
  }

  flushWaiters() {
    for (const waiter of this.waiters.slice()) {
      const found = this.find(waiter.predicate);
      if (found) {
        clearTimeout(waiter.timer);
        this.waiters.splice(this.waiters.indexOf(waiter), 1);
        waiter.resolve(found);
      }
    }
  }

  find(predicate) {
    for (const message of this.messages) {
      if (predicate(message)) return message;
    }
    return null;
  }

  waitForMessage(predicate, timeoutMs = 6000, label = 'message') {
    const existing = this.find(predicate);
    if (existing) return Promise.resolve(existing);
    return new Promise((resolve, reject) => {
      const waiter = { predicate, resolve };
      waiter.timer = setTimeout(() => {
        this.waiters.splice(this.waiters.indexOf(waiter), 1);
        reject(new Error(`Timed out waiting for ${label}`));
      }, timeoutMs);
      this.waiters.push(waiter);
    });
  }

  send(payload) {
    this.ws.send(JSON.stringify(payload));
  }

  sendBinary(buffer) {
    this.ws.send(buffer, { binary: true });
  }

  close() {
    try {
      this.ws.close();
    } catch {
      // ignore
    }
  }
}

function buildFrame({ seq = 1, width = 1280, height = 800, fps = 12, cursor = { x: 0.5, y: 0.5 } } = {}) {
  const header = Buffer.from(
    JSON.stringify({ seq, w: width, h: height, ts: Date.now(), fps, displayIndex: 0, cursor })
  );
  const jpeg = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46, 0x49, 0x46, 0x00, 0xff, 0xd9]);
  const frame = Buffer.alloc(4 + header.length + jpeg.length);
  frame.writeUInt32LE(header.length, 0);
  header.copy(frame, 4);
  jpeg.copy(frame, 4 + header.length);
  return frame;
}

async function verifyAgentKeyParsing() {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'desklink-keytest-'));
  const store = new Store(dir);
  let agentKey = null;
  let agentId = null;
  for (let i = 0; i < 40; i += 1) {
    const created = store.createAgent({ name: `Key test ${i}`, password: PASSWORD });
    if (created.agentKey.slice(3).includes('_')) {
      agentKey = created.agentKey;
      agentId = created.agent.id;
      break;
    }
  }
  assert(agentKey, 'Could not generate an agent key containing an underscore.');
  const verified = store.verifyAgentKey(agentKey);
  assert(verified && verified.id === agentId, 'Agent key with underscores in the secret was rejected.');
  assert.strictEqual(store.verifyAgentKey(`${agentKey}x`), null, 'A modified agent key was accepted.');
  fs.rmSync(dir, { recursive: true, force: true });
}

async function main() {
  const port = await getFreePort();
  const base = `http://127.0.0.1:${port}`;
  const dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'desklink-smoke-'));
  const wsBase = `ws://127.0.0.1:${port}`;
  let output = '';
  let server = null;
  const sockets = [];

  console.log('DeskLink smoke test');
  console.log(`  server: ${base}`);
  console.log(`  data:   ${dataDir}`);

  try {
    server = spawn(process.execPath, ['server/index.js'], {
      cwd: ROOT,
      env: {
        ...process.env,
        DATA_DIR: dataDir,
        PORT: String(port),
        HOST: '127.0.0.1',
        ADMIN_KEY,
        NODE_ENV: 'production',
        SESSION_IDLE_TTL_MS: '120000',
        SESSION_MAX_TTL_MS: '300000'
      },
      stdio: ['ignore', 'pipe', 'pipe'],
      windowsHide: true
    });
    server.stdout.on('data', (chunk) => {
      output += chunk.toString();
    });
    server.stderr.on('data', (chunk) => {
      output += chunk.toString();
    });

    await waitFor(
      async () => {
        const response = await apiRequest(base, { path: '/api/health' });
        return response.status === 200;
      },
      10_000,
      'server startup'
    );

    await step('health, info and Swagger UI', async () => {
      const health = await apiRequest(base, { path: '/api/health' });
      assert.strictEqual(health.status, 200);
      assert.strictEqual(health.body.ok, true);

      const info = await apiRequest(base, { path: '/api/info' });
      assert.strictEqual(info.status, 200);
      assert.strictEqual(info.body.name, 'DeskLink');
      assert.strictEqual(info.body.realtime.viewer.url, '/ws/client');

      const docs = await apiRequest(base, { path: '/docs/' });
      assert.strictEqual(docs.status, 200);
      assert(docs.body.includes('Swagger UI'));

      const spec = await apiRequest(base, { path: '/openapi.json' });
      assert.strictEqual(spec.status, 200);
      assert.strictEqual(spec.body.openapi, '3.0.3');
      assert(spec.body.paths['/api/sessions/{sessionId}/input']);
    });

    await step('agent key verification handles base64url underscores', verifyAgentKeyParsing);

    await step('admin authentication is enforced', async () => {
      const missing = await apiRequest(base, { path: '/api/agents' });
      assert.strictEqual(missing.status, 401);
      assert.strictEqual(missing.body.error.code, 'ADMIN_REQUIRED');

      const wrong = await apiRequest(base, { path: '/api/agents', token: 'not-the-key' });
      assert.strictEqual(wrong.status, 401);
    });

    let agent;
    let agentKey;
    await step('register a PC and require approval', async () => {
      const response = await apiRequest(base, {
        method: 'POST',
        token: ADMIN_KEY,
        path: '/api/agents',
        body: { name: 'Smoke Test PC', password: PASSWORD, requireApproval: true }
      });
      assert.strictEqual(response.status, 201);
      agent = response.body.agent;
      agentKey = response.body.agentKey;
      assert(/^\d{9}$/.test(agent.address));
      assert.strictEqual(response.body.formattedAddress.length, 11);
      assert(agentKey.startsWith('ag_'));
    });

    await step('offline PC returns AGENT_OFFLINE', async () => {
      const response = await apiRequest(base, {
        method: 'POST',
        path: '/api/sessions',
        body: { address: agent.address, password: PASSWORD, clientName: 'Smoke viewer' }
      });
      assert.strictEqual(response.status, 503);
      assert.strictEqual(response.body.error.code, 'AGENT_OFFLINE');
    });

    const agentSocket = new Socket(`${wsBase}/ws/agent`);
    sockets.push(agentSocket);
    await step('PC agent connects over WebSocket', async () => {
      await agentSocket.open();
      agentSocket.send({
        type: 'auth',
        agentKey,
        protocol: 1,
        version: '1.0.0-smoke',
        hostname: 'SMOKE-PC',
        requireApproval: true,
        apps: [{ id: 'notepad', name: 'Notepad', category: 'Utilities' }],
        displays: [{ index: 0, width: 1920, height: 1080, primary: true, label: 'Display 1' }]
      });
      const auth = await agentSocket.waitForMessage((m) => m.type === 'auth.ok', 5000, 'auth.ok');
      assert.strictEqual(auth.agent.address, agent.address);

      const listed = await apiRequest(base, { path: '/api/agents', token: ADMIN_KEY });
      const online = listed.body.agents.find((entry) => entry.address === agent.address);
      assert.strictEqual(online.online, true);
      assert.strictEqual(online.runtime.displays.length, 1);
    });

    await step('session waits for host approval', async () => {
      const bad = await apiRequest(base, {
        method: 'POST',
        path: '/api/sessions',
        body: { address: '999999999', password: 'anything-wrong', clientName: 'Bad password' }
      });
      assert.strictEqual(bad.status, 401);
      assert.strictEqual(bad.body.error.code, 'INVALID_CREDENTIALS');

      const created = await apiRequest(base, {
        method: 'POST',
        path: '/api/sessions',
        body: { address: agent.address, password: PASSWORD, clientName: 'Smoke viewer' }
      });
      assert.strictEqual(created.status, 201);
      assert.strictEqual(created.body.status, 'pending');
      assert.strictEqual(created.body.approvalRequired, true);
      assert(created.body.token.startsWith('st_'));

      const request = await agentSocket.waitForMessage((m) => m.type === 'session-request');
      assert.strictEqual(request.session.clientName, 'Smoke viewer');

      global.smokeSession = {
        id: created.body.sessionId,
        token: created.body.token
      };
    });

    const clientSocket = new Socket(`${wsBase}/ws/client`);
    sockets.push(clientSocket);
    await step('viewer authenticates while pending and cannot self-approve', async () => {
      const { id, token } = global.smokeSession;
      await clientSocket.open();
      clientSocket.send({ type: 'auth', sessionId: id, token });
      const auth = await clientSocket.waitForMessage((m) => m.type === 'auth.ok');
      assert.strictEqual(auth.session.status, 'pending');

      const attempt = await apiRequest(base, {
        method: 'POST',
        path: `/api/sessions/${id}/decision`,
        token,
        body: { accept: true }
      });
      assert.strictEqual(attempt.status, 403);
      assert.strictEqual(attempt.body.error.code, 'HOST_ONLY');
    });

    await step('host approval activates the session for both sides', async () => {
      const { id } = global.smokeSession;
      const decision = await apiRequest(base, {
        method: 'POST',
        path: `/api/sessions/${id}/decision`,
        token: agentKey,
        body: { accept: true, reason: 'smoke test' }
      });
      assert.strictEqual(decision.status, 200);
      assert.strictEqual(decision.body.decision, 'approved');
      assert.strictEqual(decision.body.session.status, 'active');

      const clientState = await clientSocket.waitForMessage(
        (m) => m.type === 'session-state' && m.status === 'active'
      );
      assert.strictEqual(clientState.session.status, 'active');
      const agentState = await agentSocket.waitForMessage(
        (m) => m.type === 'session-state' && m.status === 'active'
      );
      assert.strictEqual(agentState.session.id, id);
    });

    await step('snapshot waits for a frame, then returns JPEG', async () => {
      const { id, token } = global.smokeSession;
      const early = await apiRequest(base, { path: `/api/sessions/${id}/snapshot`, token });
      assert.strictEqual(early.status, 503);
      assert.strictEqual(early.body.error.code, 'FRAME_NOT_READY');

      agentSocket.sendBinary(buildFrame());
      const binary = await waitFor(() => clientSocket.binary[0], 5000, 'relayed frame');
      const headerLength = binary.readUInt32LE(0);
      const header = JSON.parse(binary.subarray(4, 4 + headerLength).toString());
      assert.strictEqual(header.w, 1280);
      assert.strictEqual(header.h, 800);
      assert.strictEqual(binary[4 + headerLength], 0xff);

      const snapshot = await apiRequest(base, { path: `/api/sessions/${id}/snapshot`, token });
      assert.strictEqual(snapshot.status, 200);
      assert.strictEqual(snapshot.headers.get('content-type'), 'image/jpeg');
      assert.strictEqual(snapshot.headers.get('x-frame-seq'), '1');
      assert(Buffer.isBuffer(snapshot.body));
      assert.strictEqual(snapshot.body[0], 0xff);
    });

    await step('apps list and launch are relayed to the PC', async () => {
      const { id, token } = global.smokeSession;
      const apps = await apiRequest(base, { path: `/api/sessions/${id}/apps`, token });
      assert.strictEqual(apps.status, 200);
      assert.deepStrictEqual(apps.body.apps, [{ id: 'notepad', name: 'Notepad', category: 'Utilities' }]);

      const launch = await apiRequest(base, {
        method: 'POST',
        path: `/api/sessions/${id}/apps/launch`,
        token,
        body: { appId: 'notepad' }
      });
      assert.strictEqual(launch.status, 202);
      const message = await agentSocket.waitForMessage((m) => m.type === 'launch');
      assert.strictEqual(message.appId, 'notepad');
    });

    await step('input is validated and queued', async () => {
      const { id, token } = global.smokeSession;
      const invalid = await apiRequest(base, {
        method: 'POST',
        path: `/api/sessions/${id}/input`,
        token,
        body: { type: 'mouse.move', x: 2, y: 0.5 }
      });
      assert.strictEqual(invalid.status, 400);
      assert.strictEqual(invalid.body.error.code, 'INVALID_INPUT');

      const input = await apiRequest(base, {
        method: 'POST',
        path: `/api/sessions/${id}/input`,
        token,
        body: { type: 'mouse.move', x: 0.5, y: 0.5 }
      });
      assert.strictEqual(input.status, 202);
      assert.strictEqual(input.body.queued, true);
      const message = await agentSocket.waitForMessage((m) => m.type === 'input');
      assert.strictEqual(message.input.x, 0.5);
    });

    await step('system commands require confirmation and are relayed', async () => {
      const { id, token } = global.smokeSession;
      const unsafe = await apiRequest(base, {
        method: 'POST',
        path: `/api/sessions/${id}/system`,
        token,
        body: { action: 'lock' }
      });
      assert.strictEqual(unsafe.status, 400);
      assert.strictEqual(unsafe.body.error.code, 'INVALID_SYSTEM_COMMAND');

      const system = await apiRequest(base, {
        method: 'POST',
        path: `/api/sessions/${id}/system`,
        token,
        body: { action: 'lock', confirm: true }
      });
      assert.strictEqual(system.status, 202);
      const message = await agentSocket.waitForMessage((m) => m.type === 'system');
      assert.strictEqual(message.action, 'lock');
    });

    await step('viewer disconnects and the session ends', async () => {
      const { id, token } = global.smokeSession;
      const endedAgent = agentSocket.waitForMessage(
        (m) => m.type === 'session-state' && m.status === 'ended'
      );
      const response = await apiRequest(base, {
        method: 'DELETE',
        path: `/api/sessions/${id}`,
        token
      });
      assert.strictEqual(response.status, 200);
      assert.strictEqual(response.body.session.status, 'ended');
      await endedAgent;

      const after = await apiRequest(base, { method: 'DELETE', path: `/api/sessions/${id}`, token });
      assert.strictEqual(after.status, 200);
      assert.strictEqual(after.body.session.status, 'ended');
    });

    await step('login rate limiting locks repeated failures', async () => {
      for (let attempt = 1; attempt <= 5; attempt += 1) {
        const response = await apiRequest(base, {
          method: 'POST',
          path: '/api/sessions',
          body: { address: agent.address, password: 'wrong-password', clientName: 'Brute force' }
        });
        assert.strictEqual(response.status, 401);
      }
      const locked = await apiRequest(base, {
        method: 'POST',
        path: '/api/sessions',
        body: { address: agent.address, password: PASSWORD, clientName: 'Locked out' }
      });
      assert.strictEqual(locked.status, 429);
      assert.strictEqual(locked.body.error.code, 'LOGIN_LOCKED');
    });

    /* ---------------------------------------------------------------------- */
    /* Account-owned devices                                                  */
    /* ---------------------------------------------------------------------- */

    const ownerEmail = 'owner@smoke.test';
    const otherEmail = 'other@smoke.test';
    const accountPassword = 'account-password-123';
    let ownerToken;
    let otherToken;
    let accountDevice;
    let accountAgentKey;
    let accountSession;
    const accountSocket = new Socket(`${wsBase}/ws/agent`);
    sockets.push(accountSocket);

    await step('accounts register and start with no devices', async () => {
      const owner = await apiRequest(base, {
        method: 'POST',
        path: '/api/auth/register',
        body: { email: ownerEmail, password: accountPassword, name: 'Smoke Owner' }
      });
      assert.strictEqual(owner.status, 201);
      assert(owner.body.token.startsWith('at_'));
      assert.strictEqual(owner.body.account.email, ownerEmail);
      assert.deepStrictEqual(owner.body.devices, []);
      ownerToken = owner.body.token;

      const other = await apiRequest(base, {
        method: 'POST',
        path: '/api/auth/register',
        body: { email: otherEmail, password: accountPassword, name: 'Other User' }
      });
      assert.strictEqual(other.status, 201);
      otherToken = other.body.token;

      const duplicate = await apiRequest(base, {
        method: 'POST',
        path: '/api/auth/register',
        body: { email: ownerEmail, password: accountPassword }
      });
      assert.strictEqual(duplicate.status, 409);
      assert.strictEqual(duplicate.body.error.code, 'EMAIL_TAKEN');
    });

    await step('a signed-in account registers a device it owns', async () => {
      const created = await apiRequest(base, {
        method: 'POST',
        path: '/api/devices',
        token: ownerToken,
        body: {
          name: 'Account PC',
          platform: 'windows',
          hostname: 'ACCOUNT-PC',
          requireApproval: true
        }
      });
      assert.strictEqual(created.status, 201);
      accountDevice = created.body.device;
      accountAgentKey = created.body.agentKey;
      assert.strictEqual(accountDevice.userId.length > 0, true);
      assert(/^\d{9}$/.test(accountDevice.address));
      assert(accountAgentKey.startsWith('ag_'));

      const list = await apiRequest(base, { path: '/api/devices', token: ownerToken });
      assert.strictEqual(list.status, 200);
      assert.strictEqual(list.body.devices.length, 1);
      assert.strictEqual(list.body.devices[0].id, accountDevice.id);

      const anonymous = await apiRequest(base, { path: '/api/devices' });
      assert.strictEqual(anonymous.status, 401);
    });

    await step('devices are invisible and unusable to other accounts', async () => {
      const list = await apiRequest(base, { path: '/api/devices', token: otherToken });
      assert.strictEqual(list.status, 200);
      assert.deepStrictEqual(list.body.devices, []);

      const read = await apiRequest(base, {
        path: `/api/devices/${accountDevice.id}`,
        token: otherToken
      });
      assert.strictEqual(read.status, 403);

      const patch = await apiRequest(base, {
        method: 'PATCH',
        path: `/api/devices/${accountDevice.id}`,
        token: otherToken,
        body: { name: 'Hijacked' }
      });
      assert.strictEqual(patch.status, 403);

      const addressLogin = await apiRequest(base, {
        method: 'POST',
        path: '/api/sessions',
        body: { address: accountDevice.address, password: accountPassword, clientName: 'Outsider' }
      });
      assert.strictEqual(addressLogin.status, 403);
      assert.strictEqual(addressLogin.body.error.code, 'ACCOUNT_REQUIRED');
    });

    await step('the owner connects through the account with host approval', async () => {
      await accountSocket.open();
      accountSocket.send({
        type: 'auth',
        agentKey: accountAgentKey,
        protocol: 1,
        version: '1.0.0-smoke',
        hostname: 'ACCOUNT-PC',
        requireApproval: true,
        apps: [],
        displays: [{ index: 0, width: 1920, height: 1080, primary: true, label: 'Display 1' }]
      });
      await accountSocket.waitForMessage((m) => m.type === 'auth.ok');

      const created = await apiRequest(base, {
        method: 'POST',
        path: '/api/sessions',
        token: ownerToken,
        body: { deviceId: accountDevice.id, clientName: 'Owner phone' }
      });
      assert.strictEqual(created.status, 201);
      assert.strictEqual(created.body.status, 'pending');
      accountSession = { id: created.body.sessionId, token: created.body.token };

      const request = await accountSocket.waitForMessage((m) => m.type === 'session-request');
      assert.strictEqual(request.session.clientAccountEmail, ownerEmail);

      const denied = await apiRequest(base, {
        path: `/api/sessions/${accountSession.id}`,
        token: otherToken
      });
      assert.strictEqual(denied.status, 403);
      assert.strictEqual(denied.body.error.code, 'SESSION_FORBIDDEN');

      const decision = await apiRequest(base, {
        method: 'POST',
        path: `/api/sessions/${accountSession.id}/decision`,
        token: accountAgentKey,
        body: { accept: true }
      });
      assert.strictEqual(decision.status, 200);
      assert.strictEqual(decision.body.session.status, 'active');
      assert.strictEqual(decision.body.session.clientAccountEmail, ownerEmail);

      const sessions = await apiRequest(base, { path: '/api/sessions', token: ownerToken });
      assert.strictEqual(sessions.status, 200);
      assert.strictEqual(sessions.body.sessions.length, 1);
    });

    await step('account login, logout and token revocation work', async () => {
      const login = await apiRequest(base, {
        method: 'POST',
        path: '/api/auth/login',
        body: { email: ownerEmail, password: accountPassword }
      });
      assert.strictEqual(login.status, 200);
      assert(login.body.token.startsWith('at_'));

      const me = await apiRequest(base, { path: '/api/auth/me', token: login.body.token });
      assert.strictEqual(me.status, 200);
      assert.strictEqual(me.body.account.email, ownerEmail);

      const wrong = await apiRequest(base, {
        method: 'POST',
        path: '/api/auth/login',
        body: { email: ownerEmail, password: 'wrong-password-000' }
      });
      assert.strictEqual(wrong.status, 401);

      const logout = await apiRequest(base, {
        method: 'POST',
        path: '/api/auth/logout',
        token: login.body.token
      });
      assert.strictEqual(logout.status, 200);

      const revoked = await apiRequest(base, { path: '/api/auth/me', token: login.body.token });
      assert.strictEqual(revoked.status, 401);

      const end = await apiRequest(base, {
        method: 'DELETE',
        path: `/api/sessions/${accountSession.id}`,
        token: accountSession.token
      });
      assert.strictEqual(end.status, 200);
      assert.strictEqual(end.body.session.status, 'ended');
    });

    log('');
    log(`All ${results.length} checks passed.`);
  } catch (error) {
    console.error('');
    console.error('Smoke test failed:', error.message);
    if (output.trim()) {
      console.error('Server output:');
      console.error(output.trim());
    }
    process.exitCode = 1;
  } finally {
    for (const socket of sockets) socket.close();
    await delay(100);
    if (server) {
      server.kill('SIGTERM');
      await Promise.race([
        new Promise((resolve) => server.once('exit', resolve)),
        delay(3000).then(() => {
          if (!server.killed) server.kill();
        })
      ]);
    }
    try {
      fs.rmSync(dataDir, { recursive: true, force: true });
    } catch {
      // Windows may briefly keep the audit log open.
    }
  }
}

main();
