# Update Log

All notable releases and engineering updates to **Human Agency**, listed newest first.

---

## v3.0.0 — Cockpit, Theme Pack & AI Briefings (2026-12-26)

- **Switchable Theme Pack:** Added **Midnight Glass**, **Obsidian Gold**, and **Daylight Paper** palettes with live swatch selector cards in Settings.
- **Hero Daily Pulse Ring:** Added an animated circular `0–100%` daily score gauge (`DailyPulse.kt`) inside a gradient hero card on Home, blending focus time, habits completed, and latest sleep duration.
- **On-Demand AI Briefings:** Added 1-tap **Morning Briefing** and **Evening Recap** chips on Home.
- **Past-Day Habit Editing:** Made every dot in the 7-day and 30-day habit heatmaps tappable and added a **`Past day`** date picker on each habit card to backfill or adjust historical check-ins.
- **Navigation Polish:** Restored **Maintenance (`Chores`)** as a first-class bottom-bar tab on phones (**Home · Tasks · Habits · Chores · Today**) and in the tablet side rail, with a Settings gear icon beside Sync in the Home header.

---

## v2.1.0 — UI & Navigation Overhaul (2026-12-26)

- **5-Tab Primary Navigation:** Replaced the cramped Home icon header with a Material 3 bottom navigation bar on phones and an adaptive `NavigationRail` on tablets.
- **Redesigned Home Screen:** Fixed compact-screen timer pill wrapping with a clean 2-row timer card, added a rounded pill chat composer with vector Mic and Send icons, and surfaced live sync status in the header.
- **Today Timeline Tab:** Added `TodayTimelineScreen.kt` unifying daily totals, category focus breakdown bars, finished activities (`HH:mm – HH:mm`), completed tasks, 7-day sleep average, and due maintenance.
- **Data-First Screens:** Moved bulky creation forms on **Habits**, **Maintenance**, and **Sleep** behind collapsible **`+ Add` / `+ Log`** buttons, decluttered **Task** cards, and replaced raw ISO timestamps in **Activity History** with clean clock times.
- **Cleaner Settings:** Collapsed API key and Supabase credential fields automatically once configured.

---

## v2.0.0 — AI-First Assistant, Voice & Cloud Sync (2026-12-24 – 2026-12-26)

- **AI-First Home & Hybrid Gemini Client:**
  - Added pure-HTTPS `GeminiClient.kt` and zero-dependency RS256 OAuth2 `VertexAiAuth.kt`.
  - Hybrid routing: `gemini-3.5-flash-lite` and `gemini-3.8-flash` route to **Google AI Studio (Free Tier)**; `gemini-4-hydrogen` routes to **Vertex AI (GCP credits)**.
  - Preserved `thoughtSignature` parts on tool follow-up turns and raised `maxOutputTokens` to `2048`.
- **Confirm / Cancel Safety & 16 Tools:**
  - Added mandatory preview + Confirm/Cancel gating before any AI tool modifies local data.
  - Added delete/clear tools (`delete_task`, `delete_habit`, `delete_sleep`, `delete_maintenance`, `delete_activity`, `clear_focus`), task-to-timer linking, past `start_timer` / `stop_timer` times, and `log_activity`.
- **In-App Voice Input:** Replaced the system speech popup with in-app `.m4a` audio recording (`VoiceRecorder.kt`) sent inline to Gemini.
- **Habit Strength Diagnostics:** Implemented the Lally et al. (2009) asymptotic habit-formation model with adjustable per-habit targets (`21d` / `45d` / `66d` / `90d` / `120d`), 30-day heatmap, and AI prompt awareness.
- **Task Finish Timestamps:** Surfaced saved `completedAt` timestamps (`Finished:`) on completed task cards and in AI context.
- **Persistent Chat & Local Backups:** Persisted the last 100 chat messages locally and added automatic non-synced rolling daily backups (7 snapshots) with Restore and SAF JSON Export.
- **Supabase Cloud Sync & Lifecycle Auto-Sync:**
  - Added plain-HTTPS Supabase Auth + PostgREST full-snapshot sync with empty-device overwrite protection and per-device max merge for monthly AI token usage.
  - Added UTF-8 BOM-safe config JSON import/export (`ConfigTransfer.kt`).
  - Wired automatic lifecycle sync on app open (`onStart`), every 5 minutes in foreground, and on close (`onStop`) backed by `WorkManager` (`SupabaseSyncWorker.kt`).
  - Added `History` shortcut on Home and unified in-app Android back-gesture handling across all sub-routes.

---

## v1.0.0 — Offline-First Foundation (Prototype Era, Schemas 1–12)

The initial offline-first Android foundation established prior to the 2.0 AI-first transition:

- **Core Persistence (Room Schemas 1–12):** Offline SQLite storage with exported schemas, transactional migrations, backup exclusions (`allowBackup=false`), and FR-10 local JSON export.
- **Tasks & Activity Tracking:** Local task lifecycle, deadlines, priorities, live timers, manual activity records, overlap detection, editable categories, and activity history.
- **Planning, Recovery & Strategic Missions:** Deterministic daily planning with protected periods, recovery strategies, strategic objectives, daily missions, and recurring maintenance rules/occurrences.
- **Accountability & Analytics:** Commitments, progress checkpoints/reports, opt-in local notifications with quiet hours and frequency limits, behavioral evidence views, and after-action reviews.
- **Sleep & Habits:** Dedicated `sleep_logs`, `habits`, and `habit_checkins` Room tables with deterministic averages and 1-tap check-ins.
- **Adaptive Material 3 UI:** Compact, medium, and expanded layouts verified on physical phones and tablets.
