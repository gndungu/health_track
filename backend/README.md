# HealthTrack — Backend API

The server for the HealthTrack Android app. It handles user accounts and stores blood sugar, HbA1c, blood pressure and activity records, syncing them across devices.

**Stack:** Node.js 20+ · Express 5 · PostgreSQL · JWT access tokens + rotating refresh tokens · zod validation.
The full contract the app expects is in [`API.md`](../API.md) at the repository root.

## Quick start (Docker, easiest)

```bash
docker compose up --build
```
The API runs at `http://localhost:3000/api`, with PostgreSQL alongside it, and the tables are created automatically.
Check it's working: open `http://localhost:3000/api/health` and you should see `{"status":"ok"}`.

## Quick start (without Docker)

1. Install **Node.js 20+** and **PostgreSQL 14+**.
2. Create a database:
   ```sql
   CREATE USER healthtrack WITH PASSWORD 'healthtrack';
   CREATE DATABASE healthtrack OWNER healthtrack;
   ```
3. Configure and run:
   ```bash
   cp .env.example .env        # then edit JWT_SECRET and DATABASE_URL
   npm install
   npm run dev                 # creates the tables on first start
   ```
4. Run the end-to-end tests, with the server running, in a second terminal:
   ```bash
   npm test
   ```

## Connect the Android app

In the Android project's `gradle.properties`:

| Where the app runs | `HEALTHTRACK_BASE_URL` |
|---|---|
| Android emulator, server on your PC | `http://10.0.2.2:3000/api/` |
| Real phone on the same Wi-Fi | `http://<your PC's IP>:3000/api/` (also add the IP to `network_security_config.xml`) |
| Production | `https://api.yourdomain.com/api/` |

Then rebuild the app.

## Endpoints

| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `/api/health` | – | Health check |
| POST | `/api/auth/register` | – | Create account → tokens + user |
| POST | `/api/auth/login` | – | Log in → tokens + user |
| POST | `/api/auth/refresh` | – | Swap refresh token for a new pair |
| POST | `/api/auth/logout` | ✓ | Revoke this device's refresh token |
| POST | `/api/auth/forgot-password` | – | Email a 6-digit reset code |
| POST | `/api/auth/reset-password` | – | Set new password with code |
| GET / PUT / DELETE | `/api/users/me` | ✓ | View, update or delete your account |
| POST | `/api/sync/push` | ✓ | Upload changed records |
| GET | `/api/sync/pull?since=` | ✓ | Download records changed since last sync |

## How sync works

- The phone creates each record's UUID, so entries made offline never clash.
- **Push:** the server inserts new records. It overwrites an existing record only if it belongs to the same user **and** the incoming `updatedAt` is at least as new (last write wins). It returns the ids it now holds for that user, so the phone stops re-sending them.
- **Pull:** the server returns every record whose server-side change time is after `since`, including deletions. It uses the database clock, so a phone with the wrong time can't cause missed records. It also re-sends anything from the 2 minutes before `since`, to cover changes that were still being saved during the previous pull.
- Deleting is a soft delete (`deleted: true`), so other devices find out about it. Deleting the account removes everything with `ON DELETE CASCADE`.

## Security built in

- Passwords are hashed with **scrypt** (built into Node, OWASP-recommended), with constant-time comparison. Login takes the same time whether or not the email exists.
- Access tokens are short-lived JWTs (15 min). Refresh tokens are random, **stored only as SHA-256 hashes**, rotated on every use, and **reuse detection** logs out all sessions if a stolen token is replayed.
- Rate limiting on login, register and password reset (20 per IP per 15 min, adjustable with `AUTH_RATE_LIMIT`).
- Reset codes expire after 15 minutes, allow 5 attempts, and are never confirmed or denied for unknown emails.
- Every query is scoped to the user id **from the token**, never one sent by the client.
- `helmet` security headers; request bodies are never logged; 1 MB body limit.

## Deploying

Any Node host with PostgreSQL works: Render, Railway, Fly.io, DigitalOcean, or a VPS with Nginx.
- Set `NODE_ENV=production`, a strong `JWT_SECRET`, `DATABASE_URL`, and `DATABASE_SSL=true` if your provider requires it.
- Set `TRUST_PROXY=1` behind a load balancer or reverse proxy, so rate limiting sees real client IPs.
- Configure `SMTP_*` (SendGrid, Mailgun, Amazon SES, Gmail SMTP and so on) so reset codes are emailed. Without SMTP, codes are printed in the server log.
- Serve over **HTTPS** only. Back up the database regularly: it holds health data.

## Project layout

```
src/
├── server.js          start-up, migrations, graceful shutdown
├── app.js             Express app, middleware, routes
├── config.js          environment variables
├── db.js              PostgreSQL pool + transaction helper
├── migrate.js         applies migrations/*.sql once each
├── validation.js      zod schemas for every request
├── middleware/        auth (JWT), error handling
├── routes/            auth.js, users.js, sync.js
└── services/          passwords, tokens, mailer, syncSql
migrations/001_init.sql, 002_hba1c.sql
tests/api.test.js      end-to-end tests (node --test)
```
