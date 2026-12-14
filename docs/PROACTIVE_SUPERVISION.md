# Proactive supervision domain

Order 007D.1 provides a pure clock-injected Kotlin evaluator. Callers supply triggers, planning blocks, eligibility, explicit obstacle reports, activity state, timing confidence, cooldown and declined task identities. The engine returns a structured decision and optional proposed assignment. It never accepts a commitment or mutates a plan or task.

Triggers cover working-day start, completion, missing active commitment, deadline, activity overrun, missed checkpoint, reported obstacle, stale or infeasible plan, changed availability and explicit review. Scheduling and context observation are future work.

The evaluator first checks assistance, quiet hours, pause, protected periods and cooldown. Immediate conflicts precede unanswered checkpoints and reported obstacles. Active activity review precedes deadline review and assignment generation. A running activity suppresses unrelated suggestions. Equal candidate blocks are ordered by start and task ID. A candidate must refer to an active eligible task, fit available minutes, meet its deadline and avoid protected blocks. Declined tasks remain excluded until an explicit review is requested. The caller supplies material changes, blocked IDs and cooldown state.

Level 0 suppresses unsolicited decisions. Level 1 provides assignment and planning advice. Level 2 adds checkpoint, obstacle and duration decisions. Level 3 adds start, transition and completion reviews. An explicit request can use these decision paths when unsolicited assistance is disabled. Quiet hours, temporary suspension and protected periods still apply. Missing activity data is not treated as avoidance. Uncertain timing requests clarification. Assignments contain planner reason, estimated duration, deadline, window, uncertainty and expiry. The planner owns candidate ranking and feasibility inputs.

The component is not connected to the interface, persistent history, background events or notifications. The caller must supply accurate context and enforce proposal lifecycle when those integrations are added. Synthetic tests validate software decisions, not behavioral effectiveness.

## Trigger and intervention traceability

| Trigger or input | Intervention and condition | Test | Limitation |
| --- | --- | --- | --- |
| WorkingDayBegins | InitialAssignment when a planner block is feasible | assignmentsAreFeasibleAndRequireExplicitAcceptance | Caller supplies planner blocks |
| CommitmentCompleted | NextAssignment with a feasible block | assignmentsAreFeasibleAndRequireExplicitAcceptance | Acceptance remains external |
| NoActiveCommitment | NextAssignment when a block fits | interventionPathsAndTriggers | Caller supplies task eligibility |
| ApproachingDeadline | PriorityReview | interventionPathsAndTriggers | Caller identifies important deadlines |
| ActivityOverrun | DurationReview, or TransitionRecommendation at level 3 with a conflicting accepted objective | activeSessionAndUncertainOverrunAreHandled, interventionPathsAndTriggers | Timing certainty and conflict are caller inputs |
| MissedCheckpoint | ClarificationRequest at level 2 or above | neutralDecisionsAndPriorityAreDeterministic | No reason for absence is inferred |
| Due checkpoint input | ProgressInquiry at level 2 or above | authorityLevelsAndExplicitRequest | Caller determines checkpoint due status |
| ReportedObstacle | ActivationSession, ObstacleResolution, or RecoveryRecommendation | neutralDecisionsAndPriorityAreDeterministic, interventionPathsAndTriggers | Caller provides reported obstacle |
| StaleOrInfeasiblePlan | ReplanningProposal | neutralDecisionsAndPriorityAreDeterministic | Does not alter accepted plans |
| ChangedAvailability | ReplanningProposal | interventionPathsAndTriggers | Caller detects changes |
| ExplicitRequest | NextAssignment or appropriate contextual review | authorityLevelsAndExplicitRequest | Protected time and suspension still apply |
| Accepted commitment at start | StartConfirmation at level 3 | interventionPathsAndTriggers | Caller supplies current commitment |
| Completion due input | CompletionConfirmation at level 3 | interventionPathsAndTriggers | Caller determines due status |
| Suppression or infeasibility | NoIntervention | boundariesCooldownAndUncertaintyAreRespected, assignmentsAreFeasibleAndRequireExplicitAcceptance | State persistence is outside this increment |

A previously declined task remains suppressed for unsolicited assignments until the caller updates the supplied decline set or the owner explicitly requests reconsideration. Cooldown, unresolved prerequisites, protected windows and availability are explicit inputs. The domain does not deliver notifications and cannot enforce platform delivery limits.

## 007D.1-R2 requirement audit

| Requirement | Status | Evidence and remaining boundary |
| --- | --- | --- |
| Pure deterministic clock-injected context and structured decisions | Implemented and verified | SupervisionTest uses fixed clocks and domain data |
| Ten supported triggers and fourteen intervention outcomes | Implemented and verified | Trigger and intervention traceability above |
| Authority levels, explicit requests and suspension | Implemented and verified | authorityLevelsAndExplicitRequest and suspensionDisabledAndExplicitReviewUseSeparateConditions |
| Sleep, quiet hours, pause and protected commitments | Implemented and verified | overdueNeverOverridesSleepOrOvernightQuietHours, quietHoursInsideProposedBlockSuppressAssignment, timeAndDeadlineBoundariesRejectInfeasibleBlocks |
| Prerequisites, eligibility, capacity and deadline | Implemented and verified | blockedAndDeclinedTasksRequireUpdatedInputsOrExplicitReview and timeAndDeadlineBoundariesRejectInfeasibleBlocks |
| Declines, cooldown and deterministic ranking | Implemented and verified | blockedAndDeclinedTasksRequireUpdatedInputsOrExplicitReview, cooldownExpiresAtBoundaryAndConflictWins and duplicateTaskBlocksHaveStableTieBreaking |
| Active work and uncertain duration | Implemented and verified | activeSessionAndUncertainOverrunAreHandled |
| Proposal and state preservation | Implemented and verified | proposalDoesNotChangeTaskPlanOrCommitmentInputs and assignmentsAreFeasibleAndRequireExplicitAcceptance |
| Stable proposal identifier and communication style templates | Not implemented | Neither is part of the 007D.1 assignment proposal fields. Assign to 007D.2 and 007D.3 for lifecycle and presentation design |
| Persistent deduplication, user acceptance and dismissal | Future integration | Domain consumes declined IDs and cooldown time. Atomic persistence and typed acceptance require 007D.2 |
| Trigger observation and one-time background schedules | Future integration | 007D.4 must test state changes, process restart and scheduling |
| Notification consent, delivery and shared frequency | Future integration | 007D.5 must revalidate current context and the 007C delivery limits |

## Caller contracts and subsequent acceptance requirements

| Required input | Expected semantics and domain responsibility | Caller responsibility and future integration test |
| --- | --- | --- |
| triggers | Explicit facts and events, with no inference from missing records. The engine ranks supplied triggers. | 007D.4 derives events from authoritative state, verifies event timing and restart deduplication. |
| tasks and blockedTaskIds | Current task snapshots and every task with unresolved prerequisites. The engine rejects blocked or terminal tasks. | 007D.2 resolves the full prerequisite graph and task lifecycle, and tests prerequisite and completion changes before acceptance. |
| immediateConflict and conflictingAcceptedObjective | Current hard conflict and an overrun conflicting with an accepted objective. The engine gives conflicts precedence and offers transitions at level 3. | 007D.2 and 007D.4 calculate conflicts from current accepted plans and commitments and test stale proposals. |
| settings, zone and policy | Current local timezone, quiet hours, sleep and fixed/recovery blocks. The engine checks current and proposed windows. | 007D.4 and 007D.5 refresh settings and zone on changes, DST and before delivery, and test protected-window suppression. |
| declinedTaskIds | Task IDs declined for equivalent unsolicited proposals until material circumstances change. The engine suppresses these unless an explicit review is requested. | 007D.2 persists declines and decides material equivalence, then tests restart and changed circumstances. |
| lastIntervention and cooldownMinutes | Latest applicable unsolicited intervention time and configured cooldown. The engine suppresses inside the interval. | 007D.2 persists the appropriate history. 007D.5 tests shared limits and prevents delivery after policy changes. |
| currentCommitment, checkpointDue and completionDue | Authoritative commitment state and applicable due status. The engine protects active commitments and offers level-appropriate reviews. | 007D.2 and 007D.4 read current state transactionally, test completion, cancellation, revision and checkpoint resolution races. |
| availableMinutes and plannerBlocks | Remaining feasible working minutes and current planner work blocks with ranked ordering encoded in their time placement. The engine rechecks duration, deadlines and protected windows. | 007D.2 and 007D.4 refresh the planner inputs, reject stale or infeasible blocks, and test reduced availability before acceptance. |
| activeActivity and timingCertain | Current activity snapshot and whether timing is trustworthy. The engine avoids unsolicited interruption and asks for clarification on uncertain overrun. | 007D.4 verifies timer identity and confidence after reboot or process recovery. |
| accountabilityResponse and reportedObstacle | Only responses derived from current accountability evaluation and obstacles explicitly reported by the owner. | 007D.2 tests mapping from actual report records and recovery workflows without inferring motives. |

Orders 007D.2 through 007D.5 must refine these allocations if their eventual scopes assign a responsibility differently. No application integration is asserted by these domain tests.


## Order 007D.2 initial lifecycle work

InterventionLifecycle defines proposed, presented, accepted, modified, declined, dismissed, snoozed, expired, superseded and resolved states. Explicit transitions validate expiration and snooze boundaries, and equivalent repeated transitions are idempotent. This is a preliminary domain component. Room storage, authoritative context, acceptance transactions, persistence, migration and integration remain unimplemented.


## Order 007D.2b persistent intervention storage

Room schema 7 adds the interventions table using an additive 6-to-7 auto-migration. The exported schema is app/schemas/app.personalsupervisor.data.TaskDatabase/7.json. The application uses the existing database and backup exclusions. Records hold identifiers, type and trigger, an optional JSON object proposal, equivalence key, policy version, lifecycle timestamps and optional resulting commitment ID. They do not duplicate task, plan or activity records. Callers must avoid placing private notes or full histories in the proposal JSON.

InterventionRepository inserts only Proposed records with valid type, trigger and JSON object. It provides lookup, unresolved query and Flow, resolved query and resolved-history deletion. Proposed, Presented, Snoozed, Accepted and Modified records remain in the unresolved query. Terminal Declined, Dismissed, Expired, Superseded and Resolved records are eligible for history deletion. Transitions run inside a Room transaction and invoke InterventionLifecycle.transition. Snooze and resolution timestamps and optional commitment references persist. Duplicate identifiers are rejected by the primary key. Repeated equivalent transitions retain their original timestamps. Accepted records do not indicate execution completion.

The equivalence key is stored and indexed for later use. This assignment does not enforce equivalence or single-proposal constraints, construct authoritative context, reconcile stale proposals, create commitments or enforce persisted cooldowns. Deleting terminal history removes the associated metadata, so future cooldown and decline enforcement must use retained operational state before exposing deletion. Accepted and modified records remain until resolved. This repository does not initiate notifications or background work.

The API 31 and API 36 instrumentation suites exercised every stored lifecycle state, validation, repeated transitions, close/reopen, deletion and a populated schema 6 migration. Synthetic migration records covered tasks, saved and active activities and timer anchors, accepted plans, recovery history, commitments, checkpoints, reports, policy and notification delivery. Recovery consent is stored in existing preferences and is unaffected by this database migration.

### Order 007D.2c.1 proposal deduplication

The repository calculates the existing SHA-256 equivalence key from intervention type, trigger, task, commitment, plan revision, material context fingerprint and policy version. The caller supplies the material fingerprint and a separate individual record ID. A retry may use a different ID or timestamp and still receive the first stored record. The original creation time, expiry and payload are preserved. Callers must use the ExplicitRequest trigger to identify an owner-initiated proposal, even when another event motivated the review. Different fingerprints distinguish materially changed contexts. Schema 7 rows retain their stored keys and payloads. An opaque key produced before adoption of the deterministic model can match only when its stored value is already the canonical key.

The repository looks up an unexpired equivalent row, checks the unsolicited assignment slot and inserts within one Room write transaction. SQLite serializes competing writers to the same database. The schema 7 primary key enforces individual record identity, while the equivalence index supports lookup. All ordinary creation goes through the repository. A different unsolicited InitialAssignment or NextAssignment receives UnsolicitedAssignmentPending with the ID holding the slot. Explicit requests skip the unsolicited slot check and still deduplicate against equivalent explicit requests.

Proposed, Presented, Snoozed, Accepted and Modified records occupy the relevant slot while their expiration is in the future. Terminal records and records at or past expiration release the slot. Insertion checks this against its clock snapshot and preserves the stored lifecycle state for subsequent handling. Decline suppression beyond the life of a proposal and commitment acceptance belong to subsequent orders.

## Order 007D.2c.2

Schema 8 adds an operational restriction table containing a key and timestamp. The additive 7-to-8 migration backfills the latest unsolicited creation and declined unsolicited keys from existing rows. The repository checks restrictions and performs insertion in the same Room write transaction. An active-equivalent retry returns the original row without advancing cooldown. Cooldown starts at unsolicited creation, applies across intervention types and material changes, and expires at the stored time plus the configured duration. The repository takes the existing SupervisionPolicy, which defaults to 120 minutes. Zero disables cooldown.

Decline retains the canonical key without a time-based expiry. A material context change produces a different key and remains subject to cooldown. Dismissal retains only the original cooldown. ExplicitRequest bypasses these unsolicited restrictions and still uses normal deduplication and proposal expiry validation. Callers must reserve that trigger for owner actions and apply the existing domain safeguards before requesting storage.

History deletion clears terminal intervention rows and leaves the restriction table intact. The latest unsolicited timestamp replaces the previous value. Decline keys are retained for the life of the database because the same context may recur. Restriction entries contain no descriptions or proposal payloads. An older opaque key is copied as stored and can block a new request only if it matches the canonical key. Include legacy opaque-key handling in 007D.2e reconciliation tests. Authoritative material fingerprints remain a 007D.2d responsibility.

## Order 007D.2c.3

The repository-only AcceptInterventionAssignment command takes an intervention ID. The stored assignment payload supplies objective, start, durationMinutes, and stoppingPoint. The two timestamps are ISO-8601 instants. Task and plan references come from the intervention row. The originating commitment reference is historical context. The new commitment ID is derived from the intervention ID and stored as the acceptance outcome.

A single Room write transaction checks the lifecycle and expiry, creates the commitment through accountability, generates the applicable checkpoints, and links the outcome with state Accepted. A repeat command returns the recorded commitment ID, including after proposal expiry or database reopening. A second proposal for a task with an open commitment is rejected. Accepted remains an open lifecycle state until resolution. Generic lifecycle transitions reject accepting or modifying assignments. Existing unrelated task, plan, timer, and commitment records are preserved.

Room schema 8 supports the operation with the existing commitment primary key and intervention outcome field. Authoritative task, prerequisite, plan, and scheduling revalidation remains assigned to 007D.2d. The production interface exposes no proactive acceptance entry point while that validation is pending.

## Order 007D.2d

SupervisionContextProvider reads a Room snapshot at an explicit timezone and a fixed evaluation instant. It combines eligible tasks, planner prerequisites and working time, today's accepted revision and staleness, commitments and checkpoints, the current report, activity timing confidence, protected periods, policy and cooldown. The Android application supplies its existing monotonic activity clock. Missing or incomparable timing anchors remain uncertain. Trigger selection remains a caller responsibility. Generation uses accepted work blocks when there is an accepted plan and a read-only planner preview otherwise. It applies persistent decline keys per candidate and uses the existing cooldown and deduplication transaction.

A proposal's canonical key incorporates the task's relevant terms, prerequisites and planning metadata, the local day and zone, accepted revision identity, and relevant working-time, protection and policy settings. Evaluation wall time within the same local day, unrelated task edits and rolling activity elapsed time are excluded. Window conflicts and elapsed availability are checked directly at acceptance. Generation allows two minutes of review lead time and expires a generated proposal no later than its proposed start.

Before creating any commitment, the acceptance transaction validates eligibility, prerequisites, active activity and conflicting commitments, current policy, actual remaining work bounds, protected time and required breaks, accepted plan membership, and key equivalence. AssignmentRejected carries a structured reason. A successful prior outcome is read before revalidation and returned idempotently. An opaque legacy key that cannot be reproduced requires a freshly generated proposal. Unreadable accepted plans prevent new assignments against that revision. The production interface still has no proactive acceptance entry point. Reconciliation and trigger scheduling remain separate assignments.

## Order 007D.2e

The explicit reconcile operation reads one authoritative snapshot in a Room write transaction. Proposed, Presented and Snoozed records are evaluated. At expiry they become Expired. Ineligible tasks, unresolved prerequisites, infeasible windows, fixed commitments or required breaks inside the window, conflicting accepted commitments, and obsolete terms or plan links cause Superseded. Temporary policy restrictions, an active timer and protection at the evaluation instant yield Suppressed without a lifecycle write. A snoozed record becomes Ready at its wake time and retains its persisted Snoozed state until an actual lifecycle action. Accepted and Modified records and their linked commitments remain outside proposal reconciliation. Repeated reconciliation gives stable results and leaves decline and cooldown records intact.

Reconciliation and acceptance share assignment validation. Older reproducible version 1 assignment keys remain supported. New version 2 identities exclude transient pause, assistance enablement and suspension timestamps so that temporary pauses can lift without rekeying. Generation also checks the reproducible version 1 key for deduplication and decline suppression. Reconciliation supersedes live assignments with unreproducible legacy keys once determinable. It preserves those keys and related history as stored. Historical material context cannot be recovered from an opaque digest. For non-assignment records, validation covers expiry, known task, plan and commitment links, and clearly opaque key format. A modern-looking key alone cannot prove the original context for intervention types without an authoritative generator.

The original two-minute review lead was raised to five minutes. Generation clips or skips slots at scheduling boundaries, and a delayed generation uses its current evaluation instant to calculate a new review lead. The offer still expires no later than its proposed start. Instrumentation exercises delayed evaluations and the absence of an offer when the work window ends before the review period.

The bounded persistence audit covered lifecycle, additive migration, identity and concurrency, restriction retention, transactional acceptance, authoritative context and reconciliation. It identified and corrected a lifecycle defect that prevented resolution of accepted interventions after the proposal deadline. An acceptance retry can recover a previously successful link while its intervention row still exists. Explicit resolved-history deletion also deletes that link, so retries after deletion have no stored outcome. Automatic invocation, non-assignment generation and delivery qualification remain later integration tasks.

## Order 007D.3

The Command Center includes a Material 3 Supervision panel in compact, medium and expanded layouts. The owner can request a review or an alternative, inspect the planner reason and constraints, shorten a proposed duration, accept, decline, dismiss, snooze for one minute or pause and resume assistance. Pause uses the shared planning-assistance setting. Dedicated and simplified privacy presentations show a generic summary. Sensitive text and proposal controls are omitted from the privacy semantics tree.

The activity-scoped ViewModel retains the interaction and acceptance result across configuration changes. The editor uses saveable state. Presentation reconciles pending proposals before enabling controls and refreshes at snooze and expiration boundaries while the panel is composed. The ViewModel also reconciles before acceptance. A duration edit validates the original start and the shortened work window in Room, then retains the proposal for explicit acceptance. Accept uses the typed repository command and opens the linked accountability commitment on request. Declining an owner-requested assignment records the reproducible unsolicited counterparts for the same task and material context. Explicit reconsideration remains available.

Deterministic templates cover the supervision intervention types. Assignment wording follows the existing directness preference. The panel stores assignment proposals only. Other recommendation types are advisory feedback during an explicit review. See the [proposal](screenshots/007d3-proposal.png), [acceptance](screenshots/007d3-accepted.png), [rejection](screenshots/007d3-rejection.png), [expanded Command Center](screenshots/007d3-expanded.png) and [privacy summary](screenshots/007d3-privacy.png). All images use synthetic emulator fixtures.

## Order 007D.4

Automatic trigger selection (`selectSupervisionTriggers` in `domain/SupervisionTriggers.kt`) derives supervision triggers strictly from authoritative Room records: upcoming planned work (`WorkingDayBegins`), available working time without an active commitment (`NoActiveCommitment`, `CommitmentCompleted`), missed commitment start points (`StartConfirmation` at level 3), outstanding and missed progress checkpoints (`ProgressInquiry` via due checkpoints, `MissedCheckpoint`), approaching deadlines within the lead horizon (`ApproachingDeadline`), activities exceeding planned duration (`ActivityOverrun`), and recovery opportunities following disrupted plans (`StaleOrInfeasiblePlan`, `ReportedObstacle`, `ChangedAvailability`). Missing activity records are never treated as distraction, avoidance or inactivity.

Background execution reuses WorkManager 2.10.1 (`WorkSupervisionQueue` and `SupervisionWorker`) without foreground services, exact-alarm permissions or continuous polling:

- Periodic evaluation uses unique periodic work (`supervision-periodic`, 15-minute minimum interval, `ExistingPeriodicWorkPolicy.KEEP`) to prevent duplicates and recover after process death or reboot.
- Event-driven evaluation uses unique one-time work (`supervision-event`, `ExistingWorkPolicy.REPLACE`) triggered by authoritative task, plan, activity, commitment, checkpoint, policy and notification-preference changes, plus `MainActivity.onResume`.
- Targeted next-boundary scheduling uses one unique one-time job (`supervision-scheduled`, `ExistingWorkPolicy.REPLACE`) computed deterministically by `nextSupervisionEvaluationTime`.
- Boot, wall-clock and timezone broadcasts in `ReminderClockReceiver` re-register periodic work and enqueue `supervision-clock` recovery evaluation.

`SupervisionCoordinator` serializes execution with a process `Mutex`, reconciles pending interventions before generating new proposals, and enforces the minimum five-minute proposal review window (`MIN_PROPOSAL_REVIEW_SECONDS = 300`, compared in millisecond precision matching Room storage). If delayed background execution leaves fewer than five minutes before an un-notified proposal expires, the coordinator suppresses delivery, reconciles the affected proposal as `Superseded` or `Expired`, and allows subsequent eligible evaluation without weakening quiet-hour or protected-period constraints.

Proactive notification delivery (`AndroidSupervisionDelivery`, notification ID `701`, opaque `supervision-<sha256>` tag) reuses the existing `ReminderChannel` channels, preferences, Android permission checks and shared frequency guards. Notifications use privacy-preserving generic wording by default (`VISIBILITY_PRIVATE` with a generic public lock-screen version), communicate routine vs time-sensitive urgency proportionately, omit task titles, descriptions and notes, and expose only a `Review` action opening `SupervisionOpenActivity` (non-exported) to focus the relevant intervention in the Command Center. Direct assignment acceptance is not exposed through notification actions. Notification delivery markers and pause/resume timestamps are persisted in Room schema 8's existing `intervention_restrictions` table, preventing duplicate notifications across restarts and preventing notification bursts when resuming after a pause.

Operating-system limitations remain best-effort: Doze, Battery Saver, standby quotas, OEM task killers and explicit force-stop can delay or defer background WorkManager execution. Simulated-worker integration tests use deterministic clocks and fake queue/delivery adapters, separately from live OS WorkManager/NotificationManager verification on disposable emulators.

## Order 007D.5 qualification

The proactive supervision qualification audit verified scheduling, concurrency, notification consistency, millisecond timing boundaries, trigger classification, owner-control safeguards and schema-8 persistence retention, and corrected six defects:

1. **Coalesced event-driven evaluation:** `SupervisorApplication` now conflates and debounces rapid Room Flow emissions (500 ms) before enqueuing `supervision-event`, and `WorkSupervisionQueue.evaluate` no longer re-enqueues `supervision-periodic` on ordinary event updates.
2. **Suspension-aware next-boundary scheduling:** `nextSupervisionEvaluationTime` restricts non-expiry wakeups until `temporarySuspensionUntil` expires.
3. **Bidirectional shared frequency limits:** `SupervisionCoordinator` now counts all `supervision:notified:*` timestamps within the rolling hour (not only the latest timestamp), and `ReminderCoordinator` includes supervision notification timestamps when enforcing the shared rolling hourly limit and 1-minute global gap.
4. **Delayed review-window cooldown release:** When delayed execution forces an un-notified `Proposed` assignment to be superseded for `< 5` minutes remaining review time, `supersedeIfInsufficientReviewWindow` releases the cooldown recorded solely by that undelivered row so a subsequent eligible evaluation is not blocked for 120 minutes, while still preventing futile generation when no `>= 5` minute slot fits.
5. **Bounded `CommitmentCompleted` recency:** `SupervisionContextProvider` limits `CommitmentCompleted` classification to completions within 30 minutes (`COMMITMENT_COMPLETED_RECENCY_SECONDS = 1800`) with no subsequent activity started, falling back to `NoActiveCommitment` thereafter.
6. **Bounded notification metadata retention:** `InterventionDao.pruneNotificationMetadata` deletes expired `supervision:notified:*` and `supervision:dismissed:*` markers older than 2 hours for non-unresolved interventions during `evaluateAndNotify` and `deleteResolved`, while keeping decline keys (`[0-9a-f]{64}`), cooldown and pause/resume keys isolated and intact.

**Unavoidable OS consistency boundary:** Room transactions and Android `NotificationManager.notify()` are separate systems. If the process terminates after `notify()` and before `recordNotificationPosted()`, recovery inspects `NotificationManager.activeNotifications` and backfills Room without reposting if the notification is still active; if the notification was already dismissed before recovery, a repost within the remaining `>= 5`-minute review window is possible. Exactly-once OS notification delivery is not claimed. Failed `post()` calls (e.g., revoked permission) are caught without recording `notified`, enabling clean recovery.

## Order 007F final qualification

`InterventionRepository.deleteResolved()` now persists a minimal `supervision:history-deleted` timestamp in `intervention_restrictions` (retaining Room schema 8) so analytics always warn when resolved intervention history was deleted, even when no declined interventions were present. End-to-end qualification verified proactive recommendation -> explicit acceptance -> commitment/checkpoint execution -> analytics, scaled performance benchmarks (20/100/300 records per table), and live emulator reboot recovery. See [AI integration readiness](AI_INTEGRATION_READINESS.md).
