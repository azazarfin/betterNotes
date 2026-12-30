import http from 'node:http';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { promisify } from 'node:util';
import { DatabaseSync } from 'node:sqlite';

const scryptAsync = promisify(crypto.scrypt);

const PORT = Number(process.env.PORT || 8787);
const HOST = process.env.HOST || '127.0.0.1';
const DATA_DIR = process.env.DATA_DIR || path.join(process.cwd(), 'data');
const ALLOWED_ORIGIN = (process.env.ALLOWED_ORIGIN || '').trim();
const TRUST_PROXY = process.env.TRUST_PROXY === 'true' || process.env.TRUST_PROXY === '1';

const MIN_KDF_ITERATIONS = 100_000;
const MAX_KDF_ITERATIONS = 2_000_000;
const SYNC_PAGE_LIMIT = 500;
const DUMMY_SALT_HEX = '0123456789abcdef0123456789abcdef';
const DUMMY_HASH_HEX = '0'.repeat(64);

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

// Lightweight sliding-window rate limiter keyed by IP and/or normalized email
const rateBuckets = new Map();
function checkRateLimit(identity, bucketKey, maxRequests, windowMs) {
  const key = `${bucketKey}:${identity}`;
  const now = Date.now();
  const entry = rateBuckets.get(key);
  if (!entry || now - entry.windowStart >= windowMs) {
    rateBuckets.set(key, { count: 1, windowStart: now });
    if (rateBuckets.size > 10000) {
      for (const [k, v] of rateBuckets) {
        if (now - v.windowStart >= windowMs) rateBuckets.delete(k);
      }
    }
    return true;
  }
  entry.count += 1;
  return entry.count <= maxRequests;
}

/**
 * Only trusts proxy headers when explicitly opted in via TRUST_PROXY=true.
 * Uses X-Real-IP or the rightmost X-Forwarded-For entry appended by the reverse proxy
 * so clients cannot bypass rate limiting by prepending forged X-Forwarded-For headers.
 */
function getClientIp(req) {
  if (TRUST_PROXY) {
    const realIp = req.headers['x-real-ip'];
    if (typeof realIp === 'string' && realIp.trim()) {
      return realIp.trim();
    }
    const xff = req.headers['x-forwarded-for'];
    if (typeof xff === 'string' && xff.trim()) {
      const parts = xff.split(',').map((s) => s.trim()).filter(Boolean);
      if (parts.length > 0) {
        return parts[parts.length - 1];
      }
    }
  }
  return req.socket.remoteAddress || 'unknown';
}

async function hashSecret(secret, saltHex) {
  const salt = saltHex ? Buffer.from(saltHex, 'hex') : crypto.randomBytes(16);
  const derived = await scryptAsync(secret, salt, 32, { N: 16384, r: 8, p: 1 });
  return { hash: Buffer.from(derived).toString('hex'), salt: salt.toString('hex') };
}

async function verifySecret(secret, expectedHashHex, saltHex) {
  const { hash } = await hashSecret(secret, saltHex);
  const a = Buffer.from(hash, 'hex');
  const b = Buffer.from(expectedHashHex, 'hex');
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

function hashToken(token) {
  return crypto.createHash('sha256').update(token).digest('hex');
}

function validateKdfIterations(raw) {
  const n = Number(raw);
  return Number.isInteger(n) && n >= MIN_KDF_ITERATIONS && n <= MAX_KDF_ITERATIONS ? n : null;
}

function validateShortField(val, maxLen = 512) {
  return typeof val === 'string' && val.length > 0 && val.length <= maxLen;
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
  if (!token || token.length > 256) return null;
  const tokenHash = hashToken(token);
  const row = db
    .prepare('SELECT user_id, expires_at FROM sessions WHERE token_hash = ?')
    .get(tokenHash);
  if (!row || row.expires_at < Date.now()) return null;
  return { userId: row.user_id, tokenHash };
}

function sendJson(res, status, payload) {
  const body = JSON.stringify(payload);
  const headers = {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(body),
    'Cache-Control': 'no-store',
    'X-Content-Type-Options': 'nosniff',
    'X-Frame-Options': 'DENY',
    'Referrer-Policy': 'no-referrer',
    'Strict-Transport-Security': 'max-age=31536000; includeSubDomains',
  };
  if (ALLOWED_ORIGIN) {
    headers['Access-Control-Allow-Origin'] = ALLOWED_ORIGIN;
    headers['Access-Control-Allow-Headers'] = 'Content-Type, Authorization';
    headers['Access-Control-Allow-Methods'] = 'GET, POST, OPTIONS';
    headers['Vary'] = 'Origin';
  }
  res.writeHead(status, headers);
  res.end(body);
}

function readJson(req, maxBytes = 15 * 1024 * 1024) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    let settled = false;
    req.on('data', (chunk) => {
      if (settled) return;
      total += chunk.length;
      if (total > maxBytes) {
        settled = true;
        reject(new Error('PAYLOAD_TOO_LARGE'));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => {
      if (settled) return;
      settled = true;
      try {
        const raw = Buffer.concat(chunks).toString('utf8');
        resolve(raw ? JSON.parse(raw) : {});
      } catch {
        reject(new Error('INVALID_JSON'));
      }
    });
    req.on('error', (err) => {
      if (settled) return;
      settled = true;
      reject(err);
    });
  });
}

function normalizeEmail(email) {
  return String(email || '').trim().toLowerCase().slice(0, 254);
}

const server = http.createServer(async (req, res) => {
  if (req.method === 'OPTIONS') {
    sendJson(res, 204, {});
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
      const kdfIterations = validateKdfIterations(body.kdfIterations);
      if (kdfIterations === null) {
        sendJson(res, 400, {
          error: `kdfIterations must be an integer between ${MIN_KDF_ITERATIONS} and ${MAX_KDF_ITERATIONS}.`,
        });
        return;
      }
      const requiredStrings = [
        'kdfSalt',
        'authKey',
        'encryptedVaultKey',
        'vaultKeyIv',
        'recoveryEncryptedVaultKey',
        'recoveryKeyIv',
        'recoveryVerifier',
      ];
      for (const field of requiredStrings) {
        if (!validateShortField(body[field], 1024)) {
          sendJson(res, 400, { error: `Invalid or missing required encryption field: ${field}` });
          return;
        }
      }

      const existing = db.prepare('SELECT id FROM users WHERE email = ?').get(email);
      if (existing) {
        sendJson(res, 409, { error: 'An account with this email already exists. Try signing in.' });
        return;
      }

      const userId = crypto.randomUUID();
      const auth = await hashSecret(String(body.authKey));
      const recovery = await hashSecret(String(body.recoveryVerifier));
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
        kdfIterations,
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
      if (!checkRateLimit(email, 'salt-email', 20, 15 * 60 * 1000)) {
        sendJson(res, 429, { error: 'Too many requests. Please wait a few minutes and try again.' });
        return;
      }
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
      if (!checkRateLimit(email, 'login-email', 15, 15 * 60 * 1000)) {
        sendJson(res, 429, { error: 'Too many login attempts for this account. Try again later.' });
        return;
      }
      const user = db.prepare('SELECT * FROM users WHERE email = ?').get(email);
      const suppliedKey = String(body.authKey || '');
      const valid = user
        ? await verifySecret(suppliedKey, user.auth_hash, user.auth_salt)
        : (await verifySecret(suppliedKey, DUMMY_HASH_HEX, DUMMY_SALT_HEX), false);

      if (!user || !valid) {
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
      if (!checkRateLimit(email, 'recovery-email', 10, 15 * 60 * 1000)) {
        sendJson(res, 429, { error: 'Too many recovery attempts. Please try again later.' });
        return;
      }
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
      if (!checkRateLimit(email, 'recover-email', 10, 15 * 60 * 1000)) {
        sendJson(res, 429, { error: 'Too many recovery attempts. Please try again later.' });
        return;
      }
      const newKdfIterations = validateKdfIterations(body.newKdfIterations);
      if (
        newKdfIterations === null ||
        !validateShortField(body.newKdfSalt, 256) ||
        !validateShortField(body.newAuthKey, 512) ||
        !validateShortField(body.newEncryptedVaultKey, 1024) ||
        !validateShortField(body.newVaultKeyIv, 256)
      ) {
        sendJson(res, 400, { error: 'Invalid recovery vault parameters.' });
        return;
      }

      const user = db.prepare('SELECT * FROM users WHERE email = ?').get(email);
      const suppliedVerifier = String(body.recoveryVerifier || '');
      const valid = user
        ? await verifySecret(suppliedVerifier, user.recovery_verifier_hash, user.recovery_verifier_salt)
        : (await verifySecret(suppliedVerifier, DUMMY_HASH_HEX, DUMMY_SALT_HEX), false);

      if (!user || !valid) {
        sendJson(res, 401, { error: 'Recovery key did not match this account.' });
        return;
      }
      const nextAuth = await hashSecret(String(body.newAuthKey));
      db.exec('BEGIN IMMEDIATE');
      try {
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
          newKdfIterations,
          nextAuth.hash,
          nextAuth.salt,
          String(body.newEncryptedVaultKey),
          String(body.newVaultKeyIv),
          user.id
        );
        db.prepare('DELETE FROM sessions WHERE user_id = ?').run(user.id);
        db.exec('COMMIT');
      } catch (txErr) {
        db.exec('ROLLBACK');
        throw txErr;
      }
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
        const since = Math.max(0, Number(url.searchParams.get('since') || 0) || 0);
        const rawNotes = db
          .prepare(
            `SELECT id, ciphertext, iv, sync_version AS syncVersion, is_deleted AS isDeleted,
                    updated_at AS updatedAt, server_updated_at AS serverUpdatedAt
             FROM encrypted_notes
             WHERE user_id = ? AND server_updated_at > ?
             ORDER BY server_updated_at ASC
             LIMIT ?`
          )
          .all(auth.userId, since, SYNC_PAGE_LIMIT + 1);
        const rawFolders = db
          .prepare(
            `SELECT id, ciphertext, iv, sync_version AS syncVersion, is_deleted AS isDeleted,
                    updated_at AS updatedAt, server_updated_at AS serverUpdatedAt
             FROM encrypted_folders
             WHERE user_id = ? AND server_updated_at > ?
             ORDER BY server_updated_at ASC
             LIMIT ?`
          )
          .all(auth.userId, since, SYNC_PAGE_LIMIT + 1);

        const hasMore = rawNotes.length > SYNC_PAGE_LIMIT || rawFolders.length > SYNC_PAGE_LIMIT;
        const notes = rawNotes.slice(0, SYNC_PAGE_LIMIT);
        const folders = rawFolders.slice(0, SYNC_PAGE_LIMIT);
        const cursorTime = hasMore
          ? Math.max(
              since,
              notes.length ? notes[notes.length - 1].serverUpdatedAt : since,
              folders.length ? folders[folders.length - 1].serverUpdatedAt : since
            )
          : Date.now();

        sendJson(res, 200, { serverTime: cursorTime, notes, folders, hasMore });
        return;
      }

      if (req.method === 'POST') {
        const body = await readJson(req);
        const now = Date.now();
        const incomingNotes = Array.isArray(body.notes) ? body.notes.slice(0, 500) : [];
        const incomingFolders = Array.isArray(body.folders) ? body.folders.slice(0, 200) : [];
        const since = Math.max(0, Number(body.since || 0) || 0);

        const acceptedNoteIds = new Set();
        const acceptedFolderIds = new Set();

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

        // Atomic batch transaction for efficiency and crash safety
        db.exec('BEGIN IMMEDIATE');
        try {
          for (const n of incomingNotes) {
            if (!n || !n.id || !n.ciphertext || !n.iv) continue;
            const id = String(n.id).slice(0, 128);
            const result = upsertNote.run(
              id,
              auth.userId,
              String(n.ciphertext),
              String(n.iv),
              Number(n.syncVersion || 1),
              n.isDeleted ? 1 : 0,
              Number(n.updatedAt || now),
              now
            );
            if (result.changes > 0) acceptedNoteIds.add(id);
          }

          for (const f of incomingFolders) {
            if (!f || !f.id || !f.ciphertext || !f.iv) continue;
            const id = String(f.id).slice(0, 128);
            const result = upsertFolder.run(
              id,
              auth.userId,
              String(f.ciphertext),
              String(f.iv),
              Number(f.syncVersion || 1),
              f.isDeleted ? 1 : 0,
              Number(f.updatedAt || now),
              now
            );
            if (result.changes > 0) acceptedFolderIds.add(id);
          }
          db.exec('COMMIT');
        } catch (txErr) {
          db.exec('ROLLBACK');
          throw txErr;
        }

        const rawNotes = db
          .prepare(
            `SELECT id, ciphertext, iv, sync_version AS syncVersion, is_deleted AS isDeleted,
                    updated_at AS updatedAt, server_updated_at AS serverUpdatedAt
             FROM encrypted_notes
             WHERE user_id = ? AND server_updated_at > ?
             ORDER BY server_updated_at ASC
             LIMIT ?`
          )
          .all(auth.userId, since, SYNC_PAGE_LIMIT + 1);

        const rawFolders = db
          .prepare(
            `SELECT id, ciphertext, iv, sync_version AS syncVersion, is_deleted AS isDeleted,
                    updated_at AS updatedAt, server_updated_at AS serverUpdatedAt
             FROM encrypted_folders
             WHERE user_id = ? AND server_updated_at > ?
             ORDER BY server_updated_at ASC
             LIMIT ?`
          )
          .all(auth.userId, since, SYNC_PAGE_LIMIT + 1);

        const hasMore = rawNotes.length > SYNC_PAGE_LIMIT || rawFolders.length > SYNC_PAGE_LIMIT;
        const pageNotes = rawNotes.slice(0, SYNC_PAGE_LIMIT);
        const pageFolders = rawFolders.slice(0, SYNC_PAGE_LIMIT);

        // Do not echo back records we just accepted from this same client in this request
        const remoteNotes = pageNotes.filter(
          (row) => !(acceptedNoteIds.has(row.id) && row.serverUpdatedAt === now)
        );
        const remoteFolders = pageFolders.filter(
          (row) => !(acceptedFolderIds.has(row.id) && row.serverUpdatedAt === now)
        );

        const cursorTime = hasMore
          ? Math.max(
              since,
              pageNotes.length ? pageNotes[pageNotes.length - 1].serverUpdatedAt : since,
              pageFolders.length ? pageFolders[pageFolders.length - 1].serverUpdatedAt : since
            )
          : now;

        sendJson(res, 200, {
          serverTime: cursorTime,
          notes: remoteNotes,
          folders: remoteFolders,
          hasMore,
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
