import http from 'node:http';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { DatabaseSync } from 'node:sqlite';

const PORT = Number(process.env.PORT || 8787);
const HOST = process.env.HOST || '127.0.0.1';
const DATA_DIR = process.env.DATA_DIR || path.join(process.cwd(), 'data');
const ALLOWED_ORIGIN = process.env.ALLOWED_ORIGIN || '*';
fs.mkdirSync(DATA_DIR, { recursive: true });
const DB_PATH = path.join(DATA_DIR, 'betternotes_vault.sqlite');

const db = new DatabaseSync(DB_PATH);
db.exec(`
  PRAGMA journal_mode = WAL;
  PRAGMA synchronous = NORMAL;
  PRAGMA foreign_keys = ON;
  PRAGMA busy_timeout = 5000;

  CREATE TABLE IF NOT EXISTS users (
    id TEXT PRIMARY KEY,
    email TEXT NOT NULL UNIQUE,
    kdf_salt TEXT NOT NULL,
    kdf_iterations INTEGER NOT NULL,
    auth_hash TEXT NOT NULL,
    auth_salt TEXT NOT NULL,
    encrypted_vault_key TEXT NOT NULL,
    vault_key_iv TEXT NOT NULL,
    recovery_encrypted_vault_key TEXT NOT NULL,
    recovery_key_iv TEXT NOT NULL,
    recovery_verifier_hash TEXT NOT NULL,
    recovery_verifier_salt TEXT NOT NULL,
    created_at INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS sessions (
    token_hash TEXT PRIMARY KEY,
    user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS encrypted_notes (
    id TEXT NOT NULL,
    user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    ciphertext TEXT NOT NULL,
    iv TEXT NOT NULL,
    sync_version INTEGER NOT NULL DEFAULT 1,
    is_deleted INTEGER NOT NULL DEFAULT 0,
    updated_at INTEGER NOT NULL,
    server_updated_at INTEGER NOT NULL,
    PRIMARY KEY (id, user_id)
  );

  CREATE TABLE IF NOT EXISTS encrypted_folders (
    id TEXT NOT NULL,
    user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    ciphertext TEXT NOT NULL,
    iv TEXT NOT NULL,
    sync_version INTEGER NOT NULL DEFAULT 1,
    is_deleted INTEGER NOT NULL DEFAULT 0,
    updated_at INTEGER NOT NULL,
    server_updated_at INTEGER NOT NULL,
    PRIMARY KEY (id, user_id)
  );

  CREATE INDEX IF NOT EXISTS idx_notes_user_updated ON encrypted_notes(user_id, server_updated_at);
  CREATE INDEX IF NOT EXISTS idx_folders_user_updated ON encrypted_folders(user_id, server_updated_at);
  CREATE INDEX IF NOT EXISTS idx_sessions_expires ON sessions(expires_at);
`);

// Periodic expired session cleanup (every 6 hours)
const cleanupTimer = setInterval(() => {
  try {
    db.prepare('DELETE FROM sessions WHERE expires_at < ?').run(Date.now());
  } catch (err) {
    console.error('Session cleanup error:', err);
  }
}, 6 * 60 * 60 * 1000);
cleanupTimer.unref();

// Lightweight sliding-window per-IP rate limiter for public internet protection
const rateBuckets = new Map();
function checkRateLimit(ip, bucketKey, maxRequests, windowMs) {
  const key = `${bucketKey}:${ip}`;
  const now = Date.now();
  const entry = rateBuckets.get(key);
  if (!entry || now - entry.windowStart >= windowMs) {
    rateBuckets.set(key, { count: 1, windowStart: now });
    if (rateBuckets.size > 5000) {
      for (const [k, v] of rateBuckets) {
        if (now - v.windowStart >= windowMs) rateBuckets.delete(k);
      }
    }
    return true;
  }
  entry.count += 1;
  return entry.count <= maxRequests;
}

function getClientIp(req) {
  const xff = req.headers['x-forwarded-for'];
  if (typeof xff === 'string' && xff.trim()) {
    return xff.split(',')[0].trim();
  }
  const realIp = req.headers['x-real-ip'];
  if (typeof realIp === 'string' && realIp.trim()) {
    return realIp.trim();
  }
  return req.socket.remoteAddress || 'unknown';
}

function hashSecret(secret, saltHex) {
  const salt = saltHex ? Buffer.from(saltHex, 'hex') : crypto.randomBytes(16);
  const derived = crypto.scryptSync(secret, salt, 32, { N: 16384, r: 8, p: 1 });
  return { hash: derived.toString('hex'), salt: salt.toString('hex') };
}

function verifySecret(secret, expectedHashHex, saltHex) {
  const { hash } = hashSecret(secret, saltHex);
  const a = Buffer.from(hash, 'hex');
  const b = Buffer.from(expectedHashHex, 'hex');
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

function hashToken(token) {
  return crypto.createHash('sha256').update(token).digest('hex');
}

function issueSession(userId) {
  const token = crypto.randomBytes(32).toString('base64url');
  const now = Date.now();
  const expiresAt = now + 30 * 24 * 60 * 60 * 1000;
  db.prepare(
    'INSERT INTO sessions (token_hash, user_id, created_at, expires_at) VALUES (?, ?, ?, ?)'
  ).run(hashToken(token), userId, now, expiresAt);
  return token;
}

function authenticate(req) {
  const header = req.headers.authorization || '';
  if (!header.startsWith('Bearer ')) return null;
  const token = header.slice(7).trim();
  if (!token) return null;
  const row = db
    .prepare('SELECT user_id, expires_at FROM sessions WHERE token_hash = ?')
    .get(hashToken(token));
  if (!row || row.expires_at < Date.now()) return null;
  return { userId: row.user_id, tokenHash: hashToken(token) };
}

function sendJson(res, status, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(body),
    'Cache-Control': 'no-store',
    'X-Content-Type-Options': 'nosniff',
    'X-Frame-Options': 'DENY',
    'Referrer-Policy': 'no-referrer',
    'Access-Control-Allow-Origin': ALLOWED_ORIGIN,
    'Access-Control-Allow-Headers': 'Content-Type, Authorization',
    'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
  });
  res.end(body);
}

function readJson(req, maxBytes = 15 * 1024 * 1024) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    req.on('data', (chunk) => {
      total += chunk.length;
      if (total > maxBytes) {
        reject(new Error('PAYLOAD_TOO_LARGE'));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => {
      try {
        const raw = Buffer.concat(chunks).toString('utf8');
        resolve(raw ? JSON.parse(raw) : {});
      } catch {
        reject(new Error('INVALID_JSON'));
      }
    });
    req.on('error', reject);
  });
}

function normalizeEmail(email) {
  return String(email || '').trim().toLowerCase().slice(0, 254);
}

const server = http.createServer(async (req, res) => {
  if (req.method === 'OPTIONS') {
    sendJson(res, 200, { ok: true });
    return;
  }

  const url = new URL(req.url || '/', `http://${req.headers.host || 'localhost'}`);
  const clientIp = getClientIp(req);

  try {
    if (req.method === 'GET' && (url.pathname === '/api/health' || url.pathname === '/')) {
      sendJson(res, 200, {
        ok: true,
        service: 'betternotes-zero-knowledge-sync',
        encryption: 'client-side-aes-256-gcm',
        serverTime: Date.now(),
      });
      return;
    }

    if (url.pathname.startsWith('/api/auth/')) {
      const limit = url.pathname === '/api/auth/register' ? 10 : 30;
      if (!checkRateLimit(clientIp, url.pathname, limit, 15 * 60 * 1000)) {
        sendJson(res, 429, { error: 'Too many requests. Please wait a few minutes and try again.' });
        return;
      }
    }

    if (req.method === 'POST' && url.pathname === '/api/auth/register') {
      const body = await readJson(req, 64 * 1024);
      const email = normalizeEmail(body.email);
      if (!email || !email.includes('@') || !email.includes('.')) {
        sendJson(res, 400, { error: 'Please enter a valid email address.' });
        return;
      }
      const required = [
        'kdfSalt',
        'kdfIterations',
        'authKey',
        'encryptedVaultKey',
        'vaultKeyIv',
        'recoveryEncryptedVaultKey',
        'recoveryKeyIv',
        'recoveryVerifier',
      ];
      for (const field of required) {
        if (!body[field]) {
          sendJson(res, 400, { error: `Missing required encryption field: ${field}` });
          return;
        }
      }

      const existing = db.prepare('SELECT id FROM users WHERE email = ?').get(email);
      if (existing) {
        sendJson(res, 409, { error: 'An account with this email already exists. Try signing in.' });
        return;
      }

      const userId = crypto.randomUUID();
      const auth = hashSecret(String(body.authKey));
      const recovery = hashSecret(String(body.recoveryVerifier));
      const now = Date.now();

      db.prepare(
        `INSERT INTO users (
          id, email, kdf_salt, kdf_iterations, auth_hash, auth_salt,
          encrypted_vault_key, vault_key_iv,
          recovery_encrypted_vault_key, recovery_key_iv,
          recovery_verifier_hash, recovery_verifier_salt, created_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
      ).run(
        userId,
        email,
        String(body.kdfSalt),
        Number(body.kdfIterations),
        auth.hash,
        auth.salt,
        String(body.encryptedVaultKey),
        String(body.vaultKeyIv),
        String(body.recoveryEncryptedVaultKey),
        String(body.recoveryKeyIv),
        recovery.hash,
        recovery.salt,
        now
      );

      const token = issueSession(userId);
      sendJson(res, 201, { token, userId, email });
      return;
    }

    if (req.method === 'POST' && url.pathname === '/api/auth/salt') {
      const body = await readJson(req, 16 * 1024);
      const email = normalizeEmail(body.email);
      const user = db
        .prepare('SELECT kdf_salt, kdf_iterations FROM users WHERE email = ?')
        .get(email);
      if (!user) {
        sendJson(res, 404, { error: 'No account found with that email address.' });
        return;
      }
      sendJson(res, 200, {
        kdfSalt: user.kdf_salt,
        kdfIterations: user.kdf_iterations,
      });
      return;
    }

    if (req.method === 'POST' && url.pathname === '/api/auth/login') {
      const body = await readJson(req, 32 * 1024);
      const email = normalizeEmail(body.email);
      const user = db.prepare('SELECT * FROM users WHERE email = ?').get(email);
      if (!user || !verifySecret(String(body.authKey || ''), user.auth_hash, user.auth_salt)) {
        sendJson(res, 401, { error: 'Incorrect email or password.' });
        return;
      }
      const token = issueSession(user.id);
      sendJson(res, 200, {
        token,
        userId: user.id,
        email: user.email,
        kdfSalt: user.kdf_salt,
        kdfIterations: user.kdf_iterations,
        encryptedVaultKey: user.encrypted_vault_key,
        vaultKeyIv: user.vault_key_iv,
        recoveryEncryptedVaultKey: user.recovery_encrypted_vault_key,
        recoveryKeyIv: user.recovery_key_iv,
      });
      return;
    }

    if (req.method === 'POST' && url.pathname === '/api/auth/recovery-bundle') {
      const body = await readJson(req, 16 * 1024);
      const email = normalizeEmail(body.email);
      const user = db
        .prepare(
          'SELECT kdf_salt, kdf_iterations, recovery_encrypted_vault_key, recovery_key_iv FROM users WHERE email = ?'
        )
        .get(email);
      if (!user) {
        sendJson(res, 404, { error: 'No account found with that email address.' });
        return;
      }
      sendJson(res, 200, {
        kdfSalt: user.kdf_salt,
        kdfIterations: user.kdf_iterations,
        recoveryEncryptedVaultKey: user.recovery_encrypted_vault_key,
        recoveryKeyIv: user.recovery_key_iv,
      });
      return;
    }

    if (req.method === 'POST' && url.pathname === '/api/auth/recover') {
      const body = await readJson(req, 64 * 1024);
      const email = normalizeEmail(body.email);
      const user = db.prepare('SELECT * FROM users WHERE email = ?').get(email);
      if (
        !user ||
        !verifySecret(
          String(body.recoveryVerifier || ''),
          user.recovery_verifier_hash,
          user.recovery_verifier_salt
        )
      ) {
        sendJson(res, 401, { error: 'Recovery key did not match this account.' });
        return;
      }
      const nextAuth = hashSecret(String(body.newAuthKey));
      db.prepare(
        `UPDATE users SET
          kdf_salt = ?,
          kdf_iterations = ?,
          auth_hash = ?,
          auth_salt = ?,
          encrypted_vault_key = ?,
          vault_key_iv = ?
        WHERE id = ?`
      ).run(
        String(body.newKdfSalt),
        Number(body.newKdfIterations),
        nextAuth.hash,
        nextAuth.salt,
        String(body.newEncryptedVaultKey),
        String(body.newVaultKeyIv),
        user.id
      );
      db.prepare('DELETE FROM sessions WHERE user_id = ?').run(user.id);
      const token = issueSession(user.id);
      sendJson(res, 200, {
        token,
        userId: user.id,
        email: user.email,
      });
      return;
    }

    if (req.method === 'POST' && url.pathname === '/api/auth/logout') {
      const auth = authenticate(req);
      if (auth) {
        db.prepare('DELETE FROM sessions WHERE token_hash = ?').run(auth.tokenHash);
      }
      sendJson(res, 200, { ok: true });
      return;
    }

    if (url.pathname === '/api/sync') {
      if (!checkRateLimit(clientIp, 'sync', 120, 60 * 1000)) {
        sendJson(res, 429, { error: 'Sync rate limit reached. Retrying shortly.' });
        return;
      }

      const auth = authenticate(req);
      if (!auth) {
        sendJson(res, 401, { error: 'Please sign in again to sync your encrypted notes.' });
        return;
      }

      if (req.method === 'GET') {
        const since = Number(url.searchParams.get('since') || 0);
        const notes = db
          .prepare(
            `SELECT id, ciphertext, iv, sync_version AS syncVersion, is_deleted AS isDeleted,
                    updated_at AS updatedAt, server_updated_at AS serverUpdatedAt
             FROM encrypted_notes
             WHERE user_id = ? AND server_updated_at > ?
             ORDER BY server_updated_at ASC`
          )
          .all(auth.userId, since);
        const folders = db
          .prepare(
            `SELECT id, ciphertext, iv, sync_version AS syncVersion, is_deleted AS isDeleted,
                    updated_at AS updatedAt, server_updated_at AS serverUpdatedAt
             FROM encrypted_folders
             WHERE user_id = ? AND server_updated_at > ?
             ORDER BY server_updated_at ASC`
          )
          .all(auth.userId, since);
        sendJson(res, 200, { serverTime: Date.now(), notes, folders });
        return;
      }

      if (req.method === 'POST') {
        const body = await readJson(req);
        const now = Date.now();
        const incomingNotes = Array.isArray(body.notes) ? body.notes.slice(0, 500) : [];
        const incomingFolders = Array.isArray(body.folders) ? body.folders.slice(0, 200) : [];
        const since = Number(body.since || 0);

        const upsertNote = db.prepare(`
          INSERT INTO encrypted_notes (id, user_id, ciphertext, iv, sync_version, is_deleted, updated_at, server_updated_at)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?)
          ON CONFLICT(id, user_id) DO UPDATE SET
            ciphertext = excluded.ciphertext,
            iv = excluded.iv,
            sync_version = excluded.sync_version,
            is_deleted = excluded.is_deleted,
            updated_at = excluded.updated_at,
            server_updated_at = excluded.server_updated_at
          WHERE excluded.updated_at >= encrypted_notes.updated_at
        `);

        const upsertFolder = db.prepare(`
          INSERT INTO encrypted_folders (id, user_id, ciphertext, iv, sync_version, is_deleted, updated_at, server_updated_at)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?)
          ON CONFLICT(id, user_id) DO UPDATE SET
            ciphertext = excluded.ciphertext,
            iv = excluded.iv,
            sync_version = excluded.sync_version,
            is_deleted = excluded.is_deleted,
            updated_at = excluded.updated_at,
            server_updated_at = excluded.server_updated_at
          WHERE excluded.updated_at >= encrypted_folders.updated_at
        `);

        for (const n of incomingNotes) {
          if (!n.id || !n.ciphertext || !n.iv) continue;
          upsertNote.run(
            String(n.id),
            auth.userId,
            String(n.ciphertext),
            String(n.iv),
            Number(n.syncVersion || 1),
            n.isDeleted ? 1 : 0,
            Number(n.updatedAt || now),
            now
          );
        }

        for (const f of incomingFolders) {
          if (!f.id || !f.ciphertext || !f.iv) continue;
          upsertFolder.run(
            String(f.id),
            auth.userId,
            String(f.ciphertext),
            String(f.iv),
            Number(f.syncVersion || 1),
            f.isDeleted ? 1 : 0,
            Number(f.updatedAt || now),
            now
          );
        }

        const remoteNotes = db
          .prepare(
            `SELECT id, ciphertext, iv, sync_version AS syncVersion, is_deleted AS isDeleted,
                    updated_at AS updatedAt, server_updated_at AS serverUpdatedAt
             FROM encrypted_notes
             WHERE user_id = ? AND server_updated_at > ?
             ORDER BY server_updated_at ASC`
          )
          .all(auth.userId, since);

        const remoteFolders = db
          .prepare(
            `SELECT id, ciphertext, iv, sync_version AS syncVersion, is_deleted AS isDeleted,
                    updated_at AS updatedAt, server_updated_at AS serverUpdatedAt
             FROM encrypted_folders
             WHERE user_id = ? AND server_updated_at > ?
             ORDER BY server_updated_at ASC`
          )
          .all(auth.userId, since);

        sendJson(res, 200, {
          serverTime: now,
          notes: remoteNotes,
          folders: remoteFolders,
        });
        return;
      }
    }

    sendJson(res, 404, { error: 'Not found' });
  } catch (err) {
    if (err && err.message === 'PAYLOAD_TOO_LARGE') {
      sendJson(res, 413, { error: 'Sync payload is too large.' });
      return;
    }
    if (err && err.message === 'INVALID_JSON') {
      sendJson(res, 400, { error: 'Invalid JSON request body.' });
      return;
    }
    console.error('Server error:', err);
    sendJson(res, 500, { error: 'Unexpected server error.' });
  }
});

function shutdown(signal) {
  console.log(`Received ${signal}, shutting down cleanly...`);
  server.close(() => {
    try {
      db.exec('PRAGMA wal_checkpoint(TRUNCATE);');
      db.close();
    } catch (err) {
      console.error('DB close error:', err);
    }
    process.exit(0);
  });
}

process.on('SIGINT', () => shutdown('SIGINT'));
process.on('SIGTERM', () => shutdown('SIGTERM'));

server.listen(PORT, HOST, () => {
  console.log(`BetterNotes Zero-Knowledge Sync Server listening on http://${HOST}:${PORT}`);
  console.log(`SQLite vault database: ${DB_PATH}`);
});
