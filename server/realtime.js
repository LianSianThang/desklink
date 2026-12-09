'use strict';

const crypto = require('crypto');
const { WebSocketServer, WebSocket } = require('ws');
const { validInput, validControl } = require('./validate');

const WS_OPEN = WebSocket.OPEN;

function now() {
  return Date.now();
}

function randomId(bytes = 9) {
  return crypto.randomBytes(bytes).toString('hex');
}

function sha256(value) {
  return crypto.createHash('sha256').update(value).digest('hex');
}

function publicApps(apps) {
  return (apps || []).map((app) => ({ id: app.id, name: app.name, category: app.category || 'Apps' }));
}

function publicDisplays(displays) {
  return (displays || []).map((display, index) => ({
    index: display.index !== undefined ? display.index : index,
    width: display.width,
    height: display.height,
    primary: Boolean(display.primary),
    label: display.label || `Display ${index + 1}`
  }));
}

class Session {
  constructor(fields) {
    Object.assign(this, fields);
    this.status = 'pending';
    this.createdAt = new Date().toISOString();
    this.createdAtMs = now();
    this.lastActivityMs = now();
    this.approvedAt = null;
    this.endedAt = null;
    this.reason = null;
    this.frames = 0;
    this.latestFrame = null;
    this.client = null;
    this.clientEndTimer = null;
    this.rate = { tokens: 200, last: now() };
  }

  verifyToken(token) {
    if (typeof token !== 'string') return false;
    const actual = Buffer.from(sha256(token), 'hex');
    const expected = Buffer.from(this.tokenHash, 'hex');
    return expected.length === actual.length && crypto.timingSafeEqual(expected, actual);
  }

  allowInput(cost = 1) {
    const t = now();
    const elapsed = Math.max(0, t - this.rate.last);
    this.rate.tokens = Math.min(200, this.rate.tokens + (elapsed / 1000) * 400);
    this.rate.last = t;
    if (this.rate.tokens < cost) return false;
    this.rate.tokens -= cost;
    return true;
  }

  view(agent) {
    return {
      id: this.id,
      status: this.status,
      deviceId: this.agentId,
      address: this.address,
      agentName: agent ? agent.name : null,
      clientName: this.clientName,
      clientAccountEmail: this.clientAccountEmail || null,
      createdAt: this.createdAt,
      approvedAt: this.approvedAt,
      endedAt: this.endedAt,
      reason: this.reason,
      frames: this.frames,
      latestFrame:
        this.latestFrame && this.latestFrame.header
          ? {
              seq: this.latestFrame.header.seq,
              width: this.latestFrame.header.w,
              height: this.latestFrame.header.h,
              ts: this.latestFrame.header.ts,
              fps: this.latestFrame.header.fps || null
            }
          : null
    };
  }
}

class Realtime {
  constructor({ server, store, config }) {
    this.store = store;
    this.config = config;
    this.sessions = new Map();
    this.agents = new Map(); // agentId -> runtime
    this.server = server;
    this.wss = new WebSocketServer({
      noServer: true,
      maxPayload: 8 * 1024 * 1024,
      perMessageDeflate: false,
      clientTracking: true
    });

    server.on('upgrade', (req, socket, head) => this.handleUpgrade(req, socket, head));

    this.heartbeatTimer = setInterval(() => this.heartbeat(), 30_000);
    this.heartbeatTimer.unref();
    this.sweepTimer = setInterval(() => this.sweep(), 5_000);
    this.sweepTimer.unref();
  }

  log(message) {
    console.log(`[realtime] ${message}`);
  }

  handleUpgrade(req, socket, head) {
    let pathname;
    try {
      pathname = new URL(req.url, 'http://localhost').pathname;
    } catch {
      socket.destroy();
      return;
    }
    if (pathname !== '/ws/agent' && pathname !== '/ws/client') {
      socket.write('HTTP/1.1 404 Not Found\r\nConnection: close\r\n\r\n');
      socket.destroy();
      return;
    }

    this.wss.handleUpgrade(req, socket, head, (ws) => {
      ws.isAlive = true;
      ws.role = null;
      ws.authed = false;
      ws.sessionId = null;
      ws.agentId = null;
      ws.remoteIp = req.socket.remoteAddress || 'unknown';
      ws.targetRole = pathname === '/ws/agent' ? 'agent' : 'client';
      ws.authTimer = setTimeout(() => {
        if (!ws.authed) ws.close(4001, 'Authentication timeout');
      }, 10_000);
      ws.authTimer.unref();

      ws.on('pong', () => {
        ws.isAlive = true;
      });
      ws.on('error', (error) => this.log(`socket error (${ws.targetRole}): ${error.message}`));
      ws.on('message', (data, isBinary) => {
        try {
          if (ws.targetRole === 'agent') this.onAgentMessage(ws, data, isBinary);
          else this.onClientMessage(ws, data, isBinary);
        } catch (error) {
          this.log(`message handler error: ${error.message}`);
          if (ws.readyState === WS_OPEN) this.sendJson(ws, { type: 'error', message: 'Bad request.' });
        }
      });
      ws.on('close', () => {
        clearTimeout(ws.authTimer);
        if (ws.targetRole === 'agent') this.onAgentClose(ws);
        else this.onClientClose(ws);
      });
    });
  }

  sendJson(ws, payload) {
    if (!ws || ws.readyState !== WS_OPEN) return false;
    try {
      ws.send(JSON.stringify(payload));
      return true;
    } catch {
      return false;
    }
  }

  sendBinary(ws, buffer) {
    if (!ws || ws.readyState !== WS_OPEN) return false;
    if (ws.bufferedAmount > 2 * 1024 * 1024) return false;
    try {
      ws.send(buffer, { binary: true });
      return true;
    } catch {
      return false;
    }
  }

  agentRuntime(agentId) {
    return this.agents.get(agentId) || null;
  }

  onlineAgentByAddress(address) {
    const agent = this.store.getByAddress(address);
    if (!agent) return null;
    const runtime = this.agents.get(agent.id);
    if (!runtime || !runtime.online) return null;
    return { agent, runtime };
  }

  handleAgentAuth(ws, message) {
    if (ws.targetRole !== 'agent') {
      ws.close(4004, 'Wrong endpoint for this token type');
      return;
    }
    if (typeof message.agentKey !== 'string') {
      ws.close(4004, 'Missing agent key');
      return;
    }
    const agent = this.store.verifyAgentKey(message.agentKey);
    if (!agent) {
      this.log(`rejected agent connection from ${ws.remoteIp}`);
      ws.close(4004, 'Invalid agent key');
      return;
    }

    const existing = this.agents.get(agent.id);
    if (existing && existing.ws !== ws) {
      try {
        existing.ws.close(4000, 'Replaced by a newer agent connection');
      } catch {
        // ignore
      }
      for (const session of this.sessions.values()) {
        if (session.agentId === agent.id && (session.status === 'pending' || session.status === 'active')) {
          this.endSession(session.id, 'PC agent reconnected', 'system');
        }
      }
    }

    ws.authed = true;
    ws.agentId = agent.id;
    clearTimeout(ws.authTimer);

    const runtime = {
      agent,
      ws,
      online: true,
      requireApproval: message.requireApproval !== false,
      apps: Array.isArray(message.apps) ? message.apps.slice(0, 500) : [],
      displays: Array.isArray(message.displays) ? message.displays.slice(0, 16) : [],
      allowAnyApp: message.allowAnyApp === true,
      version: typeof message.version === 'string' ? message.version.slice(0, 32) : 'unknown',
      hostname: typeof message.hostname === 'string' ? message.hostname.slice(0, 128) : null,
      connectedAt: now(),
      activeSessionId: null,
      lastStats: null
    };
    this.agents.set(agent.id, runtime);
    this.store.touchAgent(agent.id);
    this.store.audit('agent.connected', { agentId: agent.id, address: agent.address, ip: ws.remoteIp });

    this.sendJson(ws, {
      type: 'auth.ok',
      protocol: 1,
      serverTime: now(),
      agent: {
        id: agent.id,
        address: agent.address,
        name: agent.name,
        requireApproval: runtime.requireApproval
      }
    });

    this.log(
      `agent ${agent.name} (${agent.address}) online from ${ws.remoteIp} · approval=${
        runtime.requireApproval ? 'on' : 'off'
      }`
    );
  }

  onAgentMessage(ws, data, isBinary) {
    if (!ws.authed) {
      if (isBinary) return ws.close(4002, 'Authenticate first');
      let message;
      try {
        message = JSON.parse(data.toString());
      } catch {
        return ws.close(4002, 'Expected JSON');
      }
      if (message.type !== 'auth') return ws.close(4004, 'Send an auth message first');
      return this.handleAgentAuth(ws, message);
    }

    if (isBinary) return this.handleFrame(ws, data);
    if (data.length > 64 * 1024) return;

    let message;
    try {
      message = JSON.parse(data.toString());
    } catch {
      return;
    }

    const runtime = this.agents.get(ws.agentId);
    if (!runtime || runtime.ws !== ws) return;

    switch (message.type) {
      case 'session-decision':
        this.applyDecision(ws.agentId, message.sessionId, message.accept === true, message.reason);
        break;
      case 'notice': {
        const session = this.sessions.get(message.sessionId);
        if (!session || session.agentId !== ws.agentId) return;
        const text = String(message.message || '').slice(0, 500);
        if (!text) return;
        this.sendJson(session.client, {
          type: 'notice',
          level: ['info', 'warn', 'error'].includes(message.level) ? message.level : 'info',
          message: text
        });
        this.log(`agent notice (${message.level || 'info'}): ${text}`);
        break;
      }
      case 'stats':
        runtime.lastStats = {
          fps: Number(message.fps) || 0,
          kbps: Number(message.kbps) || 0,
          width: Number(message.width) || 0,
          height: Number(message.height) || 0
        };
        if (runtime.activeSessionId) {
          const session = this.sessions.get(runtime.activeSessionId);
          if (session) this.sendJson(session.client, { type: 'stats', ...runtime.lastStats });
        }
        break;
      case 'apps':
        if (Array.isArray(message.apps)) runtime.apps = message.apps.slice(0, 500);
        break;
      case 'displays':
        if (Array.isArray(message.displays)) runtime.displays = message.displays.slice(0, 16);
        break;
      case 'pong':
        break;
      default:
        break;
    }
  }

  handleFrame(ws, data) {
    if (!Buffer.isBuffer(data)) return;
    if (data.length < 4 + 8 + 2) return;
    if (data.length > this.config.maxFrameBytes) return;

    const headerLen = data.readUInt32LE(0);
    if (headerLen < 2 || headerLen > 8192 || data.length < 4 + headerLen + 2) return;

    let header;
    try {
      header = JSON.parse(data.subarray(4, 4 + headerLen).toString('utf8'));
    } catch {
      return;
    }
    const jpegStart = 4 + headerLen;
    if (data[jpegStart] !== 0xff || data[jpegStart + 1] !== 0xd8) return;

    const runtime = this.agents.get(ws.agentId);
    if (!runtime) return;
    const session = runtime.activeSessionId ? this.sessions.get(runtime.activeSessionId) : null;
    if (!session || session.status !== 'active') return;

    const jpeg = data.subarray(jpegStart);
    const safeHeader = {
      seq: Number(header.seq) || session.frames + 1,
      w: Number(header.w) || 0,
      h: Number(header.h) || 0,
      ts: Number(header.ts) || now(),
      fps: Number(header.fps) || 0,
      displayIndex: Number(header.displayIndex) || 0,
      cursor:
        header.cursor && Number.isFinite(header.cursor.x) && Number.isFinite(header.cursor.y)
          ? { x: Math.min(1, Math.max(0, header.cursor.x)), y: Math.min(1, Math.max(0, header.cursor.y)) }
          : null
    };

    session.frames += 1;
    session.latestFrame = {
      buffer: data,
      jpeg,
      header: safeHeader,
      receivedAt: now()
    };

    if (session.client) this.sendBinary(session.client, data);
  }

  handleClientAuth(ws, message) {
    if (ws.targetRole !== 'client') {
      ws.close(4004, 'Wrong endpoint for this token type');
      return;
    }
    if (typeof message.sessionId !== 'string' || typeof message.token !== 'string') {
      ws.close(4004, 'sessionId and token are required');
      return;
    }
    const session = this.sessions.get(message.sessionId);
    if (!session) {
      this.sendJson(ws, { type: 'auth.error', code: 'SESSION_NOT_FOUND', message: 'Session not found.' });
      ws.close(4004, 'Session not found');
      return;
    }
    if (!session.verifyToken(message.token)) {
      this.log(`rejected client token for session ${session.id} from ${ws.remoteIp}`);
      this.sendJson(ws, { type: 'auth.error', code: 'TOKEN_INVALID', message: 'Invalid session token.' });
      ws.close(4004, 'Invalid session token');
      return;
    }
    if (session.status === 'ended' || session.status === 'denied') {
      this.sendJson(ws, {
        type: 'auth.error',
        code: 'SESSION_ENDED',
        message: `Session ${session.status}${session.reason ? `: ${session.reason}` : ''}.`
      });
      ws.close(4004, 'Session ended');
      return;
    }

    const previous = session.client;
    if (previous && previous !== ws) {
      try {
        previous.close(4000, 'Replaced by a newer client connection');
      } catch {
        // ignore
      }
    }
    if (session.clientEndTimer) {
      clearTimeout(session.clientEndTimer);
      session.clientEndTimer = null;
    }

    ws.authed = true;
    ws.sessionId = session.id;
    clearTimeout(ws.authTimer);
    session.client = ws;

    const runtime = this.agents.get(session.agentId);
    this.sendJson(ws, {
      type: 'auth.ok',
      protocol: 1,
      serverTime: now(),
      session: session.view(runtime ? runtime.agent : null),
      agent: runtime
        ? {
            name: runtime.agent.name,
            address: runtime.agent.address,
            hostname: runtime.hostname,
            version: runtime.version,
            requireApproval: runtime.requireApproval,
            apps: publicApps(runtime.apps),
            displays: publicDisplays(runtime.displays)
          }
        : null
    });

    if (runtime && session.status === 'active') {
      this.sendJson(runtime.ws, { type: 'client-connected', sessionId: session.id });
    }

    if (session.status === 'active' && session.latestFrame) {
      this.sendBinary(ws, session.latestFrame.buffer);
    }

    this.log(
      `client connected to session ${session.id} (${session.clientName}) from ${ws.remoteIp} · status=${session.status}`
    );
  }

  onClientMessage(ws, data, isBinary) {
    if (isBinary) return;
    if (data.length > 64 * 1024) {
      ws.close(4002, 'Message too large');
      return;
    }
    let message;
    try {
      message = JSON.parse(data.toString());
    } catch {
      return this.sendJson(ws, { type: 'error', message: 'Expected JSON.' });
    }

    if (!ws.authed) {
      if (message.type !== 'auth') return ws.close(4004, 'Send an auth message first');
      return this.handleClientAuth(ws, message);
    }

    const session = this.sessions.get(ws.sessionId);
    if (!session) return ws.close(4004, 'Session not found');

    if (message.type === 'ping') {
      this.sendJson(ws, { type: 'pong', t: message.t || null, serverTime: now() });
      return;
    }

    if (session.status !== 'active') {
      this.sendJson(ws, { type: 'error', code: 'SESSION_NOT_ACTIVE', message: 'Session is not active yet.' });
      return;
    }

    if (message.type === 'input') {
      const error = validInput(message.input);
      if (error) return this.sendJson(ws, { type: 'input-error', message: error });
      if (!session.allowInput()) return;
      const runtime = this.agents.get(session.agentId);
      if (!runtime || !runtime.online || runtime.ws.readyState !== WS_OPEN) {
        return this.sendJson(ws, { type: 'error', code: 'AGENT_OFFLINE', message: 'The PC is not connected.' });
      }
      session.lastActivityMs = now();
      this.sendJson(runtime.ws, { type: 'input', input: message.input });
      return;
    }

    if (message.type === 'control') {
      const error = validControl(message.control);
      if (error) return this.sendJson(ws, { type: 'input-error', message: error });
      if (message.control.action === 'disconnect') {
        this.endSession(session.id, 'disconnected by client', 'client');
        return;
      }
      const runtime = this.agents.get(session.agentId);
      if (!runtime || !runtime.online) return;
      session.lastActivityMs = now();
      this.sendJson(runtime.ws, { type: 'control', control: message.control });
      return;
    }

    this.sendJson(ws, { type: 'error', message: 'Unknown message type.' });
  }

  onAgentClose(ws) {
    if (!ws.agentId) return;
    const runtime = this.agents.get(ws.agentId);
    if (!runtime || runtime.ws !== ws) return;
    runtime.online = false;
    this.agents.delete(ws.agentId);
    this.log(`agent ${ws.agentId} offline`);

    for (const session of this.sessions.values()) {
      if (session.agentId === ws.agentId && (session.status === 'pending' || session.status === 'active')) {
        this.endSession(session.id, 'PC disconnected', 'system');
      }
    }
  }

  onClientClose(ws) {
    if (!ws.sessionId) return;
    const session = this.sessions.get(ws.sessionId);
    if (!session || session.client !== ws) return;
    session.client = null;
    if (session.status !== 'active' && session.status !== 'pending') return;

    const runtime = this.agents.get(session.agentId);
    if (runtime && session.status === 'active') {
      this.sendJson(runtime.ws, { type: 'client-disconnected', sessionId: session.id });
    }

    session.clientEndTimer = setTimeout(() => {
      const current = this.sessions.get(session.id);
      if (current && current.status !== 'ended' && !current.client) {
        this.endSession(session.id, 'client reconnect window expired', 'system');
      }
    }, this.config.clientGraceMs);
    session.clientEndTimer.unref();
  }

  createSession({ agent, clientName, ip, clientAccountId = null, clientAccountEmail = null }) {
    const runtime = this.agents.get(agent.id);
    if (!runtime || !runtime.online) {
      const error = new Error('The PC is offline. Start the DeskLink agent on it first.');
      error.status = 503;
      error.code = 'AGENT_OFFLINE';
      throw error;
    }

    const existing = [...this.sessions.values()].find(
      (session) =>
        session.agentId === agent.id && (session.status === 'pending' || session.status === 'active')
    );
    if (existing) {
      const error = new Error(
        existing.status === 'pending'
          ? 'This PC already has a pending connection request.'
          : 'This PC already has an active remote session.'
      );
      error.status = 409;
      error.code = 'SESSION_EXISTS';
      error.details = { sessionId: existing.id, status: existing.status };
      throw error;
    }

    const id = randomId(10);
    const token = `st_${id}_${crypto.randomBytes(24).toString('base64url')}`;
    const session = new Session({
      id,
      agentId: agent.id,
      address: agent.address,
      clientName: String(clientName || 'Remote device').slice(0, 64) || 'Remote device',
      clientAccountId: clientAccountId || null,
      clientAccountEmail: clientAccountEmail ? String(clientAccountEmail).slice(0, 254) : null,
      ip,
      tokenHash: sha256(token)
    });
    this.sessions.set(id, session);

    runtime.activeSessionId = session.status === 'active' ? id : null;

    if (runtime.requireApproval) {
      session.status = 'pending';
      this.sendJson(runtime.ws, {
        type: 'session-request',
        session: {
          id,
          clientName: session.clientName,
          clientAccountEmail: session.clientAccountEmail,
          ip,
          createdAt: session.createdAt
        }
      });
    } else {
      session.status = 'active';
      session.approvedAt = new Date().toISOString();
      runtime.activeSessionId = id;
      this.sendJson(runtime.ws, {
        type: 'session-state',
        status: 'active',
        session: {
          id,
          clientName: session.clientName,
          clientAccountEmail: session.clientAccountEmail,
          address: agent.address,
          createdAt: session.createdAt
        }
      });
    }

    this.store.audit('session.created', {
      sessionId: id,
      agentId: agent.id,
      address: agent.address,
      clientAccountId: session.clientAccountId,
      clientAccountEmail: session.clientAccountEmail,
      ip,
      autoApproved: !runtime.requireApproval
    });
    this.log(
      `session ${id} created for ${agent.address} by ${session.clientName} (${ip}) · ${
        runtime.requireApproval ? 'awaiting host approval' : 'auto-approved'
      }`
    );

    return { session, token };
  }

  applyDecision(agentId, sessionId, accept, reason) {
    const session = this.sessions.get(sessionId);
    if (!session || session.agentId !== agentId) return;
    if (session.status !== 'pending') return;
    if (accept) this.approveSession(session, reason);
    else this.denySession(session, reason || 'denied by host');
  }

  approveSession(session, note) {
    const runtime = this.agents.get(session.agentId);
    if (!runtime || !runtime.online) return this.denySession(session, 'PC went offline');
    session.status = 'active';
    session.approvedAt = new Date().toISOString();
    session.lastActivityMs = now();
    runtime.activeSessionId = session.id;

    this.sendJson(session.client, {
      type: 'session-state',
      status: 'active',
      session: session.view(runtime.agent)
    });
    this.sendJson(runtime.ws, {
      type: 'session-state',
      status: 'active',
      session: {
        id: session.id,
        clientName: session.clientName,
        clientAccountEmail: session.clientAccountEmail,
        address: session.address,
        createdAt: session.createdAt
      }
    });
    this.store.audit('session.approved', {
      sessionId: session.id,
      agentId: session.agentId,
      address: session.address,
      note: note ? String(note).slice(0, 200) : undefined
    });
    this.log(`session ${session.id} approved`);
  }

  denySession(session, reason) {
    if (session.status === 'ended' || session.status === 'denied') return;
    session.status = 'denied';
    session.endedAt = new Date().toISOString();
    session.reason = String(reason || 'denied').slice(0, 200);
    session.latestFrame = null;

    const runtime = this.agents.get(session.agentId);
    if (runtime && runtime.activeSessionId === session.id) runtime.activeSessionId = null;

    if (session.client) {
      this.sendJson(session.client, {
        type: 'session-state',
        status: 'denied',
        session: session.view(runtime ? runtime.agent : null)
      });
      try {
        session.client.close(4003, 'Session denied');
      } catch {
        // ignore
      }
      session.client = null;
    }
    this.sendJson(runtime && runtime.ws, {
      type: 'session-cancelled',
      sessionId: session.id,
      reason: session.reason
    });
    this.store.audit('session.denied', {
      sessionId: session.id,
      agentId: session.agentId,
      address: session.address,
      reason: session.reason
    });
    this.log(`session ${session.id} denied: ${session.reason}`);
  }

  decide(sessionId, accept, reason, principal) {
    const session = this.sessions.get(sessionId);
    if (!session) {
      const error = new Error('Session not found.');
      error.status = 404;
      error.code = 'SESSION_NOT_FOUND';
      throw error;
    }
    if (session.status !== 'pending') {
      const error = new Error(`Session is ${session.status}, not pending.`);
      error.status = 409;
      error.code = 'SESSION_NOT_PENDING';
      throw error;
    }
    if (accept) this.approveSession(session, reason);
    else this.denySession(session, reason || 'denied by host');
    this.store.audit('session.decision', {
      sessionId,
      accept,
      by: principal.kind
    });
    return session;
  }

  endSession(sessionId, reason = 'ended', actor = 'system') {
    const session = this.sessions.get(sessionId);
    if (!session) return false;
    if (session.status === 'ended' || session.status === 'denied') return false;

    session.status = 'ended';
    session.endedAt = new Date().toISOString();
    session.reason = String(reason).slice(0, 200);
    session.latestFrame = null;
    if (session.clientEndTimer) {
      clearTimeout(session.clientEndTimer);
      session.clientEndTimer = null;
    }

    const runtime = this.agents.get(session.agentId);
    if (runtime && runtime.activeSessionId === session.id) runtime.activeSessionId = null;

    if (session.client) {
      this.sendJson(session.client, {
        type: 'session-state',
        status: 'ended',
        session: session.view(runtime ? runtime.agent : null)
      });
      try {
        session.client.close(4003, 'Session ended');
      } catch {
        // ignore
      }
      session.client = null;
    }
    if (runtime && runtime.ws) {
      this.sendJson(runtime.ws, {
        type: 'session-state',
        status: 'ended',
        session: { id: session.id, reason: session.reason }
      });
    }
    this.store.audit('session.ended', {
      sessionId: session.id,
      agentId: session.agentId,
      address: session.address,
      reason: session.reason,
      actor
    });
    this.log(`session ${session.id} ended: ${session.reason}`);
    return true;
  }

  assertActive(session) {
    if (session.status !== 'active') {
      const error = new Error(
        session.status === 'pending'
          ? 'The host has not approved this session yet.'
          : `Session is ${session.status}.`
      );
      error.status = 409;
      error.code = 'SESSION_NOT_ACTIVE';
      throw error;
    }
    const runtime = this.agents.get(session.agentId);
    if (!runtime || !runtime.online || runtime.ws.readyState !== WS_OPEN) {
      const error = new Error('The PC is not connected.');
      error.status = 503;
      error.code = 'AGENT_OFFLINE';
      throw error;
    }
    return runtime;
  }

  sendInput(session, input) {
    const runtime = this.assertActive(session);
    session.lastActivityMs = now();
    this.sendJson(runtime.ws, { type: 'input', input });
    return { queued: true };
  }

  sendSystem(session, body) {
    const runtime = this.assertActive(session);
    session.lastActivityMs = now();
    const payload = {
      type: 'system',
      action: body.action,
      confirm: true,
      delaySeconds: body.delaySeconds === undefined ? 30 : body.delaySeconds
    };
    this.sendJson(runtime.ws, payload);
    this.store.audit('system.command', {
      sessionId: session.id,
      address: session.address,
      action: body.action,
      delaySeconds: payload.delaySeconds
    });
    return { queued: true, action: body.action, delaySeconds: payload.delaySeconds };
  }

  launchApp(session, { appId, path }) {
    const runtime = this.assertActive(session);
    let app = null;
    if (appId) {
      app = runtime.apps.find((entry) => entry.id === appId);
      if (!app) {
        const error = new Error('That app is not in the allowlist.');
        error.status = 404;
        error.code = 'APP_NOT_ALLOWED';
        throw error;
      }
    } else if (path) {
      if (!runtime.allowAnyApp) {
        const error = new Error('This PC only allows apps from its allowlist. Enable allowAnyApp in agent config to launch paths.');
        error.status = 403;
        error.code = 'APP_NOT_ALLOWED';
        throw error;
      }
      if (typeof path !== 'string' || path.length > 1024) {
        const error = new Error('path must be a string under 1024 characters.');
        error.status = 400;
        error.code = 'INVALID_PATH';
        throw error;
      }
      app = { path };
    } else {
      const error = new Error('Send either appId or path.');
      error.status = 400;
      error.code = 'APP_REQUIRED';
      throw error;
    }

    session.lastActivityMs = now();
    this.sendJson(runtime.ws, { type: 'launch', appId: app.id || null, path: app.path || null });
    this.store.audit('app.launch', {
      sessionId: session.id,
      address: session.address,
      appId: app.id || null
    });
    return { queued: true, app: { id: app.id || null, name: app.name || null } };
  }

  getSession(sessionId) {
    return this.sessions.get(sessionId) || null;
  }

  disconnectAgent(agentId, reason = 'PC removed by admin') {
    const runtime = this.agents.get(agentId);
    for (const session of this.sessions.values()) {
      if (session.agentId === agentId && (session.status === 'pending' || session.status === 'active')) {
        this.endSession(session.id, reason, 'admin');
      }
    }
    if (runtime) {
      try {
        runtime.ws.close(4004, reason);
      } catch {
        // ignore
      }
      this.agents.delete(agentId);
    }
  }

  getSessionAgent(session) {
    const runtime = this.agents.get(session.agentId);
    return runtime ? runtime.agent : this.store.getById(session.agentId);
  }

  getSnapshot(session) {
    if (!session.latestFrame) return null;
    return session.latestFrame;
  }

  agentStatus(agentId) {
    const runtime = this.agents.get(agentId);
    if (!runtime) return { online: false };
    return {
      online: true,
      version: runtime.version,
      hostname: runtime.hostname,
      requireApproval: runtime.requireApproval,
      allowAnyApp: runtime.allowAnyApp,
      connectedAt: new Date(runtime.connectedAt).toISOString(),
      apps: publicApps(runtime.apps),
      displays: publicDisplays(runtime.displays),
      stats: runtime.lastStats,
      activeSessionId: runtime.activeSessionId
    };
  }

  stats() {
    let pending = 0;
    let active = 0;
    for (const session of this.sessions.values()) {
      if (session.status === 'pending') pending += 1;
      if (session.status === 'active') active += 1;
    }
    return {
      agentsOnline: this.agents.size,
      sessionsPending: pending,
      sessionsActive: active,
      sessionsCached: this.sessions.size
    };
  }

  heartbeat() {
    for (const ws of this.wss.clients) {
      if (!ws.isAlive) {
        ws.terminate();
        continue;
      }
      ws.isAlive = false;
      try {
        ws.ping();
      } catch {
        ws.terminate();
      }
    }
  }

  sweep() {
    const t = now();
    for (const session of this.sessions.values()) {
      if (session.status === 'pending' && t - session.createdAtMs > this.config.pendingTtlMs) {
        this.denySession(session, 'approval timed out');
        continue;
      }
      if (session.status === 'active') {
        if (t - session.lastActivityMs > this.config.sessionIdleTtlMs) {
          this.endSession(session.id, 'idle timeout', 'system');
          continue;
        }
        if (t - session.createdAtMs > this.config.sessionMaxTtlMs) {
          this.endSession(session.id, 'maximum session duration reached', 'system');
          continue;
        }
      }
      if (
        (session.status === 'ended' || session.status === 'denied') &&
        session.endedAt &&
        t - new Date(session.endedAt).getTime() > 10 * 60_000
      ) {
        this.sessions.delete(session.id);
      }
    }
  }

  close() {
    clearInterval(this.heartbeatTimer);
    clearInterval(this.sweepTimer);
    for (const session of this.sessions.values()) {
      if (session.status === 'active' || session.status === 'pending') {
        this.endSession(session.id, 'server shutting down', 'system');
      }
    }
    for (const runtime of this.agents.values()) {
      try {
        runtime.ws.close(1001, 'Server shutting down');
      } catch {
        // ignore
      }
    }
    for (const ws of this.wss.clients) {
      try {
        ws.terminate();
      } catch {
        // ignore
      }
    }
    this.wss.close();
  }
}

module.exports = { Realtime };
