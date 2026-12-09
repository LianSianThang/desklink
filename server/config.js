'use strict';

const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const ROOT = path.resolve(__dirname, '..');

function ensureDir(dir) {
  fs.mkdirSync(dir, { recursive: true });
}

function readJson(file) {
  return JSON.parse(fs.readFileSync(file, 'utf8'));
}

function loadConfig() {
  const dataDir = path.resolve(process.env.DATA_DIR || path.join(ROOT, 'data'));
  ensureDir(dataDir);

  const serverFile = path.join(dataDir, 'server.json');
  let saved = {};
  if (fs.existsSync(serverFile)) {
    try {
      saved = readJson(serverFile);
    } catch (error) {
      throw new Error(`Could not read ${serverFile}: ${error.message}`);
    }
  }

  let isNew = false;
  if (!saved.adminKey) {
    saved.adminKey = crypto.randomBytes(32).toString('base64url');
    isNew = true;
  }
  if (!saved.authSecret) {
    saved.authSecret = crypto.randomBytes(32).toString('base64url');
    isNew = true;
  }

  const config = {
    rootDir: ROOT,
    dataDir,
    serverFile,
    host: process.env.HOST || saved.host || '0.0.0.0',
    port: Number(process.env.PORT || saved.port || 8080),
    adminKey: process.env.ADMIN_KEY || saved.adminKey,
    authSecret: process.env.AUTH_SECRET || saved.authSecret,
    accountTokenTtlMs: Number(process.env.ACCOUNT_TOKEN_TTL_MS || 30 * 24 * 60 * 60_000),
    publicUrl: process.env.PUBLIC_URL || saved.publicUrl || null,
    trustProxy: process.env.TRUST_PROXY === '1' || saved.trustProxy === true,
    tlsKeyPath: process.env.TLS_KEY_PATH || saved.tlsKeyPath || null,
    tlsCertPath: process.env.TLS_CERT_PATH || saved.tlsCertPath || null,
    pendingTtlMs: Number(process.env.PENDING_TTL_MS || 60_000),
    sessionIdleTtlMs: Number(process.env.SESSION_IDLE_TTL_MS || 2 * 60 * 60_000),
    sessionMaxTtlMs: Number(process.env.SESSION_MAX_TTL_MS || 12 * 60 * 60_000),
    clientGraceMs: Number(process.env.CLIENT_GRACE_MS || 60_000),
    // Frames larger than this are rejected before they reach a phone.
    maxFrameBytes: Number(process.env.MAX_FRAME_BYTES || 4 * 1024 * 1024)
  };

  if (isNew) {
    fs.writeFileSync(
      serverFile,
      JSON.stringify(
        {
          adminKey: saved.adminKey,
          authSecret: saved.authSecret,
          note: 'Keep this file private. adminKey authorizes server administration; authSecret signs account tokens.'
        },
        null,
        2
      ),
      { mode: 0o600 }
    );
  }

  return config;
}

function formatAddress(address) {
  const digits = String(address || '').replace(/\D/g, '');
  if (digits.length !== 9) return digits;
  return `${digits.slice(0, 3)} ${digits.slice(3, 6)} ${digits.slice(6)}`;
}

module.exports = { loadConfig, formatAddress, ROOT };
