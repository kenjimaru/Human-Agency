# Immediate recovery engine

## Purpose

The recovery engine provides deterministic next-action guidance for an owner who explicitly requests help after losing direction. It does not diagnose, profile or infer an emotional or medical state.

## Inputs

- Selected recovery reason
- Current active activity
- Accepted or proposed objective
- Ranked task candidates
- Existing deadlines
- Available and protected time
- Scheduling conflicts
- Unresolved dependencies
- Explicit reported capacity
- Recreation usage and budget
- Planning paused and stale-plan state
- Evaluation timestamp

## Strategies

| Reason | Strategy |
| --- | --- |
| Directionless | Select an eligible urgent or planner-ranked objective |
| Distracted | Resume the accepted objective if practical; otherwise recalculate |
| Avoiding | Offer a five-minute activation session |
| Overengaged | Negotiate stopping or an explicit extension; never terminate automatically |
| Low capacity | Offer reduced work or legitimate protected recovery |
| Impractical plan | Identify conflict and request recalculation |
| Need recovery | Offer a bounded break or recovery period |
| Other | Offer a neutral eligible action or request a specific reason |

## Decision safeguards

- Tasks with unresolved prerequisites are not eligible.
- Missing estimates do not create fabricated duration.
- Overdue work is visible but does not trigger automatic compensatory overload.
- Protected sleep and recovery remain valid alternatives.
- Recreation and rest are not automatically penalized.
- Paused planning remains paused after a recovery request.
- Accepted plans are not replaced by recovery recommendations.
- Active timers are never discarded or started over silently.

## Optional history

History recording is disabled unless the owner explicitly enables it in the recovery workflow. Consent and history deletion are stored locally. The history row identifies the reason, recommendation, strategy, status, task and activity IDs, observed start and measured acceptance-to-start delay. Optional notes are not stored.

## Database

Room schema 4 adds `recovery_history`. It is an additive migration from schema 3 and preserves all existing tasks, activities, planning settings, revisions and active timer state. The schema export is `app/schemas/app.personalsupervisor.data.TaskDatabase/4.json`.

## Verification limits

Passing deterministic engine tests demonstrates software behavior, not demonstrated psychological effectiveness. The interventions are not clinical tools and do not establish that a user will recover direction or complete work.
