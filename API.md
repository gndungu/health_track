# HealthTrack API contract (v1)

This is the contract the Android app is built against. The backend must implement it exactly.

- Base URL: `https://<your-server>/api/`
- Format: JSON, UTF-8
- **Timestamps:** epoch **milliseconds**, UTC (e.g. `1764406800000`)
- **Blood sugar:** always **mg/dL** on the wire (the app converts to mmol/L for display)
- **IDs:** UUID strings generated **by the app** for health records (so offline entries never collide)
- **Auth:** `Authorization: Bearer <accessToken>` on every endpoint except `/auth/register`, `/auth/login`, `/auth/refresh`, `/auth/forgot-password`, `/auth/reset-password`
- **Errors:** non-2xx with body `{ "message": "Human readable reason" }`. The app shows `message` to the user.

| Status | Meaning |
|---|---|
| 400 | Validation failed |
| 401 | Missing, invalid or expired access token, or wrong email/password on login |
| 409 | Email already registered |
| 429 | Rate limited |

---

## Auth

### POST /auth/register
```json
{ "name": "Amina Nakato", "email": "amina@example.com", "password": "secret123",
  "weightKg": 68.5, "glucoseUnit": "MG_DL" }
```
`weightKg` is optional. `glucoseUnit` is `MG_DL` or `MMOL_L`.
Password: at least 8 characters, letters and numbers. The server hashes it with scrypt.

**201** → `AuthResponse`
```json
{
  "accessToken": "eyJ...",
  "refreshToken": "opaque-or-jwt",
  "user": { "id": "uuid", "name": "Amina Nakato", "email": "amina@example.com",
            "weightKg": 68.5, "glucoseUnit": "MG_DL" }
}
```

### POST /auth/login
`{ "email": "...", "password": "..." }` → **200** `AuthResponse`, or **401**

### POST /auth/refresh
`{ "refreshToken": "..." }` → **200** `{ "accessToken": "...", "refreshToken": "..." }`
Rotate the refresh token on every call, and invalidate the old one.
Return **401** if the token is expired or revoked; the app then logs the user out.

Suggested lifetimes: access token 15 min, refresh token 30 days.

### POST /auth/logout (authenticated)
`{ "refreshToken": "..." }` → **200** `{ "message": "ok" }`. Revoke that refresh token.

### POST /auth/forgot-password
`{ "email": "..." }` → **200** `{ "message": "..." }`
Always return 200, even if the email doesn't exist, so the endpoint can't be used to check who has an account.
Email a 6-digit code that expires in 15 minutes.

### POST /auth/reset-password
`{ "email": "...", "code": "123456", "newPassword": "..." }` → **200**, or **400** if the code is invalid or expired.
Revoke all refresh tokens for the user after a reset.

---

## Profile

### GET /users/me → `UserDto`
### PUT /users/me
`{ "name": "...", "weightKg": 70.0, "glucoseUnit": "MMOL_L" }` → **200** `UserDto`
### DELETE /users/me
Permanently deletes the user and **all** their records → **200** `{ "message": "deleted" }`

---

## Sync

The app is offline-first. It pushes local changes, then pulls server changes since its last sync.
Conflicts are resolved by **last write wins on `updatedAt`**.
Deletes are soft: `deleted: true` is sent and must be stored, so other devices learn about the deletion.

### POST /sync/push
```json
{
  "glucose": [
    { "id": "uuid", "measuredAt": 1764406800000, "valueMgdl": 112.0,
      "context": "FASTING", "note": null, "updatedAt": 1764406812000, "deleted": false }
  ],
  "bloodPressure": [
    { "id": "uuid", "measuredAt": 1764406800000, "systolic": 128, "diastolic": 82,
      "pulse": 72, "note": "left arm", "updatedAt": 1764406812000, "deleted": false }
  ],
  "activities": [
    { "id": "uuid", "performedAt": 1764406800000, "type": "WALK", "durationMinutes": 35,
      "distanceKm": 2.8, "caloriesBurned": 143, "note": null,
      "updatedAt": 1764406812000, "deleted": false }
  ],
  "hba1c": [
    { "id": "uuid", "measuredAt": 1764406800000, "percent": 6.8, "note": "lab test",
      "updatedAt": 1764406812000, "deleted": false }
  ]
}
```
HbA1c is always sent as a **percentage** (NGSP/DCCT units). The app converts to and from mmol/mol (IFCC) for display.
Up to 200 records per request (500 at most across all four lists). For each record:
1. If a record with this `id` exists and belongs to **another** user, skip it (don't accept it).
2. If it doesn't exist, insert it with `user_id = <token's user>`.
3. If it exists and `incoming.updatedAt >= stored.updatedAt`, overwrite it.
4. Otherwise keep the stored version (it's newer). **Still accept the id**: the app already has the newer version coming in the next pull.
5. Set `server_updated_at = now()` on every row you insert or overwrite.

**200** → `{ "acceptedIds": ["uuid", "..."] }`

Enums:
- `context`: `FASTING | BEFORE_MEAL | AFTER_MEAL | BEDTIME | RANDOM`
- `type`: `WALK | BRISK_WALK | RUN | JOG | CYCLE | SWIM | GYM | YOGA | DANCE | OTHER`

Server-side validation (reject the whole request with 400 if any value is outside these ranges):
- `valueMgdl` 20–600
- `systolic` 60–260, `diastolic` 30–160, systolic > diastolic, `pulse` 30–220 or null
- `durationMinutes` 1–1440, `distanceKm` 0–300 or null, `caloriesBurned` 0–10000
- `percent` (HbA1c) 3–20
- `note` ≤ 500 chars
- `measuredAt` / `performedAt` no more than 1 day in the future. `updatedAt` has no upper limit, so one phone with a wrong clock can't block its sync.

### GET /sync/pull?since=<ms>
Returns every record of the current user (**including deleted ones**) where `server_updated_at > since`.
`since=0` returns everything, which happens on the first login on a new device.

**200**
```json
{ "glucose": [ ... ], "bloodPressure": [ ... ], "hba1c": [ ... ], "activities": [ ... ], "serverTime": 1764406900000 }
```
`serverTime` = the server clock captured **before** running the query. The app sends it back as `since` next time.
Using the server's own clock, rather than the client's `updatedAt`, means phone clocks that are set wrong can't cause missed records.
The server also re-sends records changed up to 2 minutes before `since`. This covers pushes that were still committing during the previous pull. Duplicates are harmless.

---

## Suggested PostgreSQL schema

```sql
CREATE TABLE users (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  name TEXT NOT NULL,
  email TEXT UNIQUE NOT NULL,
  password_hash TEXT NOT NULL,
  weight_kg NUMERIC(5,1),
  glucose_unit TEXT NOT NULL DEFAULT 'MG_DL',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE glucose_readings (
  id UUID PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  measured_at BIGINT NOT NULL,
  value_mgdl NUMERIC(6,1) NOT NULL,
  context TEXT NOT NULL,
  note TEXT,
  updated_at BIGINT NOT NULL,
  deleted BOOLEAN NOT NULL DEFAULT false,
  server_updated_at BIGINT NOT NULL
);
CREATE INDEX ON glucose_readings (user_id, server_updated_at);

CREATE TABLE blood_pressure_readings (
  id UUID PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  measured_at BIGINT NOT NULL,
  systolic INT NOT NULL, diastolic INT NOT NULL, pulse INT,
  note TEXT,
  updated_at BIGINT NOT NULL,
  deleted BOOLEAN NOT NULL DEFAULT false,
  server_updated_at BIGINT NOT NULL
);
CREATE INDEX ON blood_pressure_readings (user_id, server_updated_at);

CREATE TABLE activities (
  id UUID PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  performed_at BIGINT NOT NULL,
  type TEXT NOT NULL,
  duration_minutes INT NOT NULL,
  distance_km NUMERIC(6,2),
  calories_burned INT NOT NULL,
  note TEXT,
  updated_at BIGINT NOT NULL,
  deleted BOOLEAN NOT NULL DEFAULT false,
  server_updated_at BIGINT NOT NULL
);
CREATE INDEX ON activities (user_id, server_updated_at);

CREATE TABLE hba1c_readings (
  id UUID PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  measured_at BIGINT NOT NULL,
  percent NUMERIC(4,1) NOT NULL,
  note TEXT,
  updated_at BIGINT NOT NULL,
  deleted BOOLEAN NOT NULL DEFAULT false,
  server_updated_at BIGINT NOT NULL
);
CREATE INDEX ON hba1c_readings (user_id, server_updated_at);

CREATE TABLE refresh_tokens (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  token_hash TEXT NOT NULL,
  expires_at TIMESTAMPTZ NOT NULL,
  revoked BOOLEAN NOT NULL DEFAULT false
);

CREATE TABLE password_resets (
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  code_hash TEXT NOT NULL,
  expires_at TIMESTAMPTZ NOT NULL
);
```

**Security checklist:** HTTPS only. Hash passwords (scrypt, bcrypt or argon2). Store refresh tokens hashed. Rate-limit login and forgot-password. Every query filters by the `user_id` from the token, never by a user id sent by the client. Don't log request bodies.
