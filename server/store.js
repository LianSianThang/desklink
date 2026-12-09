'use strict';

const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const SCRYPT_KEYLEN = 64;
const PASSWORD_MIN = 8;
const PASSWORD_MAX = 128;

function nowIso() {
  return new Date().toISOString();
}

function hashPassword(password) {
  const salt = crypto.randomBytes(16);
  const hash = crypto.scryptSync(String(password), salt, SCRYPT_KEYLEN);
  return `scrypt$${salt.toString('base64')}$${hash.toString('base64')}`;
}

function verifyPassword(password, stored) {
  try {
    const [scheme, saltB64, hashB64] = String(stored).split('$');
    if (scheme !== 'scrypt' || !saltB64 || !hashB64) return false;
    const salt = Buffer.from(saltB64, 'base64');
    const expected = Buffer.from(hashB64, 'base64');
    const actual = crypto.scryptSync(String(password), salt, expected.length);
    return expected.length === actual.length && crypto.timingSafeEqual(expected, actual);
  } catch {
    return false;
  }
}

function hashAgentKey(key) {
  return crypto.createHash('sha256').update(String(key)).digest('hex');
}

function randomAddress() {
  // First digit non-zero so the address always reads as nine digits.
  let value = String(crypto.randomInt(1, 10));
  for (let i = 0; i < 8; i += 1) value += String(crypto.randomInt(0, 10));
  return value;
}

function cleanName(value, fallback = 'Unnamed PC') {
  const name = String(value || '').replace(/[\u0000-\u001f\u007f]/g, '').trim();
  return name.slice(0, 64) || fallback;
}

function cleanEmail(value) {
  return String(value || '').trim().toLowerCase().slice(0, 254);
}

function validateEmail(email) {
  if (!email) return 'email is required.';
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(email)) return 'email is not valid.';
  return null;
}

function validatePassword(password) {
  if (typeof password !== 'string' || password.length < PASSWORD_MIN) {
    return `Password must be at least ${PASSWORD_MIN} characters.`;
  }
  if (password.length > PASSWORD_MAX) {
    return `Password must be at most ${PASSWORD_MAX} characters.`;
  }
  return null;
}

class Store {
  constructor(dataDir) {
    this.dataDir = dataDir;
    this.agentsFile = path.join(dataDir, 'agents.json');
    this.accountsFile = path.join(dataDir, 'accounts.json');
    this.auditFile = path.join(dataDir, 'audit.jsonl');
    this.agents = new Map();
    this.accounts = new Map();
    this.load();
  }

  load() {
    if (fs.existsSync(this.agentsFile)) {
      try {
        const raw = JSON.parse(fs.readFileSync(this.agentsFile, 'utf8'));
        for (const agent of raw.agents || []) this.agents.set(agent.id, agent);
      } catch (error) {
        console.error(`[store] Could not load agents.json: ${error.message}`);
      }
    }
    if (fs.existsSync(this.accountsFile)) {
      try {
        const raw = JSON.parse(fs.readFileSync(this.accountsFile, 'utf8'));
        for (const account of raw.accounts || []) this.accounts.set(account.id, account);
      } catch (error) {
        console.error(`[store] Could not load accounts.json: ${error.message}`);
      }
    }
  }

  save() {
    const payload = { version: 1, agents: [...this.agents.values()] };
    const tmp = `${this.agentsFile}.tmp`;
    fs.writeFileSync(tmp, JSON.stringify(payload, null, 2), { mode: 0o600 });
    fs.renameSync(tmp, this.agentsFile);
  }

  saveAccounts() {
    const payload = { version: 1, accounts: [...this.accounts.values()] };
    const tmp = `${this.accountsFile}.tmp`;
    fs.writeFileSync(tmp, JSON.stringify(payload, null, 2), { mode: 0o600 });
    fs.renameSync(tmp, this.accountsFile);
  }

  /* Accounts ---------------------------------------------------------------- */

  createAccount({ email, name, password }) {
    const address = cleanEmail(email);
    const emailError = validateEmail(address);
    if (emailError) {
      const error = new Error(emailError);
      error.status = 400;
      error.code = emailError === 'email is required.' ? 'EMAIL_REQUIRED' : 'INVALID_EMAIL';
      throw error;
    }
    if (this.getAccountByEmail(address)) {
      const error = new Error('An account with that email already exists.');
      error.status = 409;
      error.code = 'EMAIL_TAKEN';
      throw error;
    }
    const passwordError = validatePassword(password);
    if (passwordError) {
      const error = new Error(passwordError);
      error.status = 400;
      error.code = 'WEAK_PASSWORD';
      throw error;
    }
    const displayName = cleanName(name, address.split('@')[0] || 'DeskLink user');
    const account = {
      id: crypto.randomBytes(8).toString('hex'),
      email: address,
      name: displayName,
      passwordHash: hashPassword(password),
      tokenVersion: 1,
      createdAt: nowIso(),
      lastLoginAt: null
    };
    this.accounts.set(account.id, account);
    this.saveAccounts();
    return account;
  }

  getAccountById(id) {
    return this.accounts.get(id) || null;
  }

  getAccountByEmail(email) {
    const address = cleanEmail(email);
    for (const account of this.accounts.values()) {
      if (account.email === address) return account;
    }
    return null;
  }

  verifyAccountPassword(account, password) {
    if (!account || typeof password !== 'string') return false;
    return verifyPassword(password, account.passwordHash);
  }

  updateAccount(accountId, patch = {}) {
    const account = this.getAccountById(accountId);
    if (!account) return null;
    if (patch.name !== undefined) account.name = cleanName(patch.name, account.name);
    if (patch.password !== undefined) {
      const passwordError = validatePassword(patch.password);
      if (passwordError) {
        const error = new Error(passwordError);
        error.status = 400;
        error.code = 'WEAK_PASSWORD';
        throw error;
      }
      account.passwordHash = hashPassword(patch.password);
      account.tokenVersion = (Number(account.tokenVersion) || 1) + 1;
    }
    this.saveAccounts();
    return account;
  }

  markAccountLogin(accountId) {
    const account = this.getAccountById(accountId);
    if (!account) return;
    account.lastLoginAt = nowIso();
    this.saveAccounts();
  }

  publicAccount(account) {
    if (!account) return null;
    return {
      id: account.id,
      email: account.email,
      name: account.name,
      createdAt: account.createdAt,
      lastLoginAt: account.lastLoginAt
    };
  }

  /* Devices ----------------------------------------------------------------- */

  createAgent({
    name,
    password,
    requireApproval = true,
    userId = null,
    platform = null,
    hostname = null,
    appVersion = null
  }) {
    if (password !== undefined && password !== null) {
      const passwordError = validatePassword(password);
      if (passwordError) {
        const error = new Error(passwordError);
        error.status = 400;
        error.code = 'WEAK_PASSWORD';
        throw error;
      }
    }

    let address = randomAddress();
    while (this.getByAddress(address)) address = randomAddress();

    const id = crypto.randomBytes(8).toString('hex');
    const secret = crypto.randomBytes(32).toString('base64url');
    const agentKey = `ag_${id}_${secret}`;
    const agent = {
      id,
      address,
      name: cleanName(name),
      userId: userId || null,
      platform: platform ? String(platform).slice(0, 32) : 'windows',
      hostname: hostname ? String(hostname).slice(0, 128) : null,
      appVersion: appVersion ? String(appVersion).slice(0, 32) : null,
      agentKeyHash: hashAgentKey(agentKey),
      passwordHash: password ? hashPassword(password) : null,
      requireApproval: requireApproval !== false,
      createdAt: nowIso(),
      lastSeenAt: null
    };

    this.agents.set(id, agent);
    this.save();
    return { agent, agentKey };
  }

  listByUser(userId) {
    return [...this.agents.values()].filter((agent) => agent.userId === userId);
  }

  getById(id) {
    return this.agents.get(id) || null;
  }

  getByAddress(address) {
    const digits = String(address || '').replace(/\D/g, '');
    for (const agent of this.agents.values()) {
      if (agent.address === digits) return agent;
    }
    return null;
  }

  list() {
    return [...this.agents.values()];
  }

  verifyAgentKey(agentKey) {
    if (typeof agentKey !== 'string' || !agentKey.startsWith('ag_')) return null;
    // The secret is base64url and may itself contain underscores, so only the
    // first underscore after the prefix separates the agent id from the secret.
    const rest = agentKey.slice(3);
    const separator = rest.indexOf('_');
    if (separator <= 0) return null;
    const agent = this.getById(rest.slice(0, separator));
    if (!agent) return null;
    const expected = Buffer.from(agent.agentKeyHash, 'hex');
    const actual = Buffer.from(hashAgentKey(agentKey), 'hex');
    if (expected.length !== actual.length || !crypto.timingSafeEqual(expected, actual)) return null;
    return agent;
  }

  verifyAgentPassword(agent, password) {
    if (!agent || typeof password !== 'string') return false;
    return verifyPassword(password, agent.passwordHash);
  }

  updateAgent(agentId, patch) {
    const agent = this.getById(agentId);
    if (!agent) return null;
    if (patch.name !== undefined) agent.name = cleanName(patch.name, agent.name);
    if (patch.requireApproval !== undefined) agent.requireApproval = Boolean(patch.requireApproval);
    if (patch.password !== undefined) {
      const passwordError = validatePassword(patch.password);
      if (passwordError) {
        const error = new Error(passwordError);
        error.status = 400;
        error.code = 'WEAK_PASSWORD';
        throw error;
      }
      agent.passwordHash = hashPassword(patch.password);
    }
    this.save();
    return agent;
  }

  deleteAgent(agentId) {
    const removed = this.agents.delete(agentId);
    if (removed) this.save();
    return removed;
  }

  touchAgent(agentId) {
    const agent = this.getById(agentId);
    if (!agent) return;
    agent.lastSeenAt = nowIso();
    this.save();
  }

  publicAgent(agent) {
    if (!agent) return null;
    return {
      id: agent.id,
      address: agent.address,
      name: agent.name,
      userId: agent.userId || null,
      platform: agent.platform || null,
      hostname: agent.hostname || null,
      appVersion: agent.appVersion || null,
      requireApproval: agent.requireApproval,
      createdAt: agent.createdAt,
      lastSeenAt: agent.lastSeenAt
    };
  }

  audit(event, fields = {}) {
    const entry = { ts: nowIso(), event, ...fields };
    fs.appendFile(this.auditFile, `${JSON.stringify(entry)}\n`, () => {});
  }
}

module.exports = {
  Store,
  hashPassword,
  verifyPassword,
  validatePassword,
  validateEmail,
  cleanName,
  cleanEmail,
  PASSWORD_MIN,
  PASSWORD_MAX
};
