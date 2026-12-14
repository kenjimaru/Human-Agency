# Accountability analytics

Development Order 007E adds an offline, deterministic accountability analytics engine (`domain/AccountabilityAnalytics.kt`), Room schema-8 date-range aggregation (`data/AnalyticsRepository.kt`), and an adaptive Material 3 interface (`ui/AnalyticsScreen.kt`) reachable from the Command Center accountability card and Settings.

Analytics are strictly observational: they never modify supervision policies, accountability levels, commitments, plans or tasks, and they never compute psychological assessments, motivation scores, personality classifications or a universal productivity score.

## Period selection and boundaries

Supported periods (`AnalyticsPeriodKind`):

- **Today:** local calendar day `[today, today]`.
- **Last 7 days:** `[today - 6 days, today]`.
- **Last 30 days:** `[today - 29 days, today]`.
- **Current week:** ISO Monday through Sunday containing `today`.
- **Previous week:** preceding ISO Monday through Sunday.
- **Custom range:** explicit inclusive `[startDate, endDate]`.

All boundaries convert `startDate.atStartOfDay(zone)` and `endDate.plusDays(1).atStartOfDay(zone)` using the explicit `ZoneId`, accurately handling local midnight, timezone changes, and 23-hour / 25-hour daylight-saving transition days. Period comparisons evaluate the immediately preceding range of equal `dayCount`. In-progress periods (`evaluatedAt < endExclusiveInstant`) are explicitly labeled as in progress.

## Metric definitions, denominators and attribution

### 1. Commitment analytics

- **Data source:** `commitments` (and `activities` for comparable start delays and duration accuracy).
- **Date attribution:** `COALESCE(acceptedStart, accepted, proposedStart, created)` within `[startInstant, endExclusiveInstant)`.
- **Counts:**
  - `acceptedCount`: commitments in range excluding `Proposed` and `Declined`.
  - `completedCount`, `cancelledCount`, `supersededCount`, `deferredCount`: finalized outcomes.
  - `outstandingCount`: `Accepted` or `InProgress` commitments (open; never classified as failed).
  - `overdueCount`: `outstanding` commitments where `isOverdue(evaluatedAt)` is true.
- **Rates and denominators:**
  - **Completion rate:** `completedCount / (completedCount + cancelledCount + supersededCount + deferredCount)`. Open commitments are excluded from the denominator. When the denominator is 0, the rate reports `ZeroObservations` / insufficient evidence.
  - **On-time completion rate:** `onTimeCompletedCount / completedWithTargetCount`, where `completed <= targetCompletion`.
- **Start delay:** Earliest recorded activity for the commitment's `taskId` within `[acceptedStart - 15 min, completed ?: elapsedEnd]`, reported as sample count, average minutes and max minutes.
- **Planned vs actual duration:** Completed commitments with `expectedDurationMinutes` and overlap-free recorded activity time for `taskId` within `[acceptedStart ?: accepted ?: created, completed]`. Preserves `uncertainSampleCount`.

### 2. Progress reporting analytics

- **Data source:** `progress_checkpoints` and `progress_reports`.
- **Date attribution:** Checkpoints by `scheduled`; reports by `timestamp`.
- **Classification (`checkpoint.derivedStatus(evaluatedAt)`):**
  - `respondedCount`: `Responded` checkpoints, split into `onTimeResponsesCount` (`responseTime <= scheduled + responseWindowMinutes`) and `lateResponsesCount`.
  - `missedCount`: `Missed` checkpoints only (distinct from `Cancelled` and `openOrNotYetDueCount`).
- **Reporting compliance denominator:** `respondedCount / (respondedCount + missedCount)`. Cancelled and not-yet-due checkpoints are excluded. Missing reports are never interpreted as deliberate avoidance.
- **Response delay:** `max(0, Duration.between(scheduled, responseTime).toMinutes())` across responded checkpoints.
- **Obstacles:** Counts of non-null `ProgressReport.obstacle` values in range. Hidden in simplified privacy mode (both visually and in accessibility semantics).

### 3. Supervision analytics

- **Data source:** `interventions`, `intervention_restrictions` and `reminder_delivery`.
- **Date attribution:** Interventions by `created`; retained notification counts by `recordedAt` / `posted`.
- **Separation:** All outcomes are computed separately for `all`, `unsolicited` (`trigger != ExplicitRequest`) and `ownerRequested` (`trigger == ExplicitRequest`).
- **Proposal acceptance rate denominator:** `acceptedAssignments / finalizedAssignments` (accepted, declined, dismissed, expired, superseded, resolved). Open proposals (`Proposed`, `Presented`, `Snoozed`) are excluded.
- **Snoozed count:** Reflects currently snoozed rows or rows retaining a `snoozedUntil` timestamp; unavailable historical snooze events are never reconstructed.
- **Known limitations:**
  - `retainedSupervisionNotificationCount` reads rolling `supervision:notified:*` markers, which are pruned 2 hours after resolution; it is explicitly labeled as a rolling count, not a complete historical delivery ledger.
  - Deleting terminal intervention history removes historical rows while retaining decline keys in `intervention_restrictions`. When `retainedDeclineRestrictionCount > 0` and no declined rows appear in the range, `historyMayBeIncomplete` warns the owner so deleted history is not misread as zero declines.

### 4. Planning and execution analysis

- **Data source:** `plan_revisions`, `activities`, and `tasks`.
- **Date attribution:** Plan revisions by `LocalDate.parse(date)` in `[startDate, endDate]`; activities clipped to `[startInstant, elapsedEndInstant]`; completed tasks by `completedAt`.
- **Original vs revised plans:** For each day with an `Accepted` revision, `originalPlannedMinutes` uses the earliest `Accepted`/`Superseded` revision's `BlockKind.Work` minutes and `latestAcceptedPlannedMinutes` uses the latest `Accepted` revision.
- **Overlap-free recorded time & timing confidence:** Uses the same deterministic earliest-start, ID-tie-broken overlap-free sweep as `ActivityRecord.allocationBetween`, preventing double-counting of overlapping records while breaking totals down into `Measured`, `Estimated` and `Uncertain` minutes.
- **Unrecorded elapsed time:** Neutral difference between elapsed period duration and overlap-free recorded time; never labeled as wasted time or inactivity.
- **Activity duration deviations:** `actualMinutes - plannedMinutes` across completed activities with `plannedMinutes`, preserving `uncertainCount`.
- **Task completions:** Completed tasks in range split into on-time (`completedAt <= deadline`), late (`completedAt > deadline`) and no-deadline counts.

## Visual verification

Synthetic emulator captures (API 31 AOSP):

- [Empty / insufficient-data state](screenshots/007e-empty.png)
- [Compact populated layout](screenshots/007e-compact-populated.png)
- [Expanded populated layout](screenshots/007e-expanded-populated.png)

## Order 007F qualification corrections

- **Complete history-deletion detection:** `InterventionRepository.deleteResolved()` now records a privacy-preserving deletion timestamp (`supervision:history-deleted`) in `intervention_restrictions` whenever `deleted > 0`. `historyMayBeIncomplete` warns when either a deletion occurred at or after `range.startInstant` (even when no declined interventions existed) or retained decline restrictions lack matching history rows.
- **No duplicate activity attribution across commitments:** Completed commitments referencing the same `taskId` now advance a per-task overlap-free cursor (`usedUntilByTask`) sorted by `(start, end, id)`, preventing an activity spanning overlapping commitment windows from being attributed twice. Planned-vs-actual duration is explicitly labeled as inferred from matching task activities, not confirmed commitment execution.
- **Explicit non-failure, partial-period and historical-state caveats:** The UI explicitly states that non-completed outcomes (cancelled, deferred, superseded) are not necessarily failures, labels future and in-progress periods as partial comparisons with unequal elapsed coverage, and clarifies that outcomes reflect current recorded status for items attributed to the period rather than reconstructed historical snapshots.

## Order 007F-R Phase Q updates

- **Accountability history-deletion completeness:** `AccountabilityRepository.deleteHistory()` now records a minimal `accountability:history-deleted` timestamp in `intervention_restrictions` inside the same Room transaction only when `removed > 0` (retaining Room schema 8, storing zero deleted personal content, and leaving the timestamp unchanged on empty or repeated deletes). Both `CommitmentAnalytics.historyMayBeIncomplete` and `ProgressReportingAnalytics.historyMayBeIncomplete` warn in the UI when deletion occurred at or after `range.startInstant`.
- **Refined per-task activity attribution cursor:** `usedUntilByTask` now advances to the actual last allocated activity end (`lastAllocatedEnd <= to`) rather than `commitment.to`, preventing double-counting on nested/overlapping commitment windows without starving a subsequent commitment's distinct activity.
- **Retained metadata & owner-control limitation:** Persistent decline keys (`[0-9a-f]{64}`), history-deletion markers (`supervision:history-deleted`, `accountability:history-deleted`), and rolling 2-hour notification markers (`supervision:notified:*`, `supervision:dismissed:*`) remain isolated in `intervention_restrictions`. No user-facing reset interface for persistent decline restrictions or deletion markers is implemented yet; this remains a documented owner-control limitation.
