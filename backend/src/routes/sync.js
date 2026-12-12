import { Router } from 'express';
import { query, tx } from '../db.js';
import { KINDS, NOW_MS } from '../services/syncSql.js';
import { requireAuth } from '../middleware/auth.js';
import { pullSchema, pushSchema } from '../validation.js';

export const syncRouter = Router();
syncRouter.use(requireAuth);

/**
 * A pull re-sends anything changed in the last 2 minutes before `since`.
 * This covers a push that started before the previous pull but committed after it.
 * Re-sending is harmless, because the app's upsert is idempotent.
 */
const PULL_OVERLAP_MS = 2 * 60 * 1000;

/**
 * POST /sync/push
 * Returns acceptedIds: every id that is now stored for this user, whether the
 * incoming version won or the server already had a newer one. The app stops
 * re-sending those. Ids owned by another account are never accepted or changed.
 */
syncRouter.post('/push', async (req, res) => {
  const body = pushSchema.parse(req.body);

  const acceptedIds = await tx(async (db) => {
    const accepted = [];
    for (const [key, kind] of Object.entries(KINDS)) {
      const records = body[key];
      if (!records.length) continue;
      const apiFields = Object.keys(kind.fields);
      for (const r of records) {
        await db.query(kind.upsertSql, [req.userId, ...apiFields.map((f) => r[f] ?? null)]);
      }
      const { rows } = await db.query(kind.ownedSql, [req.userId, records.map((r) => r.id)]);
      accepted.push(...rows.map((row) => row.id));
    }
    return accepted;
  });

  res.json({ acceptedIds });
});

/**
 * GET /sync/pull?since=<ms>
 * Everything for this user, including soft deletes, stored after `since`.
 * `since` is the `serverTime` from the previous pull (0 = full download).
 */
syncRouter.get('/pull', async (req, res) => {
  const { since } = pullSchema.parse(req.query);
  // Read the clock before querying, so nothing written after this moment is skipped next time.
  const { rows: [{ now }] } = await query(`SELECT ${NOW_MS} AS now`);
  const from = Math.max(0, since - PULL_OVERLAP_MS);

  // One list per record type: { glucose: [...], bloodPressure: [...], hba1c: [...], activities: [...] }
  const entries = await Promise.all(
    Object.entries(KINDS).map(async ([key, k]) => [key, (await query(k.selectSql, [req.userId, from])).rows]),
  );

  res.json({ ...Object.fromEntries(entries), serverTime: now });
});
