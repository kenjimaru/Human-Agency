# Software requirements

- The native Android app uses Kotlin, Compose, Material 3, AndroidX ViewModel, coroutines and Flow, and Gradle Kotlin DSL. Minimum API is 31 and compile and target API are 36.
- Core workflows operate offline and independently of root or Google Play Services.
- Tasks support an automatically assigned stable ID, required title, optional description, category, goal ID, an importance rating from 0 to 10, optional estimated minutes, optional deadline, a lifecycle status, and automatic timestamps for creation, updates and completion.
- Store task timestamps in UTC and present deadlines and calendar-day counts in device-local time. Preserve the difference between a missing estimate and a zero-minute estimate.
- Allow users to create, edit, complete, defer, cancel and delete tasks. Retain tasks until explicit deletion and confirm deletion. Deferring preserves the deadline. Derive overdue status for active tasks from the current time and deadline.
- The dashboard shows pending and locally completed-today counts, upcoming deadlines and overdue tasks. The list supports status filtering and sorting by deadline or importance.
- Store tasks in an app-private Room database. Exclude databases from cloud backup and device transfer. Keep telemetry, secrets and real psychological, medical or behavioral records out of the app and development fixtures.
- Deliver a debug APK, local and instrumentation tests, engineering documentation and device results or blockers.
- Future deferrable work uses WorkManager and authorized notifications use the Android notification framework. Future AI providers remain replaceable and users can override recommendations.

Development Order 002 supplies the task workflow and schema details that were open in T0. Task status terms and the platform baseline carry the order's wording. No requirements deviations were identified.

## Order 004

Manual activity logging and live timers support optional task associations, editable categories, planned and recorded durations, intention, notes and optional user ratings. Activity history and daily allocation support offline use. The tracker stores completed and live records privately, preserves existing tasks on upgrade, and applies explicit timing uncertainty and overlap handling.

## Order 005

Generate deterministic daily plan proposals with task reasons, alternatives, checkpoints, protected periods and explicit conflicts. Preserve accepted and completed revisions and the existing activity account. Configure domain importance, availability and ranking factors separately. Treat missing data as unknown and retain duration confidence from activity tracking.
