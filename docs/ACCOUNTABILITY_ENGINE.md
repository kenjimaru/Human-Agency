# Accountability engine

## Purpose

007A adds a deterministic offline commitment and accountability foundation. It does not deliver notifications or background interventions.

## Domain concepts

- Tasks are responsibilities.
- Activities are recorded behavior.
- Commitments are explicitly accepted intentions.
- Checkpoints are persistent progress review points.
- Progress reports are user-supplied observations.

## Commitment lifecycle

Allowed transitions:

| From | Allowed next states |
| --- | --- |
| Proposed | Accepted, Deferred, Declined, Cancelled |
| Accepted | In progress, Completed, Deferred, Cancelled, Superseded |
| In progress | Completed, Deferred, Cancelled, Superseded |
| Completed, Deferred, Declined, Cancelled, Superseded | No further transitions |

Overdue status is derived from target completion and the active lifecycle state. Completing an activity does not complete a commitment or task.

## Checkpoints

Checkpoint purposes include start confirmation, intermediate progress, planned stopping, completion review and overrun review. States include Scheduled, Due, AwaitingResponse, Responded, Snoozed, Missed and Cancelled.

Initial generation uses commitment duration and accountability level:

- Short sessions under 15 minutes generate no checkpoint.
- Advisory level generates one checkpoint for sessions of at least 30 minutes.
- Structured level generates one or two checkpoints.
- High level generates up to three checkpoints.

Generated checkpoint IDs are commitment-derived and existing IDs prevent duplication.

## Progress reports

Reports record execution status, optional progress, remaining duration, obstacle classification, revised completion and a user note. Recorded working time is not converted into percentage completion.

## Evaluation

Evaluation is deterministic and considers commitment state, due checkpoints, reports, active activity, plan staleness, prerequisites, protected time, working capacity and policy pause/suspension. Responses include start confirmation, progress review, rescheduling, prerequisite resolution, recovery and no intervention.

## Policy defaults

The provisional default is advisory, assistance enabled, 60-minute preferred checkpoint frequency, 30-minute response window, 120-minute maximum reminder frequency and directness level 2. Protected periods and quiet periods must constrain future delivery.

## Persistence

Room schema 5 adds commitments, progress checkpoints, progress reports and accountability policy. The 4-to-5 auto-migration is additive and preserves existing data.

## Privacy

Accountability records remain application-private. Optional user notes require normal user submission and can be deleted with the other accountability history. No notifications, alarms, external AI or monitoring are implemented.

## 007B interaction

See [Accountability interaction](ACCOUNTABILITY_INTERACTION.md) for user workflows, lifecycle updates and policy behavior. Acceptance, revision and reporting are transactional. Open checkpoints close on terminal transitions. Snoozed checkpoints become answerable at their new time. Report IDs are retry keys and each checkpoint accepts one report.

## Order 007C notification delivery

Order 007C projects typed notification slots from accepted commitments, checkpoints and eligible timer state. The delivery layer revalidates the live state and policy at posting. A delivery outcome records an Android interaction or restriction and carries no inference about the owner's behavior.

## Order 007D.2c.3

Proactive assignment acceptance calls the existing typed acceptance path and checkpoint generator inside the intervention repository transaction. A proposal for a task with an open commitment is rejected. The intervention stores the linked commitment ID for idempotent retries.

## Order 007D.4

Proactive supervision background evaluation reads authoritative commitments, checkpoints, reports and policy from Room without creating accepted commitments or mutating tasks automatically. Proactive notifications share the existing `ReminderChannel` preferences, Android permission checks and rolling frequency guards while keeping supervision delivery isolated under notification ID `701` and opaque `supervision-` tags.

## Order 007D.5

Qualification verified bidirectional shared frequency limits between `ReminderCoordinator` (007C) and `SupervisionCoordinator` (007D.4): both coordinators now include each other's posted timestamps within the rolling 1-hour limit and 1-minute global gap. `CommitmentCompleted` trigger derivation is bounded to a 30-minute recency window without subsequent started activities.

## Order 007F

Final Milestone 007 qualification verified the complete 10-step accountability workflow (task creation -> daily plan -> proactive supervision recommendation -> explicit acceptance -> commitment -> checkpoints -> activity recording -> progress report -> completion -> analytics) and confirmed all transaction, lifecycle, privacy and ownership boundaries remain intact for Milestone 008 AI integration. See [AI integration readiness](AI_INTEGRATION_READINESS.md).
