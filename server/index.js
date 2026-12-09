'use strict';

const fs = require('fs');
const os = require('os');
const http = require('http');
const https = require('https');
const express = require('express');
const swaggerUi = require('swagger-ui-express');

const { loadConfig, formatAddress } = require('./config');
const { Store, cleanName, cleanEmail } = require('./store');
const { Realtime } = require('./realtime');
const { createAuth, apiError } = require('./auth');
const { createAccountTokens } = require('./accountTokens');
const { validInput, validateSystem } = require('./validate');
const openapi = require('./openapi');

const config = loadConfig();
const store = new Store(config.dataDir);
const app = express();

app.disable('x-powered-by');
app.set('trust proxy', config.trustProxy ? 1 : false);

app.use('/api', express.json({ limit: '64kb' }));

app.use((req, res, next) => {
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('Referrer-Policy', 'no-referrer');
  res.setHeader('X-Frame-Options', 'SAMEORIGIN');
  if (req.path.startsWith('/api/')) res.setHeader('Cache-Control', 'no-store');
  next();
});

const useTls = Boolean(config.tlsKeyPath && config.tlsCertPath);
let server;
if (useTls) {
  server = https.createServer(
    {
      key: fs.readFileSync(config.tlsKeyPath),
      cert: fs.readFileSync(config.tlsCertPath)
    },
    app
  );
} else {
  server = http.createServer(app);
}

const realtime = new Realtime({ server, store, config });
const accountTokens = createAccountTokens({ store, config });
const auth = createAuth({ store, realtime, config, accountTokens });

/* -------------------------------------------------------------------------- */
/* Login rate limiting                                                        */
/* -------------------------------------------------------------------------- */

const LOGIN_WINDOW_MS = 10 * 60_000;
const LOGIN_MAX_ATTEMPTS = 5;
const LOGIN_LOCK_MS = 5 * 60_000;
const loginAttempts = new Map();

const REGISTER_WINDOW_MS = 60 * 60_000;
const REGISTER_MAX_ACCOUNTS = 10;
const registerBuckets = new Map();

function clientIp(req) {
  return String(req.ip || req.socket.remoteAddress || 'unknown').replace(/^::ffff:/, '');
}

function loginLimitRemaining(key) {
  const entry = loginAttempts.get(key);
  if (!entry) return 0;
  const t = Date.now();
  if (entry.lockedUntil && entry.lockedUntil > t) return Math.ceil((entry.lockedUntil - t) / 1000);
  if (t - entry.first > LOGIN_WINDOW_MS) {
    loginAttempts.delete(key);
    return 0;
  }
  return 0;
}

function recordLoginFailure(key) {
  const t = Date.now();
  let entry = loginAttempts.get(key);
  if (!entry || t - entry.first > LOGIN_WINDOW_MS) entry = { first: t, count: 0, lockedUntil: 0 };
  entry.count += 1;
  if (entry.count >= LOGIN_MAX_ATTEMPTS) {
    entry.lockedUntil = t + LOGIN_LOCK_MS;
    entry.count = 0;
    entry.first = t;
  }
  loginAttempts.set(key, entry);
}

function clearLoginFailures(key) {
  loginAttempts.delete(key);
}

function registrationRetrySeconds(ip) {
  const entry = registerBuckets.get(ip);
  if (!entry) return 0;
  const t = Date.now();
  if (t - entry.first > REGISTER_WINDOW_MS) {
    registerBuckets.delete(ip);
    return 0;
  }
  return entry.count >= REGISTER_MAX_ACCOUNTS ? Math.ceil((entry.first + REGISTER_WINDOW_MS - t) / 1000) : 0;
}

function recordRegistration(ip) {
  const t = Date.now();
  let entry = registerBuckets.get(ip);
  if (!entry || t - entry.first > REGISTER_WINDOW_MS) entry = { first: t, count: 0 };
  entry.count += 1;
  registerBuckets.set(ip, entry);
}

setInterval(() => {
  const t = Date.now();
  for (const [key, entry] of loginAttempts) {
    const expiry = Math.max(entry.lockedUntil || 0, entry.first + LOGIN_WINDOW_MS);
    if (t > expiry) loginAttempts.delete(key);
  }
  for (const [key, entry] of registerBuckets) {
    if (t - entry.first > REGISTER_WINDOW_MS) registerBuckets.delete(key);
  }
}, 5 * 60_000).unref();

/* -------------------------------------------------------------------------- */
/* Meta                                                                       */
/* -------------------------------------------------------------------------- */

app.get('/api/health', (req, res) => {
  res.json({
    ok: true,
    uptimeSeconds: Number(process.uptime().toFixed(1)),
    ...realtime.stats()
  });
});

app.get('/api/info', (req, res) => {
  res.json({
    name: 'DeskLink',
    version: '1.0.0',
    protocolVersion: 1,
    publicUrl: config.publicUrl || null,
    docs: '/docs',
    openapi: '/openapi.json',
    roles: {
      admin: 'Admin key from data/server.json',
      agent: 'Agent key returned by POST /api/agents, saved in agent/config.json',
      account: 'Account token returned by POST /api/auth/login',
      device: 'Device id returned by POST /api/devices',
      viewer: 'Session token returned by POST /api/sessions'
    },
    realtime: {
      agent: {
        url: '/ws/agent',
        authMessage: { type: 'auth', agentKey: 'ag_...', requireApproval: true }
      },
      viewer: {
        url: '/ws/client',
        authMessage: { type: 'auth', sessionId: '...', token: 'st_...' },
        frameFormat: 'uint32LE headerLength | UTF-8 JSON header | JPEG bytes',
        inputMessage: { type: 'input', input: { type: 'mouse.move', x: 0.5, y: 0.5 } }
      }
    },
    endpoints: [
      'GET /api/health',
      'GET /api/info',
      'GET|POST /api/agents',
      'GET|PATCH|DELETE /api/agents/{address}',
      'POST /api/sessions',
      'GET|DELETE /api/sessions/{id}',
      'POST /api/sessions/{id}/decision',
      'GET /api/sessions/{id}/snapshot',
      'POST /api/sessions/{id}/input',
      'POST /api/sessions/{id}/system',
      'GET /api/sessions/{id}/apps',
      'POST /api/sessions/{id}/apps/launch'
    ]
  });
});

/* -------------------------------------------------------------------------- */
/* API helpers                                                                */
/* -------------------------------------------------------------------------- */

function agentView(agent) {
  const runtime = realtime.agentStatus(agent.id);
  return {
    ...store.publicAgent(agent),
    online: runtime.online,
    runtime: runtime.online ? runtime : null
  };
}

function sessionView(session) {
  const agent = realtime.getSessionAgent(session);
  return session.view(agent || null);
}

/* -------------------------------------------------------------------------- */
/* Accounts                                                                   */
/* -------------------------------------------------------------------------- */

function accountPayload(account) {
  const devices = store.listByUser(account.id).map(agentView);
  return { account: store.publicAccount(account), devices };
}

app.post('/api/auth/register', (req, res) => {
  const ip = clientIp(req);
  const retry = registrationRetrySeconds(ip);
  if (retry > 0) {
    res.setHeader('Retry-After', String(retry));
    return apiError(res, 429, 'REGISTER_LOCKED', `Too many accounts created from this address. Try again in ${retry} seconds.`);
  }

  const body = req.body || {};
  const name = typeof body.name === 'string' ? body.name : '';
  const email = cleanEmail(body.email);
  const password = typeof body.password === 'string' ? body.password : '';

  if (!email) return apiError(res, 400, 'EMAIL_REQUIRED', 'email is required.');
  if (!password) return apiError(res, 400, 'PASSWORD_REQUIRED', 'password is required.');

  const account = store.createAccount({ email, name, password });
  recordRegistration(ip);
  store.audit('account.registered', { accountId: account.id, email: account.email, ip });
  const issued = accountTokens.issue(account);
  res.status(201).json({
    ...accountPayload(account),
    token: issued.token,
    expiresAt: issued.expiresAt
  });
});

app.post('/api/auth/login', (req, res) => {
  const ip = clientIp(req);
  const body = req.body || {};
  const email = cleanEmail(body.email);
  const password = typeof body.password === 'string' ? body.password : '';
  const limitKey = `account|${ip}|${email}`;
  const retry = loginLimitRemaining(limitKey);

  if (retry > 0) {
    res.setHeader('Retry-After', String(retry));
    return apiError(res, 429, 'LOGIN_LOCKED', `Too many failed attempts. Try again in ${retry} seconds.`);
  }
  if (!email || !password) {
    return apiError(res, 400, 'CREDENTIALS_REQUIRED', 'email and password are required.');
  }

  const account = store.getAccountByEmail(email);
  const valid = account ? store.verifyAccountPassword(account, password) : false;
  if (!valid) {
    recordLoginFailure(limitKey);
    store.audit('account.login_failed', { email, ip });
    return apiError(res, 401, 'INVALID_CREDENTIALS', 'Invalid email or password.');
  }

  clearLoginFailures(limitKey);
  store.markAccountLogin(account.id);
  store.audit('account.login', { accountId: account.id, email: account.email, ip });
  const issued = accountTokens.issue(account);
  res.json({
    ...accountPayload(account),
    token: issued.token,
    expiresAt: issued.expiresAt
  });
});

app.get('/api/auth/me', auth.requireAccount, (req, res) => {
  res.json(accountPayload(req.account));
});

app.post('/api/auth/logout', auth.requireAccount, (req, res) => {
  req.account.tokenVersion = (Number(req.account.tokenVersion) || 1) + 1;
  store.saveAccounts();
  store.audit('account.logout', { accountId: req.account.id, ip: clientIp(req) });
  res.json({ ok: true });
});

/* -------------------------------------------------------------------------- */
/* Devices (owned by the signed-in account)                                   */
/* -------------------------------------------------------------------------- */

app.get('/api/devices', auth.requireAccount, (req, res) => {
  res.json({ devices: store.listByUser(req.account.id).map(agentView) });
});

app.post('/api/devices', auth.requireAccount, (req, res) => {
  const body = req.body || {};
  const name = typeof body.name === 'string' && body.name.trim() ? body.name.trim() : 'My PC';
  const { agent, agentKey } = store.createAgent({
    name: cleanName(name),
    requireApproval: body.requireApproval !== false,
    userId: req.account.id,
    platform: typeof body.platform === 'string' ? body.platform : 'windows',
    hostname: typeof body.hostname === 'string' ? body.hostname : null,
    appVersion: typeof body.appVersion === 'string' ? body.appVersion : null
  });
  store.audit('device.registered', {
    deviceId: agent.id,
    address: agent.address,
    accountId: req.account.id,
    ip: clientIp(req)
  });
  res.status(201).json({
    device: store.publicAgent(agent),
    agentKey,
    formattedAddress: formatAddress(agent.address)
  });
});

app.get('/api/devices/:id', auth.resolveDevice, (req, res) => {
  const runtime = realtime.agentStatus(req.device.id);
  let currentSession = null;
  if (runtime.online && runtime.activeSessionId) {
    const session = realtime.getSession(runtime.activeSessionId);
    if (session) currentSession = session.view(req.device);
  }
  res.json({
    device: {
      ...store.publicAgent(req.device),
      online: runtime.online,
      runtime: runtime.online ? runtime : null
    },
    currentSession
  });
});

app.patch('/api/devices/:id', auth.resolveDevice, (req, res) => {
  if (req.principal.kind === 'agent' && req.params.id !== req.device.id) {
    return apiError(res, 403, 'DEVICE_FORBIDDEN', 'Agents can only update themselves.');
  }
  const body = req.body || {};
  const patch = {};
  if (body.name !== undefined) {
    if (typeof body.name !== 'string' || !body.name.trim()) {
      return apiError(res, 400, 'INVALID_NAME', 'name must be a non-empty string.');
    }
    patch.name = body.name;
  }
  if (body.requireApproval !== undefined) {
    if (typeof body.requireApproval !== 'boolean') {
      return apiError(res, 400, 'INVALID_APPROVAL', 'requireApproval must be a boolean.');
    }
    patch.requireApproval = body.requireApproval;
  }
  if (!Object.keys(patch).length) {
    return apiError(res, 400, 'NO_CHANGES', 'Send name and/or requireApproval.');
  }
  const updated = store.updateAgent(req.device.id, patch);
  const runtime = realtime.agentRuntime(req.device.id);
  if (runtime) runtime.requireApproval = updated.requireApproval;
  store.audit('device.updated', {
    deviceId: req.device.id,
    fields: Object.keys(patch),
    by: req.principal.kind
  });
  res.json({ device: store.publicAgent(updated) });
});

app.delete('/api/devices/:id', auth.resolveDevice, (req, res) => {
  if (req.principal.kind === 'agent') {
    return apiError(res, 403, 'ACCOUNT_REQUIRED', 'Sign in to remove a device.');
  }
  realtime.disconnectAgent(req.device.id, 'Device removed from account');
  for (const session of realtime.sessions.values()) {
    if (session.agentId === req.device.id && (session.status === 'pending' || session.status === 'active')) {
      realtime.endSession(session.id, 'Device removed from account', 'system');
    }
  }
  store.deleteAgent(req.device.id);
  store.audit('device.removed', {
    deviceId: req.device.id,
    address: req.device.address,
    by: req.principal.kind
  });
  res.status(204).end();
});

/* -------------------------------------------------------------------------- */
/* Agents (legacy admin-managed devices)                                      */
/* -------------------------------------------------------------------------- */

app.get('/api/agents', auth.requireAdmin, (req, res) => {
  res.json({ agents: store.list().map(agentView) });
});

app.post('/api/agents', auth.requireAdmin, (req, res) => {
  const { name, password, requireApproval } = req.body || {};
  if (typeof name !== 'string' || !name.trim()) {
    return apiError(res, 400, 'NAME_REQUIRED', 'name is required.');
  }
  if (typeof password !== 'string') {
    return apiError(res, 400, 'PASSWORD_REQUIRED', 'password is required.');
  }
  const { agent, agentKey } = store.createAgent({
    name: cleanName(name),
    password,
    requireApproval: requireApproval !== false
  });
  store.audit('agent.registered', { agentId: agent.id, address: agent.address, ip: clientIp(req) });
  res.status(201).json({
    agent: store.publicAgent(agent),
    agentKey,
    formattedAddress: formatAddress(agent.address),
    next: 'Save agentKey in agent/config.json, then run: npm run agent'
  });
});

app.get('/api/agents/:address', auth.resolveAgentTarget, (req, res) => {
  const agent = req.agent;
  const runtime = realtime.agentStatus(agent.id);
  let currentSession = null;
  if (runtime.online && runtime.activeSessionId) {
    const session = realtime.getSession(runtime.activeSessionId);
    if (session) currentSession = session.view(agent);
  }
  res.json({
    agent: {
      ...store.publicAgent(agent),
      online: runtime.online,
      runtime: runtime.online ? runtime : null
    },
    currentSession
  });
});

app.patch('/api/agents/:address', auth.resolveAgentTarget, (req, res) => {
  const agent = req.agent;
  const body = req.body || {};
  const patch = {};
  if (body.name !== undefined) {
    if (typeof body.name !== 'string' || !body.name.trim()) {
      return apiError(res, 400, 'INVALID_NAME', 'name must be a non-empty string.');
    }
    patch.name = body.name;
  }
  if (body.password !== undefined) {
    if (typeof body.password !== 'string') {
      return apiError(res, 400, 'INVALID_PASSWORD', 'password must be a string.');
    }
    patch.password = body.password;
  }
  if (body.requireApproval !== undefined) {
    if (typeof body.requireApproval !== 'boolean') {
      return apiError(res, 400, 'INVALID_APPROVAL', 'requireApproval must be a boolean.');
    }
    patch.requireApproval = body.requireApproval;
  }
  if (!Object.keys(patch).length) {
    return apiError(res, 400, 'NO_CHANGES', 'Send name, password and/or requireApproval.');
  }

  const updated = store.updateAgent(agent.id, patch);
  const runtime = realtime.agentRuntime(agent.id);
  if (runtime) runtime.requireApproval = updated.requireApproval;
  store.audit('agent.updated', {
    agentId: agent.id,
    address: agent.address,
    fields: Object.keys(patch),
    by: req.principal.kind
  });
  res.json({ agent: store.publicAgent(updated) });
});

app.delete('/api/agents/:address', auth.requireAdmin, (req, res) => {
  const agent = store.getByAddress(req.params.address);
  if (!agent) return apiError(res, 404, 'AGENT_NOT_FOUND', 'No PC is registered with that address.');
  realtime.disconnectAgent(agent.id, 'PC removed by admin');
  store.deleteAgent(agent.id);
  store.audit('agent.removed', { agentId: agent.id, address: agent.address, ip: clientIp(req) });
  res.status(204).end();
});

/* -------------------------------------------------------------------------- */
/* Sessions                                                                   */
/* -------------------------------------------------------------------------- */

app.post('/api/sessions', (req, res) => {
  const body = req.body || {};
  const ip = clientIp(req);
  const clientName = typeof body.clientName === 'string' && body.clientName.trim()
    ? body.clientName.trim().slice(0, 64)
    : 'Remote device';

  const bearer = auth.parseBearer(req);
  const account = bearer ? accountTokens.verify(bearer) : null;
  let agent = null;

  if (body.deviceId !== undefined) {
    if (!account) {
      return apiError(res, 401, 'ACCOUNT_REQUIRED', 'Sign in to connect to your device.');
    }
    if (typeof body.deviceId !== 'string' || !body.deviceId.trim()) {
      return apiError(res, 400, 'INVALID_DEVICE', 'deviceId must be a string.');
    }
    agent = store.getById(body.deviceId.trim());
    if (!agent) return apiError(res, 404, 'DEVICE_NOT_FOUND', 'No device with that id exists.');
    if (agent.userId !== account.id) {
      store.audit('session.foreign_device_denied', {
        deviceId: agent.id,
        accountId: account.id,
        ip
      });
      return apiError(res, 403, 'DEVICE_FORBIDDEN', 'This device is not linked to your account.');
    }
  } else if (account) {
    const address = String(body.address || '').replace(/\D/g, '');
    if (address.length !== 9) {
      return apiError(res, 400, 'INVALID_ADDRESS', 'Send deviceId, or an address with nine digits.');
    }
    agent = store.getByAddress(address);
    if (!agent) return apiError(res, 404, 'DEVICE_NOT_FOUND', 'No device is registered with that address.');
    if (agent.userId !== account.id) {
      store.audit('session.foreign_device_denied', { deviceId: agent.id, accountId: account.id, ip });
      return apiError(res, 403, 'DEVICE_FORBIDDEN', 'This device is not linked to your account.');
    }
  } else {
    /* Legacy path for admin-registered devices that still use an address +
       password. Account-owned devices are never reachable this way. */
    const address = String(body.address || '').replace(/\D/g, '');
    const password = typeof body.password === 'string' ? body.password : '';
    if (address.length !== 9) {
      return apiError(res, 400, 'INVALID_ADDRESS', 'address must contain nine digits.');
    }
    if (!password) {
      return apiError(res, 400, 'PASSWORD_REQUIRED', 'password is required.');
    }

    const limitKey = `${ip}|${address}`;
    const remaining = loginLimitRemaining(limitKey);
    if (remaining > 0) {
      res.setHeader('Retry-After', String(remaining));
      return apiError(res, 429, 'LOGIN_LOCKED', `Too many failed attempts. Try again in ${remaining} seconds.`);
    }

    agent = store.getByAddress(address);
    if (agent && agent.userId) {
      return apiError(res, 403, 'ACCOUNT_REQUIRED', 'This PC is linked to an account. Sign in to connect.');
    }
    const passwordOk = agent ? store.verifyAgentPassword(agent, password) : false;

    if (!agent || !passwordOk) {
      recordLoginFailure(limitKey);
      store.audit('session.auth_failed', { address, ip });
      return apiError(res, 401, 'INVALID_CREDENTIALS', 'Invalid address or password.');
    }
    clearLoginFailures(limitKey);
  }

  const runtime = realtime.agentRuntime(agent.id);
  if (!runtime || !runtime.online) {
    return apiError(res, 503, 'AGENT_OFFLINE', 'The PC is offline. Start the DeskLink agent on it first.');
  }

  const { session, token } = realtime.createSession({
    agent,
    clientName,
    ip,
    clientAccountId: account ? account.id : null,
    clientAccountEmail: account ? account.email : null
  });
  const ttl = session.status === 'pending' ? config.pendingTtlMs : config.sessionMaxTtlMs;

  res.status(201).json({
    sessionId: session.id,
    token,
    status: session.status,
    deviceId: agent.id,
    address: agent.address,
    formattedAddress: formatAddress(agent.address),
    agentName: agent.name,
    approvalRequired: session.status === 'pending',
    expiresAt: new Date(Date.now() + ttl).toISOString(),
    ws: '/ws/client'
  });
});

app.get('/api/sessions', auth.requireAccount, (req, res) => {
  const sessions = [];
  for (const session of realtime.sessions.values()) {
    if (session.status !== 'pending' && session.status !== 'active') continue;
    const device = store.getById(session.agentId);
    const owned = device && device.userId === req.account.id;
    if (owned || session.clientAccountId === req.account.id) {
      sessions.push(session.view(device || null));
    }
  }
  res.json({ sessions });
});

app.get('/api/sessions/:id', auth.resolveSession, (req, res) => {
  res.json({ session: sessionView(req.sessionData) });
});

app.post('/api/sessions/:id/decision', auth.resolveHost, (req, res) => {
  const { accept, reason } = req.body || {};
  if (typeof accept !== 'boolean') {
    return apiError(res, 400, 'ACCEPT_REQUIRED', 'accept must be true or false.');
  }
  const session = realtime.decide(req.sessionData.id, accept, reason, req.principal);
  res.json({
    session: sessionView(session),
    decision: accept ? 'approved' : 'denied'
  });
});

app.delete('/api/sessions/:id', auth.resolveSession, (req, res) => {
  realtime.endSession(req.sessionData.id, `disconnected by ${req.principal.kind}`, req.principal.kind);
  res.json({ ended: true, session: sessionView(req.sessionData) });
});

/* -------------------------------------------------------------------------- */
/* Remote control                                                             */
/* -------------------------------------------------------------------------- */

app.get('/api/sessions/:id/snapshot', auth.resolveSession, (req, res) => {
  const session = req.sessionData;
  if (session.status !== 'active') {
    return apiError(res, 409, 'SESSION_NOT_ACTIVE', `Session is ${session.status}.`);
  }
  const frame = realtime.getSnapshot(session);
  if (!frame) {
    return apiError(res, 503, 'FRAME_NOT_READY', 'No frame has been captured yet. Try again in a moment.');
  }
  res.setHeader('X-Frame-Seq', String(frame.header.seq));
  res.setHeader('X-Frame-Timestamp', String(frame.header.ts));
  res.setHeader('Content-Type', 'image/jpeg');
  res.send(frame.jpeg);
});

app.post('/api/sessions/:id/input', auth.resolveSession, (req, res) => {
  const error = validInput(req.body);
  if (error) return apiError(res, 400, 'INVALID_INPUT', error);
  const result = realtime.sendInput(req.sessionData, req.body);
  res.status(202).json(result);
});

app.post('/api/sessions/:id/system', auth.resolveSession, (req, res) => {
  const error = validateSystem(req.body);
  if (error) return apiError(res, 400, 'INVALID_SYSTEM_COMMAND', error);
  const result = realtime.sendSystem(req.sessionData, req.body);
  res.status(202).json(result);
});

app.get('/api/sessions/:id/apps', auth.resolveSession, (req, res) => {
  const runtime = realtime.assertActive(req.sessionData);
  res.json({ apps: realtime.agentStatus(runtime.agent.id).apps || [] });
});

app.post('/api/sessions/:id/apps/launch', auth.resolveSession, (req, res) => {
  const body = req.body || {};
  if (body.appId !== undefined && typeof body.appId !== 'string') {
    return apiError(res, 400, 'INVALID_APP', 'appId must be a string.');
  }
  if (body.path !== undefined && typeof body.path !== 'string') {
    return apiError(res, 400, 'INVALID_PATH', 'path must be a string.');
  }
  const result = realtime.launchApp(req.sessionData, { appId: body.appId, path: body.path });
  res.status(202).json(result);
});

/* -------------------------------------------------------------------------- */
/* Docs, client and errors                                                    */
/* -------------------------------------------------------------------------- */

app.get('/openapi.json', (req, res) => {
  res.json(openapi);
});

app.use(
  '/docs',
  swaggerUi.serve,
  swaggerUi.setup(openapi, {
    customSiteTitle: 'DeskLink API · Swagger UI',
    swaggerOptions: {
      persistAuthorization: true,
      displayRequestDuration: true,
      tryItOutEnabled: true,
      docExpansion: 'list',
      defaultModelsExpandDepth: 1,
      tagsSorter: 'alpha',
      operationsSorter: 'method'
    }
  })
);

app.get('/', (req, res) => {
  res.json({
    name: 'DeskLink relay',
    version: '1.0.0',
    docs: '/docs',
    openapi: '/openapi.json',
    health: '/api/health',
    info: '/api/info'
  });
});

app.use('/api', (req, res) => apiError(res, 404, 'NOT_FOUND', 'No such API route.'));

app.use((req, res) => {
  res.status(404).type('text/plain').send('Not found. Try /docs for the API.');
});

// eslint-disable-next-line no-unused-vars
app.use((error, req, res, next) => {
  if (error.type === 'entity.parse.failed') {
    return apiError(res, 400, 'INVALID_JSON', 'Request body is not valid JSON.');
  }
  if (error.type === 'entity.too.large') {
    return apiError(res, 413, 'BODY_TOO_LARGE', 'Request body is too large.');
  }
  const status = error.status || 500;
  if (status >= 500) console.error('[server] unhandled error:', error);
  return apiError(
    res,
    status,
    error.code || (status === 500 ? 'INTERNAL_ERROR' : 'REQUEST_FAILED'),
    status === 500 ? 'Unexpected server error.' : error.message,
    error.details
  );
});

/* -------------------------------------------------------------------------- */
/* Listen                                                                     */
/* -------------------------------------------------------------------------- */

server.listen(config.port, config.host, () => {
  const scheme = useTls ? 'https' : 'http';
  const port = config.port;
  console.log('');
  console.log(`  DeskLink server v1.0.0`);
  console.log(`  ─────────────────────────────────────────────`);
  console.log(`  API root:    ${scheme}://localhost:${port}/`);
  console.log(`  Swagger UI:  ${scheme}://localhost:${port}/docs`);
  console.log(`  OpenAPI:     ${scheme}://localhost:${port}/openapi.json`);
  if (process.env.NODE_ENV !== 'production') {
    console.log(`  Admin key:   ${config.adminKey}`);
  }
  console.log(`  Admin file:  ${config.serverFile}`);
  const nets = os.networkInterfaces();
  for (const list of Object.values(nets)) {
    for (const net of list || []) {
      if (net.family === 'IPv4' && !net.internal) {
        console.log(`  LAN URL:     ${scheme}://${net.address}:${port}`);
      }
    }
  }
  console.log('');
  if (!useTls) {
    console.log('  HTTP is fine on a trusted LAN. For internet access, put this behind HTTPS');
    console.log('  (Caddy, Tailscale Funnel or Cloudflare Tunnel) before opening the port.');
    console.log('');
  }
});

let shuttingDown = false;
function shutdown(signal) {
  if (shuttingDown) return;
  shuttingDown = true;
  console.log(`\n[server] ${signal} received, closing sessions...`);
  realtime.close();
  server.close(() => process.exit(0));
  setTimeout(() => process.exit(0), 3000).unref();
}
process.on('SIGINT', () => shutdown('SIGINT'));
process.on('SIGTERM', () => shutdown('SIGTERM'));
process.on('unhandledRejection', (error) => {
  console.error('[server] unhandled rejection:', error);
});
