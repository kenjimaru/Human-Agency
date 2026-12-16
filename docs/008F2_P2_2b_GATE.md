# 008F.2 P1.3b & P2.2b Physical Qualification Closure Gate

Date 2026-12-16. Branch `polish/008f2-p1.3`.  
P1.3b fix commit: `a8dbffd807b3bc2947f613fddba2cef32c06dbb0` (parent `c89f14d8d8fd5e0172885761e01a18b192d5ee37`).  
Ratified baseline preserved: `CP-008F` (`0eccb651a5abb4865560cc088790abcf0c787548`).  
Room schema: `10` (unchanged).

## 1. Root Causes & Fixes (`a8dbffd`)

1. **`D-P22-01` (`DecisionSupportScreen.kt` + `CommandCenterTest.kt`):**
   - *Root cause:* `LaunchedEffect(todayMission?.id, todayMission?.revision, simplifyPrivacy)` overwrote `selectedTaskId` via `syncMissionDraft(...)`, clearing the task selected by `"Choose for review"` when `simplifyPrivacy` toggled ON/OFF.
   - *Fix:* Preserved `current.taskId` in `syncMissionDraft(...)` across Privacy Mode toggles and when `todayMission?.taskId` is null; added JVM regression test `CommandCenterTest#missionDraftDoesNotClearReviewSelectedTaskOnPrivacyToggle`.
2. **`D-P22-02` (`SupervisorApplication.kt` + `NavigationUiTest.kt`):**
   - *Root cause:* `NavigationUiTest#settingsSectionsAndDeliveryHistoryConfirmationPreserveState` inserted `ReminderRow` into a separate `TaskDatabase.open(context)` handle without a matching `CommitmentRow`, so `ReminderSettings` `ON_RESUME` → `ReminderCoordinator.reconcile()` → `deleteOrphans()` removed the fixture row and Room's `InvalidationTracker` did not cross-notify.
   - *Fix:* Exposed `SupervisorApplication.database` as `internal`, seeded a matching `CommitmentRow` (`CommitmentOrigin.Manual.name`) + `ReminderRow` in `supervisorApp.database`, added `waitUntil` for `"Delete notification delivery history"` `isEnabled()`, and cleaned up synthetic rows at test completion.
3. **`D-P22-03` (`NavigationUiTest.kt`):**
   - *Root cause:* On Acer Expanded, `NavigationUiTest#reviewSkipAndSystemBackReturnToTheirOrigins` called `onActivity { it.onBackPressedDispatcher.onBackPressed() }` without `composeRule.waitForIdle()`, asserting `assertIsDisplayed()` before the `AfterActionReviewScreen` → `AnalyticsScreen` transition frame settled.
   - *Fix:* Added `composeRule.waitForIdle()` and `performScrollTo().assertIsDisplayed()` after `onBackPressed()`.

## 2. Offline Host Verification & Candidate Artifact Ledger (`a8dbffd`)

| Command | Result |
| --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --offline` | Exit 0. 24 suites, **148 passed**, 0 failed, 0 errors, 0 skipped. Lint: **0 errors / 12 warnings**. |
| `.\gradlew.bat :app:assembleQual :app:assembleQualAndroidTest :app:lintQual -PtestBuildType=qual --offline` | Exit 0 (`15.407s`). Lint: **0 errors / 8 warnings**. |
| `git diff --exit-code 0eccb651a5abb4865560cc088790abcf0c787548 HEAD -- app/schemas app/build.gradle.kts` | Exit 0 (schema 10 and Gradle config frozen). |

| File under `app/build/outputs/apk/` | Bytes | SHA-256 |
| --- | ---: | --- |
| `debug/app-debug.apk` | 33,438,916 | `47E3305318282E47628E92BC04EA2FE0CAD9459A441E2EEF4D17765039E0646E` |
| `androidTest/debug/app-debug-androidTest.apk` | 3,593,166 | `9C194A569326EF38AA248BB68F01F745E4C748C437BCA3674E7C7591835A9078` |
| `qual/app-qual.apk` | 30,950,316 | `E1F18371EAE629FCD790B0D043F27EBE93017A16D61D10031A5BBBB349C88E5B` |
| `androidTest/qual/app-qual-androidTest.apk` | 3,899,530 | `5644270AC6985FFF14348C83977DF52FAF7B8F0AD2D5DC9B5737736D5946FD20` |

## 3. Targeted Physical Closure (`P2.2b`) on Xperia & Acer

| Device (Awake & Unlocked) | Suite | Discovered | Passed | Opt-in Skipped | Failed | Runner Time |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| **Sony Xperia XZ3 SOV39** | `app.personalsupervisor.ui` | 27 | **24** | 3 | **0** | `42.859s` |
| **Acer Iconia P10-11** | `app.personalsupervisor.ui` | 27 | **24** | 3 | **0** | `57.522s` |

- **Sony Dirty-Draft Privacy Re-Check:** Saved `P22b base`, typed unsaved ` draft`, enabled Privacy Mode ON → `Mission & options` displayed `"To edit private details, turn off Privacy Mode explicitly in Settings."` (`hasNotice=True`); toggled Privacy OFF and deleted `P22b base` via confirmation (`SONY_P22B_TEARDOWN_CLEAN=True`).
- **Production Isolation Proof (Before & After):**
  - **Sony Xperia XZ3:** `app.personalsupervisor` absent before and after (`Unable to find package: app.personalsupervisor`); `app.personalsupervisor.qual` (`appId=10185`, `ceDataInode=1876198`).
  - **Acer Iconia P10-11:** `app.personalsupervisor` untouched before and after (`appId=10595`, `versionCode=5`, `lastUpdateTime=2026-12-14 02:10:19`, `ceDataInode=2338861`, `deDataInode=2224403`); `app.personalsupervisor.qual` (`appId=10601`, `ceDataInode=2355123`).

## 4. Gate Disposition

**PASS** on `polish/008f2-p1.3` (`a8dbffd`). All 27-test UI suites pass with 0 failures on both Sony Xperia XZ3 SOV39 and Acer Iconia P10-11, and all 148 JVM tests pass offline. Ready for Chief Constructor review and Phase P3 (`Human Agency`) deployment authorization.
