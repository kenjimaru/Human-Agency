# Notification scheduling

Order 007C adds offline Android notifications for accepted operational commitments. Settings â†’ Accountability notifications controls app consent, categories, frequency and testing. Consent starts off. On API 33 and above the owner can explicitly request Android permission from that screen. Denying the prompt keeps in-app accountability available and causes no automatic repeat prompt. API 31 and 32 use Android's app and channel controls. Android Settings remains the place to manage sound, vibration and visibility.

## Scheduling and eligibility

- The accountability evaluator projects accepted start confirmations, persisted progress checkpoints and stopping points, explicit expected completion targets and overrun reviews for matching active timers with a known same-boot monotonic start. The delivery coordinator observes commitments, checkpoints, policy, planning settings, local activities and consent. The app also reconciles during startup and resume. A private receiver requests reconciliation after boot, system time or timezone changes.
- WorkManager 2.10.1 runs unique one-time work through Android's persistent background scheduler. It can recover after ordinary process death or reboot, subject to Android scheduling and user-unlock restrictions. Clock broadcasts recalculate pending delays. Each worker checks wall-clock time again and retries if the time moved back. Zoned protections are recalculated using the device's current zone and the planner's existing rules for local times, overnight commitments, DST gaps and overlaps.
- AlarmManager would also be subject to inexact batching and operating-system restrictions. WorkManager provides persistence, cancellation and retry without an exact-alarm permission, periodic polling, Google Play Services or an accountability foreground service. Doze, Battery Saver, standby quotas and custom ROM task killers can delay or prevent work. Explicit force-stop prevents ordinary background execution until Android permits the app to run again. Reopening reconciles still-applicable targets.
- At delivery, the coordinator reevaluates commitment and checkpoint state, time bounds, app consent, category, Android permission and channel, accountability restrictions, planning pause and protection, and durable posting history. It checks both the target and actual posting time so a delayed quiet-period item cannot generate a later catch-up alert. The Settings summary and Accountability screen consolidate suppressed or expired work for owner review.
- Each checkpoint occurrence has one initial notification. A user snooze moves that occurrence and its previous request becomes obsolete. The revised target still respects the greater of the configured reminder gap and the accountability policy. A delay beyond the response window is suppressed. An unopened, undismissed, still applicable initial post can have at most one automatic follow-up per checkpoint. The owner can choose zero or one follow-up, a gap of 15, 30, 60 or 120 minutes, and one to three unsolicited posts per rolling hour. A one-minute global gap reduces simultaneous catch-up. Test posts and owner-initiated interactions are separate.
- A follow-up time depends on the actual initial post. Defaults permit one follow-up, a 15-minute delivery minimum, a 120-minute minimum from the default accountability policy and a 30-minute default response window. Under those defaults there is no automatic follow-up before expiry.

## State and interactions

The local Room ledger distinguishes Scheduled, Eligible, Posted, Opened, Dismissed, Snoozed, Suppressed, Expired, Cancelled and Failure. Posted records successful submission to Android. The posted timestamp is retained even when a later state records an open, cancellation or expiration. Dismissing an Android notification only affects delivery. Report and snooze use the existing typed accountability workflows inside the app. A non-exported activity validates the current ledger and checkpoint before opening the commitment detail or report form. A private receiver handles Android dismissals. The notification neither starts activities nor submits a report.

Stable opaque SHA-256 keys derived from local record identities and the slot identify both unique work and Android notifications. The coordinator serializes execution in the app process, commits an Eligible attempt, and revalidates in a transaction before posting. A repeat execution recognizes a still-active Android notification for the same key. Room and Android's notification manager have independent transactions. If execution stops after Android registers a post but before Room records it, the active notification allows recovery. If that notification is gone before recovery, reposting within the original eligibility window is possible. Android can also accept a posting call without presenting the item to the owner.

## Storage, privacy and Android permissions

Room 6 adds only `reminder_delivery` through the additive 5â†’6 migration. It stores opaque linkage, timestamps, state and fixed operational reason strings. Deleting notification history removes it from the visible list immediately. A bounded internal deduplication and rate-limit record is kept until the applicable delivery window and two-hour reconciliation horizon have passed. Deleting accountability history cancels obsolete queued and posted reminders and removes their linked delivery rows. App data extraction excludes all app databases and the notification consent file for cloud backup and device transfer. WorkManager stores its own job database under Android's no-backup directory.

Assignment reminders, Progress checkpoints, and Completion and duration reviews use normal importance. Notification templates receive only the event type. A private notification includes a generic title and text, plus a separate generic public version for Android lock-screen redaction. Work payloads and Android action identifiers carry an opaque key, and actionable PendingIntents are explicit and immutable. No content from task or activity records enters Android notification text, action intents, WorkManager payloads or app diagnostics.

| Merged permission | Use |
| --- | --- |
| `POST_NOTIFICATIONS` | Owner-authorized runtime permission on API 33 and above |
| `WAKE_LOCK` | WorkManager's internal wake handling during scheduled work |
| `ACCESS_NETWORK_STATE` | WorkManager's scheduler and constraint tracking support. This feature sets no network constraints and has no Internet permission |
| `RECEIVE_BOOT_COMPLETED` | Background work recovery and schedule reconciliation after boot |
| `app.personalsupervisor.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Signature permission introduced by AndroidX Core for protected dynamic receiver registration |

The unused WorkManager foreground service and its foreground-service permission are removed during merging. The APK requests no Internet, microphone, usage-access, exact-alarm, full-screen or battery-exemption permission.

## Verification method

Run `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug`, install the debug and test APKs, and run `adb shell am instrument -w -r app.personalsupervisor.test/androidx.test.runner.AndroidJUnitRunner` on each authorized test environment. The deterministic suites exercise lifecycle eligibility, scheduling and deduplication, quiet hours, pause, clock and zone handling, synthetic reviews, and populated migration through Room 6. The test APK includes an explicitly gated synthetic fixture for disposable emulators. Use Android's notification dump to compare the fixture's device-clock target in milliseconds with Android's reported post time. See the [build log](BUILD_LOG.md) and [device matrix](DEVICE_MATRIX.md) for results and open qualification.

Android API references cover [WorkManager 2.10.1](https://developer.android.com/jetpack/androidx/releases/work#2.10.1), [alarm and exact scheduling restrictions](https://developer.android.com/develop/background-work/services/alarms), and [notification permission](https://developer.android.com/develop/ui/compose/notifications/notification-permission).

## Order 007D.4–007D.5 proactive supervision notifications

Proactive supervision reuses the existing `ReminderChannel` channels (`Assignments`, `Checkpoints`, `Reviews`), app notification consent, Android permission checks, and shared rolling hourly and 1-minute global spacing limits across both accountability reminders (`ReminderCoordinator`, notification ID `700`) and proactive supervision notifications (`SupervisionCoordinator`, notification ID `701`, opaque `supervision-<sha256>` tag).

Notifications use generic privacy-preserving titles and text (`VISIBILITY_PRIVATE` with a generic `publicVersion`), communicate routine vs time-sensitive urgency proportionately, and expose only a `Review` action opening non-exported `SupervisionOpenActivity` -> Command Center (no direct acceptance action). Room and `NotificationManager` have independent transactions: if the process terminates after `notify()` before Room records `supervision:notified:<id>`, active notifications are detected on recovery without reposting; if dismissed before recovery, reposting within the remaining `>= 5`-minute review window remains possible. Exactly-once OS delivery is not claimed. Expired notification markers older than 2 hours for non-unresolved interventions are pruned automatically to keep Room schema 8 bounded.

## Order 007F verification

Merged debug manifest permission audit re-confirmed only the five approved permissions (`POST_NOTIFICATIONS`, `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`, and `app.personalsupervisor.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`) with no `INTERNET`, foreground-service, or exact-alarm permissions. Best-effort WorkManager scheduling recovery after real emulator reboot was verified on API 31 AOSP.

## Order 007F-R Phase Q cadence authority

Notification delivery distinguishes three provenance classes without adding settings, channels or permissions:

1. **Agreed obligation reminders (`ReminderCoordinator`, `followUp = false`):** Enforce the shared rolling hourly cap (`1–3/hr`), 1-minute global anti-burst guard, and per-checkpoint `limits.gap(policy)`. Explicitly agreed time-sensitive reminders are **not** subject to a blanket 120-minute cross-pathway delay.
2. **Owner-requested assistance (`ExplicitRequest` / manual test):** Handled synchronously in-app; never emitted as unsolicited background supervision notifications.
3. **Unsolicited supervisory recommendations and automatic follow-ups (`SupervisionCoordinator` and `ReminderCoordinator` with `followUp = true`):** Enforce the stricter configured owner interval `limits.gap(policy)` (`maxOf(gapMinutes, policy.maximumReminderFrequencyMinutes)`) across recent deliveries from **both** reminder and supervision subsystems, in addition to the shared rolling hourly cap and 1-minute anti-burst guard.
