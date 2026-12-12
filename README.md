# HealthTrack

Track **blood sugar**, **blood pressure** and **activities** (walking, running and more, with duration, distance and calories), organized by date. Multi-user, with an offline-first Android app that syncs to your own server. People can also use it **without an account**, and everything they recorded uploads when they register.

| Folder | What it is |
|---|---|
| [`android/`](android/) | Android app: Kotlin, XML layouts + ViewBinding, Material 3, Room, Retrofit, Hilt, WorkManager |
| [`backend/`](backend/) | REST API: Node.js, Express 5, PostgreSQL, JWT auth with rotating refresh tokens |
| [`API.md`](API.md) | The contract between the two: endpoints, JSON shapes, sync rules, database schema |

## Quick start

1. **Server:** `cd backend && docker compose up --build`, then open http://localhost:3000/api/health. See [backend/README.md](backend/README.md).
2. **App:** open the `android/` folder in Android Studio and press Run. The emulator reaches your server at `http://10.0.2.2:3000/api/`. See [android/README.md](android/README.md).

## Features

- Register, log in, reset a forgotten password, edit your profile, delete your account
- Guest mode: record without an account, then back everything up by registering or logging in
- Blood sugar (mg/dL or mmol/L, meal context), blood pressure (with pulse), 10 activity types with an automatic calorie estimate
- Today dashboard, day-by-day history, 7-, 30- and 90-day trend charts against your own target ranges
- Works offline and syncs in the background. Last write wins, deletions sync too, and each user only ever sees their own data.

> HealthTrack is a tracking tool, not a medical device. Target ranges should be set with a doctor.
