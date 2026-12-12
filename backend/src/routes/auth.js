import crypto from 'node:crypto';
import { Router } from 'express';
import rateLimit from 'express-rate-limit';
import { config } from '../config.js';
import { query, tx } from '../db.js';
import { HttpError } from '../middleware/errors.js';
import { requireAuth } from '../middleware/auth.js';
import { burnTime, hashPassword, verifyPassword } from '../services/passwords.js';
import {
  issueTokens, revokeAllForUser, revokeRefreshToken, rotateRefreshToken, sessionExpired, sha256,
} from '../services/tokens.js';
import { sendResetCode } from '../services/mailer.js';
import {
  forgotSchema, loginSchema, refreshSchema, registerSchema, resetSchema,
} from '../validation.js';
import { toUserDto } from './users.js';

export const authRouter = Router();

// Brute-force protection on the sensitive endpoints (per IP).
const strictLimit = rateLimit({
  windowMs: 15 * 60 * 1000,
  limit: config.authRateLimit,
  standardHeaders: 'draft-7',
  legacyHeaders: false,
  message: { message: 'Too many attempts. Please wait a few minutes and try again.' },
});
const refreshLimit = rateLimit({ windowMs: 60 * 1000, limit: 30, standardHeaders: 'draft-7', legacyHeaders: false });

const RESET_TTL_MIN = 15;
const RESET_MAX_ATTEMPTS = 5;

authRouter.post('/register', strictLimit, async (req, res) => {
  const body = registerSchema.parse(req.body);
  const passwordHash = await hashPassword(body.password);

  const result = await tx(async (db) => {
    const { rows } = await db.query(
      `INSERT INTO users (name, email, password_hash, weight_kg, glucose_unit)
       VALUES ($1, $2, $3, $4, $5)
       ON CONFLICT (email) DO NOTHING
       RETURNING *`,
      [body.name, body.email, passwordHash, body.weightKg ?? null, body.glucoseUnit],
    );
    if (!rows[0]) throw new HttpError(409, 'An account with this email already exists.');
    const tokens = await issueTokens(rows[0].id, db);
    return { ...tokens, user: toUserDto(rows[0]) };
  });

  res.status(201).json(result);
});

authRouter.post('/login', strictLimit, async (req, res) => {
  const { email, password } = loginSchema.parse(req.body);
  const { rows } = await query('SELECT * FROM users WHERE email = $1', [email]);
  const user = rows[0];
  if (!user) {
    await burnTime(password);
    throw new HttpError(401, 'Incorrect email or password.');
  }
  if (!(await verifyPassword(password, user.password_hash))) {
    throw new HttpError(401, 'Incorrect email or password.');
  }
  const tokens = await issueTokens(user.id);
  res.json({ ...tokens, user: toUserDto(user) });
});

authRouter.post('/refresh', refreshLimit, async (req, res) => {
  const { refreshToken } = refreshSchema.parse(req.body);
  const result = await tx((db) => rotateRefreshToken(db, refreshToken));
  if (result.error) throw sessionExpired();
  res.json(result.tokens);
});

authRouter.post('/logout', requireAuth, async (req, res) => {
  const { refreshToken } = refreshSchema.parse(req.body);
  await revokeRefreshToken(req.userId, refreshToken);
  res.json({ message: 'Logged out' });
});

authRouter.post('/forgot-password', strictLimit, async (req, res) => {
  const { email } = forgotSchema.parse(req.body);
  const { rows } = await query('SELECT id, name, email FROM users WHERE email = $1', [email]);
  const user = rows[0];

  if (user) {
    const code = String(crypto.randomInt(0, 1_000_000)).padStart(6, '0');
    await query(
      `INSERT INTO password_resets (user_id, code_hash, expires_at, attempts)
       VALUES ($1, $2, now() + make_interval(mins => $3), 0)
       ON CONFLICT (user_id) DO UPDATE
         SET code_hash = EXCLUDED.code_hash, expires_at = EXCLUDED.expires_at, attempts = 0`,
      [user.id, sha256(`${user.id}:${code}`), RESET_TTL_MIN],
    );
    // Send the email without making the response slower for existing users.
    sendResetCode(user.email, user.name, code).catch((err) => console.error('Reset email failed:', err.message));
  }
  // The same answer whether or not the account exists.
  res.json({ message: 'If that email is registered, a reset code has been sent.' });
});

authRouter.post('/reset-password', strictLimit, async (req, res) => {
  const { email, code, newPassword } = resetSchema.parse(req.body);
  const invalid = () => new HttpError(400, 'That code is invalid or has expired. Request a new one.');

  const passwordHash = await hashPassword(newPassword);
  // The transaction returns true/false instead of throwing, so a failed
  // attempt is still committed and counts toward the limit.
  const ok = await tx(async (db) => {
    const { rows } = await db.query(
      `SELECT u.id, r.code_hash, r.attempts, r.expires_at < now() AS expired
         FROM users u JOIN password_resets r ON r.user_id = u.id
        WHERE u.email = $1 FOR UPDATE OF r`,
      [email],
    );
    const row = rows[0];
    if (!row || row.expired || row.attempts >= RESET_MAX_ATTEMPTS) return false;

    const expected = Buffer.from(row.code_hash, 'hex');
    const actual = Buffer.from(sha256(`${row.id}:${code}`), 'hex');
    if (!crypto.timingSafeEqual(expected, actual)) {
      await db.query('UPDATE password_resets SET attempts = attempts + 1 WHERE user_id = $1', [row.id]);
      return false;
    }

    await db.query('UPDATE users SET password_hash = $1, updated_at = now() WHERE id = $2', [passwordHash, row.id]);
    await db.query('DELETE FROM password_resets WHERE user_id = $1', [row.id]);
    await revokeAllForUser(db, row.id); // log out every device
    return true;
  });

  if (!ok) throw invalid();
  res.json({ message: 'Password changed. Please log in.' });
});
