import pg from 'pg';
import { config } from './config.js';

// Return BIGINT (int8) columns as JS numbers. Our bigints are epoch-millisecond
// timestamps, which fit safely within Number.MAX_SAFE_INTEGER.
pg.types.setTypeParser(20, (v) => Number(v));
// NUMERIC → number (weights, glucose values, distances).
pg.types.setTypeParser(1700, (v) => Number(v));

export const pool = new pg.Pool({
  connectionString: config.databaseUrl,
  ssl: config.databaseSsl ? { rejectUnauthorized: false } : undefined,
  max: 10,
});

export const query = (text, params) => pool.query(text, params);

/** Runs fn(client) inside a transaction, rolling back on error. */
export async function tx(fn) {
  const client = await pool.connect();
  try {
    await client.query('BEGIN');
    const result = await fn(client);
    await client.query('COMMIT');
    return result;
  } catch (err) {
    await client.query('ROLLBACK').catch(() => {});
    throw err;
  } finally {
    client.release();
  }
}
