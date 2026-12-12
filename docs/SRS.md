# Software requirements

- T0 shall launch a native Android dashboard that shows initialization status.
- The build shall use Kotlin, Compose, Material 3, AndroidX ViewModel, coroutines and Flow, and Gradle Kotlin DSL.
- The Android configuration shall use minimum API 31 and compile and target API 36, subject to verification.
- Core workflows shall be offline-first and independent of root and Google Play Services.
- Future persistence shall use Room / SQLite. Future deferrable background work shall use WorkManager and authorized notifications shall use the Android notification framework.
- The architecture shall allow the future AI provider to be replaced. The user shall be able to override AI recommendations.
- Secrets and real psychological, medical or behavioral records shall stay outside the development repository. Demos and tests shall use fictional data.
- T0 shall provide a debug APK, local unit tests, engineering documentation and recorded device results or blockers.

Data models, retention, synchronization, AI provider contracts and feature-level acceptance criteria remain open.
