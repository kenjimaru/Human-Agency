# Architecture

T0 uses one Android application module. The launcher in `platform` owns the Activity and edge-to-edge setup. The `ui` package owns Compose, presentation state and the ViewModel. Compose collects the read-only StateFlow with lifecycle awareness.

| Boundary | Ownership | T0 status |
| --- | --- | --- |
| UI | Screens, presentation state and user actions | Startup dashboard |
| Domain | Business rules, use cases and repository/provider contracts in plain Kotlin | Reserved until there is a business workflow |
| Data | Repository implementations, Room entities, DAOs and migrations | Reserved until there is data to persist |
| Platform | Android entry points and adapters for scheduling, notifications and device services | Launcher activity |

As workflows arrive, UI will call domain use cases. Data and platform adapters will implement the relevant contracts, and the Android composition root will wire concrete implementations. Domain code will remain independent of Android APIs, storage and provider SDKs. Local storage will be the source of truth for core workflows. A future AI adapter will sit behind a domain contract.

The T0 source manifest declares no permissions, contains no user records, and disables Android application backup. The dashboard can scroll and limits its content width on larger screens.
