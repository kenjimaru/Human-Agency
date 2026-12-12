# Personal AI Supervisor

Android-first productivity and life management for sustainable self-regulation. Version 0.1.0 implements the T0 startup dashboard.

## Build and test

Install JDK 17 and Android SDK Platform 36 with Build Tools 35.0.0. Set `ANDROID_HOME` to the SDK directory, or set `sdk.dir` in an untracked `local.properties`. The first build may need network access to Gradle's distribution service, Google Maven, Maven Central and the Gradle Plugin Portal.

From PowerShell in the repository root:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Runtime support starts at Android 12 (API 31). See [device coverage](docs/DEVICE_MATRIX.md) and [build results](docs/BUILD_LOG.md).

## Project documents

- [Product requirements](docs/PRD.md) and [software requirements](docs/SRS.md)
- [Architecture](docs/ARCHITECTURE.md) and [decisions](docs/DECISIONS.md)
- [Roadmap](docs/ROADMAP.md) and [backlog](docs/TASKS.md)
- [Engineering instructions](AGENTS.md) and [changelog](CHANGELOG.md)
