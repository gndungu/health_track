// SQL for the sync endpoints. Pure (no dependencies) so it can be tested directly.

/** SQL expression for "now" in epoch milliseconds, using the database clock. */
export const NOW_MS = `(extract(epoch from clock_timestamp()) * 1000)::bigint`;

// API field ↔ DB column, per record type. `id` must be first.
export const KINDS = {
  glucose: {
    table: 'glucose_readings',
    fields: { id: 'id', measuredAt: 'measured_at', valueMgdl: 'value_mgdl', context: 'context',
              note: 'note', updatedAt: 'updated_at', deleted: 'deleted' },
  },
  bloodPressure: {
    table: 'blood_pressure_readings',
    fields: { id: 'id', measuredAt: 'measured_at', systolic: 'systolic', diastolic: 'diastolic',
              pulse: 'pulse', note: 'note', updatedAt: 'updated_at', deleted: 'deleted' },
  },
  hba1c: {
    table: 'hba1c_readings',
    fields: { id: 'id', measuredAt: 'measured_at', percent: 'percent', note: 'note',
              updatedAt: 'updated_at', deleted: 'deleted' },
  },
  activities: {
    table: 'activities',
    fields: { id: 'id', performedAt: 'performed_at', type: 'type', durationMinutes: 'duration_minutes',
              distanceKm: 'distance_km', caloriesBurned: 'calories_burned', note: 'note',
              updatedAt: 'updated_at', deleted: 'deleted' },
  },
};

// Build each upsert statement once.
for (const kind of Object.values(KINDS)) {
  const cols = Object.values(kind.fields);
  const placeholders = cols.map((_, i) => `$${i + 2}`).join(', ');
  const updates = cols.filter((c) => c !== 'id').map((c) => `${c} = EXCLUDED.${c}`).join(', ');
  // Insert new rows. Overwrite existing rows only when they belong to this user
  // AND the incoming edit is at least as new (last write wins).
  kind.upsertSql = `
    INSERT INTO ${kind.table} (user_id, server_updated_at, ${cols.join(', ')})
    VALUES ($1, ${NOW_MS}, ${placeholders})
    ON CONFLICT (id) DO UPDATE SET ${updates}, server_updated_at = EXCLUDED.server_updated_at
    WHERE ${kind.table}.user_id = EXCLUDED.user_id
      AND EXCLUDED.updated_at >= ${kind.table}.updated_at`;
  kind.selectSql = `
    SELECT ${Object.entries(kind.fields).map(([api, col]) => `${col} AS "${api}"`).join(', ')}
      FROM ${kind.table}
     WHERE user_id = $1 AND server_updated_at > $2
     ORDER BY server_updated_at`;
  kind.ownedSql = `SELECT id FROM ${kind.table} WHERE user_id = $1 AND id = ANY($2::uuid[])`;
}
