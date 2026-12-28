# Human Agency

**Offline-first Android productivity monitor and personal AI cockpit.**  
Built with Kotlin, Jetpack Compose, Material 3, and Room SQLite (schema 12) — with optional Gemini AI assistance and cross-device Supabase sync.

**Current release:** `v3.0.0` (`minSdk 31` / Android 12+, `targetSdk 36`, `182/182` JVM unit tests passing)

---

## Key Features

### AI-First Home & Voice Cockpit
- **Hybrid Gemini Routing:** Automatically routes `gemini-3.5-flash-lite` and `gemini-3.8-flash` to **Google AI Studio (Free Tier)** and `gemini-4-hydrogen` to **Vertex AI (Google Cloud OAuth2)** using pure-Kotlin RS256 JWT signing with zero external SDK dependencies.
- **Explicit Confirm / Cancel Gate:** Every AI write or delete tool call pauses for owner confirmation with a clear preview (destructive actions highlighted in error colors). Canceling writes nothing and spends zero extra tokens.
- **16 Natural-Language Tools:** Start/stop timers (including past `start_hhmm` / `end_hhmm` and automatic open-task linking), log past activities, manage focus/missions, create/complete/delete tasks, toggle/add/delete habits, log/delete sleep, and manage recurring maintenance.
- **In-App Voice Input:** Compact 16 kHz / 32 kbps AAC recording sent inline to Gemini — no system speech popup.
- **On-Demand AI Briefings:** One-tap **Morning Briefing** and **Evening Recap** chips synthesized from your real sleep, habits, tasks, and focus logs.
- **Local-Only Chat Persistence & Backups:** Saves the last 100 chat messages locally plus 7 rolling daily backup files (`chat-log-YYYY-MM-DD.json`) with one-tap restore and JSON export. Never synced to the cloud.

### Daily Monitoring & Tracking
- **Hero Daily Pulse Ring:** Animated circular gauge on Home (`0–100%`) blending today's focus time, habits completed, and latest sleep duration.
- **Today Timeline:** Unified view combining daily metrics, category focus breakdown bars, finished activities (`HH:mm – HH:mm`), completed tasks with **`Finished:`** timestamps, 7-day sleep average, and due chores.
- **Science-Backed Habit Tracker:** Asymptotic strength curve inspired by Lally et al. (2009) with adjustable formation targets (`21d` / `45d` / `66d` / `90d` / `120d`), gentle single-miss decay, 30-day consistency, clickable 7-day and 30-day heatmaps, and a **`Past day`** date picker for backfilling history.
- **Tasks, Maintenance & Sleep:** Data-first layouts with collapsible `+ Add` / `+ Log` forms, task completion timestamps, recurring chores, and overnight sleep duration/latency analysis.

### Design & Cross-Device Sync
- **Switchable Theme Pack:** Choose between **Midnight Glass** (obsidian & electric mint), **Obsidian Gold** (warm charcoal & champagne gold), and **Daylight Paper** (warm alabaster & forest emerald) in Settings.
- **Adaptive Navigation:** 5-tab bottom bar on phones (**Home · Tasks · Habits · Chores · Today**) with Settings & Sync in the Home header; 6-tab `NavigationRail` on tablets.
- **Offline-First + Optional Supabase Sync:** Full-snapshot sync across devices via plain HTTPS (Supabase Auth + PostgREST) with empty-device overwrite protection, cross-device monthly AI usage merging, and automatic lifecycle sync (on open, every 5 minutes while active, and on close via `WorkManager`).
- **Privacy by Design:** No mandatory Google Play Services, no telemetry, `allowBackup=false`, Privacy Mode redaction, and local JSON export.

---

## Build & Test

Requires **JDK 17** and **Android SDK Platform 36** (`ANDROID_HOME` set or `sdk.dir` in untracked `local.properties`).

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

- Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`
- Optional config template: [docs/human-agency-config.example.json](docs/human-agency-config.example.json) (import via **Settings → Import config JSON**)
- Optional Supabase table schema: [docs/supabase_setup.sql](docs/supabase_setup.sql)

---

## Update Log Highlights

- **`v3.0.0`** — Switchable Theme Pack (`Midnight Glass`, `Obsidian Gold`, `Daylight Paper`), Hero Daily Pulse Ring, on-demand AI Morning Briefing & Evening Recap, past-day habit check-in editing, and Maintenance (`Chores`) tab in primary navigation.
- **`v2.1.0`** — 5-tab bottom navigation / tablet side rail, redesigned Home timer card & rounded pill chat composer, new **Today** timeline tab, data-first Habits/Maintenance/Sleep/Tasks screens, clean `HH:mm` Activity History, and collapsible Settings credentials.
- **`v2.0.0`** — AI-first architecture, hybrid Gemini AI Studio + Vertex AI OAuth2 client, in-app voice recording, Confirm/Cancel tool gating, 66-day habit strength diagnostics, persistent local chat + 7-day rolling backups, task finish timestamps, and Supabase lifecycle auto-sync.
- **`v1.0.0`** — Offline-first Android foundation (Room schema 1–12, tasks, live timers, daily plans, recovery, accountability analytics, sleep logs, habits, and adaptive layouts).

See the full history in [CHANGELOG.md](CHANGELOG.md) and upcoming plans in [docs/ROADMAP.md](docs/ROADMAP.md).

---

## Project Documentation

- [Update Log](CHANGELOG.md)
- [Roadmap](docs/ROADMAP.md)
- [Architecture](docs/ARCHITECTURE.md) and [Architectural Decisions](docs/DECISIONS.md)
- [Owner Operating Guide](docs/OWNER_OPERATING_GUIDE.md)
- [Config Template](docs/human-agency-config.example.json) and [Supabase Setup SQL](docs/supabase_setup.sql)
