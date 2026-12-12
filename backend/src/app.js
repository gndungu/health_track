import express from 'express';
import helmet from 'helmet';
import cors from 'cors';
import { config } from './config.js';
import { query } from './db.js';
import { authRouter } from './routes/auth.js';
import { usersRouter } from './routes/users.js';
import { syncRouter } from './routes/sync.js';
import { errorHandler, notFound } from './middleware/errors.js';

export function createApp() {
  const app = express();
  app.disable('x-powered-by');
  app.set('trust proxy', config.trustProxy); // so rate limiting sees the real client IP behind a proxy

  app.use(helmet());
  app.use(cors()); // the Android app doesn't need CORS; this allows a future web dashboard
  app.use(express.json({ limit: '1mb' }));

  // Minimal access log. Never logs bodies, which contain health data and passwords.
  app.use((req, res, next) => {
    const start = Date.now();
    res.on('finish', () => {
      if (req.path !== '/api/health') {
        console.log(`${req.method} ${req.path} ${res.statusCode} ${Date.now() - start}ms`);
      }
    });
    next();
  });

  app.get('/api/health', async (req, res) => {
    await query('SELECT 1');
    res.json({ status: 'ok' });
  });

  app.use('/api/auth', authRouter);
  app.use('/api/users', usersRouter);
  app.use('/api/sync', syncRouter);

  app.use(notFound);
  app.use(errorHandler);
  return app;
}
