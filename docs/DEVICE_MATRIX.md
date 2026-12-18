# Device matrix

T0 audit on 2026-12-12. Physical device inventory was verified through ADB. USB and wireless ADB on the OPPO matched the same hardware serial, which is omitted here.

| Device | Observed software | T0 coverage |
| --- | --- | --- |
| Samsung Galaxy A33 5G | Unobserved | Primary target. No ADB transport. |
| OPPO Reno2 F | LineageOS 23.2 GSI, Android 16 / API 36 | Primary target. ADB reachable over USB and wireless. Android lock screen prevented dashboard verification. |
| Sony Xperia XZ3 SOV39 | Expected LineageOS 22.2 | No ADB transport. |
| Nokia 6.1 Plus | Expected LineageOS 21 | No ADB transport. |
| Acer Iconia P10-11 | Evolution X GSI build, Android 15 / API 35. Vendor properties identify P10-11 / Frontier. | ADB reachable. Android lock screen prevented dashboard verification. Final ROM pending. |
| Android emulator | Android 16 / API 36, AOSP x86_64, 2560 × 1600 | Passed debug APK install and offline cold launch. UI hierarchy contained the dashboard readiness text. |

API 31 is the configured installation floor. Minimum-API runtime behavior and physical phone and tablet layouts remain unverified. The RDFIT WATCH4 PRO and Bluetooth earbuds are future integrations.

## T1 verification

- The OPPO Reno2 F (API 36) and Acer Iconia P10-11 (API 35) were reachable over ADB and reported the Android lock screen. No test APK was installed on either device.
- The Samsung Galaxy A33 5G, Xperia XZ3 and Nokia 6.1 Plus were absent from the ADB inventory.
- The API 36 AOSP x86_64 emulator was available for offline instrumentation and UI testing. Physical layouts, the API 31 floor, and OEM-specific device-to-device backup behavior remain unverified.

## Development Order 003 — qualification on 2026-12-13

| Environment | Result | Coverage or blocker |
| --- | --- | --- |
| Samsung Galaxy A33 5G | Unqualified | No ADB transport. |
| OPPO Reno2 F, LineageOS 23.2 GSI / API 36 | Qualified for tested workflows | T0 installed and launched, upgraded in place, then qualified over USB with no active default network. |
| AOSP x86_64 emulator / API 31 | Qualified | Offline upgrade, instrumentation and full UI harness in landscape and portrait. |
| Acer Iconia P10-11, Evolution X GSI / API 35 | Qualified for tested workflows | T0 installed and launched, upgraded in place, then qualified over USB with no active default network. |
| AOSP x86_64 emulator / API 36 | Regression passed | Offline upgrade, instrumentation and full UI harness in landscape and portrait. |
| Sony Xperia XZ3 SOV39 | Unqualified | No ADB transport. |
| Nokia 6.1 Plus | Unqualified | No ADB transport. |

The OPPO and Acer were locked at initial inventory and accessible later in the session. Physical results apply to the observed ROMs and builds. See [build log](BUILD_LOG.md) for functional coverage, measurements and remaining verification limits.

## Development Order 006F

| Environment | Result |
| --- | --- |
| API 35 AOSP emulator | Passed compact, medium and expanded synthetic window layouts and 22 instrumentation tests. |
| Acer Iconia P10-11 | Not available for a 006F physical qualification in this workspace. |
| OPPO Reno2 F | No repeated Espresso attempt; prior vendor-runtime incompatibility remains explicitly documented. |
| API 31 emulator | Unavailable. |
| Galaxy A33 5G | Unqualified; qualification remains deferred. |

## Development Order 004

| Environment | Result |
| --- | --- |
| API 31 AOSP emulator | Passed offline populated APK upgrade, timer process recovery, manual entry and all 10 instrumentation tests. |
| API 36 AOSP emulator | Passed the same offline upgrade and UI regression and all 10 instrumentation tests. |
| OPPO Reno2 F / API 36 | Upgraded over USB. Offline launch and all 10 instrumentation tests passed. |
| Acer Iconia P10-11 / API 35 | Upgraded over USB. Offline launch, all 10 instrumentation tests and timer UI smoke passed. |
| Samsung Galaxy A33 5G | Unqualified. No ADB transport. |
| Sony Xperia XZ3 and Nokia 6.1 Plus | Unqualified. No ADB transport. |

The API 31 emulator passed a real reboot recovery check with an active timer. Both physical devices passed force-stop timer recovery and measured history checks. The Acer also passed a landscape dashboard smoke check.

## Development Order 005

| Environment | Result |
| --- | --- |
| API 31 AOSP emulator | Passed offline populated APK upgrade, active timer preservation, plan proposal and acceptance, revision preservation and all 13 instrumentation tests. |
| API 36 AOSP emulator | Passed the same offline upgrade and planning UI flow and all 13 instrumentation tests. |
| OPPO Reno2 F / API 36 | Offline launch, planning and preferences navigation and all 13 instrumentation tests passed. |
| Acer Iconia P10-11 / API 35 | Offline launch, planning and preferences navigation and all 13 instrumentation tests passed. |
| Samsung Galaxy A33 5G | Unqualified. Qualification deferred by the owner. |
| Sony Xperia XZ3 and Nokia 6.1 Plus | Unqualified. No ADB transport. |

## Development Order 007A

| Environment | Result |
| --- | --- |
| API 35 AOSP emulator | Passed 25 instrumentation tests after schema 5 and accountability UI integration. |
| API 31 AOSP emulator | Unavailable. |
| API 36 AOSP emulator | Unavailable. |
| OPPO Reno2 F | Not repeated; prior Espresso incompatibility remains documented. |
| Acer P10-11 | Unavailable. |
| Galaxy A33 5G | Deferred by owner. |

## Development Order 007B

| Environment | Result |
| --- | --- |
| API 31 AOSP | Full Android suite reported 28 with no failures. Offline accountability and policy navigation passed at 130 percent font scale. |
| API 36 AOSP | Full Android suite reported 28 with no failures. Offline screenshot fixture, adaptive report restoration and simplified privacy verified. |
| Acer Iconia P10-11, API 35 | Offline repository suite reported 21 with no failures. Accountability and policy navigation passed. |
| OPPO Reno2 F, API 36 | Locked at qualification. 007B unverified on this device. |
| Galaxy A33 5G | Qualification deferred. |

Test totals include the opt-in synthetic seed, skipped in normal runs. Physical UI verification used navigation without capturing personal screens.

## 2026-12-13 — Order 007C notification qualification

| Environment | Result for 007C |
| --- | --- |
| API 31 AOSP emulator | Settings opt-in, test notification, background checkpoint notification, checkpoint deep link, report submission, snooze, pause suppression and background process restart verified. Clock and timezone broadcasts reconciled successfully. Doze and Battery Saver observations were limited. |
| API 36 AOSP emulator | Explicit runtime permission denial and subsequent grant, Settings test notification, background checkpoint notification, private and public notification content, checkpoint deep link, report submission, later permission revocation, force-stop recovery and reboot recovery verified. |
| Acer Iconia P10-11, API 35 | ADB-visible and keyguard showing. No installation or 007C runtime inspection. Custom ROM notification behavior remains unqualified. |
| OPPO Reno2 F, API 36 | ADB-visible and keyguard showing. No installation or 007C runtime inspection. Custom ROM notification behavior remains unqualified. |
| Galaxy A33 5G | Deferred by the assignment. |

All live notification fixtures were synthetic and ran on disposable emulators. The earlier device matrix still applies to earlier orders. Timing and execution-state evidence is in the [build log](BUILD_LOG.md).

## Order 007D.2e

| Environment | Result |
| --- | --- |
| API 31 AOSP emulator-5582 | Repository and migration suite passed |
| API 36 AOSP emulator-5580 | Repository and migration suite passed |
| Acer Iconia P10-11, API 35 | Repository and migration suite passed |
| OPPO Reno2 F, API 36 | Repository and migration suite passed via wireless ADB |
| Galaxy A33 5G | Deferred |

Each run reported 34 cases with 33 passed and one opt-in screenshot fixture skipped. Physical-device installs used adb install -r and instrumentation created isolated synthetic databases without clearing application data.

## Order 007D.3

| Environment | Result |
| --- | --- |
| API 31 AOSP | 56 passed, two opt-in fixtures skipped. Expanded capture passed separately |
| API 36 AOSP | 56 passed, two opt-in fixtures skipped. Compact captures recorded with synthetic data |
| Acer Iconia P10-11, API 35 | Five UI and navigation tests passed, one opt-in capture skipped |
| OPPO Reno2 F, API 36 | 31 repository and migration tests passed. Compose UI input injection remains unqualified |
| Galaxy A33 5G | Deferred |

Both physical installs used adb install -r. Instrumentation used synthetic databases for supervision. The OPPO command adb shell am instrument -w -r with the SupervisionUiTest and NavigationUiTest class filter failed in Espresso InputManagerEventInjectionStrategy.java at line 5 with NoSuchMethodException for android.hardware.input.InputManager.getInstance. The launch fallback returned successfully but the accessibility hierarchy did not expose the panel.

## Order 007D.4

| Environment | Result |
| --- | --- |
| API 31 AOSP (`emulator-5582`) | Full Android suite reported 72 cases (68 passed, 4 opt-in fixtures skipped, 0 failures). Post-fix `ProactiveSupervisionIntegrationTest` passed (11 cases: 10 passed, 1 opt-in skipped). WorkManager `SystemJobService` jobs registered in `jobscheduler`. |
| API 36 AOSP (`emulator-5580`) | Full Android suite reported 72 cases (68 passed, 4 opt-in fixtures skipped, 0 failures). Post-fix `ProactiveSupervisionIntegrationTest` passed (11 cases: 10 passed, 1 opt-in skipped). Live opt-in `seed007d4` check verified real Android notification `id=701` (`tag=supervision-...`, `vis=PRIVATE`, generic `publicVersion`, 1 action `Review`, title `Supervisory review available`). |
| Acer Iconia P10-11, API 35 | Installed with `adb install -r` preserving personal app data. Repository and proactive integration suite (`app.personalsupervisor.data`) reported 59 cases (56 passed, 3 opt-in fixtures skipped, 0 failures); post-fix `ProactiveSupervisionIntegrationTest` passed (11 cases: 10 passed, 1 opt-in skipped). WorkManager `SystemJobService` job observed in `jobscheduler`. Screen remained locked (`mDreamingLockscreen=true`), so interactive UI tests were not run. |
| OPPO Reno2 F, API 36 | Unavailable over ADB during this run (not attached). Known Espresso input-injection incompatibility remains a separate qualification issue. |
| Galaxy A33 5G | Deferred by owner instruction; untouched. |

## Order 007F-R Phase V

| Environment | Result |
| --- | --- |
| API 31 AOSP (`AXIS_V_API31`, `127.0.0.1:5583`) | Installed `system-images;android-31;default;x86_64` (rev 5) and created dedicated AVD `AXIS_V_API31` (`pixel_5`). Suite reported 87 cases: **81 passed, 5 opt-in skipped, 1 failed** (`NavigationUiTest.dashboardPreferencesAreAvailable` at `NavigationUiTest.kt:78` because `SettingsContent` in `SupervisorApp.kt` is a non-scrollable `Column` and `"Simplify task titles and sensitive details"` falls off-screen on a Pixel 5 phone viewport). Live OS checks verified `NotificationRecord` `id=701`, shade tap -> `MainActivity` + cancel, `am kill` WorkManager job survival, real `adb reboot` WorkManager recovery (`JOB #u0a105/13`, `#u0a105/67`), and Battery Saver toggle/restore (`1 -> 0`). Doze `force-idle` reported `Unable to go deep idle; not enabled` on the AOSP image. |
| API 36 AOSP (`AXIS_T0_API36`, `127.0.0.1:5581`) | Restored `system-images;android-36;default;x86_64` (rev 2) reusing `AXIS_T0_API36`. Full instrumentation suite passed: **87 cases (82 passed, 5 opt-in skipped, 0 failures)**. Live OS checks verified `NotificationRecord` `id=701`, `am kill` job survival (`u0a152/13`), Battery Saver toggle/restore (`1 -> 0`), and Doze `Unable to go deep idle; not enabled`. |
| Acer Iconia P10-11, OPPO Reno2 F, Galaxy A33 5G | Outside authorized Phase V scope; untouched. |

## Order 007D.5

| Environment | Result |
| --- | --- |
| API 31 AOSP (`emulator-5582`) | Full instrumentation suite passed: 78 cases (74 passed, 4 opt-in fixtures skipped, 0 failures). Live OS verification posted `NotificationRecord` `id=701` (`accountability-assignments`, `vis=PRIVATE`, generic `publicVersion`, `actions=1`, title `Supervisory review available`), confirmed non-exported `SupervisionOpenActivity` rejects external `uid=2000` launch, and confirmed tapping the live notification in the shade cancels `id=701` and opens `MainActivity` displaying the proposal in the Command Center. |
| API 36 AOSP (`emulator-5580`) | Full instrumentation suite passed: 78 cases (74 passed, 4 opt-in fixtures skipped, 0 failures). Live OS verification posted `NotificationRecord` `id=701` (`accountability-assignments`, `vis=PRIVATE`, generic `publicVersion`, `actions=1`), and confirmed WorkManager `SystemJobService` jobs and active notification persist across ordinary `am kill`. |
| Acer Iconia P10-11, API 35 | Installed via `adb install -r` preserving personal app data. Repository and proactive qualification suite (`app.personalsupervisor.data`) passed: 65 cases (62 passed, 3 opt-in fixtures skipped, 0 failures). WorkManager `SystemJobService` job observed in `jobscheduler`. Screen remained locked (`mDreamingLockscreen=true`), so unlocked interactive UI, expanded layout, privacy-mode UI and screen-off notification tap tests remain pending owner unlock. |
| OPPO Reno2 F, API 36 | Not attached over ADB during this run. Root-cause investigation of `NoSuchMethodException: android.hardware.input.InputManager.getInstance` confirmed the failure originates in transitive `androidx.test.espresso:espresso-core:3.5.0` (pulled by `ui-test-junit4:1.8.3`), which predates Android 14–16's removal of hidden `InputManager.getInstance()` reflection — a test-framework issue rather than an application defect. |
| Galaxy A33 5G | Deferred by owner instruction; untouched. |

## Order 007F-R Phase V

| Environment | Result |
| --- | --- |
| API 31 AOSP (`AXIS_V_API31`, `127.0.0.1:5583`) | Installed `system-images;android-31;default;x86_64` (rev 5) and created dedicated AVD `AXIS_V_API31` (`pixel_5`). Suite reported 87 cases: **81 passed, 5 opt-in skipped, 1 failed** (`NavigationUiTest.dashboardPreferencesAreAvailable` at `NavigationUiTest.kt:78` because `SettingsContent` in `SupervisorApp.kt` is a non-scrollable `Column` and `"Simplify task titles and sensitive details"` falls off-screen on a Pixel 5 phone viewport). Live OS checks verified `NotificationRecord` `id=701`, shade tap -> `MainActivity` + cancel, `am kill` WorkManager job survival, real `adb reboot` WorkManager recovery (`JOB #u0a105/13`, `#u0a105/67`), and Battery Saver toggle/restore (`1 -> 0`). Doze `force-idle` reported `Unable to go deep idle; not enabled` on the AOSP image. |
| API 36 AOSP (`AXIS_T0_API36`, `127.0.0.1:5581`) | Restored `system-images;android-36;default;x86_64` (rev 2) reusing `AXIS_T0_API36`. Full instrumentation suite passed: **87 cases (82 passed, 5 opt-in skipped, 0 failures)**. Live OS checks verified `NotificationRecord` `id=701`, `am kill` job survival (`u0a152/13`), Battery Saver toggle/restore (`1 -> 0`), and Doze `Unable to go deep idle; not enabled`. |
| Acer Iconia P10-11, OPPO Reno2 F, Galaxy A33 5G | Outside authorized Phase V scope; untouched. |

## Order 007E

| Environment | Result |
| --- | --- |
| API 31 AOSP (`emulator-5582`) | Full instrumentation suite passed: 82 cases (77 passed, 5 opt-in fixtures skipped, 0 failures). Synthetic captures recorded for empty state (`007e-empty.png`), compact populated layout (`007e-compact-populated.png`) and expanded populated layout (`007e-expanded-populated.png`). |
| API 36 AOSP (`emulator-5580`) | Full instrumentation suite passed: 82 cases (77 passed, 5 opt-in fixtures skipped, 0 failures). Two-period `AnalyticsRepository.comparison(Last7Days)` completed in 38 ms on `Dispatchers.IO`. |
| Acer Iconia P10-11, API 35 | Installed via `adb install -r` preserving personal app data. Repository and analytics suite (`app.personalsupervisor.data`) passed: 66 cases (63 passed, 3 opt-in fixtures skipped, 0 failures). Two-period `AnalyticsRepository.comparison(Last7Days)` completed in 80 ms. Screen remained locked, so interactive tablet UI verification remains pending owner unlock. |
| OPPO Reno2 F, API 36 | Unavailable over ADB during this run. |
| Galaxy A33 5G | Deferred by owner instruction; untouched. |

## Order 007F-R Phase V

| Environment | Result |
| --- | --- |
| API 31 AOSP (`AXIS_V_API31`, `127.0.0.1:5583`) | Installed `system-images;android-31;default;x86_64` (rev 5) and created dedicated AVD `AXIS_V_API31` (`pixel_5`). Suite reported 87 cases: **81 passed, 5 opt-in skipped, 1 failed** (`NavigationUiTest.dashboardPreferencesAreAvailable` at `NavigationUiTest.kt:78` because `SettingsContent` in `SupervisorApp.kt` is a non-scrollable `Column` and `"Simplify task titles and sensitive details"` falls off-screen on a Pixel 5 phone viewport). Live OS checks verified `NotificationRecord` `id=701`, shade tap -> `MainActivity` + cancel, `am kill` WorkManager job survival, real `adb reboot` WorkManager recovery (`JOB #u0a105/13`, `#u0a105/67`), and Battery Saver toggle/restore (`1 -> 0`). Doze `force-idle` reported `Unable to go deep idle; not enabled` on the AOSP image. |
| API 36 AOSP (`AXIS_T0_API36`, `127.0.0.1:5581`) | Restored `system-images;android-36;default;x86_64` (rev 2) reusing `AXIS_T0_API36`. Full instrumentation suite passed: **87 cases (82 passed, 5 opt-in skipped, 0 failures)**. Live OS checks verified `NotificationRecord` `id=701`, `am kill` job survival (`u0a152/13`), Battery Saver toggle/restore (`1 -> 0`), and Doze `Unable to go deep idle; not enabled`. |
| Acer Iconia P10-11, OPPO Reno2 F, Galaxy A33 5G | Outside authorized Phase V scope; untouched. |

## Order 007F

| Environment | Result |
| --- | --- |
| API 31 AOSP (`emulator-5582`) | Full instrumentation suite passed: 85 cases (80 passed, 5 opt-in fixtures skipped, 0 failures), including 10-step end-to-end workflow and scaled performance benchmark (20/100/300 records: analytics 44/20/35 ms, context 50/34/41 ms, reconcile 1/1/0 ms). Real `adb reboot` confirmed WorkManager `SystemJobService` jobs (`u0a108/3138`, `u0a108/3178`) recovered without reopening the app. |
| API 36 AOSP (`emulator-5580`) | Full instrumentation suite passed: 85 cases (80 passed, 5 opt-in fixtures skipped, 0 failures), including 10-step end-to-end workflow and scaled performance benchmark (20/100/300 records: analytics 65/26/79 ms, context 42/32/53 ms, reconcile 2/1/1 ms). |
| Acer Iconia P10-11, API 35 | Installed via `adb install -r` preserving personal data. Data, E2E and performance suite (`app.personalsupervisor.data`) passed: 69 cases (66 passed, 3 opt-in fixtures skipped, 0 failures; 20/100/300 records: analytics 90/191/353 ms, context 118/178/245 ms, reconcile 3/6/5 ms). Device remained locked, so unlocked UI/notification tap checks remain pending owner unlock. |
| OPPO Reno2 F, API 36 | Unavailable over ADB during this run. Narrowly scoped `androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")` applied to address Android 14–16 `InputManager.getInstance()` test-framework incompatibility; physical verification pending device attachment. |
| Galaxy A33 5G | Deferred by owner instruction; untouched. |

## Order 007F-R Phase V

| Environment | Result |
| --- | --- |
| API 31 AOSP (`AXIS_V_API31`, `127.0.0.1:5583`) | Installed `system-images;android-31;default;x86_64` (rev 5) and created dedicated AVD `AXIS_V_API31` (`pixel_5`). Suite reported 87 cases: **81 passed, 5 opt-in skipped, 1 failed** (`NavigationUiTest.dashboardPreferencesAreAvailable` at `NavigationUiTest.kt:78` because `SettingsContent` in `SupervisorApp.kt` is a non-scrollable `Column` and `"Simplify task titles and sensitive details"` falls off-screen on a Pixel 5 phone viewport). Live OS checks verified `NotificationRecord` `id=701`, shade tap -> `MainActivity` + cancel, `am kill` WorkManager job survival, real `adb reboot` WorkManager recovery (`JOB #u0a105/13`, `#u0a105/67`), and Battery Saver toggle/restore (`1 -> 0`). Doze `force-idle` reported `Unable to go deep idle; not enabled` on the AOSP image. |
| API 36 AOSP (`AXIS_T0_API36`, `127.0.0.1:5581`) | Restored `system-images;android-36;default;x86_64` (rev 2) reusing `AXIS_T0_API36`. Full instrumentation suite passed: **87 cases (82 passed, 5 opt-in skipped, 0 failures)**. Live OS checks verified `NotificationRecord` `id=701`, `am kill` job survival (`u0a152/13`), Battery Saver toggle/restore (`1 -> 0`), and Doze `Unable to go deep idle; not enabled`. |
| Acer Iconia P10-11, OPPO Reno2 F, Galaxy A33 5G | Outside authorized Phase V scope; untouched. |

## Order 007F-R Phase Q

| Environment | Result |
| --- | --- |
| API 31 AOSP emulator | **Blocked / unavailable in this workstation session:** no API 31 AVD present in `C:\Users\Isamu\.android\avd` and no emulator running in `adb devices`. Not run; not classified as passed. |
| API 36 AOSP emulator (`AXIS_T0_API36`) | **Blocked / unavailable in this workstation session:** AVD failed to boot (`ERROR: This AVD's configuration is missing a kernel file!`; `system-images\android-36\default\x86_64` contains only `.installer`, missing `kernel-ranchu`). Live instrumentation, Doze, Battery Saver and reboot re-checks blocked until system images are restored. |
| Acer Iconia P10-11, API 35 | Explicitly deferred by Phase Q instruction (no APK deployed to physical hardware). |
| OPPO Reno2 F, API 36 | Explicitly deferred by Phase Q instruction and unattached over ADB. |
| Galaxy A33 5G | Deferred by owner instruction; untouched. |

## Order 007F-R Phase V

| Environment | Result |
| --- | --- |
| API 31 AOSP (`AXIS_V_API31`, `127.0.0.1:5583`) | Installed `system-images;android-31;default;x86_64` (rev 5) and created dedicated AVD `AXIS_V_API31` (`pixel_5`). Suite reported 87 cases: **81 passed, 5 opt-in skipped, 1 failed** (`NavigationUiTest.dashboardPreferencesAreAvailable` at `NavigationUiTest.kt:78` because `SettingsContent` in `SupervisorApp.kt` is a non-scrollable `Column` and `"Simplify task titles and sensitive details"` falls off-screen on a Pixel 5 phone viewport). Live OS checks verified `NotificationRecord` `id=701`, shade tap -> `MainActivity` + cancel, `am kill` WorkManager job survival, real `adb reboot` WorkManager recovery (`JOB #u0a105/13`, `#u0a105/67`), and Battery Saver toggle/restore (`1 -> 0`). Doze `force-idle` reported `Unable to go deep idle; not enabled` on the AOSP image. |
| API 36 AOSP (`AXIS_T0_API36`, `127.0.0.1:5581`) | Restored `system-images;android-36;default;x86_64` (rev 2) reusing `AXIS_T0_API36`. Full instrumentation suite passed: **87 cases (82 passed, 5 opt-in skipped, 0 failures)**. Live OS checks verified `NotificationRecord` `id=701`, `am kill` job survival (`u0a152/13`), Battery Saver toggle/restore (`1 -> 0`), and Doze `Unable to go deep idle; not enabled`. |
| Acer Iconia P10-11, OPPO Reno2 F, Galaxy A33 5G | Outside authorized Phase V scope; untouched. |

## Order 007F-R Phase V.1

| Environment | Result |
| --- | --- |
| API 31 AOSP (`AXIS_V_API31`, `127.0.0.1:5583`) | Full instrumentation suite passed: **87 cases (82 passed, 5 opt-in skipped, 0 failures)** in `111.953s` after fixing **D-V01** (`SettingsContent` `verticalScroll`). Targeted `NavigationUiTest#dashboardPreferencesAreAvailable` also passed under `font_scale=1.3` (`8.855s`) and expanded `1920x1200` / `240dpi` (`7.986s`), with display/font settings restored. |
| API 36 AOSP (`AXIS_T0_API36`, `127.0.0.1:5581`) | Full instrumentation suite passed: **87 cases (82 passed, 5 opt-in skipped, 0 failures)** in `356.062s`. |
| Acer Iconia P10-11, OPPO Reno2 F, Galaxy A33 5G | Outside authorized Phase V.1 scope; untouched. |


## Order 008A

| Environment | Result |
| --- | --- |
| API 31 AOSP (`AXIS_V_API31`, `127.0.0.1:5583`) | Full instrumentation suite passed: **90 cases (85 passed, 5 opt-in skipped, 0 failures)** in `118.669s`, including 3 new `AuthorityUiTest` cases and hardened `NavigationUiTest.dashboardPreferencesAreAvailable` (semantic switch selector + JUnit assertions). |
| API 36 AOSP (`AXIS_T0_API36`, `127.0.0.1:5581`) | Full instrumentation suite passed: **90 cases (85 passed, 5 opt-in skipped, 0 failures)** in `302.09s`. |
| Acer Iconia P10-11, OPPO Reno2 F, Galaxy A33 5G | Outside authorized 008A scope; deferred and untouched. |


## Order 008A.1 & 008A.2

| Environment | Result |
| --- | --- |
| API 31 AOSP (`AXIS_V_API31`, `127.0.0.1:5583`) | 5/5 consecutive concurrency iterations (`3/3` tests each) passed; full instrumentation suite passed: **92 cases (87 passed, 5 opt-in skipped, 0 failures)** in `123.959s`, including updated `TaskRepositoryTest` backup-XML check and new deterministic delivery-claim tests. |
| API 36 AOSP (`AXIS_T0_API36`, `127.0.0.1:5581`) | 5/5 consecutive concurrency iterations (`3/3` tests each) passed; full instrumentation suite passed: **92 cases (87 passed, 5 opt-in skipped, 0 failures)** in `452.356s`. |
| Acer Iconia P10-11, OPPO Reno2 F, Galaxy A33 5G | Outside authorized 008A.1/008A.2 scope; deferred and untouched. |


## Order 008B

| Environment | Result |
| --- | --- |
| API 31 AOSP (`AXIS_V_API31`, `127.0.0.1:5583`) | Full instrumentation suite passed: **93 cases (88 passed, 5 opt-in skipped, 0 failures)** in `52.444s` (including new `BehavioralObservationUiTest`). |
| API 36 AOSP (`AXIS_T0_API36`, `127.0.0.1:5581`) | Full instrumentation suite passed: **93 cases (88 passed, 5 opt-in skipped, 0 failures)** in `214.077s`. |
| Acer Iconia P10-11, OPPO Reno2 F, Galaxy A33 5G | Outside authorized 008B scope; deferred and untouched. |


## Order 008C

| Environment | Result |
| --- | --- |
| API 31 AOSP (`AXIS_V_API31`, `127.0.0.1:5583`) | C0 targeted N-01/N-02: 3/3 iterations (`5/5` tests each) passed; C1 `DecisionSupportUiTest` passed (`4.042s`); full instrumentation suite passed: **96 cases (91 passed, 5 opt-in skipped, 0 failures)** in `67.694s`. |
| API 36 AOSP (`AXIS_T0_API36`, `127.0.0.1:5581`) | C0 targeted N-01/N-02: 3/3 iterations (`5/5` tests each) passed after fresh emulator restart; C1 `DecisionSupportUiTest` passed (`8.721s`); full instrumentation suite passed: **96 cases (91 passed, 5 opt-in skipped, 0 failures)** in `134.606s`. |
| Acer Iconia P10-11, OPPO Reno2 F, Galaxy A33 5G | Outside authorized 008C scope; deferred and untouched. |


## Order 008C.1

| Environment | Result |
| --- | --- |
| API 31 AOSP (`AXIS_V_API31`, `emulator-5582`) | Targeted migration/repository/UI run (`StrategicMissionRepositoryTest`, `DecisionSupportUiTest`, `PlanningRepositoryTest`): **12/12 passed** (`9.234s`). Full instrumentation suite passed: **98 cases (93 passed, 5 opt-in skipped, 0 failures)** in `56.41s`. |
| API 36 AOSP (`AXIS_T0_API36`, `emulator-5580`) | Full instrumentation suite passed sequentially: **98 cases (93 passed, 5 opt-in skipped, 0 failures)** in `74.207s`. |
| Acer Iconia P10-11, OPPO Reno2 F, Galaxy A33 5G | Outside authorized 008C.1 scope; deferred and untouched. |


## Order 008D (Physical-device-first policy)

| Environment | Result |
| --- | --- |
| Acer Iconia P10-11 (`EvolutionX-15.0-20250330--10.3.1-Vanilla-Unofficial`, Android 15 / API 35, `1200x2000` @ `240dpi`) | Read-only non-root ADB inventory completed. **Instrumentation BLOCKED by §3 isolation safeguard:** live `app.personalsupervisor` (`versionCode=5`, `0.5.0`, last updated `2026-12-14 02:10:19`, schema 8) is installed in `User 0 (Owner)` (single user) and screen is locked (`isKeyguardShowing=true`). Installing schema-9 APK would irreversibly upgrade live owner data without separate authorization or an isolated test `applicationIdSuffix`. Zero installs, zero root actions, zero data changes performed. |
| OPPO Reno2 F (LineageOS) | **Unavailable:** not attached over ADB during this session. |
| Galaxy A33 5G | Out of scope; untouched. |
| AOSP API 31 / API 36 emulators | Routine emulator qualification discontinued per owner-directed physical-first policy; prior CP-008C API 31/36 results (`93/98` each) remain historical evidence only, not fresh 008D runtime coverage. |


## Order 008D.1 (Isolated `app.personalsupervisor.qual` physical qualification)

| Environment | Result |
| --- | --- |
| Acer Iconia P10-11 (`EvolutionX-15.0-20250330--10.3.1-Vanilla-Unofficial`, Android 15 / API 35, `1200x2000` @ `240dpi`) | Installed ONLY `app.personalsupervisor.qual` (`appId=10601`, `ceDataInode=2355123`) and `app.personalsupervisor.qual.test`; live `app.personalsupervisor` (`appId=10595`, `versionCode=5`, `lastUpdateTime=2026-12-14 02:10:19`, `ceDataInode=2338861`) verified 100% untouched before & after. Targeted QUAL suite (`OperationalAndExportRepositoryTest`, `StrategicMissionRepositoryTest`, `PlanningRepositoryTest`, P3 live-lease barrier): **15/15 passed** (`12.107s`). Isolated `am force-stop app.personalsupervisor.qual` executed. Full `app.personalsupervisor.data` QUAL suite: **81 discovered — 78 passed, 3 inherited opt-in skipped (`seed007b`, `seed007c`, `seed007d4`), 0 failed** (`73.117s`). Interactive UI suite (`app.personalsupervisor.ui`, 21 tests) unavailable while keyguard locked (`isKeyguardShowing=true`; zero keyguard bypass attempted). |
| OPPO Reno2 F (LineageOS) | **Unavailable:** Not attached over ADB during this session. Compact phone UI & hardware qualification remain unavailable/partial. |
| Galaxy A33 5G | Out of scope; untouched. |
| AOSP API 31 / API 36 emulators | Not run (physical-first policy; prior CP-008C results remain historical evidence only). |


## Order 008E (CP-008D bounded baseline ratified; interactive physical gates carried to 008F at latest)

| Environment | Result |
| --- | --- |
| Acer Iconia P10-11 (`EvolutionX-15.0-20250330--10.3.1-Vanilla-Unofficial`, Android 15 / API 35, `1200x2000` @ `240dpi`) | Single readiness check confirmed `isKeyguardShowing=true`; interactive UI tests were **not** repeated behind the locked keyguard. Installed updated `app.personalsupervisor.qual` + `app.personalsupervisor.qual.test` and ran targeted `OperationalAndExportRepositoryTest` (verifying E4 non-secret owner preference export): **3/3 passed**. Live `app.personalsupervisor` (`appId=10595`, `ceDataInode=2338861`) verified untouched before & after. |
| OPPO Reno2 F (LineageOS) | **Unavailable:** Not attached over ADB during this session; carried to integrated 008F gate at latest. |
| Galaxy A33 5G | Out of scope; untouched. |
| AOSP API 31 / API 36 emulators | Not run (physical-first policy). |


## Order 008F (Integrated Command Center — physical qualification)

| Environment | Result |
| --- | --- |
| Acer Iconia P10-11 (`EvolutionX-15.0-20250330--10.3.1-Vanilla-Unofficial`, Android 15 / API 35, `1200x2000` @ `240dpi`) | Installed final 008F `app.personalsupervisor.qual` + `app.personalsupervisor.qual.test`; live `app.personalsupervisor` (`appId=10595`, `ceDataInode=2338861`) verified 100% untouched before & after. Full `app.personalsupervisor.data` QUAL suite (81 tests including scaled 20/100/300 performance benchmark): **78 passed, 3 inherited opt-in skipped, 0 failed**. Keyguard remained locked (`isKeyguardShowing=true`); interactive `app.personalsupervisor.ui` (22 tests), live Activity relaunch, and SAF picker walkthrough were **not** repeated behind the locked keyguard and remain **BLOCKED**. |
| OPPO Reno2 F (LineageOS) | **BLOCKED / UNAVAILABLE:** Not attached over ADB during this session. |
| Galaxy A33 5G | Out of scope; untouched. |
| AOSP API 31 / API 36 emulators | Not run (physical-first policy; prior API 31/36 coverage remains historical only). |


## Order 008F.1 (Unlocked physical QUAL qualification on Acer & OPPO)

| Environment | Result |
| --- | --- |
| Acer Iconia P10-11 (`EvolutionX-15.0-20250330--10.3.1-Vanilla-Unofficial`, Android 15 / API 35, `1200x2000` @ `240dpi`) | Unlocked (`isKeyguardShowing=false`). Initial UI run caught a real duplicate `Owner-endorsed plan` label in Expanded layout (`AuthorityUiTest#activeTimerAndEndorsedPlanAreBothSurfacedInCompactAndExpandedLayouts`), resolved by removing the redundant line from `IntegratedAgencyOverviewCard`. Final QUAL results: **`data` 81 discovered (78 passed, 3 opt-in skipped, 0 failed, `73.193s`) + `ui` 22 discovered (19 passed, 3 opt-in skipped, 0 failed, `43.293s`) = 103 discovered (97 passed, 6 opt-in skipped, 0 failed)**. Live QUAL `am force-stop` + cold Activity relaunch: `Status: ok`, `2491 ms` / `2504 ms`; battery `100%`, temp `20.6°C`. Live `app.personalsupervisor` (`appId=10595`, `ceDataInode=2338861`) verified 100% untouched before & after. |
| OPPO Reno2 F (`LineageOS 23.2-20261016-GAPPS-EXT4-GSI`, Android 16 / API 36, `BP4A.251205.006`, `1080x2340` @ `480dpi`) | Unlocked (`isKeyguardShowing=false`). Installed isolated `app.personalsupervisor.qual` (`appId=10243`, `ceDataInode=2277389`). **`data` QUAL suite: 81 discovered — 78 passed, 3 opt-in skipped, 0 failed (`84.204s`)**. Live QUAL `am force-stop` + cold Activity relaunch: `Status: ok`, `2994 ms` / `2903 ms` / `2100 ms`; battery `100%`, temp `24.1°C`. **`ui` QUAL suite (22 discovered): BLOCKED by Espresso harness incompatibility** (`NoSuchMethodException: android.hardware.input.InputManager.getInstance []` in `Espresso.onIdle` on LineageOS API 36 GSI despite `espresso-core:3.6.1`; not an app fault, not counted as a pass). Live `app.personalsupervisor` (`appId=10238`, `ceDataInode=2269420`) verified 100% untouched before & after. |
| Galaxy A33 5G | Out of scope; untouched. |
| AOSP API 31 / API 36 emulators | Not run (physical-first policy; prior API 31/36 coverage remains historical only). |


## Order 008G — Device Amendment 01 (Permanent Deployment Targets on CP-008F `0eccb651`)

| Device & Role | Verified ROM / API / Display | Result |
| --- | --- | --- |
| **Sony Xperia XZ3 SOV39** *(Primary permanent pocket device)* | `LineageOS 22.2-20261201-NIGHTLY-akatsuki`, Android 15 / API 35 (`BP1A.250505.005`), `arm64-v8a`, `1440x2880` @ `480dpi`, 45 GB free | Installed isolated `app.personalsupervisor.qual` (`appId=10185`, `ceDataInode=1876198`) and `app.personalsupervisor.qual.test` (`app.personalsupervisor` absent). **`data` QUAL:** `81` discovered — **`78 passed, 3 opt-in skipped, 0 failed`** (`45.293s`). **`ui` QUAL (awake & unlocked):** `22` discovered — **`19 passed, 3 opt-in skipped, 0 failed`** (`36.592s`). **Combined: `103` discovered — `97 passed, 6 opt-in skipped, 0 failed`.** Awake cold launch `1139 ms`, warm `10 ms`, post-force-stop cold relaunch `663 ms` (`28.2°C`, `AC powered: true`, `100%`). **G0/T02 manual readiness PASS (bounded):** manual timer start/stop (`Measured`), mission save, `am force-stop` + relaunch UI state survival (`G0 synthetic timer`, `Timing confidence: Measured`, `Mission: G0 synthetic mission (Selected)`), `After-action review` + `Skip review`, live Privacy Mode redaction (`Mission: Private daily mission (Selected)`), Settings FR-10 SAF export (`Exported 2275 bytes (UTF-8 JSON, schema 10).`) & SAF cancel (`Export cancelled. No file was written.`), and synthetic record cleanup verified; WorkManager jobs (`u0a185/123`, `124`) & 3 notification channels registered (`POST_NOTIFICATIONS` `granted=false` by default until owner opts in). Unplugged multi-hour battery drain & screen-off granted notification tap remain unmeasured. |
| **Nokia 6.1 Plus** *(Permanent secondary deployment device)* | LineageOS 21 / Android 14 (API 34, owner-reported; not yet ADB-verified) | **Deferred / Unavailable** in this session per owner instruction (`"nokia later"`). Remains a permanent target; qualification open until attached & verified. |
| **Acer Iconia P10-11** *(Expanded strategic command station)* | `EvolutionX-15.0-20250330--10.3.1-Vanilla-Unofficial`, Android 15 / API 35, `1200x2000` @ `240dpi` | Retained ratified CP-008F automated QUAL evidence (**`97/103`**, `0` failures; live `app.personalsupervisor` `appId=10595`, `ceDataInode=2338861` untouched). Remaining manual G0 SAF/dedicated-keep-awake checks remain open. |
| **OPPO Reno2 F** *(Reassigned: entertainment & experimental hardware)* | `LineageOS 23.2-20261016-GAPPS-EXT4-GSI`, Android 16 / API 36, `1080x2340` @ `480dpi` | Historical CP-008F evidence retained (`78/81` data + live launch; UI blocked by Espresso `InputManager.getInstance()`). No longer a permanent deployment gate. |
| **Galaxy A33 5G** | Out of scope | Untouched. |


## Order 008F.2 — CP-008F.2 Universal Deployment (`Human Agency`, Code `a8dbffd8`)

| Environment | Result |
| --- | --- |
| **Sony Xperia XZ3 SOV39** *(Primary permanent pocket device)* | **UI QUAL (`a8dbffd`):** `27` discovered — **`24 passed, 3 opt-in skipped, 0 failed`** (`42.859s`). **Production P3:** Deployed `Human Agency` (`app.personalsupervisor`, `app-debug.apk` SHA-256 `47E33053...`, `appId=10187`, `versionCode=5`, `versionName=0.5.0`, `lastUpdateTime=2026-12-16 17:40:14`); single clean cold launch `1495 ms`; `app.personalsupervisor.qual` and `.qual.test` uninstalled. Strictly hands-off. |
| **Acer Iconia P10-11** *(Expanded strategic command station)* | **UI QUAL (`a8dbffd`):** `27` discovered — **`24 passed, 3 opt-in skipped, 0 failed`** (`57.522s`). **Production P3:** Upgraded `app.personalsupervisor` in-place (`-r`, `appId=10595`, `versionCode=5`, `versionName=0.5.0`, `lastUpdateTime=2026-12-16 18:02:06`); single clean cold launch `3067 ms` (Expanded 3-column layout); isolated `app.personalsupervisor.qual` (`appId=10601`) retained untouched for future off-device testing. Strictly hands-off. |
| **Nokia 6.1 Plus / OPPO Reno2 F / Galaxy A33** | Nokia deferred; OPPO non-gating; Galaxy A33 out of scope. |


## Order 008I.1 — `CP-008I.1` Production In-Place Upgrade (`Human Agency`, Code `dcbe771f`, Schema 11)

| Environment | Result |
| --- | --- |
| **Acer Iconia P10-11** *(Expanded strategic command station)* | **In-place upgraded (`adb install -r`)** to `app-debug.apk` (`33,438,916` bytes, SHA-256 `E898B56C269644F142D724046536BC61A80070D42984EF05FC74965750403C7E`). `appId=10595`, `versionCode=5`, `versionName=0.5.0`, `lastUpdateTime=2026-12-16 23:54:26`, `ceDataInode=2338861` & `deDataInode=2224403` unchanged; clean cold launch `Status: ok` (`3645 ms`). `app.personalsupervisor.qual` (`appId=10601`, `ceDataInode=2355123`) untouched. |
| **Sony Xperia XZ3 SOV39** *(Primary permanent pocket device)* | **In-place upgraded (`adb install -r`)** to `app-debug.apk` (`33,438,916` bytes, SHA-256 `E898B56C269644F142D724046536BC61A80070D42984EF05FC74965750403C7E`). `appId=10187`, `versionCode=5`, `versionName=0.5.0`, `lastUpdateTime=2026-12-16 23:59:47`, `ceDataInode=1876518` & `deDataInode=139275` unchanged; clean cold launch `Status: ok` (`1614 ms`, PID `26298`). `app.personalsupervisor.qual` remains absent. |


## Order 008J.1 — `CP-008J.1` Production In-Place Upgrade (`Human Agency`, Code `3ff8f3b2`, Schema 12)

| Environment | Result |
| --- | --- |
| **Acer Iconia P10-11** *(Expanded strategic command station)* | **In-place upgraded (`adb install -r`)** to `app-debug.apk` (`33,438,916` bytes, SHA-256 `856E4D88A0C0F62C4C9D512E8199A3BAFB52DE6891CF3D3C1E693C973A604543`). `appId=10595`, `versionCode=5`, `versionName=0.5.0`, `lastUpdateTime=2026-12-18 22:38:05`, `ceDataInode=2338861` & `deDataInode=2224403` unchanged; clean cold launch `Status: ok` (`3435 ms`, PID `14701`). `app.personalsupervisor.qual` (`appId=10601`, `ceDataInode=2355123`) untouched. |
| **Sony Xperia XZ3 SOV39** *(Primary permanent pocket device)* | **In-place upgraded (`adb install -r`)** to `app-debug.apk` (`33,438,916` bytes, SHA-256 `856E4D88A0C0F62C4C9D512E8199A3BAFB52DE6891CF3D3C1E693C973A604543`). `appId=10187`, `versionCode=5`, `versionName=0.5.0`, `lastUpdateTime=2026-12-18 22:38:14`, `ceDataInode=1876518` & `deDataInode=139275` unchanged; clean cold launch `Status: ok` (`1506 ms`, PID `27439`). `app.personalsupervisor.qual` remains absent. |
