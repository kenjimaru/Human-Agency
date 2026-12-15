# Action, Maintenance & Recovery Contract (Orders 008D & 008D.1)

**Contract Version:** `ACTION_MAINTENANCE_CONTRACT_VERSION = 2`  
**Schema Baseline:** Room schema **10** (`identityHash = 148aa18229474049dc51bab6e328529e`, 20 entities; additive `AutoMigration(from = 9, to = 10)`; `1.json`–`9.json` unchanged)  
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

## 5. Implemented Room Schema-10 Operational Model & FR-10 Local Export (Order 008D.1)

Authorized additive `AutoMigration(from = 9, to = 10)` (`data/OperationalStorage.kt`, `data/TaskDatabase.kt`, exported `app/schemas/.../10.json`) implements the four bounded tables with zero destructive fallback and zero new permissions/workers/notifications:

1. **`task_execution_specs`:** `taskId TEXT PK`, `nextAction TEXT NULL`, `completionCriterion TEXT NULL`, `revision INTEGER`, `createdAt INTEGER`, `updatedAt INTEGER`. Compare-and-set revision checks; deleted transactionally when the parent task is deleted in `RoomTaskRepository.delete`.
2. **`recurrence_rules`:** `id TEXT PK`, `taskId TEXT NULL` (indexed), `label TEXT`, `cadenceDays INTEGER`, `anchorDate TEXT`, `zoneId TEXT`, `status TEXT` (`Active`/`Paused`/`Archived`, indexed), `revision INTEGER`, `createdAt INTEGER`, `updatedAt INTEGER`. Existing `TaskPlanning.recurrenceDays` may be adopted into a durable rule only via explicit owner `"Adopt as durable rule"` action.
3. **`recurrence_occurrences`:** `id TEXT PK`, `ruleId TEXT` (indexed), `scheduledLocalDate TEXT`, `zoneId TEXT`, `status TEXT` (`Open`/`Completed`/`Skipped`/`Deferred`/`Unknown`, indexed), `outcomeNote TEXT NULL`, `linkedTaskId TEXT NULL`, `linkedActivityId TEXT NULL`, `resolvedAt INTEGER NULL`, `revision INTEGER`, `createdAt INTEGER`, `updatedAt INTEGER`; `UNIQUE(ruleId, scheduledLocalDate)` guarantees idempotency across reopen/restart/DST without stacked overdue backfill. Archiving a rule preserves fulfilled occurrence history.
4. **`activity_functional_context`:** `activityId TEXT PK`, `functionalCategory TEXT`, `functionalIntent TEXT`, `revision INTEGER`, `createdAt INTEGER`, `updatedAt INTEGER`. Absence means `Unknown` (all legacy activities stay `Unknown`); deleted transactionally when the parent activity is deleted or cancelled in `RoomActivityRepository`.
5. **FR-10 Local Readable Export (`data/DataExportRepository.kt`, Settings `"Export local data (JSON)"`):** Captures a single consistent Room transaction snapshot across all schema-10 user domains + preferences + `historyCoverage` deletion markers, excludes `deviceId`, transient `supervision:claiming:*` tokens, credentials, and OS diagnostics, warns explicitly before unredacted export (especially in Privacy Mode), and streams UTF-8 JSON outside the DB transaction to an owner-selected SAF document (`ActivityResultContracts.CreateDocument("application/json")`) with explicit cancel and write-failure reporting.
