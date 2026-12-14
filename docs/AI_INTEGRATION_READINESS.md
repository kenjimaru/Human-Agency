# AI integration readiness (Historical reference — deferred to Program 008H)

> **Program 008 governance status:** Preserved as a historical reference from Order 007F. Under Directive 002 — Human Agency and Development Program 008, conversational AI integration is **deferred** to conditional expansion review (Order 008H) and is not authorized for implementation in Orders 008A–008G.

This document audits the operational architecture completed through Milestone 007 (Room schema 8) and defines the authoritative interfaces, authorization boundaries, transaction guarantees, privacy classifications and remaining gaps for any future conditional conversational AI review. No AI provider, API client, language model, conversational interface, tool-calling framework or Internet permission is implemented.

## 1. Authoritative context providers

| Component | Package | Responsibility and determinism |
| --- | --- | --- |
| `SupervisionContextProvider` | `data` | Reads one Room snapshot in a transaction at an explicit `Instant` and `ZoneId`, combining eligible tasks, prerequisite graphs, accepted plan revisions and staleness, open commitments, checkpoints, latest reports, active timer monotonic timing confidence, protected periods, required breaks, policy and cooldown. |
| `DailyPlanner` | `domain` | Pure clock-injected greedy planner producing feasible work blocks, protected periods, required breaks, alternatives and uncertainty without mutating storage. |
| `AccountabilityEvaluator` | `domain` | Pure deterministic evaluator for commitment state, due checkpoints, active timers, plan staleness and protected-time boundaries. |
| `SupervisionEngine` | `domain` | Pure clock-injected decision engine mapping `SupervisionContext` + `SupervisionTrigger` to structured `InterventionDecision` and optional `InterventionProposal`. |
| `AccountabilityAnalyticsEngine` | `domain` | Pure deterministic analytics engine computing commitment, reporting, supervision, planning/execution and equivalent-period comparisons with explicit denominators and evidence states. |

**Integration rule:** Any future conversational AI assistant must treat these deterministic domain and repository components as the sole source of operational truth. A model must never invent schedule feasibility, prerequisite satisfaction, protected-period clearance or commitment state.

## 2. Read-only repository operations (safe for AI context retrieval)

| Subsystem | Read-only interface | Notes |
| --- | --- | --- |
| Tasks | `RoomTaskRepository.observeTasks()` | Returns `Task` snapshots (`id`, `details`, `status`, `deadline`, timestamps). |
| Planning | `PlanningRepository.settings`, `currentSettings()`, `metadata()`, `revisions`, `staleIds(...)`, `evaluate(...)` | Read-only planner preview does not persist revisions. |
| Activities | `RoomActivityRepository.observe()`, `observeRange(from, to)`, `categories()` | Overlap-free allocation via `allocationBetween`; preserves `Confidence`. |
| Accountability | `AccountabilityRepository.commitments`, `checkpoints`, `checkpoints(id)`, `reports(id)`, `policy`, `evaluate(...)` | Exposes authoritative commitment and checkpoint lifecycles. |
| Supervision | `InterventionRepository.supervisionContext(triggers, zone)`, `find(id)`, `unresolved()`, `observeUnresolved()`, `resolved()` | Includes authoritative snapshot and reconciliation state. |
| Analytics | `AnalyticsRepository.report(range)`, `comparison(kind, zone, customStart, customEnd)` | Runs on `Dispatchers.IO` over Room date-range queries. |

## 3. Typed write operations and authorization boundaries

All state mutations cross validated repository boundaries. Future conversational AI tool-calling must route exclusively through these typed operations and enforce explicit owner authorization before executing any state-changing command.

| Domain | Operation | Transaction boundary | Owner authorization requirement |
| --- | --- | --- | --- |
| Tasks | `RoomTaskRepository.create`, `update`, `setStatus`, `delete` | Single Room transaction per mutation | Explicit owner confirmation required for creation, status changes and deletion (deletion is permanent). |
| Planning | `PlanningRepository.save(settings)`, `save(taskId, metadata)`, `propose(...)`, `accept(id)` | Room `withTransaction` | `propose` is reversible; `accept` and settings/protected-time edits require explicit owner confirmation. |
| Activities | `RoomActivityRepository.start`, `stop`, `cancel`, `save`, `delete`, `renameCategory` | Room `withTransaction` (unique active slot) | Explicit owner confirmation required; never discard an active timer silently. |
| Accountability | `AccountabilityRepository.propose`, `accept`, `revise`, `snooze`, `dismiss`, `transition`, `report`, `savePolicy`, `deleteHistory` | Room `withTransaction` (commitment + checkpoints atomic) | Every commitment acceptance, revision, cancellation, report submission, policy edit and history deletion requires explicit owner authorization. |
| Supervision | `InterventionRepository.generateAssignment`, `evaluateProactive`, `reconcile`, `modifyAssignment`, `acceptAssignment(AcceptInterventionAssignment, zone)`, `declineAssignment`, `transition`, `setPaused`, `deleteResolved` | Room `withTransaction` (`acceptAssignment` shares transaction with `AccountabilityRepository.acceptInterventionProposal`) | Background/AI may only propose (`Proposed`); `acceptAssignment`, `modifyAssignment`, `declineAssignment`, `setPaused` and `deleteResolved` require explicit owner confirmation. |
| Notifications | `SupervisionCoordinator.evaluateAndNotify`, `ReminderCoordinator.reconcile` / `deliver` | Process `Mutex` + Room transaction; Android `NotificationManager.notify()` is a separate OS boundary | Notification consent, channels and `POST_NOTIFICATIONS` permission require explicit owner opt-in. |

## 4. Privacy-sensitive data classification

Before sending any context to an external or on-device conversational AI layer, Milestone 008 must apply explicit redaction/consent controls to the following fields:

- **High sensitivity (owner free-text / personal context):**
  - `TaskDetails.title`, `description`, `category`
  - `ActivityDetails.title`, `description`, `notes`, `evaluation`
  - `OperationalCommitment.objective`, `successCriteria`
  - `ProgressReport.note`, `obstacle`
  - Recovery workflow notes (currently not persisted)
- **Moderate sensitivity (behavioral timing & schedule):**
  - Exact timestamps of activities, sleep/bedtime windows, fixed commitments, quiet hours, decline/dismissal patterns and analytics rates.
- **Low sensitivity (opaque operational identifiers):**
  - UUIDs, SHA-256 equivalence keys, `InterventionType`, `SupervisionTrigger`, `Confidence`, `AccountabilityLevel`.

All local databases (`supervisor-tasks.db`) and consent preferences remain excluded from Android cloud backup and device transfer (`data_extraction_rules.xml`), and the APK carries no `INTERNET` permission.

## 5. Missing interfaces and architectural limitations for Milestone 008

1. **No AI provider abstraction:** No `AiProvider` / `LanguageModelClient` interface exists yet in `platform` or `domain`. Provider implementations must live outside `domain` so deterministic supervision remains offline-capable and testable without models.
2. **No structured tool-call dispatcher or confirmation ledger:** While typed repository commands exist, there is no unified command-proposal envelope that lets a conversational assistant present a multi-step draft action for explicit owner approval and audit logging.
3. **No conversational session storage:** Room schema 8 has no conversation-turn or privacy-consent table for AI transcripts. Adding conversational history will require an additive schema migration (schema 9+) with explicit deletion and backup exclusion.
4. **No context-redaction serializer:** `SupervisionContextProvider` returns rich domain objects containing raw titles and notes. Milestone 008 should add a deterministic redaction/projection layer that respects the owner's privacy level before serializing context for any model.
5. **No historical state reconstruction:** Analytics evaluate current outcomes of records attributed to a date range rather than replaying an immutable event log. If future AI coaching requires point-in-time historical snapshots, an additive event/audit table would be required.
6. **Best-effort background execution:** WorkManager delivery and Android `NotificationManager` remain best-effort and separate from Room transactions; conversational workflows must tolerate delayed or absent background notifications.
