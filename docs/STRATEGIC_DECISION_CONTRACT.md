# Strategic Decision Support & Daily Mission Contract (Order 008C)

**Baseline:** CP-008B (`f46dcf5a674a166bcaaf12e19e92b5f31b314aec`) + Order 008C Work Package C0  
**Date:** 2026-12-14  
**Projection Version:** `DECISION_SUPPORT_VERSION = 1` (reusing `PLANNER_VERSION = 2` weights & tie-breaks)  
**Room Schema:** 8 (unchanged; zero migration authorized in 008C)

---

## 1. Semantic Concept Mapping to Existing Schema-8 State

| Concept | Actual Source / Behavior in CP-008C (Schema 8) | Authority & Persistence Boundary |
| --- | --- | --- |
| **Objective** | Optional `tasks.goalId` (nullable text) or explicit owner-entered session-only mission note. Never inferred from task title or activity category. | No `Goal` table in schema 8; `goalId` is displayed when explicitly present. |
| **Daily mission** | **Persisted path:** An explicitly accepted `OperationalCommitment` (`commitments`, `status in {Accepted, InProgress}`) or accepted `PlanRevision` (`plan_revisions`, `state = "Accepted"`) for the local date/zone persists across restart with revision and authority tracking. **Independent mission label without a commitment:** session-only draft (`rememberSaveable`), explicitly labeled `"Session draft — not persisted"` (see §4 proposed schema-9 amendment; **C01 is explicitly marked PARTIAL** pending separate persistence approval). | Never repurposes task notes, settings, restriction keys, or auto-creates commitments just to store a label. |
| **Candidate** | Pure read-only `DecisionCandidate` derived by `deriveStrategicDecisionSupport(...)` (`domain/StrategicDecisionSupport.kt`) with `taskId`, `title`, `reason`, `estimatedMinutes`, `deadline`, `constraints`, `smallestStep` (from explicit `task.details.description`), and `score`. | Zero database writes on view; distinct from `ConditionalCandidate` (missing estimate/unknown fit) and `ExcludedCandidate` (blocked/infeasible). |
| **Acceptance** | Owner explicitly chooses a candidate for consideration, then separately confirms via existing `AccountabilityViewModel.propose` / `AccountabilityCommand.Accept` (revalidated inside Room transaction) or manual `ActivityViewModel.start`. | Stale revision, deleted task, or protected-time conflict yields recoverable rejection—never silent substitution or duplicate acceptance. |
| **Outcome** | Existing explicit `CommitmentStatus` / `TaskStatus.Completed` / `BehavioralObservation` provenance. | Never equated with elapsed timer duration or inferred from missing reports. |

---

## 2. Deterministic Ranking Rules (`DECISION_SUPPORT_VERSION = 1`) & Greedy Counterexample

1. **Protected time & availability first:** Uses `DailyPlanner.protected(date, zone, settings)` (sleep, fixed commitments, meals, recovery) plus `DailyPlanner.requiredBreak(...)` subtracted from `[max(now, workStart), workEnd)`. Protected recovery is **never** counted as available working time.
2. **Strict feasibility filtering (no unknown-fit inflation):**
   - Excludes `Completed`, `Cancelled`, `Deferred` tasks, tasks with unresolved prerequisites (`unresolvedPrerequisites`), tasks exceeding explicitly reported `settings.energy` (`effort > energy`), and tasks whose `remainingMinutes` cannot fit in `availableMinutes` or whose deadline is already past/impossible in the remaining window — recording each in `excludedTasks` with an explicit reason.
   - Tasks with missing `estimatedMinutes` (and no `TaskPlanning.remaining`) or `availableMinutes == 0` while unestimated are placed in `conditionalOptions` (clarification/manual planning only), **never** in feasible `options`.
   - Missing `settings.energy` remains `null` (`"Unknown (not reported)"`), never treated as low capacity.
3. **Versioned scoring & tie-breaks:** Reuses `PLANNER_VERSION = 2` 7-factor weighted score (`importance 30`, `deadline 35`, `consequence 10`, `neglect 5`, `progress 5`, `fit 10`, `dependency 5`) and deterministic tie-break order: **`score DESC -> deadline ASC (nulls last) -> createdAt ASC -> id ASC`**. Returns **0 to 3** distinct feasible `options`.
4. **Greedy planner counterexample (C07 — documented limitation, no global optimization claim):**
   - *Scenario:* 60 minutes remain in the work window (`10:00–11:00`). Task A (`importance = 10`, `estimate = 45 min`, `deadline = 18:00`) scores slightly higher than Task B (`importance = 5`, `estimate = 20 min`, `deadline = 10:30`).
   - *Greedy outcome:* `DailyPlanner` places Task A first (`10:00–10:45`), causing Task B to miss its `10:30` deadline even though executing B (`10:00–10:20`) then A (`10:20–11:00`) would have satisfied B's deadline.
   - *008C treatment:* `deriveStrategicDecisionSupport` surfaces **both** Task A and Task B among the 0–3 options with their deadlines and estimates, AND sets `competingDeadlineWarning` whenever feasible tasks with deadlines have combined duration exceeding available time before the latest deadline — explicitly stating that ordering is heuristic, not globally optimal, so the owner can choose B first!

---

## 3. Minimal Owner Walkthrough & Interaction Count

- **Normal task/timer/planning workflow:** **0** additional required interactions.
- **Strategic Decision Support workflow (2 taps to inspect, explicit confirmation to commit):**
  1. From **Command Center** or **Daily Plan**, tap **Decision options** (`planning.route.value = "decision-support"`).
  2. Review current situation (active timer + owner-endorsed commitment/plan shown concurrently, available minutes, reported capacity or `"Unknown"`), 0–3 feasible options with rationale/estimates/constraints, any competing-deadline warning, conditional clarification items, and excluded-task explanations.
  3. Optionally tap **Select for review** on a candidate (session-only selection — **zero DB writes**), then either:
     - Tap **Propose commitment** (opens existing transactional Accountability proposal/acceptance flow — explicit acceptance still required),
     - Tap **Start activity** (manual timer start via existing `ActivityViewModel`),
     - Tap **Defer / clear choice**, or **Back** to exit with zero changes.

---

## 4. Proposed Additive Schema-9 Amendment for Independent Daily Mission (For Separate Approval)

Because Room schema 8 has no dedicated `daily_missions` or `strategic_objectives` table (C01 partial), the smallest proposed additive schema-9 design for future owner approval is:
- `strategic_objectives`: `id (UUID PK)`, `label (TEXT)`, `rationale (TEXT?)`, `status (Active|Deferred|Completed|Archived)`, `reviewDate (TEXT?)`, `createdAt (INTEGER)`, `updatedAt (INTEGER)`.
- `daily_missions`: `id (UUID PK)`, `localDate (TEXT)`, `zoneId (TEXT)`, `revision (INTEGER)`, `taskId (TEXT?)`, `objectiveId (TEXT?)`, `missionText (TEXT)`, `completionCriterion (TEXT?)`, `status (Active|Deferred|Completed|Superseded)`, `createdAt (INTEGER)`, `updatedAt (INTEGER)`.
- **Privacy / deletion / export / migration contract:** Excluded from `<cloud-backup>` and `<device-transfer>` via `database` domain; explicit owner delete + JSON/Markdown export; additive `8 -> 9` migration tested against populated schema-8 fixtures preserving all existing tasks, active timers, plans, commitments, and restrictions.


---

## 5. Order 008C.1 — Implemented Additive Room Schema 9 Contract

Authorized by owner via Development Order 008C.1 (amending C09 strictly for this additive `8 → 9` migration; schemas `1..8.json` unchanged, zero `fallbackToDestructiveMigration`).

### 5.1 Tables, Indexes & Constraints (`data/StrategicMissionStorage.kt`, `TaskDatabase` v9)
- **`strategic_objectives`** (`Index("status")`): `id (TEXT PK)`, `label (TEXT NOT NULL)`, `rationale (TEXT)`, `status (TEXT NOT NULL: Active|Deferred|Completed|Archived)`, `revision (INTEGER NOT NULL)`, `createdAt (INTEGER NOT NULL)`, `updatedAt (INTEGER NOT NULL)`.
- **`daily_missions`** (`UNIQUE Index("localDate")`, `Index("objectiveId")`, `Index("taskId")`): `id (TEXT PK)`, `localDate (TEXT NOT NULL, ISO YYYY-MM-DD)`, `zoneId (TEXT NOT NULL, originating IANA zone)`, `intention (TEXT NOT NULL)`, `completionCriterion (TEXT)`, `objectiveId (TEXT)`, `taskId (TEXT)`, `status (TEXT NOT NULL: Selected|Deferred|Cleared)`, `revision (INTEGER NOT NULL)`, `createdAt (INTEGER NOT NULL)`, `updatedAt (INTEGER NOT NULL)`.

### 5.2 Day Identity, Revision, Link & Deletion Semantics
- **Day identity:** One primary mission row per `localDate` (`UNIQUE` SQLite index) storing originating `zoneId`. Opening tomorrow, crossing midnight, DST transitions, or changing time zones never auto-creates, accepts, completes, or carries forward a mission. Yesterday's mission is visible for explicit review without mandatory carryover.
- **Compare-and-set revision safety:** `StrategicMissionRepository` validates `expectedRevision` inside `database.withTransaction`, throwing `StaleMissionRevisionException` on stale writes. Re-saving an identical mission without `expectedRevision` is idempotent (no duplicate row).
- **Link integrity & zero private-text leakage:** `daily_missions` stores only stable `objectiveId` / `taskId` (never copied objective text). Deleting an objective or task never cascades to unrelated records; `resolveMissionLinks` marks missing/archived/completed links as unavailable/outdated so the owner can review or explicitly detach them.
- **Retention, deletion & backup:** Owners can edit, defer, clear, archive, or delete individual objectives and missions (and delete all mission history). Both new tables live in `supervisor-tasks.db` and are automatically excluded from `<cloud-backup>` and `<device-transfer>` via `domain="database"` and `domain="device_database"` in `res/xml/data_extraction_rules.xml`. Downgrading a migrated schema-9 database to an older schema-8 APK is unsupported.

### 5.3 Bounded C0 Evidence Clarification (§6)
- **Live suspension beyond 60s TTL:** `SupervisionCoordinator.deliverEligible()` checks `holdsNotificationClaim(id, claimToken)` immediately before `delivery.post(...)` (outside SQLite transactions), and `completeNotificationDelivery(id, claimToken, now)` fences DB finalization on `currentClaim == claimToken && notified == null`. If a live thread suspends *after* `holdsNotificationClaim` and *before* `delivery.post` for `> 60s`, a second claimant could also call `delivery.post`, though only the current claim holder can finalize `supervision:notified:<id>`. Thus the 60s TTL is a bounded lease, not an indefinite cross-suspension live mutex (no exactly-once OS claim).
- **Non-self-blocking shared reservations:** `SupervisionCoordinator` checks `withinFrequencyLimits` (which includes `activeClaimTimes`) **before** calling `tryClaimNotificationDelivery` inside `NotificationDeliveryLock.mutex`, so it never self-blocks; `ReminderCoordinator.deliver` sees active unexpired claims in `activeClaimTimes` and respects the shared hourly/60s cap (verified by `n02_*`).
- **Exception / cancellation / restart semantics:** Non-cancellation `Exception` releases the claim (accurate for pre-post `SecurityException`, but generic runtime exceptions cannot prove pre-post status); `CancellationException` and abrupt process death leave the claim until 60s TTL expiry or `delivery.isActive(tag)` reconciliation.

---

## 6. Order 008D Entry Gate (D0) — Original CM01–CM10 Reconciliation & Exact C0 Trace

| Original Gate | Original 008C.1 Requirement | Verified Status & Exact Evidence / Gaps |
|---|---|---|
| **CM01** | Baseline, C0/C1 preservation, source-grounded schema amendment | **PASS** — `bba34657` preserves `7a6ad3df` (C0) and `02d4eb3f` (C1); §5 documents schema 9. |
| **CM02** | Additive schema 9: populated `8→9`, earlier migration chain through 9, fresh 9 | **PASS** — `StrategicMissionRepositoryTest#migratesPopulatedVersionEightToNineAndPreservesExistingData` verifies IDs/values/timestamps/boot anchors/restrictions + `PRAGMA quick_check`/`foreign_key_check`; `PlanningRepositoryTest` (9 tests) validates `1..7→9` chain; fresh schema 9 validated across all Room repository suites. |
| **CM03** | Independent mission persists after process restart; draft produces no write | **PARTIAL (runtime gap)** — `StrategicMissionRepositoryTest` verifies `db.close()` + reopen and `DecisionSupportUiTest` verifies unsaved draft vs `"Save daily mission"`. Actual OS `am force-stop` + relaunch was not separately executed on physical hardware because live owner `app.personalsupervisor` occupies User 0 on Acer (isolated test variant required per 008D §3). |
| **CM04** | Objective lifecycle & explicit links; edit/defer/clear/archive/delete & dangling links | **PASS** — `StrategicMissionRepository` + `StrategicMissionRepositoryTest` + `StrategicMissionTest` verify create/edit/archive/defer/clear/delete, compare-and-set revisions, and dangling-link detachment with zero cascade deletions. |
| **CM05** | Day identity, midnight rollover, DST, zone changes, concurrent saves, no silent carryover | **PASS** — `UNIQUE(localDate)`, originating `zoneId`, `StrategicMissionTest#missionDayIdentityPreservesOriginatingZoneAcrossMidnightDstAndTravelWithoutCarryover` (Berlin CET→CEST spring-forward + Tokyo travel), and `StrategicMissionRepositoryTest` concurrent revision tests. |
| **CM06** | Mission != acceptance/execution/outcome; existing workflows unaffected | **PASS** — Decoupled from `SupervisionQueue`/`ReminderQueue`; `DecisionSupportUiTest` verifies zero commitment creation and active timer preservation. |
| **CM07** | Privacy, local retention/delete/export, backup coverage, accessibility semantics | **PARTIAL (export gap)** — Delete paths (`deleteObjective`, `deleteMission`, `deleteAllMissions`), `database`/`device_database` backup exclusions, and visual/Compose privacy redaction are verified. **Readable local user-data export (`02` FR-10) is absent in the application** and remains an explicit deferred gap (not marked passed by assumption). |
| **CM08** | Exact C0 lock/transaction/lease trace (expired claimant, self-reservation, last slot, ambiguous failure) | **PASS (with bounded OS uncertainty)** — Exact trace below. |
| **CM09** | JVM, lint, APK builds, unchanged identity/deps/permissions, schema-9 delta | **PASS** — 132 JVM (008C.1) → 136 JVM (008D), 0 lint errors, 5 unchanged manifest permissions, `9.json` exported (`1..8.json` unchanged). |
| **CM10** | C01 closed, C09 amended, docs and clean candidate commit recorded | **PASS** — Recorded at `bba34657`. |

### Exact C0 Lock / Transaction / Lease Trace (CM08)
1. **Lock order:** `SupervisionCoordinator.lock` → `NotificationDeliveryLock.mutex` → `db.withTransaction`; `ReminderCoordinator.lock` → `NotificationDeliveryLock.mutex` → `db.withTransaction`.
2. **Release before supervisory IPC:** `SupervisionCoordinator.deliverEligible` (`SupervisionCoordinator.kt:197-219`) releases `NotificationDeliveryLock.mutex` after `tryClaimNotificationDelivery` and calls `delivery.post(...)` outside both the mutex and DB transaction.
3. **Live expired claimant beyond 60s TTL:** If Thread A acquires `T1`, passes `holdsNotificationClaim(id, T1)`, and stalls >60s before `delivery.post(...)`, Thread B may acquire `T2 > T1` and also call `delivery.post(...)`. `completeNotificationDelivery(id, T1, now)` is fenced (`currentClaim == T1 && notified == null`) so DB state stays consistent, but **duplicate OS `notify(...)` remains theoretically possible** under >60s suspension (source-supported OS uncertainty; no exactly-once OS claim).
4. **Self-reservation & last shared budget slot:** `withinFrequencyLimits` runs *before* `tryClaimNotificationDelivery` inside `NotificationDeliveryLock.mutex`, so the current attempt never blocks itself on the last hourly slot. `ReminderCoordinator.deliver` reads `activeClaimTimes(now - 60_000L)` inside the same mutex, preventing both paths from concurrently exceeding the shared hourly/spacing cap; `completeNotificationDelivery` atomically swaps `supervision:claiming:<id>` → `supervision:notified:<id>` with zero double-counting.
5. **Same-millisecond anti-ABA & ambiguous exceptions:** `supervisionLastClaimTokens` enforces strictly increasing per-ID tokens (`max(nowMillis, prev + 1)`). `catch (_: Exception)` releases the matching claim; if an OS exception occurred post-enqueue, `delivery.isActive(tag)` reconciles active notifications on retry (unless already dismissed by the owner). `CancellationException` rethrows without releasing the claim, bounded by the 60s TTL.
