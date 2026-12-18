# Development Order 008J.1 Gate Report

**Date:** 2026-12-18  
**Branch:** `feat/008j1-habits-ux-simplification`  
**Starting Baseline (`main` / `CP-008I.1`):** `e974285061f5a0a4028dbdb9281adf64c072365b`  
**Implementation Commit:** `3ff8f3b21878547ca784c103ce7061979b44f06a`

---

## 1. Implementation Summary (008J.1-1 through 008J.1-4)

- **008J.1-1 (Room Schema 11 -> 12 & Sync Snapshot v12):**
  - Added `HabitEntity` (`habits`), `HabitCheckInEntity` (`habit_checkins`, FK `habitId -> habits.id ON DELETE CASCADE`, unique composite index `(habitId, localDate)`), `HabitDao`, `HabitRepository` (`HabitStorage.kt`), `MIGRATION_11_12` in `TaskDatabase.kt`, and exported `app/schemas/app.personalsupervisor.data.TaskDatabase/12.json` (`54,333` bytes).
  - Updated `SyncSnapshotCodec.kt` (`SYNC_SNAPSHOT_SCHEMA_VERSION = 12`, added `"habits"` before `"habit_checkins"` in `SYNC_SNAPSHOT_TABLES` so `SYNC_CLEAR_TABLES` clears child rows first) and `SyncSnapshotTest.kt` (round-trip with `habits` + `habit_checkins`, rejecting `schemaVersion` `11` and `13`).
- **008J.1-2 (`HabitTracker.kt`, `HabitsScreen.kt`, `AppIcons.kt`, `SupervisorApp.kt`):**
  - Implemented pure-Kotlin `computeHabitProgress` (7-day dot grid, ISO-week completion count `X / target`, factual consecutive streak) and `validateHabitInput`.
  - Added `AppIcons.Habits`, `HabitsViewModel`, `HabitsScreen` (quick add/edit Daily or `1..6 / week`, 1-tap toggle, 7-day dot grid, weekly progress & streak, archive/restore, confirmed delete, Privacy Mode redaction), and wired `Habits` into the 5-item `PrimaryNavigation` (`Command Center`, `Daily Plan`, `Tasks`, `Habits`, `Settings`), keeping `Maintenance` and `Activity history` 1 tap away in Command Center quick links.
- **008J.1-3 (`AdaptiveCommandCenter.kt`, copy cleanup):**
  - Surfaced `TodayHabitsCard` (1-tap check-in + `Open habits` link) directly on Command Center beneath `Today's Focus` and `Timer`, with quick links (`Sleep logs`, `Maintenance`, `Activity history`, `Daily plan`, `After-action review`).
  - Wrapped secondary context/supervision panels (`Resources`, `What changed`, `Protect and maintain`, `Accountability`, `Supervision`) inside a collapsible **`More tools & supervision`** section (collapsed by default on Compact phone layouts, expanded by default on Medium/Expanded tablets so existing UI tests stay green).
  - Cleaned non-test-locked jargon copy in `AfterActionReviewScreen.kt`, `DecisionSupportScreen.kt`, `SupervisionPanel.kt`, `AdaptiveCommandCenter.kt`, and updated Settings display strings to `Room schema 12`.
- **008J.1-4 (`HabitTrackerTest.kt`, `HabitMigrationTest.kt`):**
  - Added `HabitTrackerTest.kt` (5 JVM tests: duplicate check-in idempotency, 7-day dot grid & weekly count, streak gaps, blank title and out-of-range target validation).
  - Added `HabitMigrationTest.kt` (androidTest: seeds schema 11 from exported `11.json` with existing `tasks` and `sleep_logs` rows, runs `MIGRATION_11_12`, confirms survival and verifies `HabitRepository.toggleCheckIn` idempotency).

---

## 2. Offline Host Verification (`3ff8f3b21878547ca784c103ce7061979b44f06a`)

- **Frozen Build & Manifest Check vs `CP-008I.1` (`e974285061f5a0a4028dbdb9281adf64c072365b`):**
  - `git diff --exit-code e974285061f5a0a4028dbdb9281adf64c072365b HEAD -- app/build.gradle.kts app/src/main/AndroidManifest.xml` -> exit `0` (zero drift).
- **Debug Build, Unit Tests & Lint:**
  - `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --offline` -> exit `0` (`BUILD SUCCESSFUL`).
  - JVM Unit Tests (`:app:testDebugUnitTest`): **161 passed, 0 failed, 0 errors, 0 skipped**.
  - Debug Lint (`app/build/reports/lint-results-debug.html`): **0 errors, 12 warnings, 1 hint**.
- **QUAL Build & Lint:**
  - `.\gradlew.bat :app:assembleQual :app:assembleQualAndroidTest :app:lintQual -PtestBuildType=qual --offline` -> exit `0` (`BUILD SUCCESSFUL`).
  - QUAL Lint (`app/build/reports/lint-results-qual.html`): **0 errors, 8 warnings, 1 hint**.
- **Built APK Ledger:**
  - `app/build/outputs/apk/debug/app-debug.apk`: `33,438,916` bytes, SHA-256 `856E4D88A0C0F62C4C9D512E8199A3BAFB52DE6891CF3D3C1E693C973A604543`
  - `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`: `3,606,796` bytes, SHA-256 `B1E4B5CBBF38F46B1AFC75577CE1B40576EBE5EE205F5B3A754EC98855466D2E`
  - `app/build/outputs/apk/qual/app-qual.apk`: `31,282,872` bytes, SHA-256 `260AB054771E12ED7722F7C4D03CB15304FE216B34DD0F46E0A4229C6FB8CB9B`
  - `app/build/outputs/apk/androidTest/qual/app-qual-androidTest.apk`: `3,913,156` bytes, SHA-256 `11B29C54E4311F54FDA75EAF6130DADE573B0636CC4922216541443E827A2FB5`

---

## 3. Acer Iconia P10-11 QUAL Regression & Production Isolation

- **Target Device:** Acer Iconia P10-11 (`31100015345`, `SCREEN_STATE_ON`, `showing=false`, `mIsShowing=false`)
- **Hands-Off Compliance:** Sony Xperia XZ3 (`QV713TCL1L`) and production `app.personalsupervisor` on Acer were not touched by any write/install/clear/test command.
- **Production `app.personalsupervisor` Metadata (Before & After Identical):**
  - `appId=10595`, `versionCode=5`, `versionName=0.5.0`, `lastUpdateTime=2026-12-16 23:54:26`, `ceDataInode=2338861`, `deDataInode=2224403`
- **`HabitMigrationTest` on `app.personalsupervisor.qual`:**
  - Command: `adb -s 31100015345 shell am instrument -w -r -e class app.personalsupervisor.data.HabitMigrationTest app.personalsupervisor.qual.test/androidx.test.runner.AndroidJUnitRunner`
  - Result: **1 discovered — 1 passed, 0 failed** (`OK (1 test)`, `0.938s`).
- **`app.personalsupervisor.ui` Suite on `app.personalsupervisor.qual`:**
  - Command: `adb -s 31100015345 shell am instrument -w -r -e package app.personalsupervisor.ui app.personalsupervisor.qual.test/androidx.test.runner.AndroidJUnitRunner`
  - Result: **27 discovered — 24 passed, 3 opt-in skipped, 0 failed** (`OK (27 tests)`, `65.556s` runner time, `67.72s` wall duration).
