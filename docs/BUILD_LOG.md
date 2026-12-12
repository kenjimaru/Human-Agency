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
