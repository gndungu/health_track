# HealthTrack — Android app

Tracks **blood sugar**, **blood pressure** and **activities** (walking, running and more, with duration, distance and calories) for multiple users.
Data is organized by date and synced to your own backend server.

## Features

- **Accounts:** register, log in, forgot/reset password, edit profile, log out, delete account
- **Multi-user:** every record belongs to a user. Several people can use their own accounts on one phone.
- **Use without an account (guest mode):** tap *Continue without an account* on the login screen and start recording straight away. Everything is saved on the phone. A banner on Today, and the Account section in Settings, offer to create an account. When the guest **registers**, or **logs in to an existing account**, every record they captured is moved to that account and uploaded to the server, along with their profile and target ranges. Records they deleted as a guest are simply dropped.
- **Blood sugar:** mg/dL or mmol/L; tags for fasting, before meal, after meal, bedtime and random; notes
- **HbA1c:** enter lab results in % or mmol/mol. Each result shows the matching **estimated average blood sugar** (ADAG formula: eAG mg/dL = 28.7 × A1c − 46.7). The app also works out an **estimated HbA1c from your own readings** over the last 90 days and compares it with your lab result. Your HbA1c goal is set in Settings (default 7%).
- **Blood pressure:** systolic, diastolic, optional pulse, notes
- **Activities:** 10 activity types with duration and distance. Calories are **auto-estimated** (MET × weight × hours) or entered manually.
- **Today:** a one-line summary of your week (green when on track), four colour-coded tiles for your latest blood sugar, blood pressure, HbA1c and today's activity (tap a tile to add one), and a timeline of everything logged today
- **+ Add button:** on every main tab except Settings. It opens a sheet with the four kinds of reading. New entries open with the keyboard ready, blood sugar guesses its tag from the time of day (fasting in the morning, bedtime late at night), and Save stays pinned above the keyboard.
- **Design:** calm, colour-coded look in light and dark mode: pink for blood sugar, blue for blood pressure, purple for HbA1c, orange for activity. Status badges show a word and an icon as well as a colour.
- **Dashboard:** averages for the last 7, 30 or 90 days: blood sugar, fasting sugar, time in range, HbA1c, blood pressure, pulse, active minutes and calories. Each card shows the latest reading and an up/down arrow comparing with the period before, coloured green when it moves towards your targets (or more activity) and red when it moves away.
- **Records:** every record you've collected, newest first, grouped by date. Filter by type (blood sugar, HbA1c, blood pressure, activity) and by period (7, 30, 90 days, all time or custom dates). A **By day** view keeps the day-by-day list with a daily summary.
- **Delete records:** swipe a record left to delete it, or long-press to select several (with *Select all*) and delete them together. *Delete all shown…* removes everything the filters match. Deleting 20 or more records asks you to type the number to confirm. Every delete offers **Undo**, and deletions sync to the server and your other devices.
- **Trends:** 7-, 30- and 90-day charts for sugar, BP, active minutes and calories, drawn against your target lines
- **What I track:** in Settings, switch blood sugar, HbA1c, blood pressure and activity on or off. Anything switched off is hidden everywhere: Today tiles, the + Add sheet, Dashboard, Records (list, filters, by day) and Trends. Past readings are kept and still sync, so switching back on brings everything back. At least one must stay on; with only one on, + Add opens its entry screen directly. Saved per person, and carried over when a guest creates an account.
- **Personal target ranges:** set in Settings (defaults are general guidelines)
- **Offline-first sync:** everything saves to the phone instantly and uploads in the background when online. Changes from your other devices are pulled every hour, on app start, and when you tap the sync icon.

## Guest mode: how it works

- Guest records are stored in the same Room tables under the local user id `"guest"`, and never leave the phone while in guest mode.
- When a guest registers or logs in, `AuthRepository.claimGuestData()` runs **after** the server accepts the account and **before** the session is saved. In one database transaction, it removes records the guest deleted, then re-assigns the rest to the new user id with `pendingSync = 1`. The normal sync then pushes them in batches of 200. No server changes were needed.
- If registration fails (no internet, email taken), nothing is moved, and the guest keeps their data.

## Tech

Kotlin · **XML layouts + ViewBinding** · Material Components 3 · Navigation component (fragments) · RecyclerView · MVVM (ViewModel + StateFlow) · Hilt · Room · Retrofit + OkHttp + kotlinx.serialization · DataStore · WorkManager.
minSdk 26 (Android 8.0), targetSdk 35.

## Project layout

```
app/src/main/
├── java/com/healthtrack/app/
│   ├── HealthTrackApp.kt
│   ├── MainActivity.kt            single activity: switches login ↔ main app, bottom tabs
│   ├── domain/Models.kt           enums, unit conversion, calorie formula, target ranges
│   ├── domain/Stats.kt            period-over-period change and good/bad verdicts
│   ├── data/local/                Room entities, DAOs, database
│   ├── data/remote/               Retrofit API, DTOs, auth interceptor + token refresh
│   ├── data/session/              logged-in user + tokens (DataStore)
│   ├── data/repository/           AuthRepository, HealthRepository
│   ├── sync/                      SyncRepository (push/pull), SyncWorker, SyncScheduler
│   ├── di/AppModule.kt            Hilt wiring
│   └── ui/
│       ├── common/                BindingFragment, Ui.kt helpers (pickers, chips, badges), Dates
│       ├── auth/                  Login / Register / Forgot password fragments + ViewModels
│       ├── home/                  TodayFragment + HomeViewModel
│       ├── dashboard/             DashboardFragment + DashboardViewModel (period averages and up/down changes)
│       ├── entry/                 Blood sugar / blood pressure / activity entry fragments + ViewModels
│       ├── history/               Records tab: HistoryFragment (all records + by day), RecordsViewModel, HistoryViewModel
│       ├── trends/                TrendsFragment, LineChartView / BarChartView (custom Views), TrendsViewModel
│       └── settings/              SettingsFragment + SettingsViewModel
└── res/
    ├── layout/                    activity_main, fragment_*.xml, item_history, view_* includes
    ├── navigation/                root_graph (splash) → auth_graph | main_graph
    ├── menu/                      bottom_nav, toolbar menus
    ├── drawable/                  vector icons, badge shapes
    └── values/, values-night/     colours, Material 3 theme (light + dark), styles
```

### How the UI is wired

- Every screen is a **Fragment with its own XML layout**, accessed through **ViewBinding** (no `findViewById`).
- Each fragment observes its ViewModel's `StateFlow` and updates its views. Text fields send their changes back to the ViewModel.
- **Navigation:** `root_graph.xml` starts on a splash screen. `MainActivity` watches the login session and moves to `auth_graph` (logged out) or `main_graph` (logged in), clearing the back stack. This means logging out, or an expired session, always lands on the login screen.
- **Charts** are small custom Views drawn on a Canvas, so no chart library is needed.

## Run it

> **First time from a terminal?** The repository doesn't include the Gradle wrapper (`gradlew`, `gradlew.bat` and `gradle/wrapper/gradle-wrapper.jar`). Android Studio doesn't need it. To build from a terminal, run `gradle wrapper --gradle-version 8.11.1` once in this folder.

1. Install **Android Studio** (Ladybug 2024.2 or newer) and open this folder. Let Gradle sync; it downloads all dependencies.
2. Set your server address in `gradle.properties`:
   ```
   HEALTHTRACK_BASE_URL=http://10.0.2.2:3000/api/
   ```
   - Emulator → your PC's localhost: `http://10.0.2.2:3000/api/`
   - Real phone on the same Wi-Fi: `http://<your-PC-LAN-IP>:3000/api/`. Also add that IP to `res/xml/network_security_config.xml`.
   - Production: `https://api.yourdomain.com/api/`
3. Press **Run ▶**.

The app needs the backend to register and log in. The backend must follow **[API.md](../API.md)**: endpoints, JSON shapes, sync rules and a PostgreSQL schema.

## Before publishing

- Use an HTTPS server, and remove the cleartext `domain-config` from `network_security_config.xml`.
- Replace the launcher icon (Android Studio → New → Image Asset).
- Consider encrypting tokens with the Android Keystore, and adding a PIN/biometric app lock.
- Write a privacy policy. Health data is sensitive, and the Play Store requires a policy plus the Data safety form.
- This app is a tracking tool, not a medical device. Keep the in-app disclaimer.

## Ideas for v2

Reminders (WorkManager notifications) · Health Connect import (steps, workouts) · PDF/CSV export for your doctor · medication log · caregiver/doctor sharing.
