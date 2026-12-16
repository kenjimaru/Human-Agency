# Checkpoint `CP-008I.1` — Production Deployment (`Human Agency`, Schema 11)

**Date:** 2026-12-16  
**Branch:** `main`  
**Merged Candidate (`feat/008i1-sleep-maintenance`):** `cae9c3f89d11b23eaf5b8287ccbe2b3d1501ada3`  
**Code Commit:** `dcbe771f843b7698d4b147733430fd0c87c06bb3`  
**Target Production APK:** `app/build/outputs/apk/debug/app-debug.apk`
- Size: `33,438,916` bytes
- SHA-256: `E898B56C269644F142D724046536BC61A80070D42984EF05FC74965750403C7E`
- `aapt2 dump badging`: `package='app.personalsupervisor'`, `versionCode='5'`, `versionName='0.5.0'`, `targetSdkVersion='36'`, `application-label='Human Agency'`, `icon='res/mipmap-anydpi-v26/ic_launcher.xml'`, frozen 5 permissions (`POST_NOTIFICATIONS`, `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`, `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`), `allowBackup=false`.

---

## 1. Per-Device In-Place Upgrade & Data-Preservation Ledger

| Device | Connection / Status | `app.personalsupervisor` Before | `app.personalsupervisor` After | Launch & Sandbox Check |
|---|---|---|---|---|
| **Acer Iconia P10-11** (`adb-31100015345-B4it4H._adb-tls-connect._tcp`) | Connected, `SCREEN_STATE_ON` — **UPGRADED IN PLACE** (`adb install -r`) | `appId=10595`, `versionCode=5`, `versionName=0.5.0`, `lastUpdateTime=2026-12-16 18:02:06`, `ceDataInode=2338861`, `deDataInode=2224403` | `appId=10595`, `versionCode=5`, `versionName=0.5.0`, `lastUpdateTime=2026-12-16 23:54:26`, `ceDataInode=2338861` *(unchanged)*, `deDataInode=2224403` *(unchanged)* | Clean cold launch `Status: ok` (`3645 ms`, PID `27514`); `app.personalsupervisor.qual` (`appId=10601`, `ceDataInode=2355123`) untouched |
| **Sony Xperia XZ3 SOV39** (`QV713TCL1L`) | Connected, `SCREEN_STATE_ON`, `showing=false` — **UPGRADED IN PLACE** (`adb install -r`) | `appId=10187`, `versionCode=5`, `versionName=0.5.0`, `lastUpdateTime=2026-12-16 17:40:14`, `ceDataInode=1876518`, `deDataInode=139275` | `appId=10187`, `versionCode=5`, `versionName=0.5.0`, `lastUpdateTime=2026-12-16 23:59:47`, `ceDataInode=1876518` *(unchanged)*, `deDataInode=139275` *(unchanged)* | Clean cold launch `Status: ok` (`1614 ms`, PID `26298`); `app.personalsupervisor.qual` remains absent |

---

## 2. Retained Boundaries & Verification Summary

- **In-Place Data Preservation:** No `adb uninstall`, `pm clear`, synthetic seeding, instrumentation, DB inspection, or `force-stop` was executed against `app.personalsupervisor`. `ceDataInode` and `deDataInode` on both Acer and Sony Xperia XZ3 remained identical before and after `adb install -r`.
- **Host & QUAL Gate Evidence:**
  - `008F.3` ("Calm Precision" design system + D1.2 micro-polish): `docs/008F3_D1_GATE.md`, `docs/008F3_D1_2_GATE.md`.
  - `008H.1` (Local Snapshot Sync export/import overwrite): `docs/008H1_GATE.md`.
  - `008I.1` (Schema 10 → 11 `sleep_logs` + `MIGRATION_10_11`, Sleep Logs & Analysis, Dedicated Maintenance Tab, Sync v11): `156/156` JVM unit tests, `0` lint errors (`12` debug / `8` QUAL warnings), `SleepMigrationTest` `1/1` passed on Acer QUAL, `app.personalsupervisor.ui` `24/27` passed (`3` opt-in skipped, `0` failed) on Acer QUAL (`docs/008I1_GATE.md`).
