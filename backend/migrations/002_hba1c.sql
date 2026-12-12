-- HbA1c lab results. Stored as a percentage (NGSP/DCCT units, e.g. 6.8).
-- The app converts to mmol/mol (IFCC) for display when the user prefers it.
CREATE TABLE hba1c_readings (
  id                UUID PRIMARY KEY,
  user_id           UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  measured_at       BIGINT NOT NULL,
  percent           NUMERIC(4,1) NOT NULL,
  note              TEXT,
  updated_at        BIGINT NOT NULL,
  deleted           BOOLEAN NOT NULL DEFAULT false,
  server_updated_at BIGINT NOT NULL
);
CREATE INDEX hba1c_user_sync_idx ON hba1c_readings (user_id, server_updated_at);
CREATE INDEX hba1c_user_time_idx ON hba1c_readings (user_id, measured_at);
