-- HealthTrack initial schema
CREATE EXTENSION IF NOT EXISTS pgcrypto;  -- gen_random_uuid() on PostgreSQL < 13

CREATE TABLE users (
  id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  name          TEXT NOT NULL,
  email         TEXT NOT NULL UNIQUE,
  password_hash TEXT NOT NULL,
  weight_kg     NUMERIC(5,1),
  glucose_unit  TEXT NOT NULL DEFAULT 'MG_DL' CHECK (glucose_unit IN ('MG_DL','MMOL_L')),
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Health records. Timestamps are epoch milliseconds (BIGINT).
--   updated_at        = when the user last changed it (phone clock) → last-write-wins
--   server_updated_at = when the server stored it (DB clock)        → incremental pull
CREATE TABLE glucose_readings (
  id                UUID PRIMARY KEY,
  user_id           UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  measured_at       BIGINT NOT NULL,
  value_mgdl        NUMERIC(6,1) NOT NULL,
  context           TEXT NOT NULL,
  note              TEXT,
  updated_at        BIGINT NOT NULL,
  deleted           BOOLEAN NOT NULL DEFAULT false,
  server_updated_at BIGINT NOT NULL
);
CREATE INDEX glucose_user_sync_idx ON glucose_readings (user_id, server_updated_at);
CREATE INDEX glucose_user_time_idx ON glucose_readings (user_id, measured_at);

CREATE TABLE blood_pressure_readings (
  id                UUID PRIMARY KEY,
  user_id           UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  measured_at       BIGINT NOT NULL,
  systolic          INT NOT NULL,
  diastolic         INT NOT NULL,
  pulse             INT,
  note              TEXT,
  updated_at        BIGINT NOT NULL,
  deleted           BOOLEAN NOT NULL DEFAULT false,
  server_updated_at BIGINT NOT NULL
);
CREATE INDEX bp_user_sync_idx ON blood_pressure_readings (user_id, server_updated_at);
CREATE INDEX bp_user_time_idx ON blood_pressure_readings (user_id, measured_at);

CREATE TABLE activities (
  id                UUID PRIMARY KEY,
  user_id           UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  performed_at      BIGINT NOT NULL,
  type              TEXT NOT NULL,
  duration_minutes  INT NOT NULL,
  distance_km       NUMERIC(6,2),
  calories_burned   INT NOT NULL,
  note              TEXT,
  updated_at        BIGINT NOT NULL,
  deleted           BOOLEAN NOT NULL DEFAULT false,
  server_updated_at BIGINT NOT NULL
);
CREATE INDEX activities_user_sync_idx ON activities (user_id, server_updated_at);
CREATE INDEX activities_user_time_idx ON activities (user_id, performed_at);

-- Refresh tokens are stored as SHA-256 hashes, never in plain text.
CREATE TABLE refresh_tokens (
  id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  token_hash  TEXT NOT NULL UNIQUE,
  expires_at  TIMESTAMPTZ NOT NULL,
  revoked     BOOLEAN NOT NULL DEFAULT false,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX refresh_tokens_user_idx ON refresh_tokens (user_id);

CREATE TABLE password_resets (
  user_id     UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  code_hash   TEXT NOT NULL,
  expires_at  TIMESTAMPTZ NOT NULL,
  attempts    INT NOT NULL DEFAULT 0
);
