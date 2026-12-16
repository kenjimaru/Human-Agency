# CP-008F.2 — Universal Production Deployment Checkpoint (`Human Agency`)

**Date:** 2026-12-16  
**Branch:** `main` (fast-forward merged `ffc0f0cd623f8df1e1abb5d2aa48647acd4ffcbe`)  
**Qualified Application Code Commit:** `a8dbffd807b3bc2947f613fddba2cef32c06dbb0`  
**Prior Ratified Baseline Preserved:** `CP-008F` (`0eccb651a5abb4865560cc088790abcf0c787548`)  
**Room Schema:** `10` (unchanged, identity hash `148aa18229474049dc51bab6e328529e`)

---

## 1. Deployed Artifact & `aapt2` Identity

- **Artifact:** `app/build/outputs/apk/debug/app-debug.apk`
- **Bytes:** `33,438,916`
- **SHA-256:** `47E3305318282E47628E92BC04EA2FE0CAD9459A441E2EEF4D17765039E0646E`
- **`aapt2 dump badging` Identity:**
  - Package: `app.personalsupervisor`
  - Version: `0.5.0` (`versionCode 5`)
  - SDKs: `minSdkVersion 31`, `targetSdkVersion 36`, `compileSdkVersion 36`
  - Label: **`Human Agency`** (`icon='res/mipmap-anydpi-v26/ic_launcher.xml'`)
  - Backup: `allowBackup=false` (`@xml/data_extraction_rules`)
  - Permissions: `POST_NOTIFICATIONS`, `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`, `app.personalsupervisor.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (no `INTERNET`)
- **Accepted Option 1 Signing Trade-Off:** Deployed debug-signed sideload (`pkgFlags=[ DEBUGGABLE HAS_CODE ALLOW_CLEAR_USER_DATA ]`) per Owner authorization; release keystore signing remains deferred until a dedicated signing configuration is supplied.

---

## 2. Post-Deployment Device Ledger (Now Strictly Hands-Off)

| Device & Role | Production (`app.personalsupervisor`) | QUAL Sandbox (`app.personalsupervisor.qual`) | Clean Launch Verification |
| --- | --- | --- | --- |
| **Sony Xperia XZ3 SOV39** *(Primary pocket operational device)* | Installed (`appId=10187`, `versionCode=5`, `versionName=0.5.0`, `minSdk=31`, `targetSdk=36`, `lastUpdateTime=2026-12-16 17:40:14`, `ceDataInode=1876518`, `deDataInode=139275`) | **Removed** (`app.personalsupervisor.qual` & `.qual.test` uninstalled; `Unable to find package` verified) | Single clean cold launch (`COLD`, `TotalTime: 1495 ms`); Home rendered `Command Center`, `No daily mission selected`, `No active timer` |
| **Acer Iconia P10-11** *(Expanded strategic command station)* | Upgraded **in-place (`-r`)** (`appId=10595`, `versionCode=5`, `versionName=0.5.0`, `minSdk=31`, `targetSdk=36`, `lastUpdateTime=2026-12-16 18:02:06`, `ceDataInode=2338861`, `deDataInode=2224403`) | **Retained untouched** (`appId=10601`, `lastUpdateTime=2026-12-16 02:31:33`, `ceDataInode=2355123`) | Single clean cold launch (`COLD`, `TotalTime: 3067 ms`); Expanded 3-column layout rendered (`Command Center`, `Schedule`, `Resources`) |

---

## 3. Explicit Retained Boundaries

- **Accessibility & Runtime:** TalkBack spoken traversal remains `PARTIAL` (Compose semantics verified; live speech not audited). Granted screen-off notifications remain opt-in/unverified. Sustained Acer keep-awake and unplugged multi-hour battery drain remain unmeasured.
- **Device Scope:** Nokia 6.1 Plus remains deferred; OPPO Reno2 F is non-gating; Samsung Galaxy A33 is out of scope.
- **Data Independence & Field Evaluation:** Sony Xperia XZ3 and Acer Iconia P10-11 hold independent local Room schema-10 databases until Order `008H.1` one-way sync. Voluntary `008G` behavioral field evaluation status is **`NOT STARTED / NOT ASSESSED`**.
- **Production Isolation:** Both `app.personalsupervisor` installations are now strictly hands-off (no further instrumentation, synthetic seeding, DB inspection, `pm clear`, or `force-stop` testing).
