import crypto from 'node:crypto';
import jwt from 'jsonwebtoken';
import { config } from '../config.js';
import { query } from '../db.js';
import { HttpError } from '../middleware/errors.js';

export const sha256 = (s) => crypto.createHash('sha256').update(s).digest('hex');

export function signAccessToken(userId) {
  return jwt.sign({ sub: userId, typ: 'access' }, config.jwtSecret, {
    algorithm: 'HS256',
    expiresIn: `${config.accessTtlMin}m`,
  });
}

export function verifyAccessToken(token) {
  const payload = jwt.verify(token, config.jwtSecret, { algorithms: ['HS256'] });
  if (payload.typ !== 'access' || typeof payload.sub !== 'string') throw new Error('Wrong token type');
  return payload.sub;
}

/** Creates an opaque refresh token (random 256 bits). Only its hash is stored. */
async function createRefreshToken(db, userId) {
  const token = crypto.randomBytes(32).toString('base64url');
  await db.query(
    `INSERT INTO refresh_tokens (user_id, token_hash, expires_at)
     VALUES ($1, $2, now() + make_interval(days => $3))`,
    [userId, sha256(token), config.refreshTtlDays],
  );
  return token;
}

export async function issueTokens(userId, db = { query }) {
  return {
    accessToken: signAccessToken(userId),
    refreshToken: await createRefreshToken(db, userId),
  };
}

/**
 * Rotates a refresh token: the old one is revoked and a new pair is returned.
 * If a token that was already revoked is used again, it has probably been stolen,
 * so every session for that user is revoked.
 *
 * Returns { tokens } on success or { error } on failure. It doesn't throw, so the
 * caller's transaction still commits the "revoke everything" step.
 */
export async function rotateRefreshToken(db, token) {
  const { rows } = await db.query(
    `SELECT id, user_id, revoked, expires_at < now() AS expired
       FROM refresh_tokens WHERE token_hash = $1 FOR UPDATE`,
    [sha256(token)],
  );
  const row = rows[0];
  if (!row || row.expired) return { error: 'expired' };
  if (row.revoked) {
    await revokeAllForUser(db, row.user_id);
    return { error: 'reused' };
  }
  await db.query('UPDATE refresh_tokens SET revoked = true WHERE id = $1', [row.id]);
  return { tokens: await issueTokens(row.user_id, db) };
}

export const sessionExpired = () => new HttpError(401, 'Session expired. Please log in again.');

export async function revokeRefreshToken(userId, token) {
  await query('UPDATE refresh_tokens SET revoked = true WHERE user_id = $1 AND token_hash = $2',
    [userId, sha256(token)]);
}

export async function revokeAllForUser(db, userId) {
  await db.query('UPDATE refresh_tokens SET revoked = true WHERE user_id = $1', [userId]);
}

/** Housekeeping: remove tokens that expired more than a week ago. */
export async function purgeOldTokens() {
  await query(`DELETE FROM refresh_tokens WHERE expires_at < now() - interval '7 days'`);
  await query(`DELETE FROM password_resets WHERE expires_at < now() - interval '1 day'`);
}
