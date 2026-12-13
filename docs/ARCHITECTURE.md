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

## Activity tracking

Room schema 2 adds `activities` and `activity_category_names` through an additive auto-migration. The `tasks` table is unchanged. Activity rows store a UUID, task ID, title, description, category, intention, optional rating and note, wall-clock timestamps, planned minutes, actual milliseconds, recording method, confidence, a local installation UUID and timer anchors. An optional unique active slot encodes the lifecycle. A populated slot represents a live timer. A null slot represents a saved activity. Confirmed cancellation removes only the still-active row. The schema exports preserve both database versions.

Tasks and activities use the same Room instance. Activity references retain the stable task UUID when a task is deleted. History labels an unavailable task as deleted. Stopping an activity leaves its task status unchanged.

The timer stores the boot count and elapsedRealtime at start. Matching boot identities allow monotonic reconstruction during the app's lifetime, process restart, and sleep. A changed or unavailable boot identity falls back to a nonnegative wall-clock delta and marks the result uncertain. Same-boot end timestamps are projected from the recorded start and elapsed duration. The display refreshes while observed and derives elapsed time from the saved anchors. The installation UUID lives in the no-backup directory.

Manual input uses local ISO date and time with a valid explicit UTC offset for repeated hours. Daylight-saving gaps are rejected. If an estimated duration is shorter than its start/end window, accounting places that duration at the start of the window. Daily totals clip to the local day's boundaries and the elapsed part of today. Overlap requires confirmation. Totals count shared time once and assign it to the earlier starting activity, with UUID ordering for equal starts. Category labels may be added by entry or renamed from history. Evaluation is user-supplied and optional.
