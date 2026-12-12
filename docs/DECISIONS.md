# Architecture decisions

## ADR 001 — Android build baseline

Use one Kotlin application module, minimum API 31, target and compile API 36, Gradle 8.13 and JDK 17. Pin the Android and Kotlin plugins and use the Compose BOM to align UI dependencies. The initial versions were selected against tooling and dependencies available on the workstation. [Android Gradle Plugin 8.11 release notes](https://developer.android.com/build/releases/agp-8-11-0-release-notes)

## ADR 002 — Layer boundaries

Use packages to separate platform integration and presentation now. Define domain contracts and persistence adapters when the first local workflow establishes their requirements. Add Room, WorkManager and notifications when their respective features need them.

## ADR 003 — Local-first and provider independence

Keep future core data and workflows usable offline. Wire AI through a provider contract when AI work is authorized. Keep provider credentials and private records out of the repository and APK.
