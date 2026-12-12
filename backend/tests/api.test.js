// End-to-end API tests. Start the server first (npm run dev), then: npm test
// Uses Node's built-in test runner and fetch, so no extra packages are needed.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';

const API = process.env.API_URL ?? 'http://localhost:3000/api';

async function call(method, path, { body, token } = {}) {
  const res = await fetch(`${API}${path}`, {
    method,
    headers: {
      'content-type': 'application/json',
      ...(token ? { authorization: `Bearer ${token}` } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  const json = await res.json().catch(() => null);
  return { status: res.status, body: json };
}

const uniqueEmail = () => `test-${crypto.randomUUID()}@example.com`;
const register = (email, extra = {}) =>
  call('POST', '/auth/register', { body: { name: 'Test User', email, password: 'secret123', ...extra } });

test('health check', async () => {
  const r = await call('GET', '/health');
  assert.equal(r.status, 200);
});

test('register, login, profile', async () => {
  const email = uniqueEmail();
  const reg = await register(email, { weightKg: 68.5, glucoseUnit: 'MMOL_L' });
  assert.equal(reg.status, 201, JSON.stringify(reg.body));
  assert.ok(reg.body.accessToken && reg.body.refreshToken);
  assert.equal(reg.body.user.email, email);
  assert.equal(reg.body.user.weightKg, 68.5);
  assert.equal(reg.body.user.glucoseUnit, 'MMOL_L');

  assert.equal((await register(email)).status, 409, 'duplicate email');
  assert.equal((await register(uniqueEmail(), { password: 'short' })).status, 400, 'weak password');

  assert.equal((await call('POST', '/auth/login', { body: { email, password: 'wrong1234' } })).status, 401);
  const login = await call('POST', '/auth/login', { body: { email: email.toUpperCase(), password: 'secret123' } });
  assert.equal(login.status, 200, 'login is case-insensitive on email');

  const me = await call('GET', '/users/me', { token: login.body.accessToken });
  assert.equal(me.body.email, email);

  const upd = await call('PUT', '/users/me', {
    token: login.body.accessToken, body: { name: 'Renamed', weightKg: 70, glucoseUnit: 'MG_DL' },
  });
  assert.equal(upd.status, 200);
  assert.equal(upd.body.name, 'Renamed');

  assert.equal((await call('GET', '/users/me')).status, 401, 'no token');
  assert.equal((await call('GET', '/users/me', { token: 'garbage' })).status, 401, 'bad token');
});

test('sync push/pull, last-write-wins, isolation between users', async () => {
  const a = (await register(uniqueEmail())).body;
  const b = (await register(uniqueEmail())).body;
  const now = Date.now();
  const gid = crypto.randomUUID();

  const push1 = await call('POST', '/sync/push', {
    token: a.accessToken,
    body: {
      glucose: [{ id: gid, measuredAt: now, valueMgdl: 110, context: 'FASTING', updatedAt: now }],
      bloodPressure: [{ id: crypto.randomUUID(), measuredAt: now, systolic: 128, diastolic: 82, pulse: 70, updatedAt: now }],
      activities: [{ id: crypto.randomUUID(), performedAt: now, type: 'WALK', durationMinutes: 30,
                     distanceKm: 2.5, caloriesBurned: 120, updatedAt: now }],
    },
  });
  assert.equal(push1.status, 200, JSON.stringify(push1.body));
  assert.equal(push1.body.acceptedIds.length, 3);

  // HbA1c lab results sync like the other record types.
  const aid = crypto.randomUUID();
  const a1c = await call('POST', '/sync/push', {
    token: a.accessToken,
    body: { hba1c: [{ id: aid, measuredAt: now, percent: 6.8, note: 'lab', updatedAt: now }] },
  });
  assert.deepEqual(a1c.body.acceptedIds, [aid]);
  const badA1c = await call('POST', '/sync/push', {
    token: a.accessToken,
    body: { hba1c: [{ id: crypto.randomUUID(), measuredAt: now, percent: 45, updatedAt: now }] },
  });
  assert.equal(badA1c.status, 400, 'HbA1c above 20% is rejected');

  // An older edit is accepted (so the phone stops re-sending it) but does not overwrite.
  const old = await call('POST', '/sync/push', {
    token: a.accessToken,
    body: { glucose: [{ id: gid, measuredAt: now, valueMgdl: 999, context: 'FASTING', updatedAt: now - 1000 }] },
  });
  assert.deepEqual(old.body.acceptedIds, [gid]);

  // Another user can't overwrite or claim A's record.
  const hijack = await call('POST', '/sync/push', {
    token: b.accessToken,
    body: { glucose: [{ id: gid, measuredAt: now, valueMgdl: 300, context: 'FASTING', updatedAt: now + 5000 }] },
  });
  assert.deepEqual(hijack.body.acceptedIds, []);

  const pullA = await call('GET', '/sync/pull?since=0', { token: a.accessToken });
  assert.equal(pullA.status, 200);
  assert.equal(pullA.body.glucose.length, 1);
  assert.equal(pullA.body.glucose[0].valueMgdl, 110);
  assert.equal(pullA.body.bloodPressure[0].pulse, 70);
  assert.equal(pullA.body.activities[0].distanceKm, 2.5);
  assert.equal(pullA.body.hba1c[0].percent, 6.8);
  assert.equal(typeof pullA.body.serverTime, 'number');

  const pullB = await call('GET', '/sync/pull?since=0', { token: b.accessToken });
  assert.equal(pullB.body.glucose.length, 0, 'B sees nothing of A');

  // Soft delete syncs as a change.
  await call('POST', '/sync/push', {
    token: a.accessToken,
    body: { glucose: [{ id: gid, measuredAt: now, valueMgdl: 110, context: 'FASTING', updatedAt: now + 1, deleted: true }] },
  });
  const pull2 = await call('GET', `/sync/pull?since=${pullA.body.serverTime}`, { token: a.accessToken });
  assert.equal(pull2.body.glucose.find((g) => g.id === gid)?.deleted, true);

  // Validation.
  const bad = await call('POST', '/sync/push', {
    token: a.accessToken,
    body: { bloodPressure: [{ id: crypto.randomUUID(), measuredAt: now, systolic: 80, diastolic: 90, updatedAt: now }] },
  });
  assert.equal(bad.status, 400, 'systolic must exceed diastolic');
});

test('refresh token rotation and reuse detection', async () => {
  const reg = (await register(uniqueEmail())).body;
  const r1 = await call('POST', '/auth/refresh', { body: { refreshToken: reg.refreshToken } });
  assert.equal(r1.status, 200);
  assert.notEqual(r1.body.refreshToken, reg.refreshToken);

  // Reusing the old token looks like theft, so every session is revoked.
  const reuse = await call('POST', '/auth/refresh', { body: { refreshToken: reg.refreshToken } });
  assert.equal(reuse.status, 401);
  const after = await call('POST', '/auth/refresh', { body: { refreshToken: r1.body.refreshToken } });
  assert.equal(after.status, 401, 'new token also revoked after reuse');
});

test('logout revokes the refresh token', async () => {
  const reg = (await register(uniqueEmail())).body;
  const out = await call('POST', '/auth/logout', { token: reg.accessToken, body: { refreshToken: reg.refreshToken } });
  assert.equal(out.status, 200);
  const r = await call('POST', '/auth/refresh', { body: { refreshToken: reg.refreshToken } });
  assert.equal(r.status, 401);
});

test('forgot password never reveals whether an email exists', async () => {
  const r1 = await call('POST', '/auth/forgot-password', { body: { email: uniqueEmail() } });
  assert.equal(r1.status, 200);
  const bad = await call('POST', '/auth/reset-password', {
    body: { email: uniqueEmail(), code: '123456', newPassword: 'newpass123' },
  });
  assert.equal(bad.status, 400);
});

test('delete account removes everything', async () => {
  const reg = (await register(uniqueEmail())).body;
  const del = await call('DELETE', '/users/me', { token: reg.accessToken });
  assert.equal(del.status, 200);
  const login = await call('POST', '/auth/login', { body: { email: reg.user.email, password: 'secret123' } });
  assert.equal(login.status, 401);
});
