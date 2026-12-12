import { Router } from 'express';
import { query } from '../db.js';
import { HttpError } from '../middleware/errors.js';
import { requireAuth } from '../middleware/auth.js';
import { updateProfileSchema } from '../validation.js';

export const usersRouter = Router();
usersRouter.use(requireAuth);

export function toUserDto(row) {
  return {
    id: row.id,
    name: row.name,
    email: row.email,
    weightKg: row.weight_kg ?? null,
    glucoseUnit: row.glucose_unit,
  };
}

usersRouter.get('/me', async (req, res) => {
  const { rows } = await query('SELECT * FROM users WHERE id = $1', [req.userId]);
  if (!rows[0]) throw new HttpError(401, 'Account not found');
  res.json(toUserDto(rows[0]));
});

usersRouter.put('/me', async (req, res) => {
  const body = updateProfileSchema.parse(req.body);
  const { rows } = await query(
    `UPDATE users SET name = $1, weight_kg = $2, glucose_unit = $3, updated_at = now()
      WHERE id = $4 RETURNING *`,
    [body.name, body.weightKg ?? null, body.glucoseUnit, req.userId],
  );
  if (!rows[0]) throw new HttpError(401, 'Account not found');
  res.json(toUserDto(rows[0]));
});

// Deletes the account. ON DELETE CASCADE removes every reading, activity and token.
usersRouter.delete('/me', async (req, res) => {
  await query('DELETE FROM users WHERE id = $1', [req.userId]);
  res.json({ message: 'Account and all data deleted' });
});
