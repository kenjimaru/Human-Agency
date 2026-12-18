# Checkpoint `CP-008J.1` — Production Deployment (`Human Agency`, Schema 12)

**Date:** 2026-12-18  
**Branch:** `main`  
**Merged Candidate (`feat/008j1-habits-ux-simplification`):** `65a0c14d7fdc36f0c8323d57f3f117094e0c25d9`  
**Code Commit:** `3ff8f3b21878547ca784c103ce7061979b44f06a`  
**Target Production APK:** `app/build/outputs/apk/debug/app-debug.apk`
- Size: `33,438,916` bytes
- SHA-256: `856E4D88A0C0F62C4C9D512E8199A3BAFB52DE6891CF3D3C1E693C973A604543`
- `aapt2 dump badging`: `package='app.personalsupervisor'`, `versionCode='5'`, `versionName='0.5.0'`, `targetSdkVersion='36'`, `application-label='Human Agency'`, `icon='res/mipmap-anydpi-v26/ic_launcher.xml'`, frozen 5 permissions (`POST_NOTIFICATIONS`, `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`, `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`), `allowBackup=false`.

---

## 1. Per-Device In-Place Upgrade & Data-Preservation Ledger

| Device | Connection / Status | `app.personalsupervisor` Before | `app.personalsupervisor` After | Launch & Sandbox Check |
|---|---|---|---|---|
| **Acer Iconia P10-11** (`31100015345`) | Connected, `SCREEN_STATE_ON`, `showing=false` — **UPGRADED IN PLACE** (`adb install -r`) | `appId=10595`, `versionCode=5`, `versionName=0.5.0`, `lastUpdateTime=2026-12-16 23:54:26`, `ceDataInode=2338861`, `deDataInode=2224403` | `appId=10595`, `versionCode=5`, `versionName=0.5.0`, `lastUpdateTime=2026-12-18 22:38:05`, `ceDataInode=2338861` *(unchanged)*, `deDataInode=2224403` *(unchanged)* | Clean cold launch `Status: ok` (`3435 ms`, PID `14701`); `app.personalsupervisor.qual` (`appId=10601`, `ceDataInode=2355123`) untouched |
| **Sony Xperia XZ3 SOV39** (`QV713TCL1L`) | Connected, `SCREEN_STATE_ON`, `showing=false` — **UPGRADED IN PLACE** (`adb install -r`) | `appId=10187`, `versionCode=5`, `versionName=0.5.0`, `lastUpdateTime=2026-12-16 23:59:47`, `ceDataInode=1876518`, `deDataInode=139275` | `appId=10187`, `versionCode=5`, `versionName=0.5.0`, `lastUpdateTime=2026-12-18 22:38:14`, `ceDataInode=1876518` *(unchanged)*, `deDataInode=139275` *(unchanged)* | Clean cold launch `Status: ok` (`1506 ms`, PID `27439`); `app.personalsupervisor.qual` remains absent |

---

## 2. Retained Boundaries & Verification Summary

- **In-Place Data Preservation:** Strictly `adb install -r` only; no `adb uninstall`, `pm clear`, synthetic seeding, instrumentation, DB inspection, or `force-stop` was executed against `app.personalsupervisor` on either device. Both `ceDataInode` and `deDataInode` remained identical before and after upgrade on Acer and Sony Xperia XZ3.
- **Host & QUAL Gate Evidence (`docs/008J1_GATE.md`):**
  - Schema 11 → 12 (`habits`, `habit_checkins`, `MIGRATION_11_12`, exported `12.json` `54,333` bytes) + Sync Snapshot v12.
  - Dedicated 1-tap Habit Tracker (`HabitsScreen`, `TodayHabitsCard`, `AppIcons.Habits`), plain-English UI copy cleanup, and collapsible `"More tools & supervision"` (collapsed on Compact phones, expanded on tablets).
  - `161/161` JVM unit tests passed, `0` lint errors (`12` debug / `8` QUAL warnings, `1` hint each), `HabitMigrationTest` `1/1` passed on Acer QUAL, `app.personalsupervisor.ui` `24/27` passed (`3` opt-in skipped, `0` failed) on Acer QUAL.
