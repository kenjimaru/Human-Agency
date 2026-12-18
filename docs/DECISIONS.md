# Architecture decisions

## ADR 001 — Android build baseline

Use one Kotlin application module, minimum API 31, target and compile API 36, Gradle 8.13 and JDK 17. Pin the Android and Kotlin plugins and use the Compose BOM to align UI dependencies. The initial versions were selected against tooling and dependencies available on the workstation. [Android Gradle Plugin 8.11 release notes](https://developer.android.com/build/releases/agp-8-11-0-release-notes)

## ADR 002 — Layer boundaries

Use packages to separate platform integration and presentation now. Define domain contracts and persistence adapters when the first local workflow establishes their requirements. Add Room, WorkManager and notifications when their respective features need them.

## ADR 003 — Local-first and provider independence

Keep future core data and workflows usable offline. Wire AI through a provider contract when AI work is authorized. Keep provider credentials and private records out of the repository and APK.

## ADR 004 — Task persistence and backup

Use Room 2.7.2 with KSP 2.2.0-2.0.2 and commit the exported version 1 schema. Store UUIDs, status names and UTC epoch-millisecond timestamps. Use explicit migrations for future versions and keep schema history. Exclude database paths from cloud backup and device transfer. [Room migrations](https://developer.android.com/training/data-storage/room/migrating-db-versions) · [Android backup rules](https://developer.android.com/identity/data/autobackup)

## ADR 005 — Task lifecycle and deadline presentation

Keep completed and cancelled tasks in the list and allow explicit status changes. Entering Completed stamps the completion time. Selecting a different status clears the timestamp for that completion. Keep the deadline through every status change. Deferred tasks remain active for deadline classification. A deadline strictly before the current instant is overdue. Today's completion count uses the device calendar day. The dashboard previews up to three tasks per deadline group. The task list exposes the full set.

Use local date and time pickers. Reject times in daylight-saving gaps and resolve ambiguous times to the earlier occurrence. Store the resulting instant so it stays stable across time zone changes.

## ADR 006 — Activity persistence and time accounting

Migrate Room additively from schema 1 to 2. Enforce one active slot with a unique nullable index and serialize start, stop and overlap decisions in transactions. Keep the installation UUID in no-backup storage. Calculate same-boot elapsed time with a monotonic anchor and mark wall-clock recovery uncertain. Allocate completed intervals by local calendar day and count overlapping time once. Preserve activity records on task deletion.

## ADR 007 — Deterministic daily planner, version 1

Use weighted factors normalized to 0–1. The editable default weights are importance 30, deadline 35, consequence 10, neglect 5, reported progress 5, capacity fit 10 and prerequisite unlocks 5. Deadline and importance dominate the default ordering. Capacity and owner-declared consequences are secondary. The smaller weights break close cases without letting them dominate. These are provisional engineering parameters.

- Importance blends task importance (70%) and enabled domain importance (30%). Unmapped tasks use a neutral domain value of 5.
- Deadline urgency is 1 for overdue work and declines linearly as working-window slack grows from zero to three times the remaining estimate. The slack estimate uses protected windows and is optimistic before breaks, competition, recreation and buffers. The generator reports any remaining work it cannot place.
- Consequence uses an owner value from 0 to 10 or zero when absent.
- Neglect uses elapsed calendar time since reported progress or creation and owner-reported postponements. Recorded activity gaps provide no neglect evidence.
- Progress uses the owner's percent value or zero weight contribution when absent. Recorded effort affects the explanation only.
- Fit is the fraction of remaining work that nominally fits in the day's available time. An explicit effort above explicitly reported energy keeps a task out of the executable list.
- Dependency weight reflects up to three tasks whose remaining prerequisite is the candidate. Unresolved prerequisites are filtered before scoring. Cycles are rejected when saving metadata.
- Stable ties use deadline, creation time and task UUID. A chosen alternative moves ahead of other executable candidates and must fit the same protected windows.

A demanding school task can outrank a higher-interest project because of deadline slack. A late deadline leaves protected sleep intact and appears as a conflict. Intentional recreation retains its budget regardless of activity ratings. When a task's estimate is missing or its prerequisites are unresolved, explain the missing information.

## ADR 008 — Skip unusable deadline fragments

Planner v2 keeps whole-minute scheduling. A candidate needs at least one whole minute within the current slot and its deadline before it can consume the cursor. An unusable fragment leaves the time available to subsequent candidates and the affected objective visible in conflicts. This preserves existing revision payloads and leaves the greedy ranking model in place.

## ADR 009 — Material 3 presentation and navigation

Use a shared Material 3 theme and reusable Compose components for headings, status badges, metrics, empty states and warnings. Theme selection is Light, Dark or System and is persisted in app-private SharedPreferences rather than introducing a Room migration. Compact layouts use a bottom navigation bar; medium and expanded layouts use a navigation rail. Destination state and existing ViewModels preserve task, activity, planning and timer state across switches and configuration changes. A `BoxWithConstraints`-based breakpoint adapter reserves space for future multi-panel layouts without implementing one.

## ADR 010 — Command center derivation

Derive command-center cards from existing task summaries, activity records/readings and plan revisions. Keep current objective and next recommendation most prominent. Use accepted plans as commitments and proposed revisions separately. Detect stale accepted plans without replacing or deleting them. Use existing overlap-free allocation for recorded time and categories. Do not assign a universal productivity score or classify unrecorded time as wasted time.

## ADR 011 — Integrated timeline

Use an independently testable derived timeline model for chronological planned and actual events. Display accepted plans by default and allow explicit selection of proposed or historical revisions. Query activities by local-day epoch bounds without changing Room schema. Preserve overlapping records in the actual track but use existing overlap-free allocation for totals. Clip planned and actual events to local midnight and retain confidence labels and manual-placement explanations.

## ADR 012 — Immediate recovery

Use an offline deterministic domain engine for recovery decisions. Preserve active timers and accepted plans. Use explicit recovery reasons and reported capacity rather than inferred behavior. Add optional Room recovery history through schema 4 because opt-in outcomes need durable local persistence. Store consent separately with app-private preferences and never persist optional notes by default.

## ADR 013 — Adaptive tablet presentation

Use available window width, not device resolution or model, to select compact, medium and expanded presentation. Coordinate existing state in a three-panel expanded command center and a two-panel medium layout. Keep the smartphone command center as the compact fallback. Implement dedicated dashboard as presentation state with app-private configuration and lifecycle/window-level screen-awake behavior. Do not add tablet synchronization or kiosk privileges.

## ADR 014 — Meaningful plan staleness

Preserve accepted plan revisions and mark them stale when relevant input fingerprints change. Include task lifecycle, deadline, estimate, planning metadata, settings, timezone, local date and activity/active-timer state in the fingerprint. Do not continuously execute the planner or silently replace a revision. Date and evaluation age remain fallback stale indicators.

## ADR 015 — Accountability interaction on schema 5

Use typed interaction commands with UUID retry keys and transactional validation. Revision preserves the superseded commitment and its submitted reports, cancels open checkpoints and creates an accepted replacement. Checkpoint scheduling and snoozing validate against current policy and protected planning periods. Treatment of plans and tasks remains explicit and independent.

## Order 007C notification delivery

Order 007C uses one-time WorkManager jobs and a local Room delivery ledger. Android and Room have independent transactions, so retry relies on stable work and notification identity. The app uses generic content, owner-controlled consent and bounded frequency. See [Notification scheduling](NOTIFICATION_SCHEDULING.md).


## Order 007D.1

Added a clock-injected proactive supervision domain evaluator. Integration and persistent proposal lifecycle remain future work. See docs/PROACTIVE_SUPERVISION.md.


## Order 007D.1-R1

Extended the supervision domain with delegated authority and context-sensitive intervention decisions. See docs/PROACTIVE_SUPERVISION.md for traceability and limitations.


## Order 007D.1-R2 verification

A candidate must remain permitted throughout its work window. Duration rounds up to whole minutes for capacity checks. Blocks with the same start and task are ordered by end, reason and title. Caller contracts and subsequent integration acceptance requirements are documented in PROACTIVE_SUPERVISION.md.


## Order 007D.2b

Added schema 7 intervention storage and transactional lifecycle updates. See docs/PROACTIVE_SUPERVISION.md for validation, retention and remaining integration work.

## Order 007D.2c.1

Keep schema 7. SQLite writer serialization protects repository check-and-insert across database handles, including the time-dependent expiry checks. Retain the primary key for record identity and use the existing equivalence-key index for lookup.

## Order 007D.2c.2

Use an additive schema 8 migration to retain restriction metadata independently of intervention history. Scope the cooldown across unsolicited proposals and base it on creation time. Equivalent retries retain the original timestamp.

## Order 007D.2c.3

Retain schema 8 and use the intervention ID to derive the commitment ID. Persist the accepted commitment link and lifecycle state only after accountability has generated checkpoints. A failure at the final update rolls back the commitment and its checkpoints.

## Order 007D.2d

Keep schema 8. Recompute the material key and check live scheduling constraints in the existing acceptance transaction. Planner protection, required breaks and prerequisite evaluation are shared with supervision. Repository callers receive a structured rejection reason.

## Order 007D.2e

Retain schema 8. Separate persisted lifecycle outcomes from snooze and suppression eligibility. Use a five-minute review lead and keep expiration bounded by the proposed start. Preserve reproducible version 1 identities during the transition to pause-stable version 2 fingerprints.

## Order 007D.3

Keep schema 8 and reuse the existing layouts. An owner may shorten an assignment inside its original window, with repository revalidation before saving and again on acceptance. Dedicated and simplified presentations render a generic summary.

## Order 007D.4

Retain Room schema 8 by storing opaque notification-delivery and pause/resume operational timestamps in `intervention_restrictions` using namespaced keys. Use WorkManager unique periodic work (15-minute minimum interval) plus unique event-driven and next-boundary one-time work without adding foreground services, exact-alarm permissions or continuous polling. Reuse existing `ReminderChannel` channels and preferences with generic privacy-preserving copy and no direct notification accept action. Enforce the five-minute minimum review window in millisecond precision both at generation and immediately before notification delivery, superseding delayed un-notified proposals rather than weakening protected periods.

## Order 007D.5

Retain Room schema 8. Coalesce rapid Room emissions (500 ms) before enqueuing event-driven supervision work. Share rolling hourly and 1-minute notification spacing limits bidirectionally between `ReminderCoordinator` and `SupervisionCoordinator`. Bound `CommitmentCompleted` recency to 30 minutes without subsequent started activities. Release cooldown recorded solely by a delayed, never-notified `Proposed` row when superseded for `< 5` minutes remaining review time. Prune expired `supervision:notified:*` and `supervision:dismissed:*` keys older than 2 hours for non-unresolved interventions while retaining decline, cooldown and pause/resume metadata.

## Order 007E

Retain Room schema 8 and compute accountability analytics on demand via date-range Room queries on `Dispatchers.IO` rather than duplicating operational records into a separate analytics table. Exclude open commitments, cancelled/not-yet-due checkpoints and open proposals from finalized rate denominators. Never compute psychological assessments or a universal productivity score, and never allow analytics to mutate policies or schedules.

## Order 007F

Retain Room schema 8. Persist a minimal `supervision:history-deleted` timestamp in `intervention_restrictions` when resolved intervention history is deleted so analytics warn accurately even without declined rows. Enforce a per-task overlap-free attribution cursor across completed commitments referencing the same task. Pin `androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")` to resolve Android 14–16 `InputManager.getInstance()` test-framework reflection incompatibility without modifying production dependencies or device OS settings.

## Order 007F-R Phase Q

Retain Room schema 8. Record `accountability:history-deleted` in `intervention_restrictions` inside `AccountabilityRepository.deleteHistory()` only when `removed > 0` (zero personal data retained). Advance the per-task activity attribution cursor to `lastAllocatedEnd` rather than `commitment.to` so overlapping windows never double-count and never starve distinct subsequent activities. Enforce `limits.gap(policy)` across both reminder and supervision pathways for unsolicited notifications and automatic follow-ups while preserving unblocked explicitly agreed obligation reminders. Defer owner-facing reset UI for persistent decline/deletion restrictions as a documented limitation. Defer conversational AI readiness (`docs/AI_INTEGRATION_READINESS.md`) to conditional Order 008H under Directive 002 — Human Agency.


## Order 008A — Human Agency authority projection & neutral interpretation (HA-01–HA-10)

Retain Room schema 8, `app.personalsupervisor`, version `0.5.0` (5), existing planner weights, scheduling cadence, notification channels, and owner preferences. Introduce a pure-Kotlin read-only projection (`domain/DecisionAuthority.kt`) to surface **Suggestion (not an accepted obligation)** (with verified provenance: `Owner-requested (not yet accepted)` only for `ExplicitRequest`, `System suggestion` for automatic triggers/planner, `Unknown provenance` when absent), **Owner-endorsed decision**, **Current recorded action** (with linked/separate/unknown relationship), and **Unknown** without creating a second persisted lifecycle. Retain all CP-007F-R analytics formulas and markers identically (A09) while renaming UI copy from `"Reporting compliance"` to `"Checkpoint response rate"`. Add semantic `contentDescription` on the Settings privacy switch so `NavigationUiTest` verifies persisted on/off state without fragile positional indexing. Preserve historical `docs/PRD.md`, `docs/SRS.md`, and CP-007E records without overwriting them; record original `02_Product_Requirements_v0.1.docx` and `03_Software_Technical_Specification_v0.1.docx` as unavailable on the workstation and defer backup-XML exclusion for `personal_command_center.xml` to Order 008B.


## Order 008A.1 / 008A.2 — Specification closure, backup exclusion, and concurrent notification delivery ownership

- **Direct specification reconciliation (008A.1):** Read and verified SHA-256 hashes of `02_Product_Requirements_v0.1.docx` (`37377ce1...`) and `03_Software_Technical_Specification_v0.1.docx` (`abb8c045...`), completing clause-by-clause mapping in `docs/CP_007E_RECONCILIATION.md`.
- **Backup privacy closure (008A.1):** Added `<exclude domain="sharedpref" path="personal_command_center.xml" />` to both `<cloud-backup>` and `<device-transfer>` in `res/xml/data_extraction_rules.xml` so Android 12+ D2D transfer cannot carry over `recovery_history_consent` or `dashboard_privacy`/`dashboard_keep_awake` without fresh consent (accepting the trade-off that UI appearance preferences in the same file reset on D2D transfer).
- **Atomic delivery ownership (008A.2, defect D-008A-03):** Retain Room schema 8 by using a namespaced `supervision:claiming:<id>` row in `intervention_restrictions` with a 60-second TTL (`SUPERVISION_CLAIM_TTL_MILLIS`) and token-guarded deletion (`deleteRestrictionIfTimestamp`). `tryClaimNotificationDelivery` acquires ownership atomically across database handles inside `database.withTransaction` before calling Android `NotificationManager.notify(...)` outside the DB transaction; `completeNotificationDelivery` records `supervision:notified:<id>` and removes the matching claim token; confirmed pre-delivery `Exception` releases the matching claim for safe retry, whereas `CancellationException` / process death leaves the claim until TTL expiry or `delivery.isActive(tag)` reconciliation without uncontrolled repeat posting. Claims are excluded from `recentNotificationTimes` and `supervisionNotificationCountInRange` analytics queries, and abandoned claims older than 2 hours are cleaned by `pruneNotificationMetadata`.


## Order 008B — No schema 9 migration; read-only behavioral observation & metadata control contracts

Retain Room schema 8 (`app.personalsupervisor`, version `0.5.0` (5), zero new permissions/preferences/tables). Rather than introducing a premature schema 9 observation table or overloading unstructured notes/titles, derive daily behavioral evidence read-only from existing `commitments`, `activities`, and `tasks` (`domain/BehavioralObservation.kt`) inside the existing `ActivityHistory` screen (`"Behavioral evidence"` toggle, collapsed by default), while keeping unsupported cue, Directive 002 functional category/intent, and optional 1–5 subjective ratings in an optional private manual note (`docs/AGENCY_BASELINE_PROTOCOL.md`). Documented separate future control contracts for `intervention_restrictions` (decline reset vs. truthful `history-deleted` coverage markers vs. transient `supervision:claiming:*` / rolling `supervision:notified:*` operational metadata) and focused inherited notification risk findings in `docs/BEHAVIORAL_OBSERVATION_CONTRACT.md`.


## Order 008C — C0 fenced notification budget & C1 schema-8 strategic decision support

- **C0:** Keep Room schema 8. Fence `completeNotificationDelivery` on exact `claimToken` ownership and absence of prior `supervision:notified:<id>` with per-ID monotonic tokens. Serialize shared notification-budget check+claim across `SupervisionCoordinator` and `ReminderCoordinator` using process-wide `NotificationDeliveryLock.mutex` plus `activeClaimTimes` without holding the lock across `SupervisionDelivery.post` OS IPC.
- **C1:** Keep Room schema 8 and `PLANNER_VERSION = 2` weights/tie-breaks (`DECISION_SUPPORT_VERSION = 1`). Surface 0–3 feasible options separately from unknown-estimate conditional items and excluded tasks, expose greedy competing-deadline limitations honestly, and keep an independent daily mission draft session-only (`rememberSaveable`) while proposing an additive schema-9 design (`strategic_objectives` / `daily_missions`) in `docs/STRATEGIC_DECISION_CONTRACT.md` for separate owner approval (C01 explicitly marked partial until independent durable mission persistence is approved).


## Order 008C.1 — Additive Room schema 9 for strategic objectives and daily missions

Execute owner-authorized additive Room `AutoMigration(from = 8, to = 9)` adding `strategic_objectives` and `daily_missions` (keeping `1.json`–`8.json` intact, exporting `9.json`, zero `fallbackToDestructiveMigration`, zero new permissions/dependencies/notifications). Enforce at most one primary mission per `localDate` via a `UNIQUE` index, preserve originating `zoneId` on each saved mission without silently rewriting across timezone changes or carrying over across local midnight, use compare-and-set `revision` guards (`StaleMissionRevisionException`) against stale/concurrent edits, and treat optional `objectiveId`/`taskId` links as soft references with explicit `"Unavailable"` disclosure and owner-triggered detachment rather than cascading deletion of mission history. Keep `StrategicMissionRepository` disconnected from `SupervisionQueue` and `ReminderQueue` so mission writes never trigger unsolicited notifications, automatic commitment creation, or analytics formula changes. Record the bounded C0 evidence clarification in `docs/STRATEGIC_DECISION_CONTRACT.md` §5.3 without reopening notification production code.


## Order 008D — Retain Room schema 9; physical-first qualification & honest PARTIAL recurrence

- **Schema & data integrity:** Retain Room schema 9 without adding schema-10 tables/columns or abusing task descriptions/notes/preferences as shadow databases. Keep next-action/criterion drafts and 9×4 functional context explicitly transient (`Unknown` for all legacy records), project existing `TaskPlanning.recurrenceDays` read-only without artificial overdue debt, mark durable recurrence/occurrences **PARTIAL**, and document a bounded Schema-10 proposal in `docs/ACTION_MAINTENANCE_RECOVERY_CONTRACT.md` §5 for separate future owner approval.
- **Physical-device-first qualification (owner-directed):** Discontinue routine emulator-centered qualification in favor of physical Acer Iconia P10-11 (Evolution X, API 35) and OPPO Reno2 F (LineageOS) when safely isolated (this is an owner-directed strategy shift, not an assertion that historical AOSP API 31/36 emulator coverage is obsolete). Enforce strict non-root, non-destructive isolation: never install over a live owner `app.personalsupervisor` package on User 0 without explicit migration/no-rollback authorization or an approved separate debug test `applicationIdSuffix`.


## Order 008D.1 — Isolated QUAL variant, Room schema 10, FR-10 local export & live lease serialization

- **Q0:** Use a dedicated `qual` build type (`applicationIdSuffix = ".qual"`, `app.personalsupervisor.qual`, `-PtestBuildType=qual`) with its own Linux UID, Room DB, SharedPreferences, WorkManager provider authority, and dynamic receiver permission so physical-device qualification never touches live `app.personalsupervisor` on User 0.
- **P1 (Schema 10):** Execute owner-authorized additive `AutoMigration(from = 9, to = 10)` for strictly the 4 operational tables (`task_execution_specs`, `recurrence_rules`, `recurrence_occurrences`, `activity_functional_context`); keep `1.json`–`9.json` unchanged; no fifth outcome table; legacy activities remain `Unknown`; `TaskPlanning.recurrenceDays` adopted only on explicit owner confirmation.
- **P2 (FR-10):** Export human-readable UTF-8 JSON via SAF `CreateDocument` outside the DB transaction with an explicit unredacted-export warning, excluding `deviceId` and transient delivery claims; no import, sync, or extra permissions.
- **P3 (Live lease):** Serialize live supervisory `claim -> post -> finalize/release` across same-process coordinators via `NotificationDeliveryLock.liveDeliveryMutex` + `liveSupervisionPostAt` outside any SQLite transaction. Crash between OS `notify(...)` and DB commit remains bounded by the 60s TTL + `delivery.isActive(tag)` (no exactly-once OS claim).


## Order 008E — Bounded CP-008D ratification, Agency Feedback v1 & zero schema 11

- **CP-008D ratification & deferred physical gates:** Owner ratified CP-008D (`e2f26f5374a3515e345b21b7f8fc9bd94df5f7fc`) as a bounded engineering development baseline, explicitly deferring outstanding interactive physical UI/SAF/relaunch gates (`Q02–Q04`, `CM03`, `CM07`, `DM06`, `DM08`, `DM09`) to the integrated 008F gate at latest (not waived or passed).
- **Zero schema 11 & no hijacked storage:** Retain Room schema 10. Version new outcome/initiation/context feedback separately (`AGENCY_FEEDBACK_VERSION = 1`) while preserving CP-007F-R `AccountabilityAnalytics` formulas unchanged. Keep optional after-action reflection questions as clearly labeled session-only drafts rather than hijacking `progress_reports` or preferences; document a bounded Schema-11 `review_reflections` proposal in `docs/AGENCY_FEEDBACK_CONTRACT.md` §3 if durable reflection journaling is later desired.
- **E4 FR-10 export:** Include non-secret owner notification cadence/limit and display preferences in `DataExportRepository` while continuing to exclude `deviceId`, transient claims, internal reminder delivery, raw restriction hashes, and credentials.


## Order 008F — Consolidated six-question Command Center snapshot & binding physical pilot gate

- **CP-008E ratification:** Recorded owner acceptance of CP-008E (`1e69e73f89481313907970af2729a92660fdc783`) as bounded engineering baseline.
- **Single derived snapshot, zero schema 11:** Retain Room schema 10. Consolidate all six Directive §7 questions into one immutable `IntegratedCommandCenterSnapshot` derived from existing domain projections, keeping stable evidence decoupled from 1-second timer ticks, treating loading/error distinctly from an empty day, and performing zero DB writes on opening/viewing/resizing.
- **Binding physical qualification gate:** Interactive unlocked Acer UI/SAF/relaunch and OPPO Reno2 F compact QUAL verification remain **required before any integrated pilot-readiness declaration or Order 008G field evaluation** unless explicitly amended by the owner; do not reclassify locked-keyguard or unavailable-hardware blocks as passes.


## Order 008G — Device Amendment 01 (Permanent Deployment Fleet & Cross-Device Independence)

- **Permanent deployment fleet (owner-directed):** Designate **Sony Xperia XZ3 SOV39** (LineageOS 22.2 / Android 15 / API 35) as the primary permanent pocket operational device, **Nokia 6.1 Plus** (LineageOS 21 / Android 14 / API 34) as the permanent secondary deployment device, and retain **Acer Iconia P10-11** (Evolution X / Android 15 / API 35) as the expanded strategic command station. Reassign **OPPO Reno2 F** (LineageOS 23.2 / API 36) to entertainment/experimental hardware (removing its Espresso API-36 GSI harness blocker from permanent deployment gates while retaining its historical record). Galaxy A33 remains out of scope.
- **Independent databases & field-data separation:** All three permanent installations hold independent local Room schema-10 databases with zero synchronization or data merging. Recommend one authoritative pocket recording installation (Sony Xperia XZ3 after manual G0 closure) for any future voluntary 008G evaluation to prevent cross-device double-counting; stop all synthetic instrumentation on any sandbox before real owner records enter.


## Order 008F.2 — CP-008F.2 Product Identity & Universal Deployment

- **Product identity & QUAL separation:** Production builds (`app.personalsupervisor`) use the `Human Agency` label and deep-teal/mint adaptive launcher icon (`ic_launcher`), while `app.personalsupervisor.qual` retains `Supervisor — QUAL` with a distinct slate/amber `Q` icon for off-device testing on Acer.
- **Option 1 sideload & hands-off boundary:** Accepted debug-signed `app-debug.apk` (`47E33053...`) for universal sideload to Sony Xperia XZ3 and Acer Iconia P10-11 while release keystore signing remains deferred; both production installs are strictly hands-off and independent until Order `008H.1` sync.


## Order 008H.1 & 008I.1 — Local Snapshot Sync & Sleep/Maintenance (`CP-008I.1`)

- **Offline SAF snapshot sync (`008H.1`):** Device-to-device transfer uses a deterministic pure-Kotlin JSON envelope (`formatVersion=1`, `schemaVersion=11`, `payloadSha256`) and atomic Room `withTransaction` overwrite import with explicit owner confirmation (`Replace local data`), preserving zero network permissions (`INTERNET` absent).
- **Schema 10 → 11 (`008I.1`):** Added `sleep_logs` via explicit `MIGRATION_10_11` (verified against exported `10.json` in `SleepMigrationTest`) alongside dedicated `MaintenanceScreen` built on existing `OperationalRepository` recurrence rules/occurrences (separate from personal habits). Production upgrades strictly use `adb install -r` to preserve `ceDataInode`/`deDataInode`.


## Order 008J.1 — Dedicated Habit Tracker & UX Simplification (`CP-008J.1`)

- **Schema 11 → 12 (`008J.1`):** Added `habits` and `habit_checkins` (FK `ON DELETE CASCADE`, unique `(habitId, localDate)`) via explicit `MIGRATION_11_12` (verified against `11.json` in `HabitMigrationTest`), keeping Sync Snapshot aligned at `schemaVersion=12` with FK-safe clear/insert order.
- **Action-first Command Center:** Placed `TodayHabitsCard` directly beneath `Today's Focus` and `Timer`, moved heavy context/supervision panels behind `"More tools & supervision"` (collapsed by default on Compact phones, expanded on Medium/Expanded tablets to preserve existing UI tests), and kept `PrimaryNavigation` at 5 items (`Command Center`, `Daily Plan`, `Tasks`, `Habits`, `Settings`).
