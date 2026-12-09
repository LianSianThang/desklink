'use strict';

const crypto = require('crypto');

const TOKEN_PREFIX = 'at_';
const DEFAULT_TTL_MS = 30 * 24 * 60 * 60_000;

function b64url(value) {
  return Buffer.from(value).toString('base64url');
}

function safeEqual(a, b) {
  const left = Buffer.from(String(a || ''));
  const right = Buffer.from(String(b || ''));
  return left.length === right.length && crypto.timingSafeEqual(left, right);
}

/**
 * Account tokens are stateless and signed, so they survive a server restart.
 * Each account has a tokenVersion; changing a password or signing out every
 * device can invalidate all previously issued tokens without a token table.
 */
function createAccountTokens({ store, config }) {
  const secret = String(config.authSecret || '');
  const ttlMs = Number(config.accountTokenTtlMs) || DEFAULT_TTL_MS;
  if (!secret) throw new Error('authSecret is required to issue account tokens.');

  function sign(payload) {
    return crypto.createHmac('sha256', secret).update(payload).digest();
  }

  function issue(account) {
    const now = Date.now();
    const payload = b64url(
      JSON.stringify({
        sub: account.id,
        ver: Number(account.tokenVersion) || 1,
        iat: now,
        exp: now + ttlMs
      })
    );
    const signature = b64url(sign(payload));
    return {
      token: `${TOKEN_PREFIX}${payload}.${signature}`,
      expiresAt: new Date(now + ttlMs).toISOString()
    };
  }

  function verify(token) {
    if (typeof token !== 'string' || !token.startsWith(TOKEN_PREFIX)) return null;
    const body = token.slice(TOKEN_PREFIX.length);
    const separator = body.indexOf('.');
    if (separator <= 0 || separator === body.length - 1) return null;

    const payload = body.slice(0, separator);
    const signature = body.slice(separator + 1);
    const expected = b64url(sign(payload));
    if (!safeEqual(signature, expected)) return null;

    let claims;
    try {
      claims = JSON.parse(Buffer.from(payload, 'base64url').toString('utf8'));
    } catch {
      return null;
    }
    if (!claims || typeof claims.sub !== 'string') return null;
    if (!Number.isFinite(claims.exp) || claims.exp <= Date.now()) return null;

    const account = store.getAccountById(claims.sub);
    if (!account) return null;
    if ((Number(account.tokenVersion) || 1) !== (Number(claims.ver) || 1)) return null;
    return account;
  }

  return { issue, verify, ttlMs };
}

module.exports = { createAccountTokens, TOKEN_PREFIX };
