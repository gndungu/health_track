import { z } from 'zod';

const email = z.string().trim().toLowerCase().email('Enter a valid email').max(254);
const password = z.string()
  .min(8, 'Password must be at least 8 characters')
  .max(128, 'Password is too long')
  .refine((v) => /[A-Za-z]/.test(v) && /\d/.test(v), 'Password must contain letters and numbers');
const name = z.string().trim().min(1, 'Enter your name').max(100);
const weightKg = z.number().min(20).max(350).nullable().optional();
const glucoseUnit = z.enum(['MG_DL', 'MMOL_L']);
const note = z.string().max(500).nullable().optional();

// When the reading was taken: epoch ms between 2000-01-01 and one day in the future.
const ms = z.number().int()
  .min(946684800000, 'Timestamp too old')
  .refine((v) => v <= Date.now() + 86_400_000, 'Timestamp is in the future');
// Edit time from the phone's clock. No upper bound: if one phone's clock is wrong,
// that must not block its whole sync batch.
const editMs = z.number().int().min(0);

export const registerSchema = z.object({
  name, email, password, weightKg,
  glucoseUnit: glucoseUnit.default('MG_DL'),
});

export const loginSchema = z.object({ email, password: z.string().min(1).max(128) });
export const refreshSchema = z.object({ refreshToken: z.string().min(20).max(200) });
export const forgotSchema = z.object({ email });
export const resetSchema = z.object({
  email,
  code: z.string().trim().regex(/^\d{6}$/, 'Enter the 6-digit code'),
  newPassword: password,
});

export const updateProfileSchema = z.object({ name, weightKg, glucoseUnit });

export const GLUCOSE_CONTEXTS = ['FASTING', 'BEFORE_MEAL', 'AFTER_MEAL', 'BEDTIME', 'RANDOM'];
export const ACTIVITY_TYPES = ['WALK', 'BRISK_WALK', 'RUN', 'JOG', 'CYCLE', 'SWIM', 'GYM', 'YOGA', 'DANCE', 'OTHER'];

const glucoseRecord = z.object({
  id: z.string().uuid(),
  measuredAt: ms,
  valueMgdl: z.number().min(20).max(600),
  context: z.enum(GLUCOSE_CONTEXTS),
  note,
  updatedAt: editMs,
  deleted: z.boolean().default(false),
});

const bpRecord = z.object({
  id: z.string().uuid(),
  measuredAt: ms,
  systolic: z.number().int().min(60).max(260),
  diastolic: z.number().int().min(30).max(160),
  pulse: z.number().int().min(30).max(220).nullable().optional(),
  note,
  updatedAt: editMs,
  deleted: z.boolean().default(false),
}).refine((r) => r.systolic > r.diastolic, 'Systolic must be higher than diastolic');

const activityRecord = z.object({
  id: z.string().uuid(),
  performedAt: ms,
  type: z.enum(ACTIVITY_TYPES),
  durationMinutes: z.number().int().min(1).max(1440),
  distanceKm: z.number().min(0).max(300).nullable().optional(),
  caloriesBurned: z.number().int().min(0).max(10000),
  note,
  updatedAt: editMs,
  deleted: z.boolean().default(false),
});

const hba1cRecord = z.object({
  id: z.string().uuid(),
  measuredAt: ms,
  percent: z.number().min(3).max(20),
  note,
  updatedAt: editMs,
  deleted: z.boolean().default(false),
});

export const pushSchema = z.object({
  glucose: z.array(glucoseRecord).default([]),
  bloodPressure: z.array(bpRecord).default([]),
  activities: z.array(activityRecord).default([]),
  hba1c: z.array(hba1cRecord).default([]),
}).refine(
  (b) => b.glucose.length + b.bloodPressure.length + b.activities.length + b.hba1c.length <= 500,
  'Too many records in one request (max 500)',
);

export const pullSchema = z.object({
  since: z.coerce.number().int().min(0).default(0),
});
