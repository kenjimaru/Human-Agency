# Architecture

The project uses one Android application module with four package boundaries.

| Boundary | Ownership |
| --- | --- |
| UI | Compose dashboard, task list and editor. The ViewModel observes tasks and submits edits through the domain repository. |
| Domain | Task values, validation, lifecycle, deadline classification, list ordering and the repository contract. Uses plain Kotlin and Java time. |
| Data | Room database, entity, DAO and repository adapter. Room Flow invalidation refreshes the UI after commits. |
| Platform | Application-scoped database wiring and Android launcher. |

Room is the source of truth. Edits and status changes use transactions so each mutation reads the latest row and only changes its intended fields. Compose collects ViewModel state with lifecycle awareness. Domain logic accepts an explicit instant and time zone for date calculations.

## Task schema

The app-private database `supervisor-tasks.db` starts at schema version 1. Table `tasks` has the following columns.

| SQLite type | Columns |
| --- | --- |
| TEXT, required | `id` (UUID primary key), `title`, `status` |
| TEXT, nullable | `description`, `category`, `goalId` |
| INTEGER, required | `importance`, `createdAt`, `updatedAt` |
| INTEGER, nullable | `estimatedMinutes`, `deadline`, `completedAt` |

The repository maps persistent timestamps to UTC epoch milliseconds. Status uses named enum values. Category and goal ID are optional text. An empty estimate becomes null and zero stays zero. Titles are required and importance ranges from 0 to 10.

The exported schema history lives in `app/schemas/`. T0 had no database. Future versions must provide a Room migration, keep all published schema exports and test each supported upgrade path with representative data. A missing migration fails database opening rather than erasing records.

The manifest disables application backup and excludes both credential-protected and device-protected database directories from cloud backup and device transfer on API 31 and up. The app has no Internet permission and uses no telemetry.
