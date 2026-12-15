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

## Daily planning

`DailyPlanner(Clock).generate(...)` in the domain layer takes a time zone, settings, task snapshot, task planning metadata, selected day's activity intervals, active timer and recent records. It returns the schedule, recommendation, checkpoint, alternatives, conflicts and uncertainty. The same snapshot, evaluation instant and preferences produce the same plan. The optional target date, preferred task and earliest start support explicit replanning.

Room schema 3 adds one settings document, one metadata document per task UUID, and versioned plan revisions indexed by local date. Revision payloads capture the recommendation, reasoning, schedule, activity totals, alternatives and uncertainty. Generating replaces the previous proposal for that day and preserves the accepted revision. Acceptance supersedes the earlier accepted revision. Completing a plan preserves its payload. The v2-to-v3 auto-migration preserves task, category and activity tables and the active timer. It adds indexes on activity end and task UUID.

The repository queries overlapping completed activities for the selected local day, the active slot and ten recent completed records. The engine clips intervals to the portion of the day that has elapsed and uses the existing overlap-free allocation for category and recreation totals. Recorded effort adds explanation without changing task progress, remaining estimates or priorities. The selected-day query uses an end-time index and returns only intersecting rows. The existing activity screen retains its broader history subscription.

Work and awake preferences are same-day local windows. Protected commitments can have a date or repeat daily and may cross midnight. Their overlap is subtracted from the work window. Scheduling uses the platform zone rules for local times, including gap and overlap resolution. The proposal reserves the unused recreation budget and buffer near the end of the remaining windows. It fills earlier openings with ranked work, capped by the session limit and an unexpired task deadline, and inserts breaks. Missed deadlines are flagged and can still receive recovery work within safe hours. Unallocated work remains visible. This is a greedy day planner with a 366-day bound for checking future nominal opportunities. Fixed commitments, sleep and recovery take precedence over task ranking. A saved plan is a snapshot, and starting its recommended task rechecks the current planning inputs.

## Presentation

The presentation layer uses one Material 3 theme with reusable Compose components and app-private theme preference storage. `BoxWithConstraints` classifies compact, medium and expanded widths. Existing ViewModels remain the source of workflow state. Primary destinations share one Compose host and switch among the existing dashboard, task list, daily planning, activity history and settings surfaces.

## Development Order 006C command center

The command center is a derived presentation over existing dashboard, activity and planning state. It uses the task repository summary, the live activity record and reading, and saved plan revisions. It does not create a second timer, persist presentation data or execute the planner unless the owner requests recalculation or existing planning workflows generate a revision.

The active timer card reads elapsed duration and confidence from `ActivityViewModel.reading` and `ActivityRecord.timing`. Daily totals use the existing overlap-free activity allocation. The next-action card reads the selected accepted or proposed revision and exposes accept, start, reasoning, alternatives and recalculation actions. Stale accepted plans are identified by date or evaluation age rather than silently replacing the accepted revision.

## Development Order 006D timeline

The timeline is a derived presentation model in `ui/TimelinePresentation.kt`. It combines saved plan revisions, range-queried activity records, tasks and an explicit clock/zone reading. Planned blocks are clipped to the selected local day. Actual records are clipped to the same day and active timers use the existing `ActivityRecord.timing` method.

`ActivityDao.observeRange` queries only records intersecting the selected day plus the active slot. `ActivityViewModel.timelineRecords` changes this range when the timeline date changes. The existing full history remains available to the Activity History screen.

Unrecorded elapsed time is calculated as elapsed day duration minus overlap-free recorded duration. It is not classified as inactivity or wasted time. Manual records shorter than their recorded window are labeled as estimated placement at the start of the window.

## Development Order 006E recovery

Recovery is a domain-layer decision engine plus a presentation workflow. The engine receives explicit reason, task, plan, activity, capacity and constraint inputs and returns a deterministic intervention. It does not run a model or infer psychological state.

The workflow is reachable from the command center and uses `PlanningViewModel` routes. Starting a recommendation requires an existing task and no active timer; an active timer is never discarded. Optional history uses Room schema 4 and a SharedPreferences consent flag. Notes are not persisted.

## Development Order 006F adaptive presentation

The adaptive layer selects compact, medium and expanded layouts from available window width. It derives all panels from existing task, activity, plan and command-center state. Expanded presentation coordinates execution, schedule and intelligence panels; medium presentation uses two panels. No tablet-specific repository or database state is introduced.

Dedicated dashboard mode is an optional Compose presentation state. It applies `FLAG_KEEP_SCREEN_ON` only through the active `Activity` window and lifecycle, and clears the flag on pause, exit or disposal. Privacy and display preferences are app-private SharedPreferences values.

## Development Order 006G qualification

Accepted plan revisions include a SHA-256 snapshot fingerprint in their existing JSON payload. Stale qualification compares the current task, metadata, settings, timezone, activity and active-timer snapshot with the revision fingerprint. It does not execute or store a replacement plan.

## Development Order 007A accountability

Accountability uses separate domain types and Room entities. Tasks remain responsibilities, activities remain observed behavior and commitments remain explicitly accepted intentions. Checkpoints and reports reference commitments by stable IDs.

The engine is pure with respect to the application UI and uses an injectable clock. Room repository methods enforce duplicate commitment selection and checkpoint deduplication. Activity state and plan state are inputs rather than duplicated commitment fields.

## Development Order 007B interaction

Codex resumed primary implementation after Copilot Fusion's accepted 007A commit. The adaptive Command Center and dedicated dashboard share schema 5 accountability state with proposal, checkpoint and reporting screens. Typed commands cross the presentation boundary and call validated transactional repository operations. See [Accountability interaction](ACCOUNTABILITY_INTERACTION.md).

## Order 007C notification delivery

The evaluator projects typed reminder slots. The Room-backed coordinator uses injectable clocks, a queue and a delivery adapter. Android WorkManager provides unique one-time jobs, and the platform adapter handles consent, channels, posting and private actions. See [Notification scheduling](NOTIFICATION_SCHEDULING.md).


## Order 007D.1

Added a clock-injected proactive supervision domain evaluator. Integration and persistent proposal lifecycle remain future work. See docs/PROACTIVE_SUPERVISION.md.


## Order 007D.1-R1

Extended the supervision domain with delegated authority and context-sensitive intervention decisions. See docs/PROACTIVE_SUPERVISION.md for traceability and limitations.


## Order 007D.2b

Added schema 7 intervention storage and transactional lifecycle updates. See docs/PROACTIVE_SUPERVISION.md for validation, retention and remaining integration work.

## Order 007D.2c.1

Intervention creation uses typed identity inputs and a Room write transaction for equivalent-record lookup, unsolicited assignment slot enforcement and insert. See [proactive supervision](PROACTIVE_SUPERVISION.md).

## Order 007D.2c.2

Room schema 8 stores decline keys and the unsolicited cooldown timestamp separately from deletable intervention history. Proposal insertion reads those restrictions within its existing write transaction.

## Order 007D.2c.3

The intervention repository and accountability repository share a Room write transaction for assignment acceptance. See [proactive supervision](PROACTIVE_SUPERVISION.md).

## Order 007D.2d

Authoritative supervision reads use a Room snapshot and a fixed clock in the supplied timezone. Assignment generation and the existing transactional acceptance path share those reads. See [proactive supervision](PROACTIVE_SUPERVISION.md).

## Order 007D.2e

Repository callers can explicitly reconcile pending interventions using a single Room write transaction and the authoritative context provider. Acceptance shares the assignment checks. Reconciliation records expiration and supersession and reports transient suppression without persisting it.

## Order 007D.3

The Command Center supervision panel uses an activity-scoped ViewModel and the existing intervention repository. Compose renders reconciled state and issues owner commands. Screen-local timers only refresh the presentation when a proposal expires or a snooze ends.

## Order 007D.4

Automatic trigger derivation (`domain/SupervisionTriggers.kt`) remains pure Kotlin with explicit clock and zone inputs. `SupervisionContextProvider` derives triggers inside the existing Room read transaction when callers omit explicit triggers, and `InterventionRepository.evaluateProactive` reconciles, evaluates and persists eligible assignment and advisory interventions under Room schema 8. `platform/SupervisionCoordinator.kt` and `platform/AndroidSupervision.kt` reuse WorkManager 2.10.1 (`supervision-periodic`, `supervision-event`, `supervision-clock`, `supervision-scheduled`) and the existing notification channels, posting privacy-preserving notifications that open the Command Center intervention via non-exported `SupervisionOpenActivity`.

## Order 007D.5

Qualification hardened event-driven Room-to-WorkManager coalescing (500 ms debounce), suspension-aware next-boundary scheduling, bidirectional shared hourly/1-minute notification frequency guards across `ReminderCoordinator` and `SupervisionCoordinator`, bounded `CommitmentCompleted` recency (30 minutes), unused-cooldown release on delayed insufficient-review-window supersession, and 2-hour pruning of expired notification metadata in Room schema 8.

## Order 007E

Offline deterministic accountability analytics (`domain/AccountabilityAnalytics.kt`) compute commitment, progress reporting, supervision outcome, planning/execution and period-comparison summaries from authoritative Room schema-8 date-range queries (`data/AnalyticsRepository.kt`) on `Dispatchers.IO`. `ui/AnalyticsScreen.kt` presents compact, medium and expanded Material 3 views with accessible progress indicators, explicit denominators, privacy mode redaction and saved period state. See [Accountability analytics](ACCOUNTABILITY_ANALYTICS.md).

## Order 007F

Completed final Milestone 007 qualification under Room schema 8, hardening analytics history-completeness tracking (`supervision:history-deleted`), per-task overlap-free activity attribution across commitments, partial/future period notices, and `espresso-core:3.6.1` in `androidTestImplementation`. Documented Milestone 008 boundaries in [AI integration readiness](AI_INTEGRATION_READINESS.md).

## Order 007F-R Phase Q

Retained Room schema 8 (`app.personalsupervisor`, version `0.5.0`). Added transactional `accountability:history-deleted` completeness metadata in `AccountabilityRepository.deleteHistory()`, refined per-task activity attribution to advance by `lastAllocatedEnd`, enforced stricter owner-configured assistance intervals (`limits.gap(policy)`) across both reminder and supervision pathways for unsolicited notifications and automatic follow-ups while keeping agreed obligation reminders unblocked, and reconciled governance documentation to Development Program 008 — Human Agency (deferring `AI_INTEGRATION_READINESS.md` to conditional Order 008H).


## Order 008A — Human Agency authority foundation (HA-01–HA-10)

Added pure-Kotlin read-only authority projection `domain/DecisionAuthority.kt` (`DecisionRole`, `DecisionProvenance`, `ActionRelationship`, `deriveDecisionAuthority`) with zero Room schema changes (Room schema 8 retained). Command Center (`ui/CommandCenter.kt`, `ui/AdaptiveCommandCenter.kt`), `ui/SupervisionPanel.kt`, and `ui/AccountabilityScreen.kt` now explicitly distinguish **Suggestion (not an accepted obligation)** with verified provenance (`Owner-requested (not yet accepted)` vs `System suggestion` vs `Unknown provenance`), **Owner-endorsed decision**, and **Current recorded action**—surfacing accepted plans alongside unrelated active timers without conflating them. `ui/AnalyticsScreen.kt` clarifies `"Checkpoint response rate"` and neutral proposal-acceptance interpretation while preserving all CP-007F-R formulas and markers identically (A09). See [CP-007E reconciliation](CP_007E_RECONCILIATION.md), [Human Agency core audit](HUMAN_AGENCY_CORE_AUDIT.md), and [Agency baseline protocol](AGENCY_BASELINE_PROTOCOL.md).


## Order 008B — Minimal behavioral observation and evidence

Added pure-Kotlin read-only projection `domain/BehavioralObservation.kt` (`deriveDailyBehavioralObservations`, `ObservationEvidenceSource`, `ObservationLinkState`, `formatInitiationDifference`) and a collapsible `"Behavioral evidence"` panel in `ui/ActivityScreens.kt` (`ActivityHistory`, wired from `SupervisorApp.kt`). Links existing commitments and activities strictly by stable `taskId` (flagging multi-commitment same-task ambiguity without guessing), preserves signed early/late initiation differences and timing confidence, keeps cue source explicitly `Unknown` in-app (never inferring self-initiation from notification absence), redacts titles in privacy mode, and performs zero database writes under Room schema 8. See [Behavioral observation contract](BEHAVIORAL_OBSERVATION_CONTRACT.md) and [Agency baseline protocol](AGENCY_BASELINE_PROTOCOL.md).


## Order 008C — Notification integrity (C0) and strategic decision support (C1)

- **C0 (N-01 / N-02):** `InterventionStorage.completeNotificationDelivery` now fences completion on `currentClaim == claimToken` and `notified == null` with per-intervention monotonic tokens (`supervisionLastClaimTokens`, anti-ABA). `NotificationDeliveryLock.mutex` serializes shared notification-budget checks and claim reservations across `SupervisionCoordinator` and `ReminderCoordinator` (lock order `coordinator.lock -> NotificationDeliveryLock.mutex -> Room transaction`, never held across `SupervisionDelivery.post` IPC), and both pathways include unexpired `activeClaimTimes` in shared budget enforcement.
- **C1 (`DECISION_SUPPORT_VERSION = 1`):** Added pure-Kotlin read-only `domain/StrategicDecisionSupport.kt` (`deriveStrategicDecisionSupport`) reusing `PLANNER_VERSION = 2` weights and tie-breaks (`score DESC -> deadline ASC -> createdAt ASC -> id ASC`) to return 0–3 distinct feasible options, separate conditional clarification items (missing estimates), excluded-task explanations, competing-deadline / greedy-limitation warnings, and concurrent active-timer + owner-endorsed state. Added owner-invoked `ui/DecisionSupportScreen.kt` (reachable via Command Center `"Decision options"`) separating `"Choose for review"` (zero DB writes) from explicit `"Propose commitment"` / `"Start activity"`, with an honestly labeled session-only mission draft under Room schema 8. See [Strategic decision contract](STRATEGIC_DECISION_CONTRACT.md).


## Order 008C.1 — Durable strategic objectives and daily mission (Room schema 9)

Authorized additive Room schema migration **8 → 9** (`AutoMigration(from = 8, to = 9)`, `identityHash = 38108991d6580594a7087cee8bb62a93`, 16 entities total, zero `fallbackToDestructiveMigration`) adds two owner-authored tables to `supervisor-tasks.db`: `strategic_objectives` (`StrategicObjectiveRow`, indexed on `status`) and `daily_missions` (`DailyMissionRow`, `UNIQUE` index on `localDate`, non-unique indexes on `objectiveId` and `taskId`). Pure domain model and link-health resolver live in `domain/StrategicMission.kt`; transactional repository with compare-and-set revision checks (`StaleMissionRevisionException`), idempotent duplicate saves, dangling-link detachment, and explicit delete/clear/defer lives in `data/StrategicMissionStorage.kt`. Wired into `SupervisorApplication.strategic` (intentionally decoupled from `supervisionQueue` and `reminderQueue` so mission saves generate zero background notifications or commitments) and `StrategicMissionViewModel` inside `ui/DecisionSupportScreen.kt` with explicit `"Save daily mission"` action, yesterday's review without silent carryover, and full `simplifyPrivacy` redaction. Both tables are automatically excluded from cloud backup and device transfer by existing `database` / `device_database` rules in `res/xml/data_extraction_rules.xml`. See [Strategic decision contract](STRATEGIC_DECISION_CONTRACT.md) §5.


## Order 008D — Action, maintenance and recovery (Room schema 9 retained)

Added pure-Kotlin read-only projections in `domain/ActionMaintenanceRecovery.kt` (`ACTION_MAINTENANCE_CONTRACT_VERSION = 1`) and a collapsible, owner-invoked `"Action, maintenance & recovery"` panel inside `ui/DecisionSupportScreen.kt` (collapsed by default; zero extra taps on normal task/timer paths; full `simplifyPrivacy` redaction; zero new tables, columns, permissions, or background writers):
- **D1 (`deriveExecutionReview` / `OutcomeEvidence`):** Separates Daily Mission, Owner-endorsed Commitment, Task status, and overlap-free recorded Activity duration from explicit owner-declared outcome evidence; offers clearly labeled session-only next-action and completion-criterion drafts.
- **D2 (`deriveMaintenanceOverview` / `canonicalOccurrenceKey`):** Projects schema-9 `TaskPlanning.recurrenceDays` tasks by stable `taskId` into neutral review states without stacked overdue debt; explicitly dispositioned **PARTIAL** pending future schema-10 occurrence storage.
- **D3 (`deriveRecoveryAndRecreationSummary` / `assessTimerResumption` / `projectLegacyActivityContext`):** Surfaces protected recovery blocks, intentional recreation budget, monotonic-vs-uncertain timer resumption state, and a preview-only 9×4 functional category/intent selector that keeps all legacy activities strictly `Unknown` (`Unplanned != Displacement`). See [Action, maintenance & recovery contract](ACTION_MAINTENANCE_RECOVERY_CONTRACT.md).


## Order 008D.1 — Operational persistence (Room schema 10), FR-10 export, QUAL variant & P3 lease fix

- **Q0 (`qual` build type):** Added debug-only `qual` variant (`applicationIdSuffix = ".qual"` → `app.personalsupervisor.qual`, label `"Supervisor — QUAL"`, `-PtestBuildType=qual`, isolated provider authority `app.personalsupervisor.qual.androidx-startup`) leaving production `app.personalsupervisor` untouched.
- **P3 (live notification lease):** Added `NotificationDeliveryLock.liveDeliveryMutex` and `liveSupervisionPostAt` in `SupervisionCoordinator.kt` / `ReminderCoordinator.kt` (strict acyclic lock order `coordinator.lock -> liveDeliveryMutex -> mutex -> Room transaction`, never holding a DB transaction across supervisory `delivery.post(...)`) preventing duplicate OS posts or shared-budget bypass when a live claimant stalls past the 60s DB claim TTL.
- **P1 (Room schema 10):** Authorized additive `AutoMigration(from = 9, to = 10)` (`identityHash = 148aa18229474049dc51bab6e328529e`, 20 entities, `10.json` exported, `1..9.json` unchanged) adding `task_execution_specs`, `recurrence_rules`, `recurrence_occurrences` (`UNIQUE(ruleId, scheduledLocalDate)`), and `activity_functional_context` via `data/OperationalStorage.kt` and `OperationalViewModel` in `ui/DecisionSupportScreen.kt` (decoupled from `supervisionQueue`/`reminderQueue`). Task deletion cleans up `task_execution_specs`; activity delete/cancel cleans up `activity_functional_context`.
- **P2 (FR-10 export):** Added `data/DataExportRepository.kt` and Settings `"Export local data (JSON)"` (`SupervisorApp.kt`) writing a consistent transactional UTF-8 JSON snapshot outside the DB transaction via SAF `CreateDocument("application/json")` with explicit privacy warning, excluded device IDs/transient claims, and cancel/error reporting.


## Order 008E — Outcome feedback and after-action review (Room schema 10 retained)

Added pure-Kotlin read-only `domain/AgencyFeedback.kt` (`AGENCY_FEEDBACK_VERSION = 1`, `buildFeedbackRange`, `deriveAgencyFeedback`) and owner-invoked `ui/AfterActionReviewScreen.kt` (discoverable via `"After-action review"` inside `AnalyticsScreen`, routed via `"after-action-review"` in `SupervisorApp.kt`, zero new panels on Command Center, zero DB writes on viewing/skipping/closing, full `simplifyPrivacy` redaction). Strictly separates domain counts (no cross-domain milestone total or productivity score), treats zero denominators as `null` / insufficient evidence, preserves CP-007F-R `AccountabilityAnalytics` unchanged, handles 23h/25h DST days and partial/future periods honestly, and marks cue provenance as not measurable in schema 10. Extended `DataExportRepository.kt` (E4) with non-secret owner notification limit and display preferences (`notificationFollowUpsLimit`, `notificationGapMinutes`, `notificationHourlyLimit`, `dashboardDensity`, `dashboardClock`). See [Agency feedback contract](AGENCY_FEEDBACK_CONTRACT.md).


## Order 008F — Integrated Personal Command Center (Room schema 10 retained)

Added pure-Kotlin shared snapshot `domain/IntegratedCommandCenter.kt` (`INTEGRATED_COMMAND_CENTER_VERSION = 1`, `deriveIntegratedCommandCenterSnapshot`, `CommandCenterDataState`) consolidating Directive §7's six questions (*Where am I now?*, *What matters?*, *What can I do next?*, *What resources are available?*, *What has changed?*, *What must I protect or maintain?*) from existing projections (`DecisionAuthority`, `StrategicDecisionSupport`, `ActionMaintenanceRecovery`, `AgencyFeedback`) without creating a second persisted mirror, duplicating timers, or recomputing on 1-second timer ticks. Wired `IntegratedAgencyOverviewCard` once in `AdaptiveCommandCenter.kt` (receiving `strategic` and `operational` ViewModels from `SupervisorApp.kt`) across Compact, Medium, and Expanded layouts with direct owner-invoked navigation (`"Mission & options"`, `"After-action review"`, `"Recovery"`), full `simplifyPrivacy` visual and semantic redaction, and zero hidden writes. See [Integrated Command Center contract](INTEGRATED_COMMAND_CENTER_CONTRACT.md).
