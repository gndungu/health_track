import { config } from './config.js';
import { createApp } from './app.js';
import { migrate } from './migrate.js';
import { pool } from './db.js';
import { purgeOldTokens } from './services/tokens.js';

await migrate();

const app = createApp();
const server = app.listen(config.port, () => {
  console.log(`HealthTrack API listening on http://localhost:${config.port}/api`);
});

// Daily housekeeping: remove old expired tokens and reset codes.
const cleanup = setInterval(() => purgeOldTokens().catch((e) => console.error('Cleanup failed:', e.message)),
  24 * 60 * 60 * 1000);
cleanup.unref();

function shutdown(signal) {
  console.log(`${signal} received, shutting down`);
  server.close(() => pool.end().then(() => process.exit(0)));
  setTimeout(() => process.exit(1), 10_000).unref();
}
process.on('SIGTERM', () => shutdown('SIGTERM'));
process.on('SIGINT', () => shutdown('SIGINT'));
