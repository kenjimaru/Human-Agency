# Action, Maintenance & Recovery Contract (Order 008D)

**Contract Version:** `ACTION_MAINTENANCE_CONTRACT_VERSION = 1`  
**Schema Baseline:** Room schema 9 (`identityHash = 38108991d6580594a7087cee8bb62a93`, unchanged; zero schema-10 changes in Order 008D)  
**Governing Direction:** Directive 002 — Human Agency (HA-01–HA-10)

---

## 1. D1 — Concrete Action and Observable Outcome

Implemented in `domain/ActionMaintenanceRecovery.kt` (`ExecutionReview`, `OutcomeEvidence`, `deriveExecutionReview`) and surfaced inside the collapsible `"Action, maintenance & recovery"` panel in `ui/DecisionSupportScreen.kt`.

- **Entity separation (no duplicate counting, no conflation):**
  - **Daily Mission** (`daily_missions`), **Owner-endorsed Commitment / Plan** (`commitments` / `plan_revisions`), **Task** (`tasks`), and **Recorded Activity / Timer** (`activities`) are displayed independently.
  - Overlap-free recorded session duration is explicitly labeled as **effort, not completion**.
  - **Observable outcome evidence** (`OutcomeEvidence`) is strictly restricted to:
    1. `OwnerDeclaredTaskCompleted` (owner set `TaskStatus.Completed`),
    2. `OwnerReportedProgress` (explicit `ProgressReport` linked to a commitment),
    3. `OwnerDeclaredCommitmentCompleted` (owner set linked commitment to `CommitmentStatus.Completed`; a `DailyMission` criterion is **never** assumed satisfied from a linked task's completion or recorded activity duration),
    4. `NoRecordedOutcome` (neutral default when no explicit owner outcome exists).
- **Transient drafts:** Because schema 9 `tasks` has no dedicated `nextAction` or `completionCriterion` columns (only free-text `description`), the execution review labels `description` honestly as task notes and offers clearly labeled **session-only drafts** (`"Smallest next action (session-only draft)"`, `"Completion criterion (session-only draft)"`) that perform zero database writes.
- **Zero added friction:** Normal task creation, editing, activity start/stop, and manual logging require **0 additional taps or fields**.

---

## 2. D2 — Maintenance and Recurrence (Honest PARTIAL Disposition)

Implemented read-only in `domain/ActionMaintenanceRecovery.kt` (`MaintenanceOverview`, `MaintenanceItem`, `MaintenanceState`, `canonicalOccurrenceKey`, `deriveMaintenanceOverview`).

- **Existing schema-9 capability:** `TaskPlanning.recurrenceDays: Int?` (`1..3650`, stored in `task_planning` JSON) exists and is editable in Daily Plan metadata, but is used solely as a neglect divisor in planner ranking. Schema 9 has **no** durable recurrence rule or per-occurrence table.
- **Honest read-only projection:** Tasks with `recurrenceDays != null` are projected by stable `task.id` (never by title) into neutral states: `ReviewDue` ("Ready for review without stacked missed debt"), `UnknownCadenceAnchor` ("Last occurrence unknown — not classified as missed debt"), `UpToDate`, `Deferred`, or `CompletedOnce`.
- **Canonical occurrence key:** `canonicalOccurrenceKey(ruleId, scheduledDate, zoneId)` (`"$ruleId|$scheduledDate|$zoneId"`) demonstrates DST-safe local-day occurrence identity without creating fake rows or abusing task descriptions/notes/preferences.
- **Disposition:** **PARTIAL** — durable per-occurrence history, skip/defer per occurrence, and automatic rule-based regeneration without artificial overdue debt require an owner-approved schema-10 migration (§5 below).

---

## 3. D3 — Recovery, Recreation and Optional Functional Context

Implemented in `domain/ActionMaintenanceRecovery.kt` (`FunctionalCategory`, `FunctionalIntent`, `TimerResumptionState`, `assessTimerResumption`, `projectLegacyActivityContext`, `deriveRecoveryAndRecreationSummary`).

- **Recovery & intentional recreation:** Protected `BlockKind.Recovery` commitments and `PlanningSettings.recreationMinutes` vs recorded `"Entertainment and recreation"` minutes are surfaced neutrally without guilt, pressure, or automatic task resumption. Existing `"Review recovery options"` (`RecoveryReason.NeedRecovery`) remains one tap away.
- **Timer resumption & uncertainty:** `assessTimerResumption(active, reading)` distinguishes `MeasurableOnCurrentBoot` (same boot + monotonic `elapsedRealtime`) from `UncertainAfterRestartOrReboot` (changed/missing boot or anchor — discloses wall-clock delta without inventing missing time).
- **Optional functional context (9 categories × 4 intents):**
  - Categories: `Development`, `Execution`, `Maintenance`, `Connection`, `Recovery`, `Recreation`, `Exploration`, `Displacement`, `Unknown`.
  - Intents: `Deliberate`, `Habitual`, `Unplanned`, `Unknown` (`Unplanned` is never equated with `Displacement`).
  - **Legacy honesty:** `projectLegacyActivityContext` maps all existing schema-9 activities strictly to `FunctionalCategory.Unknown` / `FunctionalIntent.Unknown` — never inferred from title, legacy category, app name, or duration. The UI provides a clearly labeled **preview-only** selector (zero DB writes) pending schema-10 approval.

---

## 4. Owner Walkthrough & Friction Ledger

1. **Normal task/timer path:** Start/stop timer or complete a task from Dashboard / Tasks / Activities — **0 extra taps, 0 mandatory fields**.
2. **Optional execution, maintenance & recovery review:** Open Command Center → `"Decision options"` → expand `"Action, maintenance & recovery"` (collapsed by default):
   - Review recorded effort vs explicit outcome evidence; optionally jot a session-only next action or completion criterion without creating commitments.
   - Review `recurrenceDays` maintenance responsibilities without stacked overdue debt.
   - Check protected recovery blocks, intentional recreation budget, live timer resumption confidence, or tap `"Review recovery options"`.
   - Toggle Privacy Mode in Settings (`"Simplify task titles and sensitive details"`) — all private task titles, notes, criteria, and report notes are redacted in both visual text and Compose semantics.

---

## 5. Bounded Schema-10 Persistence Proposal (For Future Owner Approval Only — NOT Implemented in 008D)

To upgrade D1 drafts, D2 recurrence/occurrences, and D3 functional context from `PARTIAL` / transient preview to durable storage in a future authorized order:

1. **`task_execution_specs` (or nullable columns on `tasks`):** `taskId` (PK/FK), `nextAction TEXT NULL`, `completionCriterion TEXT NULL`, `updatedAt INTEGER NOT NULL`.
2. **`recurrence_rules` & `recurrence_occurrences`:**
   - `recurrence_rules`: `id TEXT PK`, `taskId TEXT NULL`, `label TEXT NOT NULL`, `intervalDays INTEGER NOT NULL`, `zoneId TEXT NOT NULL`, `status TEXT NOT NULL` (`Active`/`Paused`/`Archived`), `revision INTEGER NOT NULL`, `createdAt INTEGER`, `updatedAt INTEGER`.
   - `recurrence_occurrences`: `id TEXT PK`, `ruleId TEXT NOT NULL`, `scheduledLocalDate TEXT NOT NULL`, `zoneId TEXT NOT NULL`, `status TEXT NOT NULL` (`Open`/`Completed`/`Skipped`/`Deferred`/`Unknown`), `resolvedAt INTEGER NULL`, `revision INTEGER NOT NULL`; `UNIQUE(ruleId, scheduledLocalDate)` enforcing idempotency across reopen/restart/DST.
3. **`activity_functional_context` (optional 1:1 with `activities.id`):** `activityId TEXT PK`, `functionalCategory TEXT NOT NULL DEFAULT 'Unknown'`, `functionalIntent TEXT NOT NULL DEFAULT 'Unknown'`, `updatedAt INTEGER NOT NULL` (legacy rows absent → `Unknown`).
4. **Migration, deletion, export & privacy:** Additive `AutoMigration(from = 9, to = 10)` (zero destructive fallback), automatically covered by existing `database` / `device_database` backup exclusions in `data_extraction_rules.xml`, owner-triggered delete/archive without rewriting historical fulfillment, and included in any future owner-approved local JSON/Markdown export (currently absent — see FR-10/CM07).
