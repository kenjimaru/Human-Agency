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
