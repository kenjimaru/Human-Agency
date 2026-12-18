# Build and test log

## Development Order 001 — 2026-12-12

The workspace was empty and outside an existing Git repository. The development order was the only supplied specification. Initialized a local Git repository on `main`.

| Component | Observed result |
| --- | --- |
| Workstation | MSI Thin 15 B12UCX, Windows 11 build 26200 |
| Java | Eclipse Temurin 17.0.20.1 |
| Android SDK | `ANDROID_HOME` configured. Platforms 35 and 36 and Build Tools 35.0.0 installed. |
| Gradle | Local 8.13 distribution available. Generated the project Wrapper and pinned the published ZIP checksum. |
| Build stack | AGP 8.11.1, Kotlin and Compose compiler plugin 2.2.0, Compose BOM 2025.07.00, Activity Compose 1.10.1, Lifecycle 2.9.2, coroutines 1.10.2 and JUnit 4.13.2 |
| Git | 2.47.1.windows.1 |
| ADB | 1.0.41, Platform Tools 37.0.0-14910828. Two physical devices across three transports. |
| Emulator | WHPX acceleration usable. API 36 profile initially lacked its system image. |

`gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` succeeded. The JVM suite ran one test, `DashboardViewModelTest.dashboardStartsReady`, with zero failures, errors or skips. Lint reported zero errors and eleven warnings covering available dependency or plugin upgrades, data extraction rules and a launcher icon. Gradle also reported an SDK metadata version mismatch and packaged the AndroidX Graphics Path native library with its symbols intact.

The first offline run reached packaging but lint needed uncached AndroidX Core 1.13.0 artifacts for the Android-test model. A network-enabled rerun resolved those artifacts and completed all three tasks. A subsequent offline rerun also succeeded.

The APK is at `app/build/outputs/apk/debug/app-debug.apk` (24,154,662 bytes). SHA-256 is `4ebdb7eabd2df4701b93f83f4f6392e9a30ab93520f3eecfdf703e524c6bcd37`. Build Tools verified the APK Signature Scheme v2 signature. APK metadata confirmed application ID `app.personalsupervisor`, version 0.1.0, minimum API 31 and target and compile API 36. It requests the AndroidX-generated app-private receiver permission and no network or user-facing runtime permissions.

See [device matrix](DEVICE_MATRIX.md) for physical-device coverage. The hardware checks used read-only ADB inventory.

## Emulator smoke test

The existing emulator profile referenced a missing system image. The SDK Manager transfer stalled, so the official API 36 AOSP x86_64 revision 2 archive was downloaded directly and verified against its SDK repository checksum. Used that image in a fresh temporary AVD with a 2560 × 1600 display.

ADB installed the debug APK successfully. The emulator initially showed a System UI unresponsive dialog after its first boot. After System UI recovered, ADB confirmed no active default network and cold-launched the app. Activity Manager reported `Status: ok` and `LaunchState: COLD`. The app-owned UI hierarchy contained “Personal AI Supervisor,” “Dashboard,” “Dashboard ready,” and the offline startup message. No physical device was modified during testing.

## Development Order 002 — T1

Started from a clean `d14e14e` on `main`. Retained JDK 17, Gradle 8.13, AGP 8.11.1, Kotlin 2.2.0 and SDK 31/36/36. Added Room 2.7.2, KSP 2.2.0-2.0.2 and AndroidX test runner 1.6.2. Room exported schema v1 under `app/schemas/`.

The first compile collided with another Gradle invocation writing the same output directory. Running the build as a single Gradle invocation completed successfully. The final `gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest --offline` run succeeded. JVM tests passed 4 of 4. Lint reported zero errors and 15 warnings covering dependency upgrades and the launcher icon. The T0 data-extraction warning is resolved.

The debug APK is `app/build/outputs/apk/debug/app-debug.apk` (25,438,158 bytes). SHA-256 is `8a6d3711fefc9a353d6ab0d9526c1d57c85d464d15ff22431f30e165578ddae1`. Build Tools verified the APK Signature Scheme v2 signature. The APK requests only the AndroidX-generated app-private receiver permission.

AndroidJUnitRunner passed 4 of 4 on the API 36 AOSP emulator with no active default network. The suite exercised Room create/read/edit, status changes, deletion, a file-backed database close/reopen, and the installed backup flag and XML policy. No real backup or OEM transfer was performed.

An ADB UI harness verified offline creation, a zero-minute estimate, dashboard updates, force-stop and relaunch with the saved task intact, editing, date and time selection, deadline preservation on deferral, completion, status filtering, sort selection, confirmed deletion and portrait input validation. The emulator initially displayed a System UI unresponsive dialog. The smoke check passed after System UI recovered.

The final APK passed the instrumentation rerun and an offline portrait UI smoke check covering task creation, a nonzero importance value preserved across force-stop and relaunch, and task cancellation.

## Development Order 003 — Platform qualification

Qualification started from accepted commit `e515cb8f829131ce3edcea74674933760e1b2961`. Rebuilt T0 from `d14e14e` in a temporary directory for in-place APK upgrades. The API 31 AOSP x86_64 revision 5 image was checked against the SDK repository digest `58bff3cb182c79bbfe3980fe77b87b51b9f7ad71`. Tests used synthetic task data.

The offline Gradle build assembled both APKs, ran five JVM tests and produced a lint report with zero errors and 15 warnings. AndroidJUnitRunner passed five tests on each of API 31 AOSP, API 36 AOSP, OPPO API 36 and Acer API 35. The added instrumentation asserts SQLite `PRAGMA quick_check` after 250 writes, measures warm repository reads and verifies the installed app lacks INTERNET permission. The JVM suite covers local day boundaries and the Prague daylight-saving gap and overlap.

Two reliability changes were made. A rejected daylight-saving gap now disables Save until the deadline selection is corrected or explicitly cleared. A save request from an editor that has already closed is ignored, complementing the existing in-flight write guard. SQLite schema and app version remain at 1 and 0.2.0, respectively. Completed records survive force-stop. An unsubmitted draft is retained during a configuration change but is ephemeral after a full force-stop.

The v2 signature verified. The debug APK is `app/build/outputs/apk/debug/app-debug.apk` (25,438,158 bytes), SHA-256 `a936951c57d1274ffd98796205c73d8b88d1872103e2536ec8178d58446abcec`.

### Performance baseline

Cold startup is Activity Manager `am start -W` TotalTime after each force-stop. Memory is total process PSS from a `dumpsys meminfo` snapshot after the last launch. The repository measurement is the median of 15 warm observations of 250 task rows, including dispatch and mapping. Emulator and device runs overlapped on the host. Use these as debug-build reference measurements.

| Environment | Cold startup samples (ms) | PSS (KiB) | 250-row read median (ms) |
| --- | --- | --- | --- |
| API 31 emulator | 1,328 / 3,364 / 2,203 | 59,778 | 12.83 |
| API 36 emulator | 2,384 / 3,041 / 2,366 | 64,660 | 13.02 |
| OPPO Reno2 F | 1,156 / 1,260 / 1,159 | 74,249 | 121.26 |
| Acer Iconia P10-11 | 2,006 / 1,669 / 1,658 | 96,737 | 62.22 |

The UI harness verifies the expected list response through accessibility snapshots. Frame timing and input-to-render latency lack a standalone measurement.

### Lint and privacy

| Warning sites | Count | Classification |
| --- | --- | --- |
| Android Gradle Plugin and Gradle wrapper | 2 | Compatibility |
| Room plugin, runtime and compiler | 3 | Maintainability |
| Compose BOM, Activity Compose, Lifecycle ViewModel Compose, Lifecycle Runtime Compose | 4 | Maintainability |
| AndroidX Test Runner and AndroidX JUnit | 2 | Maintainability |
| Kotlin Android plugin, Kotlin Compose plugin and coroutines | 3 | Maintainability |
| Missing explicit launcher icon | 1 | Cosmetic |

The 14 version findings report newer releases. The tested SDK and toolchain combination is retained. The reported warnings identified no actionable security, privacy or functional reliability finding.

The built APK requests only the AndroidX app-scoped receiver permission. The installed backup flag and database exclusions for cloud backup and device transfer passed on all four tested environments. Application source and dependencies showed no telemetry integration. Offline smoke tests verified the disconnected workflow. Real cloud restore, OEM device transfer and network packet capture were outside the measured coverage.

The qualification harness is `tools/qualify_android.py`. For a disposable AVD, run `python tools/qualify_android.py <emulator-serial> <t0-apk> <app-apk> <android-test-apk>`. It sets the test emulator offline, installs and upgrades the app, runs the test APK, and exercises the UI. The `--installed-physical` mode runs the UI portion on an unlocked, offline test install after the separate install and instrumentation steps. It uses synthetic data and leaves the device's network and security settings to the operator.

The UI qualification covered offline cold launch, create and edit, the native keyboard and date/time pickers, all five lifecycle states, deadline retention on deferral, importance and zero minutes, status filtering and sort selection, dashboard counts, cancelled and confirmed deletion, rapid repeat Save, force-stop persistence, overflow rejection and Back. The emulator checks also retained an open draft across a landscape-to-portrait configuration change. T0 contained no Room database, so its upgrade checked installation continuity and first schema creation.

Both physical devices passed the portrait workflow and a landscape dashboard and editor smoke check. The original rotation settings were restored and the test APKs removed. The qualified app remains installed with the synthetic tasks deleted. The OPPO harness resumed after an edit assertion assumed a specific cursor location. The saved edit was present, and the remaining workflow passed.

## Development Order 004 — Activity tracking and time accounting

Built version 0.3.0 from accepted baseline `a6751818f2e0e478f45b389a50572bb8e75b60bc`. The Room auto-migration from 1 to 2 adds the activity and category label tables. Both schema exports are versioned.

`gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest --offline` passed. The JVM suite passed 8 tests. The instrumentation suite passed 10 tests each on API 31 and API 36 AOSP, OPPO API 36 and Acer API 35. The migration test starts with a version 1 database populated from the exported schema and preserves the synthetic task. Separate disconnected UI runs on both emulators installed the accepted APK, created a synthetic task, upgraded in place, started a linked timer, force-stopped and relaunched the app, and verified the saved measured timer and the manual entry in history.

The release candidate debug APK is `app/build/outputs/apk/debug/app-debug.apk` (25,671,186 bytes), SHA-256 `5d4cbf1b659b738a96bc76caf3a7bac54515d5f4755ab1aeb146301cdb6eb769`. APK signature verification passed. Lint recorded 0 errors and the same 15 warnings. The APK requests only the AndroidX private receiver permission. Instrumentation verified the existing database backup exclusions and absence of Internet, microphone, usage access and exact alarm permissions. The installation ID is stored in the no-backup directory.

The offline OPPO and Acer post-upgrade cold launches were 1,212 ms and 2,074 ms respectively in individual Activity Manager samples. The existing warm 250-row task query benchmark measured medians of 6.03 ms on API 31, 13.78 ms on API 36, 107.90 ms on OPPO and 59.28 ms on Acer. These are debug-build observations. Activity-specific large-history performance and production build latency remain unmeasured.

A real API 31 emulator reboot preserved the active timer and marked both the reconstructed timer and saved record uncertain. Both physical devices passed same-boot timer creation, force-stop recovery, measured history and synthetic record cleanup. The Acer also displayed its activity controls in a 2000 × 1200 landscape window. The test APKs were removed from the physical devices.

## Development Order 005 — Daily planning

Built version 0.4.0 from accepted baseline `6f9ed4f1917dc4f3d5036d92932f89926e70e782`. The offline Gradle assemble, JVM test, Android test APK assemble and lint command passed. The JVM suite passed 15 tests, including seven planner scenarios. Lint reported 0 errors and the same 15 warnings.

The final debug APK is `app/build/outputs/apk/debug/app-debug.apk` (26,281,822 bytes), SHA-256 `849856be702c95c9c2f8408b205bf5d778f5bf5f4baad18a1236a31c9e91cf76`. APK signature verification passed. The only requested APK permission is the AndroidX private receiver permission. The existing instrumentation checks still verify database backup exclusions and absence of Internet, microphone, usage and exact-alarm permissions.

The schema 2 migration fixture includes a task, a renamed category, a completed activity and a live timer with populated monotonic anchors. All survived migration to schema 3. Instrumentation also verified that a replacement proposal leaves the accepted revision intact and refuses a circular dependency. Query-plan assertions verified index use on activity end and task UUID.

### Large-history measurements

Five warm samples per operation, with one warm-up. Values are medians in milliseconds. PSS is the instrumentation process snapshot in KiB. Each fixture has one activity per 30 minutes and associates every hundredth row with a task. The engine sample includes ranking and scheduling in memory. The proposal sample includes Room reads and revision persistence. These are debug-build measurements during concurrent qualification.

| Environment | Records | Day query | Category allocation | Task query and allocation | Engine | Persisted proposal | PSS (KiB) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| API 31 emulator | 1,000 | 3.68 | 0.44 | 3.33 | 0.90 | 15.98 | 48,704 |
| API 31 emulator | 10,000 | 2.13 | 0.10 | 7.51 | 1.29 | 13.77 | 51,828 |
| API 31 emulator | 50,000 | 2.76 | 0.05 | 33.82 | 0.72 | 17.92 | 56,364 |
| API 36 emulator | 1,000 | 2.86 | 0.16 | 2.85 | 1.21 | 25.37 | 55,889 |
| API 36 emulator | 10,000 | 16.28 | 0.42 | 34.86 | 1.05 | 19.45 | 61,685 |
| API 36 emulator | 50,000 | 3.04 | 0.14 | 22.53 | 0.72 | 10.20 | 63,633 |
| OPPO Reno2 F | 1,000 | 25.30 | 1.88 | 23.47 | 10.62 | 94.73 | 54,877 |
| OPPO Reno2 F | 10,000 | 20.75 | 1.72 | 112.18 | 8.01 | 68.54 | 58,099 |
| OPPO Reno2 F | 50,000 | 9.11 | 1.18 | 147.07 | 4.67 | 55.99 | 62,617 |
| Acer Iconia P10-11 | 1,000 | 17.37 | 1.25 | 15.97 | 6.13 | 42.06 | 57,378 |
| Acer Iconia P10-11 | 10,000 | 10.14 | 0.75 | 50.32 | 5.47 | 41.64 | 60,470 |
| Acer Iconia P10-11 | 50,000 | 5.32 | 0.68 | 71.33 | 3.04 | 24.32 | 65,279 |

The final APK passed all 13 instrumentation tests on each of API 31 AOSP, API 36 AOSP, OPPO API 36 and Acer API 35. Both emulators upgraded the accepted 0.3.0 APK in place with a synthetic task and active timer. The timer survived and was stopped successfully. UI verification generated and accepted a proposal, then verified that recalculation left the accepted revision intact. The first UI run exposed an overnight sleep recommendation on future plans. It was corrected to start recommendations at the selected day's wake time while retaining sleep in the schedule. The corrected flow passed on both emulators.

The OPPO and Acer launched with no active default network and opened the daily plan and preferences screens. Galaxy A33 5G qualification remained deferred by the owner.

## Development Order 006A — Weekly planner validation

Validated a continuous seven-day synthetic fixture with fixed clocks and carried tasks, activities, remaining estimates and accepted snapshots. The sub-minute deadline regression failed on the accepted planner and passed after the planner v2 correction. A second regression records a feasible deadline that greedy ranking misses and demonstrates the explicit alternative. See [weekly planning validation](WEEKLY_PLANNING_VALIDATION.md).

The final `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --offline` run passed. All 19 JVM tests passed. Lint reported zero errors and the same 15 existing warnings. The debug APK is `app/build/outputs/apk/debug/app-debug.apk` (26,281,822 bytes). The Android test APK also built successfully.

An API 36 AOSP emulator ran `PlanningRepositoryTest` through AndroidJUnitRunner. All 3 tests passed, including the accepted revision and payload preservation check. Order 006A changed planner logic and the version label on newly generated proposals. Room remains on schema 3.

## Development Order 006B — Visual design system and navigation

Started from accepted commit `029fe5a33da59d5d4d479cc60254487da5192780`. The application remains on Room schema 3, planner v2 and application version 0.4.0. Added a shared Material 3 theme, reusable headings, status indicators, metrics, empty states and warning notices. SharedPreferences stores Light, Dark or System theme preference without a database migration.

Primary destinations are Command Center, Daily Plan, Tasks, Activity History and Settings. A `BoxWithConstraints` layout adapter uses compact bottom navigation and medium/expanded navigation rails. Existing dashboard, task, activity and planning screens and ViewModels remain the workflow source. Navigation and Back behavior are implemented around the existing route overlays.

Verification:

| Check | Result |
| --- | --- |
| JVM suite | 19 tests passed |
| Debug APK assembly | Passed |
| Android test APK assembly | Passed |
| Android lint | Passed with 0 errors; existing dependency/version warnings remain |
| Instrumentation on API 35 AOSP emulator | 15 tests passed |
| Instrumentation on OPPO API 36 | 13 repository tests passed; the 2 Compose UI tests could not run because the vendor Android build lacks `android.hardware.input.InputManager.getInstance()` used by the installed Espresso runtime |
| API 31 emulator | Unavailable |
| Acer | Unavailable |
| Galaxy A33 5G | Deferred |

The final debug APK is `app/build/outputs/apk/debug/app-debug.apk` (26,387,789 bytes). SHA-256 is `F66824144BFC8425299837CD0D7EB1763E3EA18C07F9561D8168EEEFD581E0F6`. Representative screenshots are in `docs/screenshots/006b-api35-emulator.png` and `docs/screenshots/006b-oppo-api36.png`. These are available for visual inspection but no automated pixel/contrast compliance qualification was performed.

## Development Order 006C — Main Command Center

Replaced the main dashboard's flat task/plan/metric layout with a functional command-center hierarchy: current objective, next recommended action, operational priorities, daily progress and quick actions. The command center derives state from existing task summaries, activity records and plan revisions. It does not create independent timer or plan state and does not change Room schema or planner ranking.

The current objective card shows live timer title, associated task, category, elapsed duration, planned/remaining or overtime state, confidence and deadline. The next-action card distinguishes proposed, accepted and stale plans and provides accept, start, reasoning, alternative, recalculation and daily-plan controls.

Daily progress uses existing overlap-free activity allocation and separately identifies recorded and unrecorded time. Unrecorded time is described as available time rather than wasted time. Recreation consumption is derived from category allocation and the existing recreation budget.

Final verification results:

| Check | Result |
| --- | --- |
| JVM suite | 24 tests passed |
| Debug and Android test APK assembly | Passed |
| Android lint | Passed with 0 errors; existing dependency/version warnings remain |
| API 35 AOSP instrumentation | 15 tests passed |
| OPPO API 36 | Not retried; prior Espresso incompatibility remains outside scope |
| API 31 emulator | Unavailable |
| Acer | Unavailable |
| Galaxy A33 5G | Deferred |

The final debug APK is `app/build/outputs/apk/debug/app-debug.apk` (26,505,337 bytes). SHA-256 is `A65B1F210283DFB285EFDFEA88011ADABB60869B2A38456780379610F3B63EB2`. Room remains at schema 3 and no database migration was added.

Representative 006C screenshots:

- `docs/screenshots/006c-empty-command-center.png`
- `docs/screenshots/006c-dark-command-center.png`
- `docs/screenshots/006c-landscape-command-center.png`

The screenshots were captured from the API 35 AOSP emulator and visually inspected. Synthetic active-timer, deadline and scheduling-conflict combinations were not injected because no synthetic instrumentation fixture was added for this presentation assignment.

## Development Order 006D — Integrated Daily Timeline

The Daily Plan destination now contains an integrated timeline derived from saved plan revisions and range-queried activity records. It provides previous/today/next date navigation, explicit plan revision selection, a current-time indicator, live active-timer duration/confidence, planned and actual tracks, overlap-safe comparison metrics and local timezone-day clipping.

Room remains at schema 3. `ActivityDao.observeRange` and `ActivityViewModel.timelineRecords` restrict timeline data to the selected local-day bounds plus the active slot. The complete activity history remains separate. The timeline model is testable outside Compose and does not recalculate the complete history every second.

Verification:

| Check | Result |
| --- | --- |
| JVM suite | 32 tests passed |
| Debug and Android test APK assembly | Passed |
| Android lint | Passed with 0 errors; existing dependency/version warnings remain |
| API 35 AOSP instrumentation | 19 tests passed |
| Dense 1,000-record range query | 33 ms, 9 intersecting records returned |
| OPPO API 36 | Not retried; prior Espresso incompatibility remains outside scope |
| API 31 emulator | Unavailable |
| Acer | Unavailable |
| Galaxy A33 5G | Deferred |

Representative screenshots:

- `docs/screenshots/006d-empty-timeline.png`
- `docs/screenshots/006d-populated-timeline.png`
- `docs/screenshots/006d-dark-timeline.png`

The screenshots were captured by binary-safe `adb pull` and visually inspected. The populated fixture contained an accepted synthetic plan, active synthetic timer, overlapping synthetic activity and uncertain timing. It is not personal information.

Final 006D APK:

- Location: `app/build/outputs/apk/debug/app-debug.apk`
- Size: 26,589,189 bytes
- SHA-256: `6365E6F6B91C5156BBC3200860651CAA2312F92C22392BC62EF7A171D3470E15`

## Development Order 006E — Immediate Recovery System

Added a command-center recovery entry, short reason assessment and deterministic domain engine. Supported reasons include directionless, distracted, avoiding, overengaged, low capacity, impractical plan, need recovery and other.

The workflow recommends, accepts, adjusts, recalculates or dismisses a concrete next action. Active timers are protected: the app does not terminate or replace an active activity and shows a warning before start controls can be used.

Room migrated from schema 3 to 4 with a non-destructive `recovery_history` table. The migration preserves tasks, activities, settings, plan revisions and active timer state. Recovery history is off by default and optional notes are not stored.

Verification:

| Check | Result |
| --- | --- |
| JVM suite | 47 tests passed |
| API 35 AOSP instrumentation | 21 tests passed |
| Debug and Android test APK assembly | Passed |
| Android lint | Passed with 0 errors; existing dependency/version warnings remain |
| Schema 3 to 4 migration fixture | Passed |
| OPPO API 36 | Not retried; prior Espresso incompatibility remains outside scope |
| API 31 emulator | Unavailable |
| Acer | Unavailable |
| Galaxy A33 5G | Deferred |

Representative screenshots:

- `docs/screenshots/006e-recovery-assessment.png`
- `docs/screenshots/006e-activation-intervention.png`

The final debug APK is `app/build/outputs/apk/debug/app-debug.apk` (26,660,181 bytes). SHA-256 is `3139FDC05DDEF261EEE0E0BA42E2FC96CA9D187DEEE39BF69703EA20E341416C`.

## Development Order 006F — Adaptive Tablet Command Center

Extended the window-size-aware presentation infrastructure with compact, medium and expanded command-center layouts. Expanded windows show execution, schedule and operational-intelligence panels. Medium windows show execution plus a combined schedule/intelligence column. Compact windows retain the smartphone command center.

Added dedicated dashboard mode, app-private dashboard preferences, privacy simplification and lifecycle/window-level keep-screen-awake behavior. No Room migration or foreground service was added.

API 35 emulator verification used 1920×1080 expanded, 800×1200 medium and 1080×1920 compact synthetic window sizes. Cold launch TotalTime samples were 2162 ms, 2145 ms and 2606 ms. Sustained 15-minute dashboard operation and Acer P10 physical qualification were not completed in this environment.

Final 006F verification:

| Check | Result |
| --- | --- |
| JVM suite | 51 tests passed |
| API 35 AOSP instrumentation | 22 tests passed |
| Debug and Android test APK assembly | Passed |
| Android lint | Passed with 0 errors |
| Room schema | 4; no migration |

## Development Order 006G — Final Qualification

Updated application version metadata to 0.5.0, version code 5. Added input-fingerprint stale-plan detection and privacy suppression for deadlines/conflicts in simplified dedicated dashboard mode.

Final qualification:

| Check | Result |
| --- | --- |
| JVM suite | 51 tests passed |
| API 35 AOSP instrumentation | 23 tests passed |
| Debug and Android test APK assembly | Passed |
| Android lint | Passed with zero errors |
| Manifest permission audit | Only AndroidX app-private receiver permission |
| Migration fixtures | Schema 1, 2 and 3 to current schema coverage |
| API 31 emulator | Unavailable |
| API 36 emulator | Unavailable |
| OPPO Reno2 F | Not repeated |
| Acer P10-11 | Unavailable |
| Sustained 15-minute test | Not completed |

The 0.5.0 debug APK is `app/build/outputs/apk/debug/app-debug.apk` (26,305,021 bytes). SHA-256 is `11D6D9366AE0C2CD8730476735677581D2027751CC77D44E7F94E3427B351E4B`.

Representative screenshots:

- `docs/screenshots/006f-expanded-command-center.png`
- `docs/screenshots/006f-medium-command-center.png`
- `docs/screenshots/006f-compact-command-center.png`
- `docs/screenshots/006f-dedicated-entry.png`
- `docs/screenshots/006f-dedicated-dashboard.png`

Final APK:

- Location: `app/build/outputs/apk/debug/app-debug.apk`
- Size: 26,796,821 bytes
- SHA-256: `7383838C79D1C9723623A0AA46BEBAB1FCA8B25165DCDCCF6F5510EF437C398B`

Passing tests demonstrate software behavior only. They do not demonstrate psychological effectiveness or successful behavioral recovery.

## Development Order 007A — Commitment and Accountability Engine

Added operational commitments, lifecycle validation, progress checkpoints, progress reports, accountability policy and evaluator integration. Existing task, activity, planning and recovery systems remain separate sources of responsibility, behavior, plan and intervention state.

Verification:

| Check | Result |
| --- | --- |
| JVM suite | 64 tests passed |
| API 35 AOSP instrumentation | 25 tests passed |
| Debug and Android test APK assembly | Passed |
| Android lint | Passed with zero errors |
| Room schema | 5; 4-to-5 auto-migration export present |
| API 31 emulator | Unavailable |
| API 36 emulator | Unavailable |
| OPPO API 36 | Not repeated |
| Acer P10-11 | Unavailable |

The final 007A debug APK is `app/build/outputs/apk/debug/app-debug.apk` (27,494,281 bytes). SHA-256 is `BC33C960F81123EC3636DCBD018BA3A3B32EAE49B93BCDC1B0AB0DE1995A13AF`.

Representative screenshot: `docs/screenshots/007a-accountability-interface.png`.

No notification, alarm, WorkManager, external AI or background service was implemented.

## Development Order 007B — Progress reporting and checkpoint interface

Codex resumed primary implementation after Copilot Fusion's accepted 007A commit `0d98f50324270ed3b0bac693c64039a97b3e928c`. Version 0.5.0, version code 5, Room schema 5 and planner v2 were retained. No release tag was created.

Audit corrections covered checkpoint report ownership and deduplication, snooze expiry, policy and protected-period checks, atomic modified acceptance and revision, terminal checkpoint handling, report-aware evaluation and monotonic associated-timer input. The first adaptive rotation check exposed lost report form state. The updated ViewModel holds the open checkpoint and report draft across layout changes. The existing timeline test fixture is now restricted to an emulator. Its synthetic rows from the initial Acer attempt were removed and the preceding synthetic timer was restored.

`gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest :app:lintDebug --offline` passed. The JVM suite passed 67 tests. Lint reported zero errors and 19 warnings. APK v2 signature verification passed. The APK requests only the existing AndroidX private receiver permission.

The final debug APK is `app/build/outputs/apk/debug/app-debug.apk` (27,697,461 bytes), SHA-256 `aa8fcaee503f1154bac6e9d9ea14dc507354623c6b4a1bcf215db0bdb7cd336b`.

The API 31 and API 36 full Android suites each reported 28 tests with no failures. The Acer offline repository suite reported 21 tests with no failures. Those counts include the opt-in screenshot seed, which is skipped during normal runs. The seed passed separately on the disposable API 36 emulator. Acer navigation opened accountability and its policy settings. The OPPO was locked and qualification remains pending. Galaxy A33 5G qualification stayed deferred.

Nine synthetic captures were checked visually and against the UI hierarchy. The report remained open with Interrupted selected after a portrait-to-landscape transition. API 31 accountability and policy controls remained reachable at 130 percent font scale. The dedicated privacy capture and accessibility tree omit synthetic objectives, criteria, checkpoint and obstacle details. Light and dark themes were captured. Full TalkBack speech and hardware-keyboard traversal were outside this verification run.

## 2026-12-13 — Development Order 007C

- Baseline `2f02294167121082a32599ae9a6df4628a9a0570`. App 0.5.0 (5), planner v2, min SDK 31 and target/compile SDK 36. Room advanced to 6.
- `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` succeeded. JVM 71 passed, 0 failed or skipped. The debug and test APKs built. Lint reported 0 errors and 22 warnings.
- Reviewed the original 19 warnings. Fourteen were toolchain or library version notices, four were maintainability suggestions for the convenience SharedPreferences KTX extension, and one was the cosmetic missing app icon. No baseline warning described a security, privacy or functional defect. This run additionally reported version notices for WorkManager and both Compose test dependencies. Dependencies were selected for the assignment and were not upgraded to silence lint.
- `aapt dump permissions` verified the five entries documented in [Notification scheduling](NOTIFICATION_SCHEDULING.md). `apksigner verify --verbose --print-certs` verified one Android Debug signer using APK Signature Scheme v2.
- Debug APK `app/build/outputs/apk/debug/app-debug.apk` is 33,438,489 bytes. SHA-256 `1B4465CB02D2281729237F3BFDA631F5929755C84F5A516A048002526E86A5DF`.

### Live delivery and interaction observations

Times are device clock values on 2026-12-13, displayed in Europe/Prague. Android NotificationRecord creation time is measured independently of the Room ledger's posting attempt timestamp.

| Environment and synthetic fixture | Notification target | Android creation | Delta or outcome |
| --- | --- | --- | --- |
| API 31, background checkpoint | 13:20:59.619 | 13:21:00.407 | +0.788 s |
| API 36, background checkpoint | 13:23:43.901 | 13:23:43.997 | +0.096 s |
| API 31, assistance paused | 13:23:26.560 | — | Ledger Suppressed; no post through target +10 s |
| API 36, force-stop and reopen | 13:25:29.727 | 13:25:36.848 | +7.121 s; no post while force-stopped, then posted after reopening |
| API 31, checkpoint snoozed before posting | 13:25:44.294 | 13:25:44.426 | +0.132 s; original 13:24:44.294 request replaced without a post |
| API 31, additional background checkpoint | 13:24:02.778 | 13:24:02.874 | +0.096 s |
| API 36, reboot without reopening the app | 13:27:36.068 | 13:28:09.722 | +33.654 s after target |
| API 36, permission revoked with checkpoint pending | 13:28:50.684 | — | Ledger Suppressed; Settings reflected revocation |
| API 31, screen off and forced deep Doze | 13:27:17.929 | — | Ledger Suppressed by the hourly guard; independent Doze delivery timing remains unverified |
| API 31, ordinary background process kill | 13:29:48.208 | — | JobScheduler restarted the process at 13:29:55.009 and the worker recorded hourly suppression |

The accepted baseline already had the same app version and debug signer. Emulator checks updated in place with `adb install -r` and left historical fixtures intact. Android permission was first denied on API 36. Settings reflected the denial, then an explicit second request was granted. API 31 required only app opt-in and Android channel availability. The owner-requested test notification posted on both APIs.

Both live checkpoint actions opened the exact checkpoint and submitted a synthetic report. The API 36 ledger and Android notification shade confirmed obsolete follow-up cancellation and removal of the posted notice. Notification dumps showed a private notification, generic public version, and separate activity and dismissal PendingIntents. They did not expose the synthetic private objective or acceptance criteria. The initial force-stop trial reopened within the one-minute spacing guard and recorded a durable frequency suppression. The isolated retry is the successful force-stop row above.


The live checkpoint trials recorded six posts, all after target, and six intentional suppressions. The remaining two suppressed targets were the rate-limited force-stop trial and an additional rate-limited API 31 fixture. No unexpected loss was observed in the isolated background, snooze, force-stop and reboot delivery trials. The Doze fixture establishes suppression while the screen was off and forced deep idle was active, with the rate limit binding. The ordinary process-kill trial establishes that JobScheduler restarted the killed app and revalidated the stored slot. Battery Saver allowed the explicitly requested test notification and scheduled delivery timing under Battery Saver remains unqualified. A timezone change and a brief wall-clock change on API 31 both ran the one-time clock reconciliation successfully. The emulator's previous timezone, idle configuration and Battery Saver state were restored.

On each emulator, `adb shell am instrument -w -r app.personalsupervisor.test/androidx.test.runner.AndroidJUnitRunner` reported 31 cases with zero failures. Each full run exercised 29 tests and skipped the two separately gated synthetic seed fixtures. The 007C seed ran separately for the live scenarios. The populated Room 5 migration preserved the task, active timer, accepted plan, commitment, checkpoint and report on both APIs.

Physical devices, OEM power policy, wearable presentation and scheduled delivery timing under isolated Doze and Battery Saver remain unqualified. Galaxy A33 5G stays deferred.


## Order 007D.1 domain increment

The Gradle tasks :app:testDebugUnitTest, :app:assembleDebug and :app:lintDebug succeeded. The JVM suite ran 75 tests with no failures. Lint reported 0 errors and 22 warnings. Level-specific behavior, several declared intervention outcomes, and full scenario coverage remain outstanding.


## Order 007D.1-R1

The command gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --offline succeeded. The JVM suite ran 78 tests with no failures. Debug assembly succeeded and lint reported 0 errors and 22 warnings. Context observation, durable intervention state, and notification scheduling remain outside this domain assignment.


## Order 007D.1-R2 final domain verification

The command gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --offline succeeded. The JVM suite ran 86 tests with zero failures or skips. The debug APK assembled and lint reported 0 errors and 22 warnings. Targeted tests cover protected and quiet periods, suspension, prerequisites, availability, deadlines, cooldown, declined tasks, priority, tie-breaking and preservation of domain inputs. Three defects corrected involved quiet periods inside a proposed window, fractional-minute capacity and equivalent block ordering. See PROACTIVE_SUPERVISION.md for caller contracts and integration acceptance requirements.


## Order 007D.2 initial lifecycle increment

The offline Gradle JVM suite, debug assembly and lint succeeded. JVM 89 tests passed and lint reported 0 errors and 22 warnings. Persistent records, context construction, schema migration, acceptance transaction and instrumentation remain outstanding.


## Order 007D.2b intervention persistence

The offline command gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug passed. JVM tests 89 passed, debug and Android test APKs assembled, and lint reported 0 errors and 22 warnings. A later test-only update was rebuilt with :app:assembleDebugAndroidTest :app:lintDebug --offline.

On API 31 emulator-5582 and API 36 emulator-5580, adb shell am instrument -w -r -e class app.personalsupervisor.data.InterventionRepositoryTest,app.personalsupervisor.data.PlanningRepositoryTest app.personalsupervisor.test/androidx.test.runner.AndroidJUnitRunner reported 9 tests passed on each. Both included populated schema 6-to-7 migration and lifecycle persistence. Existing physical devices remained locked; Galaxy A33 5G stays deferred. Debug APK signature verified using APK Signature Scheme v2. APK size 33,438,489 bytes and SHA-256 CEAA8157121E4CC01F3A062AC14258657A4A7F072D67860CE0535E55B43C7E85.

## Order 007D.2c.1

gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --offline succeeded. The JVM suite ran 91 tests with zero failures or skips. Both APKs assembled. Lint reported 0 errors and 22 warnings.

On API 31 emulator-5582 and API 36 emulator-5580, installed the debug and test APKs with adb install -r and ran adb shell am instrument -w -r -e class app.personalsupervisor.data.InterventionRepositoryTest,app.personalsupervisor.data.PlanningRepositoryTest app.personalsupervisor.test/androidx.test.runner.AndroidJUnitRunner. Each emulator passed 14 tests, including six intervention repository tests, populated schema 6-to-7 migration and concurrent calls against separate Room handles. Both requested AOSP environments were available. Physical device verification was outside this run. Galaxy A33 5G remains deferred.

## Order 007D.2c.2

The offline Gradle run of :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug succeeded. JVM 91 passed. Both APKs assembled. Lint reported 0 errors and 22 warnings.

Installed both APKs with adb install -r and ran AndroidJUnitRunner restricted to InterventionRepositoryTest and PlanningRepositoryTest. API 31 emulator-5582 and API 36 emulator-5580 each passed 18 tests, including populated 7-to-8 migration, history deletion and reopen, and competing proposals through independent Room handles. The initial API 31 run rejected HAVING without GROUP BY in the migration backfill. The final passing implementation uses ORDER BY and LIMIT. Galaxy A33 5G stays deferred.

## Order 007D.2c.3

The offline Gradle run of :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug succeeded. JVM 91 passed. Both APKs assembled. Lint reported 0 errors and 22 warnings.

Installed both APKs with adb install -r and ran AndroidJUnitRunner restricted to InterventionRepositoryTest, PlanningRepositoryTest, and AccountabilityInteractionTest. API 31 emulator-5582 and API 36 emulator-5580 each reported 25 cases, with 24 passed, one opt-in fixture skipped, and zero failures. The tests covered concurrent acceptance through independent Room handles, database reopening, refusal of terminal and expired proposals, preservation of unrelated records, and rollback after SQLite rejected the final link update. Galaxy A33 5G stays deferred.

## Order 007D.2d

The offline Gradle run of :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug succeeded. JVM 91 passed. Both APKs assembled. Lint reported 0 errors and 22 warnings.

Installed both APKs with adb install -r and ran AndroidJUnitRunner restricted to InterventionRepositoryTest, PlanningRepositoryTest, and AccountabilityInteractionTest. API 31 emulator-5582 and API 36 emulator-5580 each reported 28 cases with 27 passed, one opt-in fixture skipped, and zero failures. The tests covered repository snapshots, persisted restrictions, timing confidence, material keys, assignment generation, rejection after state changes and successful acceptance retries. The previous transaction rollback and two-handle acceptance tests also passed. Galaxy A33 5G stays deferred.

## Order 007D.2e

The offline Gradle run of :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug succeeded. JVM 91 passed. Both APKs assembled. Lint reported 0 errors and 22 warnings.

Restarted the API 31 and API 36 AOSP emulators, then installed the debug and test APKs with adb install -r on both emulators, the Acer over USB and the OPPO over wireless ADB. Ran adb shell am instrument -w -r with the class filter InterventionRepositoryTest, PlanningRepositoryTest and AccountabilityInteractionTest. Each device reported 34 cases with 33 passed, one opt-in screenshot fixture skipped and zero failures. The tests covered changed tasks, prerequisites, deadlines, availability, fixed commitments and plan revisions, suppression, snoozing, legacy keys, restriction retention, reopening, migration and concurrent acceptance through separate Room handles.

## Order 007D.3

The offline Gradle run of :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug succeeded. JVM 91 passed without skips or failures. Both APKs assembled. Lint reported 0 errors and 22 warnings. The final expanded capture test change was also rebuilt with :app:assembleDebugAndroidTest :app:lintDebug --offline.

Installed APKs with adb install -r. Ran adb shell am instrument -w -r with the SupervisionUiTest, NavigationUiTest, InterventionRepositoryTest, PlanningRepositoryTest, AccountabilityInteractionTest, ActivityRepositoryTest and TaskRepositoryTest class filter on both AOSP emulators. Each reported 58 cases, with 56 passed and two opt-in fixtures skipped. A separate expanded capture case passed on API 31. The Acer UI subset passed five cases and skipped the opt-in capture. The OPPO test runner's input injection limitation is recorded in DEVICE_MATRIX.md. Its repository fallback passed 31 tests using the InterventionRepositoryTest and PlanningRepositoryTest class filter. Galaxy A33 5G stays deferred.

## Order 007D.4

- Baseline `47b2a32eb8f1ba6444fd962fa934cdc8c5c7c922`. Room schema retained at version 8.
- `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` succeeded. JVM suite ran 97 tests with 0 failures and 0 skips (6 new tests in `SupervisionTriggersTest`). Both debug and Android test APKs assembled. Android lint reported 0 errors and 22 warnings (matching baseline).
- Debug APK `app/build/outputs/apk/debug/app-debug.apk` is 33,438,489 bytes, SHA-256 `E9882ECB207D71978D4E07B9BC0357D437A4A22EDBC31A8F09333E6B01A061D7`.
- Live emulator testing uncovered and fixed a sub-millisecond precision defect in `hasSufficientReviewWindow`: Room persists timestamps as epoch milliseconds while `Clock.systemUTC().instant()` has sub-millisecond precision, which could reject a freshly generated five-minute review window by microseconds. Comparing in epoch milliseconds resolved the defect.
- API 31 AOSP (`emulator-5582`) and API 36 AOSP (`emulator-5580`) each passed the full 72-test instrumentation suite (68 passed, 4 opt-in disposable-emulator fixtures skipped, 0 failures) and the post-fix 11-test `ProactiveSupervisionIntegrationTest` suite (10 passed, 1 opt-in skipped).
- Live OS notification verification on API 36 (`emulator-5580`) observed `NotificationRecord` `id=701` (`tag=supervision-...`, `channel=accountability-reviews`, `vis=PRIVATE`, generic `publicVersion`, `actions=1` (`Review` only), `android.title=Supervisory review available`). WorkManager `SystemJobService` jobs were observed in `dumpsys jobscheduler` on API 31, API 36 and Acer Iconia P10-11.
- Acer Iconia P10-11 (Evolution X GSI, API 35) installed with `adb install -r` without clearing application data, passed all 59 repository/proactive tests (56 passed, 3 opt-in skipped, 0 failures) and the post-fix `ProactiveSupervisionIntegrationTest` (10 passed, 1 opt-in skipped). OPPO Reno2 F was not attached over ADB; Galaxy A33 5G remains deferred by owner instruction.

## Order 007D.5

- Baseline `b173d723bb1b8d15e3c3649a9db6bbf2fa4fc006`. Room schema retained at version 8.
- `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` succeeded. JVM suite ran 101 tests with 0 failures and 0 skips (+4 new qualification tests in `SupervisionTriggersTest`). Both debug and Android test APKs assembled. Android lint reported 0 errors and 22 warnings (baseline parity).
- Debug APK `app/build/outputs/apk/debug/app-debug.apk` is 33,438,489 bytes, SHA-256 `BB90F785645A48B75A898462584DA50AA19183F80D1AB652DAE891678C6166B7`.
- Qualification corrected six defects: 500 ms coalescing for event-driven Room-to-WorkManager evaluation, suspension-aware next-boundary scheduling, bidirectional shared hourly/1-minute frequency limits across `ReminderCoordinator` and `SupervisionCoordinator`, unused-cooldown release when an un-notified `Proposed` row is superseded for `< 5` min remaining review time, 30-minute recency bound on `CommitmentCompleted`, and 2-hour pruning of expired notification metadata in `intervention_restrictions`.
- API 31 (`emulator-5582`) and API 36 (`emulator-5580`) each passed the complete 78-test instrumentation suite (74 passed, 4 opt-in fixtures skipped, 0 failures). Live OS verification on API 31 verified real `NotificationRecord` `id=701`, shade tap -> `SupervisionOpenActivity` -> notification cancellation -> `MainActivity` Command Center display (`CONTAINS_SUPERVISION=True CONTAINS_TASK=True CONTAINS_ACCEPT=True`), and non-exported `SecurityException` isolation. Live OS verification on API 36 verified real `NotificationRecord` `id=701` and WorkManager job persistence across `am kill`.
- Acer Iconia P10-11 (API 35) installed via `adb install -r` preserving personal data and passed the 65-test `app.personalsupervisor.data` suite (62 passed, 3 opt-in skipped, 0 failures); device remained locked (`mDreamingLockscreen=true`). OPPO Reno2 F was unavailable over ADB; dependency inspection traced its previously reported `InputManager.getInstance` exception to transitive `androidx.test.espresso:espresso-core:3.5.0`. Galaxy A33 5G stayed deferred and untouched.

## Order 007E

- Baseline `70cb357af6f7765125a2d91321a084309159df6d`. Room schema retained at version 8.
- `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` succeeded. JVM suite ran 107 tests with 0 failures and 0 skips (+6 new tests in `AccountabilityAnalyticsTest`). Both debug and Android test APKs assembled. Android lint reported 0 errors and 22 warnings (baseline parity).
- Debug APK `app/build/outputs/apk/debug/app-debug.apk` is 33,438,489 bytes, SHA-256 `A2E3778525F9CFA391EC886500043F866299BB1099D170EA1F28519E1F51C99D`.
- API 31 (`emulator-5582`) and API 36 (`emulator-5580`) each passed the full 82-test instrumentation suite (77 passed, 5 opt-in fixtures skipped, 0 failures). Two-period `AnalyticsRepository.comparison(Last7Days)` measured 38 ms on API 36 emulator and 80 ms on physical Acer Iconia P10-11.
- Synthetic UI captures saved under `docs/screenshots/`: `007e-empty.png` (214,005 bytes), `007e-compact-populated.png` (203,557 bytes) and `007e-expanded-populated.png` (249,879 bytes), verified as valid PNG files.
- Acer Iconia P10-11 (API 35) installed via `adb install -r` preserving personal data and passed the 66-test `app.personalsupervisor.data` suite (63 passed, 3 opt-in skipped, 0 failures). OPPO Reno2 F was unavailable over ADB; Galaxy A33 5G remained deferred and untouched.

## Order 007F

- Baseline `80233585bf4408b944ef67ec1d0752229d36cf02`. Room schema retained at version 8.
- `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` succeeded. JVM suite ran 109 tests with 0 failures and 0 skips (+2 new analytics edge-case tests). Both debug and Android test APKs assembled. Android lint reported 0 errors and 23 warnings (+1 version notice for `espresso-core:3.6.1` in `androidTestImplementation`, 0 security/privacy/functional warnings).
- Debug APK `app/build/outputs/apk/debug/app-debug.apk` is 33,438,489 bytes, SHA-256 `17BFC233A3DA021386A1000EDDD389447B9B5D439CF7576CDEB3FFEA8E7A88D8`. Merged debug manifest verified to request only the 5 approved permissions (`POST_NOTIFICATIONS`, `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`, `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`).
- API 31 (`emulator-5582`) and API 36 (`emulator-5580`) each passed the full 85-test instrumentation suite (80 passed, 5 opt-in fixtures skipped, 0 failures). Real `adb reboot` on API 31 confirmed WorkManager `SystemJobService` scheduling recovery without reopening the app.
- Acer Iconia P10-11 (API 35) installed via `adb install -r` preserving personal data and passed the 69-test `app.personalsupervisor.data` suite (66 passed, 3 opt-in skipped, 0 failures). Scaled synthetic performance benchmarks (20/100/300 records per table across 14 days): API 31 analytics 44/20/35 ms, context 50/34/41 ms, reconcile 1/1/0 ms; API 36 analytics 65/26/79 ms, context 42/32/53 ms, reconcile 2/1/1 ms; Acer P10-11 analytics 90/191/353 ms, context 118/178/245 ms, reconcile 3/6/5 ms. OPPO Reno2 F was unavailable over ADB; Galaxy A33 5G stayed deferred and untouched.

## Order 007F-R Phase Q

- Starting HEAD `e99fb306d3550787116e12e4d1e53c8e07df71cc` (direct descendant of CP-007E `80233585bf4408b944ef67ec1d0752229d36cf02`). Room schema retained at version 8; app ID `app.personalsupervisor`, version `0.5.0` (5).
- Pre-modification offline baseline `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --offline` succeeded.
- Post-modification offline verification `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --offline` succeeded: JVM **112 passed, 0 failed, 0 skipped** (+3 new tests covering nested/separate same-task attribution, accountability history-deletion flags, and agreed vs unsolicited notification cadence). Debug APK `app-debug.apk`: 33,438,489 bytes, SHA-256 `01D30C7FB125E632978833E5171F3090F629521E5ED82737F80DB1B918CA9AC7`. Android test APK `app-debug-androidTest.apk`: 3,425,145 bytes, SHA-256 `0992971472AF7FC54825B51359043DDD79D7244ABEA4163872AED13828ECDA66`. Android lint (offline): **0 errors, 20 warnings** (0 security/privacy/functional warnings). Merged debug manifest confirmed strictly the 5 approved permissions.
- Emulator instrumentation & live OS Doze/Battery Saver/reboot re-runs were **blocked** in this session: no emulator was running, `AXIS_T0_API36` failed to start due to missing `kernel-ranchu` in `system-images\android-36\default\x86_64`, and no API 31 AVD was present in `C:\Users\Isamu\.android\avd`. Physical devices (Acer, OPPO, A33) were untouched per Phase Q authorization.

## Order 007F-R Phase V

- Qualified application source commit: `a7967942da5b07c145d42f1312cf73b001f8a7ed` (Room schema 8, version `0.5.0` (5), `app.personalsupervisor`, unchanged).
- Restored emulator environment: installed `system-images;android-36;default;x86_64` (rev 2, fixing interrupted `.installer` state) and `system-images;android-31;default;x86_64` (rev 5); reused `AXIS_T0_API36` and created `AXIS_V_API31` (`pixel_5`).
- Offline Gradle suite `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --offline`: JVM **112 passed, 0 failed, 0 skipped**; `app-debug.apk` (33,438,489 B, SHA-256 `01D30C7FB125E632978833E5171F3090F629521E5ED82737F80DB1B918CA9AC7`); `app-debug-androidTest.apk` (3,425,145 B, SHA-256 `0992971472AF7FC54825B51359043DDD79D7244ABEA4163872AED13828ECDA66`); lint **0 errors, 20 offline warnings** (`AndroidGradlePluginVersion`: 2, `GradleDependency`: 10, `NewerVersionAvailable`: 3, `MissingApplicationIcon`: 1, `UseKtx`: 4).
- API 36 (`AXIS_T0_API36`) passed all **87** instrumentation cases (82 passed, 5 opt-in skipped, 0 failures). API 31 (`AXIS_V_API31`) reported **81 passed, 5 opt-in skipped, 1 failed** (`NavigationUiTest.dashboardPreferencesAreAvailable` — `SettingsContent` in `SupervisorApp.kt` is a non-scrollable `Column`, clipping `"Simplify task titles and sensitive details"` on a Pixel 5 phone viewport).
- Scaled synthetic performance (`007F_PERF`, 20/100/300 records): API 31 analytics 72/55/97 ms, context 61/97/107 ms, reconcile 4/5/2 ms; API 36 analytics 191/61/179 ms, context 172/65/144 ms, reconcile 7/5/7 ms.
- Provenance audit confirmed `AccountabilityEvaluator.reminderSlots` only projects slots for `Accepted` / `InProgress` commitments and `ReminderCoordinator.deliver` revalidates live slot match (`followUp = false` cannot bypass unsolicited restrictions).
- Live OS checks verified `NotificationRecord` `id=701`, shade tap -> `MainActivity` + cancel, `am kill` WorkManager job survival, API 31 real `adb reboot` job recovery, and Battery Saver toggle/restore; `deviceidle force-idle` reported `Unable to go deep idle; not enabled` on both AOSP default images.

## Order 007F-R Phase V.1

- Starting HEAD: `76413bac61332466d2ada9bf9095acb9d376fa82` (descendant of Phase Q source commit `a7967942da5b07c145d42f1312cf73b001f8a7ed`). Room schema 8, `app.personalsupervisor`, version `0.5.0` (5), production dependencies, and 5 merged manifest permissions remain unchanged.
- Corrected **D-V01** by adding `verticalScroll(rememberScrollState())` to `SettingsContent` in `app/src/main/java/app/personalsupervisor/ui/SupervisorApp.kt` and updating `NavigationUiTest.dashboardPreferencesAreAvailable` to scroll to all Settings controls and verify toggling `"Simplify task titles and sensitive details"`.
- Offline Gradle suite `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --offline`: JVM **112 passed, 0 failed, 0 skipped**; `app-debug.apk` (33,438,489 B, SHA-256 `9accbf7197faf0f8c0cfff61b82dd2d482a54698595769598b522c3f5f35efe2`); `app-debug-androidTest.apk` (3,425,145 B, SHA-256 `85a649d1b0f5af994737e576e7d292fdc4654c3deb92b78bf3b3f49eee82c7c0`); lint **0 errors, 20 offline warnings** (`GradleDependency`: 10, `UseKtx`: 4, `NewerVersionAvailable`: 3, `AndroidGradlePluginVersion`: 2, `MissingApplicationIcon`: 1).
- Targeted `NavigationUiTest#dashboardPreferencesAreAvailable` passed on API 31 (`AXIS_V_API31`) in default (`9.14s`), `font_scale=1.3` (`8.855s`), and expanded `1920x1200` / `240dpi` (`7.986s`) configurations.
- Full Android instrumentation suites passed on both API 31 (`AXIS_V_API31`, `111.953s`) and API 36 (`AXIS_T0_API36`, `356.062s`): **87 total — 82 passed, 5 opt-in skipped, 0 failures** on each emulator. Physical devices remained outside scope.


## Order 008A

- Starting CP-007F-R baseline: `2b9c5ac83778920e7cc2b0b040441d7840532dfb` (ancestors verified: CP-007E `80233585bf4408b944ef67ec1d0752229d36cf02` and Phase Q `a7967942da5b07c145d42f1312cf73b001f8a7ed`). Fresh pre-mutation JVM baseline (`:app:testDebugUnitTest --rerun-tasks --offline`) passed 112/112.
- Added pure-Kotlin `domain/DecisionAuthority.kt`, UI authority/provenance labels across Command Center, Adaptive Command Center, SupervisionPanel, AccountabilityScreen, neutral `"Checkpoint response rate"` labels in `AnalyticsScreen`, semantic `contentDescription` on Settings privacy switch (`SupervisorApp.kt`), 6 JVM tests (`DecisionAuthorityTest`), 3 instrumentation tests (`AuthorityUiTest`), and hardened `NavigationUiTest.dashboardPreferencesAreAvailable`.
- Offline Gradle suite `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --offline`: JVM **118 passed, 0 failed, 0 skipped** (18 suites); `app-debug.apk` (33,438,489 B, SHA-256 `23de56841b646e58a92c6d27666b5af77f612c723b1f8226baf5f34e0a9dc808`); `app-debug-androidTest.apk` (3,425,145 B, SHA-256 `da3415d86fcf73d31f41851c89103856abe3992f8f062ed5bf6b2dfabf4f7887`); lint **0 errors, 20 offline warnings** (identical warning categories to CP-007F-R).
- Full Android instrumentation suites passed on both API 31 (`AXIS_V_API31`, `118.669s`) and API 36 (`AXIS_T0_API36`, `302.09s`): **90 total — 85 passed, 5 opt-in skipped (`seed007b`, `seed007c`, `seed007d4`, `capture007e`, `captureExpanded007d3`), 0 failures** each.
- Room schema 8, `app.personalsupervisor`, version `0.5.0` (5), production dependencies, and 5 merged manifest permissions remain unchanged.


## Order 008A.1 & 008A.2

- Starting HEAD: `d0d9a9ab33ab68b25a7253ccfae222a35e76b739` (preserved all 008A and 008A.1 changes; Room schema 8, `app.personalsupervisor`, version `0.5.0` (5), production dependencies, 5 merged permissions, and CP-007F-R analytics engine unchanged).
- Closed A12 with SHA-256-verified reconciliation of `02_Product_Requirements_v0.1.docx` and `03_Software_Technical_Specification_v0.1.docx`, excluded `personal_command_center.xml` in `res/xml/data_extraction_rules.xml` (verified by `TaskRepositoryTest`), and corrected **D-008A-03** (cross-handle concurrent duplicate supervisory notification-post calls) via atomic `supervision:claiming:<id>` ownership in `InterventionStorage.kt` and `SupervisionCoordinator.kt`.
- Offline Gradle suite `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --offline`: JVM **118 passed, 0 failed, 0 skipped** (18 suites, including 10/10 `AccountabilityAnalyticsTest` A09 parity cases); `app-debug.apk` (`33,438,489` B, SHA-256 `314b4a23ac493bf00230bd8695dfd45cbf4e44009f696ea43a31207e05831866`); `app-debug-androidTest.apk` (`3,455,897` B, SHA-256 `f71ee451c819e0e9ec590bc620169a6f5d879d4c00144cba8f961b2b26261423`); lint **0 errors, 20 offline warnings**.
- Sequential emulator qualification:
  - API 31 (`AXIS_V_API31`, `127.0.0.1:5583`): **5/5** concurrency iterations (`3/3` tests each) passed; full suite **92 total — 87 passed, 5 opt-in skipped, 0 failures** (`123.959s`).
  - API 36 (`AXIS_T0_API36`, `127.0.0.1:5581`): **5/5** concurrency iterations (`3/3` tests each) passed; full suite **92 total — 87 passed, 5 opt-in skipped, 0 failures** (`452.356s`).


## Order 008B

- Starting CP-008A baseline: `c550285ba49be6f1c568e9ac6876f1e12820ea44` (ancestors CP-007F-R `2b9c5ac8` and CP-007E `80233585` verified). Room schema 8, `app.personalsupervisor`, version `0.5.0` (5), dependencies, 5 merged permissions, backup exclusions, and CP-007F-R analytics engine unchanged.
- Added pure-Kotlin `domain/BehavioralObservation.kt`, collapsible read-only `"Behavioral evidence"` view in `ui/ActivityScreens.kt` (`ActivityHistory`, wired in `SupervisorApp.kt`), `docs/BEHAVIORAL_OBSERVATION_CONTRACT.md`, walkthrough in `docs/AGENCY_BASELINE_PROTOCOL.md`, 5 JVM tests (`BehavioralObservationTest`), and 1 Compose UI test (`BehavioralObservationUiTest`).
- Offline Gradle suite: JVM **123 passed, 0 failed, 0 skipped** (19 suites); `app-debug.apk` (`33,438,489` B, SHA-256 `e002afbd89cc23f54ea8d47c8611ddea6aa1984dd6e4f40aa8a3617d1a34216e`); `app-debug-androidTest.apk` (`3,455,897` B, SHA-256 `16e232e07575eed95dc649172484d59e11c37da52e56e7e3d2abc069bd6a8a0c`); lint **0 errors, 20 offline warnings** (unchanged categories).
- Sequential emulator qualification: API 31 (`AXIS_V_API31`, `52.444s`) and API 36 (`AXIS_T0_API36`, `214.077s`) each passed **93 discovered — 88 passed, 5 opt-in skipped, 0 failures**.


## Order 008C

- Starting CP-008B baseline: `f46dcf5a674a166bcaaf12e19e92b5f31b314aec` (fresh pre-mutation JVM baseline: 123/123 passed). Room schema 8, `app.personalsupervisor`, version `0.5.0` (5), dependencies, 5 merged permissions, backup exclusions, and CP-007F-R analytics engine unchanged.
- **C0 commit (`7a6ad3df5a0c16ef11f970633896850d8128125e`):** N-01 fenced `completeNotificationDelivery` + per-ID monotonic tokens; N-02 `NotificationDeliveryLock.mutex` + `activeClaimTimes` shared-budget serialization; verified 3/3 × 5 targeted tests on both API 31 and API 36.
- **C1:** Added `docs/STRATEGIC_DECISION_CONTRACT.md`, `domain/StrategicDecisionSupport.kt`, `ui/DecisionSupportScreen.kt` (wired in `SupervisorApp.kt` & `CommandCenter.kt`), `StrategicDecisionSupportTest` (6 JVM), and `DecisionSupportUiTest` (instrumentation).
- Offline Gradle suite: JVM **129 passed, 0 failed, 0 skipped** (20 suites); `app-debug.apk` (`33,438,489` B, SHA-256 `66fed4a2728f38b9356009d849787b4d8524f77c8263f82c342c8793c86c57cd`); `app-debug-androidTest.apk` (`3,496,625` B, SHA-256 `513eb2833f596f334fbed0165745bf59dc5004be3090c10bd838f90c9c0620bf`); lint **0 errors, 12 offline warnings** (`UseKtx`: 4, `NewerVersionAvailable`: 3, `GradleDependency`: 3, `AndroidGradlePluginVersion`: 1, `MissingApplicationIcon`: 1).
- Sequential emulator qualification: API 31 (`67.694s`) and API 36 (`134.606s`) each passed **96 discovered — 91 passed, 5 opt-in skipped, 0 failures**.


## Order 008C.1

- Starting HEAD: `02d4eb3fa225d77ef0ad67313f26c4f2441da3c6` (fresh pre-mutation JVM baseline: 129/129 passed). `app.personalsupervisor`, version `0.5.0` (5), production dependencies, 5 merged manifest permissions, backup exclusions (`database`, `device_database`, `notification-consent.xml`, `personal_command_center.xml`), and CP-007F-R analytics engine unchanged.
- Authorized additive Room migration **8 → 9** (`AutoMigration(from = 8, to = 9)`): exported `app/schemas/app.personalsupervisor.data.TaskDatabase/9.json` (`39,350` B, `identityHash = 38108991d6580594a7087cee8bb62a93`, 16 entities) while preserving `1.json`–`8.json` unchanged and keeping zero `fallbackToDestructiveMigration`.
- Added `domain/StrategicMission.kt`, `data/StrategicMissionStorage.kt`, `StrategicMissionViewModel` and durable Daily Mission + Strategic Objectives UI in `ui/DecisionSupportScreen.kt` (wired in `SupervisorApplication.kt`, `MainActivity.kt`, `SupervisorApp.kt`), `StrategicMissionTest` (3 JVM), `StrategicMissionRepositoryTest` (2 instrumentation: populated `8 → 9` migration + restart/revision/concurrency/link-detachment tests), extended `DecisionSupportUiTest`, and `docs/STRATEGIC_DECISION_CONTRACT.md` §5 (including §5.3 bounded C0 evidence clarification).
- Offline Gradle suite: JVM **132 passed, 0 failed, 0 skipped** (21 suites); `app-debug.apk` (`33,438,489` B, SHA-256 `750C69710DA49236226AF077607CE2BEAA5D92ECD76C38F59179AE1DD1DFC7B9`); `app-debug-androidTest.apk` (`3,541,133` B, SHA-256 `6312C5BA444374A995D6FC89C3DC3A86C2C12A6C897442FBAF4E1EC6A9420409`); lint **0 errors, 12 offline warnings** (`UseKtx`: 4, `NewerVersionAvailable`: 3, `GradleDependency`: 3, `AndroidGradlePluginVersion`: 1, `MissingApplicationIcon`: 1).
- Sequential emulator qualification:
  - API 31 (`AXIS_V_API31`, `emulator-5582`): targeted migration/UI suite **12/12 passed** (`9.234s`); full suite **98 discovered — 93 passed, 5 opt-in skipped (`seed007b`, `seed007c`, `seed007d4`, `capture007e`, `captureExpanded007d3`), 0 failures** (`56.41s`).
  - API 36 (`AXIS_T0_API36`, `emulator-5580`): full suite **98 discovered — 93 passed, 5 opt-in skipped, 0 failures** (`74.207s`).


## Order 008D

- Starting CP-008C baseline: `bba3465767c4a69067bce9a77c2e8fda72a8596c` (fresh pre-mutation JVM baseline: 132/132 passed). Room schema 9 (`1.json`–`9.json`), `app.personalsupervisor`, version `0.5.0` (5), production dependencies, 5 merged manifest permissions, backup exclusions, and CP-007F-R analytics engine unchanged.
- Added `domain/ActionMaintenanceRecovery.kt`, collapsible `"Action, maintenance & recovery"` panel in `ui/DecisionSupportScreen.kt`, `docs/ACTION_MAINTENANCE_RECOVERY_CONTRACT.md`, D0 original `CM01–CM10` & C0 trace in `docs/STRATEGIC_DECISION_CONTRACT.md` §6, `ActionMaintenanceRecoveryTest` (3 JVM), and CM05 DST/midnight/travel test in `StrategicMissionTest` (+1 JVM).
- Offline Gradle suite `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --offline`: JVM **136 passed, 0 failed, 0 skipped** (22 suites); `app-debug.apk` (`33,438,489` B, SHA-256 `0B60DA5D4F3EAA34ACCB6B1C1A652A9D8086047C244C909F426652E123B27B56`); `app-debug-androidTest.apk` (`3,541,133` B, SHA-256 `6312C5BA444374A995D6FC89C3DC3A86C2C12A6C897442FBAF4E1EC6A9420409`); lint **0 errors, 12 offline warnings** (`UseKtx`: 4, `NewerVersionAvailable`: 3, `GradleDependency`: 3, `AndroidGradlePluginVersion`: 1, `MissingApplicationIcon`: 1).
- Physical-device-first verification: Acer Iconia P10-11 (Evolution X 15.0 / API 35, `1200x2000` @ `240dpi`) inventoried read-only and **blocked** from install/instrumentation by §3 isolation safeguard (live `app.personalsupervisor` v0.5.0 present on User 0 + locked keyguard); OPPO Reno2 F (LineageOS) not attached over ADB; Galaxy A33 untouched; routine emulator suites discontinued per owner policy.


## Order 008D.1

- Starting HEAD: `2abc81846bab8b18fefc082dfa94332cfd272c3d`. Separate commits: Q0 (`23a682d3`), P3 (`cf15d7c7`), plus P1 (Room schema 10 operational model) and P2 (FR-10 local export & qualification docs).
- Room schema **10** (`AutoMigration(from = 9, to = 10)`, `identityHash = 148aa18229474049dc51bab6e328529e`, 20 entities): exported `app/schemas/app.personalsupervisor.data.TaskDatabase/10.json`; `1.json`–`9.json` unchanged; zero `fallbackToDestructiveMigration`.
- Production `app.personalsupervisor` (`versionCode=5`, `0.5.0`), 5 merged manifest permissions, production dependencies, backup exclusions, and CP-007F-R analytics formulas remain unchanged. Qualification variant `app.personalsupervisor.qual` (`Supervisor — QUAL`) has isolated `app.personalsupervisor.qual.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` and `app.personalsupervisor.qual.androidx-startup` (no `INTERNET`).
- Offline host verification (`:app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --offline` + `:app:assembleQual :app:assembleQualAndroidTest :app:lintQual -PtestBuildType=qual --offline`):
  - JVM: **22 suites, 137 passed, 0 failed, 0 skipped**.
  - Lint: debug **0 errors, 12 offline warnings**; qual **0 errors, 8 offline warnings**.
  - `app-debug.apk`: `33,438,489` B, SHA-256 `54DF25A095BD4DCB26BEE70EE35B81CEA9F5335FB3D4C860EEA6874033DD1450`.
  - `app-debug-androidTest.apk`: `3,592,750` B, SHA-256 `729D958C2545D56770559AF68B8C6D37B0A3BF504100149C7C3C84C32C98F1F4`.
  - `app-qual.apk`: `30,896,085` B, SHA-256 `C1FAC5A85BBB3D9234CCE1B11C7B5E9BD4D26F3A05A25CBB50FC0833ED320617`.
  - `app-qual-androidTest.apk`: `4,047,882` B, SHA-256 `85905B2E2105060E91486DAC87E25DEB72212A071AF9F4981D24630D62EAF820`.
- Physical QUAL verification on Acer Iconia P10-11 (Evolution X 15.0 / API 35): targeted **15/15 passed** (`12.107s`); full `app.personalsupervisor.data` **81 discovered — 78 passed, 3 opt-in skipped, 0 failed** (`73.117s`); live `app.personalsupervisor` (`appId=10595`, `ceDataInode=2338861`) untouched. Interactive UI tests on Acer (keyguard locked) and OPPO Reno2 F (not attached) remain unavailable/partial.


## Order 008E

- Starting CP-008D baseline: `e2f26f5374a3515e345b21b7f8fc9bd94df5f7fc`. Room schema 10 (`1.json`–`10.json`), `app.personalsupervisor` v0.5.0 (5), production dependencies, 5 merged manifest permissions, backup exclusions, and CP-007F-R `AccountabilityAnalytics` formulas unchanged.
- Added `docs/AGENCY_FEEDBACK_CONTRACT.md`, `domain/AgencyFeedback.kt` (`AGENCY_FEEDBACK_VERSION = 1`), `ui/AfterActionReviewScreen.kt` (entry via `"After-action review"` in `AnalyticsScreen.kt` / `SupervisorApp.kt`), E4 non-secret owner preference export fields in `DataExportRepository.kt`, and `AgencyFeedbackTest` (+3 JVM tests).
- Offline host verification (`debug` + `qual` builds, JVM tests, lint):
  - JVM: **23 suites, 140 passed, 0 failed, 0 skipped** (including 500-activity synthetic performance check).
  - Lint: debug **0 errors, 12 warnings**; qual **0 errors, 8 warnings**.
  - `app-debug.apk`: `33,438,489` B, SHA-256 `14F3B0336B2D2FBA82BE9CB8681356933AA9E152F38AC8A55CC9B3E8F9F4DA13`.
  - `app-debug-androidTest.apk`: `3,593,166` B, SHA-256 `694035A212CC21D2FDC854931A6446D7E9FD398C4C691D0DE55382FEC07C2DDF`.
  - `app-qual.apk`: `30,988,085` B, SHA-256 `C8484543C7C157D4E410D9F526CA5A66A1C4E88569D04B44C1B308E34AA21352`.
  - `app-qual-androidTest.apk`: `3,899,530` B, SHA-256 `E0DB55EF9B230260922D99914FB6DFC5BC5BAA3779758DF904331D0C30786289`.
- Physical QUAL verification on Acer Iconia P10-11 (Evolution X 15.0 / API 35): targeted `OperationalAndExportRepositoryTest` **3/3 passed**; live `app.personalsupervisor` untouched; interactive UI tests not repeated behind locked keyguard; OPPO Reno2 F not attached.


## Order 008F

- Starting CP-008E baseline: `1e69e73f89481313907970af2729a92660fdc783`. Room schema 10 (`1.json`–`10.json`), `app.personalsupervisor` v0.5.0 (5), production dependencies, 5 merged manifest permissions, backup exclusions, and CP-007F-R `AccountabilityAnalytics` formulas unchanged.
- Added `docs/INTEGRATED_COMMAND_CENTER_CONTRACT.md`, `domain/IntegratedCommandCenter.kt` (`INTEGRATED_COMMAND_CENTER_VERSION = 1`), `IntegratedAgencyOverviewCard` wired into `AdaptiveCommandCenter.kt` / `SupervisorApp.kt`, `IntegratedCommandCenterTest` (+3 JVM), and `IntegratedCommandCenterUiTest` (Compose).
- Offline host verification (`debug` + `qual` builds, JVM tests, lint):
  - JVM: **24 suites, 143 passed, 0 failed, 0 skipped**.
  - Lint: debug **0 errors, 12 warnings**; qual **0 errors, 8 warnings**.
  - `app-debug.apk`: `33,438,489` B, SHA-256 `7DD009BBF35A688C73472DA45160C30386D950205A16AFD9AD739743A55C53B8`.
  - `app-debug-androidTest.apk`: `3,593,166` B, SHA-256 `B5FBFE401C348521A56AEADB0D36F4AE6D0F25654EB44D4B0A8E02EA10AAE10F`.
  - `app-qual.apk`: `31,015,577` B, SHA-256 `66F7024E6B8C6D56BE0E46833EAB3995941A90A02E3D073D6BAA0208B93969E6`.
  - `app-qual-androidTest.apk`: `3,899,530` B, SHA-256 `ADB9A7C869D57F976C3E7C55D68EA2D25680167E5553EF944EEC7EEA016CEE59`.
- Physical QUAL verification on Acer Iconia P10-11 (Evolution X 15.0 / API 35): full `app.personalsupervisor.data` **81 discovered — 78 passed, 3 opt-in skipped, 0 failed**; live `app.personalsupervisor` untouched; interactive UI tests not repeated behind locked keyguard; OPPO Reno2 F not attached.


## Order 008F.1

- Starting CP-008F candidate: `2596d5b6b25b5fe6f647072c6769a5782fad9506`.
- Unlocked physical Acer UI run caught a real duplicate `Owner-endorsed plan` label in Expanded layout (`AuthorityUiTest#activeTimerAndEndorsedPlanAreBothSurfacedInCompactAndExpandedLayouts`); removed the redundant line from `IntegratedAgencyOverviewCard` in `ui/AdaptiveCommandCenter.kt`.
- Rebuilt & verified offline (`:app:testDebugUnitTest :app:assembleDebug :app:assembleQual :app:lintDebug :app:lintQual --offline`): JVM **143/143 passed**, lint debug **0 errors / 12 warnings**, lint qual **0 errors / 8 warnings**, Room schema 10 & 5 permissions unchanged.
  - `app-debug.apk`: `33,438,489` B, SHA-256 `F8C1761F83CB971D638B2593916E1AA3A3529D0E24333EC356AC080ABF728EE5`.
  - `app-debug-androidTest.apk`: `3,593,166` B, SHA-256 `B5FBFE401C348521A56AEADB0D36F4AE6D0F25654EB44D4B0A8E02EA10AAE10F`.
  - `app-qual.apk`: `31,014,493` B, SHA-256 `E6D607AA1BF24A0E04D42CCF758E18294891DE3EE43733E5A5DCDB309A094CDA`.
  - `app-qual-androidTest.apk`: `3,899,530` B, SHA-256 `ADB9A7C869D57F976C3E7C55D68EA2D25680167E5553EF944EEC7EEA016CEE59`.
- Unlocked physical qualification results:
  - **Acer Iconia P10-11 (Evolution X 15.0 / API 35):** `data` **78/81** (+3 skips, `73.193s`) + `ui` **19/22** (+3 skips, **0 failures**, `43.293s`); live QUAL cold relaunch `2491 ms` / `2504 ms`, temp `20.6°C`; live `app.personalsupervisor` untouched.
  - **OPPO Reno2 F (LineageOS 23.2 / API 36):** `data` **78/81** (+3 skips, **0 failures**, `84.204s`); live QUAL cold relaunch `2994 ms` / `2903 ms` / `2100 ms`, temp `24.1°C`; `ui` (22 cases) blocked by Espresso `InputManager.getInstance()` reflection incompatibility on LineageOS API 36 GSI; live `app.personalsupervisor` untouched.


## Order 008G — Device Amendment 01 (Docs-Only Qualification on Ratified CP-008F `0eccb651`)

- Qualified exact ratified CP-008F QUAL APKs (`app-qual.apk` SHA-256 `E6D607AA...`, `app-qual-androidTest.apk` SHA-256 `ADB9A7C8...`, zero code or schema changes) on **Sony Xperia XZ3 SOV39** (`LineageOS 22.2-20261201-NIGHTLY-akatsuki`, Android 15 / API 35, `arm64-v8a`, `1440x2880` @ `480dpi`):
  - `data` QUAL: **81 discovered — 78 passed, 3 opt-in skipped, 0 failed** (`45.293s`).
  - `ui` QUAL (awake & unlocked): **22 discovered — 19 passed, 3 opt-in skipped, 0 failed** (`36.592s`).
  - Combined: **103 discovered — 97 passed, 6 opt-in skipped, 0 failed**.
  - Awake cold launch `1139 ms`, warm re-delivery `10 ms`, charging battery `43% → 52%`, temp `35.2°C → 40.0°C`; `app.personalsupervisor` absent/untouched (`app.personalsupervisor.qual` `appId=10185`, `ceDataInode=1876198`).
- **Nokia 6.1 Plus** deferred to later session per owner instruction (`"nokia later"`). **Acer Iconia P10-11** retains ratified CP-008F `97/103` automated evidence (`app.personalsupervisor` untouched). **OPPO Reno2 F** reassigned to entertainment/experimental hardware.


## Order 008G — G0/T02 Sony Xperia XZ3 Manual Readiness & Pilot Handoff (Docs-Only)

- Executed G0/T02 manual readiness walkthrough on awake, unlocked **Sony Xperia XZ3 SOV39** (`app.personalsupervisor.qual`, `appId=10185`, `AC powered: true`, `100%`, `28.2°C`; `app.personalsupervisor` absent):
  - Verified manual timer start without mission (`G0 synthetic timer`), daily mission save (`G0 synthetic mission`), and **`am force-stop app.personalsupervisor.qual` + cold relaunch** (`663 ms`) preserving live active timer (`Measured`) and saved mission in the UI.
  - Verified `Stop and save`, `After-action review` (`Weekly review` → `Skip review`), live Privacy Mode toggle (`Mission: Private daily mission (Selected)`), Settings FR-10 SAF export (`Exported 2275 bytes (UTF-8 JSON, schema 10).`) & SAF cancel (`Export cancelled. No file was written.`), and in-app deletion of all synthetic test records.
  - Authored `docs/OWNER_OPERATING_GUIDE.md` covering normal use, manual FR-10 JSON export for AI-assisted analysis, and the voluntary G1 behavioral pilot handoff.


## Order 008F.2 — CP-008F.2 Universal Deployment (`Human Agency`, Code `a8dbffd8`)

- Merged `polish/008f2-p1.3` (`ffc0f0cd`) into `main` via fast-forward and ratified `CP-008F.2` (148/148 JVM tests passing, 0 lint errors, Room schema 10 & 5 permissions frozen).
- Deployed Option 1 `app-debug.apk` (`33,438,916` B, SHA-256 `47E3305318282E47628E92BC04EA2FE0CAD9459A441E2EEF4D17765039E0646E`, label `Human Agency`, `app.personalsupervisor` `0.5.0`/`5`):
  - **Sony Xperia XZ3 SOV39:** Installed cleanly (`appId=10187`), single cold launch `1495 ms`, removed `app.personalsupervisor.qual` & `.qual.test`.
  - **Acer Iconia P10-11:** Upgraded in-place (`appId=10595`), single cold launch `3067 ms` (Expanded 3-column layout), retained isolated `app.personalsupervisor.qual` (`appId=10601`).
- See `docs/008F2_P3_DEPLOYMENT_CHECKPOINT.md` for full checkpoint and retained boundaries.


- `2026-12-16` (`CP-008I.1`, `main` / code `dcbe771f`): Ratified `008F.3` (Calm Precision design system), `008H.1` (Local Snapshot Sync), and `008I.1` (Sleep Logs & Analysis schema 10→11 + Dedicated Maintenance Tab). `156/156` JVM unit tests, `0` lint errors (`12` debug / `8` QUAL warnings), `SleepMigrationTest` `1/1` passed on Acer QUAL, `24/27` (`3` opt-in skipped) UI QUAL on Acer. Debug APK `33,438,916` bytes (`E898B56C269644F142D724046536BC61A80070D42984EF05FC74965750403C7E`) installed in-place (`adb install -r`) on Acer (`ceDataInode=2338861` preserved, cold launch `3645 ms`); Sony Xperia XZ3 (`QV713TCL1L`) pending reconnection.


- `2026-12-18` (`CP-008J.1`, `main` / code `3ff8f3b2`): Ratified `008J.1` (1-tap Habit Tracker schema 11→12, Sync v12, Command Center simplification & plain-English copy cleanup). `161/161` JVM unit tests, `0` lint errors (`12` debug / `8` QUAL warnings, `1` hint), `HabitMigrationTest` `1/1` passed on Acer QUAL, `24/27` (`3` opt-in skipped) UI QUAL on Acer. Debug APK `33,438,916` bytes (`856E4D88A0C0F62C4C9D512E8199A3BAFB52DE6891CF3D3C1E693C973A604543`) installed in-place (`adb install -r`) on both Acer (`ceDataInode=2338861` preserved, launch `3435 ms`) and Sony Xperia XZ3 (`ceDataInode=1876518` preserved, launch `1506 ms`).
