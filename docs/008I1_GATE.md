# Development Order 008I.1 Gate Report

**Date:** 2026-12-16  
**Branch:** `feat/008i1-sleep-maintenance`  
**Starting Baseline (`feat/008h1-local-sync` HEAD):** `7d5a376210bdecb1fbd38e28fc0472821b6b900f`  
**Implementation Commit:** `dcbe771f843b7698d4b147733430fd0c87c06bb3`

---

## 1. Implementation Summary (008I.1-1 through 008I.1-4)

- **008I.1-1 (Schema 10 -> 11 & Sync Snapshot v11):**
  - Added `SleepLogEntity` (`sleep_logs` table with `localDate` index), `SleepLogDao`, `SleepRepository` (`SleepStorage.kt`), `MIGRATION_10_11` in `TaskDatabase.kt`, and exported `app/schemas/app.personalsupervisor.data.TaskDatabase/11.json` (`50,665` bytes).
  - Updated `SyncSnapshotCodec.kt` (`SYNC_SNAPSHOT_SCHEMA_VERSION = 11`, added `"sleep_logs"` to `SYNC_SNAPSHOT_TABLES` / `SYNC_CLEAR_TABLES`) and `SyncSnapshotTest.kt` (round-trip with `sleep_logs` + rejecting `schemaVersion` `10` and `12`).
- **008I.1-2 (`SleepAnalytics.kt`, `SleepScreen.kt`):**
  - Implemented `SleepLog`, `validateSleepTimestamps`, `resolveOvernightSleepWindow`, `computeSleepAnalysis` (7/14-day average duration, average sleep-onset latency, circular/overnight-safe average bedtime & wake-up time, schedule spread, and logged nights count), and `SleepScreen` (quick log form, 7/14-day analysis `SurfaceCard`, recent sleep history with edit & delete confirmation), accessible from Command Center (`"Sleep logs"`).
- **008I.1-3 (`AppIcons.kt`, `MaintenanceScreen.kt`, `SupervisorApp.kt`, `AdaptiveCommandCenter.kt`):**
  - Added `AppIcons.Maintenance` vector icon and promoted `AppDestination.Maintenance` into `PrimaryNavigation` (`NavigationBar` + `NavigationRail`), wiring Command Center's `"Protect and maintain"` → `"Review maintenance"` directly to it.
  - Implemented `MaintenanceScreen.kt` on top of `OperationalViewModel` (`RecurrenceRule` / `RecurrenceOccurrence`) with Quick Add (title, Daily/Weekly/Biweekly/Monthly cadence, optional notes), **Due / Overdue** queue with 1-tap **Mark done** (plus Defer / Skip), and **Upcoming & Completed** list with delete confirmation.
- **008I.1-4 (`SleepAnalyticsTest.kt`, `SleepMigrationTest.kt`):**
  - Added `SleepAnalyticsTest.kt` (4 JVM tests: overnight wrap-around `23:30` -> `00:10` -> `07:20`, 7-day averages & partial/empty weeks, invalid ordering rejection).
  - Added `SleepMigrationTest.kt` (androidTest: seeds all schema-10 tables from exported `10.json`, runs `MIGRATION_10_11`, verifies existing `tasks` row survives intact and `sleep_logs` inserts/reads cleanly).

---

## 2. Offline Host Verification (`dcbe771f843b7698d4b147733430fd0c87c06bb3`)

- **Frozen Build & Manifest Check vs `CP-008F` (`0eccb651a5abb4865560cc088790abcf0c787548`):**
  - `app/build.gradle.kts`: zero diff (`git diff --exit-code 0eccb651a5abb4865560cc088790abcf0c787548 HEAD -- app/build.gradle.kts` -> exit `0`).
  - `AndroidManifest.xml`: zero new permissions or drift (only P1.3 `android:icon`/`android:roundIcon` from `CP-008F.2`, zero diff vs `7d5a3762`).
- **Debug Build, Unit Tests & Lint:**
  - `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --offline` -> exit `0` (`BUILD SUCCESSFUL`).
  - JVM Unit Tests (`:app:testDebugUnitTest`): **156 passed, 0 failed, 0 errors, 0 skipped**.
  - Debug Lint (`app/build/reports/lint-results-debug.html`): **0 errors, 12 warnings, 1 hint**.
- **QUAL Build & Lint:**
  - `.\gradlew.bat :app:assembleQual :app:assembleQualAndroidTest :app:lintQual -PtestBuildType=qual --offline` -> exit `0` (`BUILD SUCCESSFUL`).
  - QUAL Lint (`app/build/reports/lint-results-qual.html`): **0 errors, 8 warnings, 1 hint**.
- **Built APK Ledger:**
  - `app/build/outputs/apk/debug/app-debug.apk`: `33,438,916` bytes, SHA-256 `E898B56C269644F142D724046536BC61A80070D42984EF05FC74965750403C7E`
  - `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`: `3,598,847` bytes, SHA-256 `B1F54EE1D91244AA6EC17254AA0036EA5F73A76D1B3A3C33B5E48409D92D5B44`
  - `app/build/outputs/apk/qual/app-qual.apk`: `31,157,640` bytes, SHA-256 `137F30AD345F143B08FF87A282E9F4EBE62ADFAEF0F640324D2396F7F10EF115`
  - `app/build/outputs/apk/androidTest/qual/app-qual-androidTest.apk`: `3,905,207` bytes, SHA-256 `FA2FE4645FB07B0797EE3C731B47FF6B83A62B2402CE3C8F7C046C2CD864656D`

---

## 3. Acer Iconia P10-11 QUAL Regression & Production Isolation

- **Target Device:** Acer Iconia P10-11 (`adb-31100015345-B4it4H._adb-tls-connect._tcp`, `SCREEN_STATE_ON`)
- **Hands-Off Compliance:** Sony Xperia XZ3 (`QV713TCL1L`) and production `app.personalsupervisor` on Acer were not touched by any write/install/clear/test command.
- **Production `app.personalsupervisor` Metadata (Before & After Identical):**
  - `appId=10595`, `versionCode=5`, `versionName=0.5.0`, `lastUpdateTime=2026-12-16 18:02:06`, `ceDataInode=2338861`
- **`SleepMigrationTest` on `app.personalsupervisor.qual`:**
  - Command: `adb -s adb-31100015345-B4it4H._adb-tls-connect._tcp shell am instrument -w -r -e class app.personalsupervisor.data.SleepMigrationTest app.personalsupervisor.qual.test/androidx.test.runner.AndroidJUnitRunner`
  - Result: **1 discovered — 1 passed, 0 failed** (`OK (1 test)`, `0.831s`).
- **`app.personalsupervisor.ui` Suite on `app.personalsupervisor.qual`:**
  - Command: `adb -s adb-31100015345-B4it4H._adb-tls-connect._tcp shell am instrument -w -r -e package app.personalsupervisor.ui app.personalsupervisor.qual.test/androidx.test.runner.AndroidJUnitRunner`
  - Result: **27 discovered — 24 passed, 3 opt-in skipped, 0 failed** (`OK (27 tests)`, `66.386s` runner time, `68.77s` wall duration).
