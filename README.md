# Personal AI Supervisor

Android-first productivity and life management for sustainable self-regulation. Version 0.4.0 provides offline task management, activity tracking and daily planning with a Material 3 design system and adaptive primary navigation.

## Build and test

Install JDK 17 and Android SDK Platform 36 with Build Tools 35.0.0. Set `ANDROID_HOME` to the SDK directory, or set `sdk.dir` in an untracked `local.properties`. The first build may need network access to Gradle's distribution service, Google Maven, Maven Central and the Gradle Plugin Portal.

From PowerShell in the repository root:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Runtime support starts at Android 12 (API 31). See [device coverage](docs/DEVICE_MATRIX.md) and [build results](docs/BUILD_LOG.md).

## Project documents

- [Product requirements](docs/PRD.md) and [software requirements](docs/SRS.md)
- [Architecture](docs/ARCHITECTURE.md) and [decisions](docs/DECISIONS.md)
- [Roadmap](docs/ROADMAP.md) and [backlog](docs/TASKS.md)
- [Engineering instructions](AGENTS.md) and [changelog](CHANGELOG.md)

## Development Order 006B

The app now provides Light, Dark and System themes, compact bottom navigation, medium/expanded navigation rails, semantic status indicators and adaptive presentation breakpoints. Theme preference is stored locally outside Room. Existing task, activity and planning workflows remain unchanged.

## Development Order 006C

The Command Center presents the active or accepted objective, planner recommendation, operational priorities, daily progress and quick actions. It reuses existing task, timer and daily-plan workflows and does not change their domain or persistence behavior.

## Development Order 006D

The Daily Plan destination includes an integrated timeline with separate planned and actual tracks, date navigation, live active-timer context, plan revision selection and daily comparison metrics. Timeline records are queried for the selected local day only and no second activity or timer source is created.

## Development Order 006E

The command center includes **I'm losing direction**, a short recovery assessment and deterministic interventions. Recovery actions reuse existing tasks, plans and the activity timer. Intervention history is optional, local and deletable. Room remains offline and no external AI or monitoring service is used.

## Development Order 006F

Expanded windows use a coordinated execution, schedule and operational-intelligence layout. Medium windows use two panels and compact windows remain single-column. Dedicated dashboard mode provides enlarged foreground presentation, optional window-level keep-awake behavior and privacy simplification.

## Development Order 006G

Version 0.5.0 is an engineering candidate pending critical emulator, Acer and sustained-operation qualification. The qualification report is at `docs/QUALIFICATION_0.5.0.md`. Accepted plans now detect changed task and activity inputs using a local snapshot fingerprint without replacing the revision.

## Development Order 007A

Version 0.5.0 includes the deterministic accountability domain. Commitments, checkpoints, progress reports and policy can be created and inspected locally. Order 007C adds the notification delivery ledger in Room 6.

### Progress reporting and checkpoints

Use **Open accountability** from the Command Center or **Accountability commitments** from Daily Plan. Review a proposal, accept or modify it, then use **Report progress** or open a checkpoint. Policy lives in Settings. See [Accountability interaction](docs/ACCOUNTABILITY_INTERACTION.md).

## Order 007C notification delivery

Settings â†’ Accountability notifications enables offline, best-effort reminders for accepted commitments. Android controls permission and channel delivery. See [Notification scheduling](docs/NOTIFICATION_SCHEDULING.md).
