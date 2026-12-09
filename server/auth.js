'use strict';

const crypto = require('crypto');

function parseBearer(req) {
  const header = req.headers.authorization || '';
  const match = /^Bearer\s+(.+)$/i.exec(header);
  return match ? match[1].trim() : null;
}

function safeEqual(a, b) {
  const left = Buffer.from(String(a || ''));
  const right = Buffer.from(String(b || ''));
  return left.length === right.length && crypto.timingSafeEqual(left, right);
}

function apiError(res, status, code, message, details) {
  const body = { error: { code, message } };
  if (details !== undefined) body.error.details = details;
  return res.status(status).json(body);
}

function createAuth({ store, realtime, config, accountTokens }) {
  function isAdmin(req) {
    const token = parseBearer(req);
    return token ? safeEqual(token, config.adminKey) : false;
  }

  function isAgent(req) {
    const token = parseBearer(req);
    return token ? Boolean(store.verifyAgentKey(token)) : false;
  }

  function requireAdmin(req, res, next) {
    if (!isAdmin(req)) return apiError(res, 401, 'ADMIN_REQUIRED', 'A valid admin key is required.');
    return next();
  }

  function requireAgent(req, res, next) {
    const agent = store.verifyAgentKey(parseBearer(req));
    if (!agent) return apiError(res, 401, 'AGENT_KEY_INVALID', 'A valid agent key is required.');
    req.agent = agent;
    return next();
  }

  function requireAccount(req, res, next) {
    const token = parseBearer(req);
    if (!token) return apiError(res, 401, 'ACCOUNT_REQUIRED', 'Sign in with an account token.');
    const account = accountTokens.verify(token);
    if (!account) {
      return apiError(res, 401, 'ACCOUNT_TOKEN_INVALID', 'Your account session is invalid or has expired. Sign in again.');
    }
    req.account = account;
    req.principal = { kind: 'account', account };
    return next();
  }

  /**
   * Resolve a device by id (or legacy address). The owner account, the device's
   * own agent key, and the server admin may access it.
   */
  function resolveDevice(req, res, next) {
    const device = store.getById(req.params.id) || store.getByAddress(req.params.id);
    if (!device) return apiError(res, 404, 'DEVICE_NOT_FOUND', 'No device with that id exists.');

    const token = parseBearer(req);
    if (!token) return apiError(res, 401, 'ACCOUNT_REQUIRED', 'Sign in with an account token.');

    if (safeEqual(token, config.adminKey)) {
      req.device = device;
      req.principal = { kind: 'admin' };
      return next();
    }

    const agent = store.verifyAgentKey(token);
    if (agent && agent.id === device.id) {
      req.device = device;
      req.principal = { kind: 'agent', agent };
      return next();
    }

    const account = accountTokens.verify(token);
    if (account && device.userId === account.id) {
      req.device = device;
      req.account = account;
      req.principal = { kind: 'account', account };
      return next();
    }

    return apiError(res, 403, 'DEVICE_FORBIDDEN', 'This device is not linked to your account.');
  }

  /**
   * Resolve a session participant from a request. Accepts the session token,
   * the owning agent's key, or the admin key. This is used by /api/sessions/:id.
   */
  function resolveSession(req, res, next) {
    const session = realtime.getSession(req.params.id);
    if (!session) return apiError(res, 404, 'SESSION_NOT_FOUND', 'No session with that id exists.');

    const token = parseBearer(req);
    if (!token) return apiError(res, 401, 'AUTH_REQUIRED', 'Send a bearer token.');

    if (safeEqual(token, config.adminKey)) {
      req.sessionData = session;
      req.principal = { kind: 'admin' };
      return next();
    }

    if (session.verifyToken(token)) {
      req.sessionData = session;
      req.principal = { kind: 'session', sessionId: session.id };
      return next();
    }

    const agent = store.verifyAgentKey(token);
    if (agent && agent.id === session.agentId) {
      req.sessionData = session;
      req.principal = { kind: 'agent', agent };
      return next();
    }

    const account = accountTokens.verify(token);
    if (account) {
      const device = store.getById(session.agentId);
      const ownsDevice = device && device.userId === account.id;
      if (ownsDevice || session.clientAccountId === account.id) {
        req.sessionData = session;
        req.account = account;
        req.principal = { kind: 'account', account };
        return next();
      }
      return apiError(res, 403, 'SESSION_FORBIDDEN', 'This session belongs to another account.');
    }

    return apiError(res, 401, 'SESSION_TOKEN_INVALID', 'This token cannot access the session.');
  }

  /**
   * Session decision is intentionally not available with a session token.
   * Only the host agent (or the server admin) can accept/deny.
   */
  function resolveHost(req, res, next) {
    const session = realtime.getSession(req.params.id);
    if (!session) return apiError(res, 404, 'SESSION_NOT_FOUND', 'No session with that id exists.');

    const token = parseBearer(req);
    if (!token) return apiError(res, 401, 'AUTH_REQUIRED', 'Send a bearer token.');

    if (safeEqual(token, config.adminKey)) {
      req.sessionData = session;
      req.principal = { kind: 'admin' };
      return next();
    }

    const agent = store.verifyAgentKey(token);
    if (agent && agent.id === session.agentId) {
      req.sessionData = session;
      req.principal = { kind: 'agent', agent };
      return next();
    }

    return apiError(res, 403, 'HOST_ONLY', 'Only the host agent or server admin can approve or deny sessions.');
  }

  function resolveAgentTarget(req, res, next) {
    const agent = store.getByAddress(req.params.address);
    if (!agent) return apiError(res, 404, 'AGENT_NOT_FOUND', 'No PC is registered with that address.');

    const token = parseBearer(req);
    const viaAdmin = token ? safeEqual(token, config.adminKey) : false;
    const viaAgent = token ? store.verifyAgentKey(token) : null;

    if (!viaAdmin && !(viaAgent && viaAgent.id === agent.id)) {
      return apiError(res, 401, 'AUTH_REQUIRED', 'Use the admin key or this agent\'s own key.');
    }

    req.agent = agent;
    req.principal = { kind: viaAdmin ? 'admin' : 'agent' };
    return next();
  }

  return {
    requireAdmin,
    requireAgent,
    requireAccount,
    resolveDevice,
    resolveSession,
    resolveHost,
    resolveAgentTarget,
    parseBearer,
    safeEqual
  };
}

module.exports = { createAuth, apiError, parseBearer, safeEqual };
