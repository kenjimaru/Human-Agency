# Agency Feedback & After-Action Review Contract (Order 008E)

**Feedback Engine Version:** `AGENCY_FEEDBACK_VERSION = 1`  
**Legacy Analytics Baseline:** CP-007F-R `AccountabilityAnalytics` (100% preserved, never recalculated under new definitions)  
**Schema Baseline:** Room schema 10 (`identityHash = 148aa18229474049dc51bab6e328529e`, unchanged; zero schema-11 changes)  
**Governing Direction:** Directive 002 — Human Agency (HA-03, HA-05, HA-06, HA-07, HA-09, HA-10)

---

## 1. Core Epistemic & Identity Invariants

1. **No universal productivity score or psychological inference:** Feedback reports what changed, which intentions were realized, what remained uncertain, and what the owner may choose differently — never motivation scores, personality labels, or causal claims.
2. **Strict entity separation (no cross-domain summing):**
   - `TaskStatus.Completed` (`tasks`), `DailyMissionStatus` (`daily_missions`), `CommitmentStatus.Completed` (`commitments`), `OccurrenceStatus.Completed` (`recurrence_occurrences`), explicit `ProgressReport` (`progress_reports`), and overlap-free `ActivityRecord` duration (`activities`) are distinct facts.
   - A task, commitment, mission, occurrence, and activity linked to the same work are **never** summed into a single inflated milestone total. `crossDomainMilestoneTotalAvailable = false` explicitly signals domain-separated reporting.
3. **Zero denominator ≠ 0%:** Whenever an eligible denominator is `0`, rates and medians return `null` (`InsufficientEvidence`) rather than `0%` or `0 min`.
4. **Deleted & partial history honesty:**
   - `supervision:history-deleted` and `accountability:history-deleted` markers flag incomplete historical coverage without fabricating deleted records.
   - Period intervals use half-open `[start, end)` clipped to `asOf = min(now, end)`. Future timestamps (`> asOf`) are excluded. Partial days/weeks are explicitly labeled and marked `isComparableToFullPeriod = false`.
   - Local calendar day boundaries use `ZoneId` rules (handling 23-hour spring-forward and 25-hour fall-back DST days accurately); missions preserve their originating `zoneId`.
5. **No title joins:** Cross-entity linking uses stable IDs (`taskId`, `commitmentId`, `ruleId`, `activityId`) exclusively. Multiple commitments referencing the same `taskId` are flagged ambiguous rather than guessed.

---

## 2. Versioned Metric Dictionary (`AGENCY_FEEDBACK_VERSION = 1`)

| Metric | Source Tables / Symbols | Numerator / Denominator / Units | Attribution & Exclusions | Uncertainty & Coverage |
|---|---|---|---|---|
| **Initiation timing (`InitiationSummary`)** | `commitments` (`acceptedStart` / `proposedStart`) + `activities` (`start`, `taskId`, `confidence`) via `BehavioralObservation` | Valid linked pairs (signed `actualStart - intendedStart` in minutes); median over valid pairs (`Long?`, null when 0 pairs); early starts retained (`< 0`). | Attributed by commitment planned start in `[start, asOf)`. Ambiguous multi-commitment same-task pairs excluded from median and counted in `ambiguousCount`. | `Measured` / `Estimated` / `Uncertain` counts kept separate. Missing activity ≠ avoidance. |
| **Domain fulfillment (`DomainFulfillmentSummary`)** | `daily_missions`, `commitments`, `recurrence_occurrences`, `tasks` | Separate counts per domain: missions (`selected`/`deferred`/`cleared`), commitments (`completed`/`open`/`deferred`/`cancelled`/`superseded`), occurrences (`completed`/`skipped`/`deferred`/`open`/`unknown`, keyed by `ruleId\|scheduledLocalDate`), tasks (`completedInPeriod`/`open`). | Missions by `localDate`; occurrences by `scheduledLocalDate`; commitments by `accepted`/`created` in range; tasks by `completedAt` in `[start, asOf)`. | Legacy `AccountabilityAnalytics` completion & checkpoint response rates remain untouched. No historical overdue snapshot reconstructed from current state. |
| **Meaningful outcome evidence (`OutcomeSummary`)** | `recurrence_occurrences` (`Completed` + non-blank `outcomeNote`), `commitments` (`Completed` + non-blank `successCriteria` + explicit `ProgressReport`), `tasks`, `activities` | Unique affirmative outcomes with criterion (per domain, deduplicated by stable ID); recorded completions without explicit criterion; duration-only tasks/missions without outcome evidence. | Resolved/completed within `[start, asOf)`. | `crossDomainMilestoneTotalAvailable = false`. Maintenance `completedOnOrBeforeScheduledDate` records timing only — never claims "problem prevented". |
| **Cue provenance (`CueProvenanceSummary`)** | Schema 10 has no affirmative owner cue-origin column | `measurableInSchema10 = false`; all initiations counted as `unknownCount`. | Silence / absence of notification is strictly `Unknown` — never inferred as self-initiation or from pruned 2h notification metadata. | Explicit `"Not measurable in schema 10"` disclosure. |
| **Recovery, recreation & functional context (`FunctionalContextSummary`)** | `activities` + `activity_functional_context` + `planning_settings` (`BlockKind.Recovery`, `recreationMinutes`) | Overlap-free minutes per `FunctionalCategory` (9 values) and per `FunctionalIntent` (4 values) + `classifiedActivityCount` / `unknownActivityCount` + `protectedRecoveryBlockCount`. | Clipped to `[start, asOf)` using existing overlap-free `allocationBetween`. | Activities without an `activity_functional_context` row map strictly to `Unknown`. `Unplanned` ≠ `Displacement`. Recorded minutes do not claim health/sleep/meaning. |
| **Subjective experience** | None persisted in schema 10 | Not persisted; optional session-only reflection drafts in `AfterActionReviewScreen` only. | Zero DB writes on review, skip, close, or draft typing. | No forced rating, no imputation, no composite Agency Index. |

---

## 3. Durable Reflection / Outcome Storage Decision (Zero Schema 11 in 008E)

Schema 10 already supports durable `recurrence_occurrences.outcomeNote` and `progress_reports.note` for their specific domains, but has **no** general durable daily/weekly reflection table. Per Order 008E §1, we do **not** hijack `progress_reports`, task notes, or preferences as a shadow reflection store. Optional reflection questions in `AfterActionReviewScreen` remain honestly labeled **session-only drafts**. If durable reflection/outcome journaling is desired in a future authorized order, a minimal additive Schema-11 proposal would add `review_reflections(id TEXT PK, periodKind TEXT, startLocalDate TEXT, endLocalDate TEXT, zoneId TEXT, answersJson TEXT, revision INT, createdAt LONG, updatedAt LONG)` with explicit owner save/delete, backup exclusion, and FR-10 export coverage.

---

## 4. Owner Walkthrough & Friction Ledger

- **Normal task / timer / logging path:** **0 extra taps, 0 mandatory fields.**
- **Optional after-action review path:** Settings → `"Accountability analytics"` → `"After-action review"` (1 discoverable entry inside existing analytics navigation; zero new panels on Command Center).
  - Switch between **Daily** (today or yesterday) and **Weekly** (last 7 local days).
  - Inspect coverage notices, mission & outcome evidence, initiation timing, maintenance/commitments, and functional context.
  - Optionally type transient reflection answers (never written to DB), tap `"Skip review"` or `"Close"` (zero DB writes), or explicitly navigate to `"Adjust daily plan"`, `"Review decision options & mission"`, or `"Adjust accountability policy"` (each preserving original validation, stale-revision checks, and active timers).
- **Privacy Mode (`simplifyPrivacy = true`):** Redacts mission intentions, task titles, outcome notes, and reflection inputs across both visual text and Compose semantics.
