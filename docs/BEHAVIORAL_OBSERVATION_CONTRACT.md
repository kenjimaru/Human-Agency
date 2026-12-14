# Behavioral Observation Contract, Data Dictionary & Persistence Decision (Order 008B)

**Baseline:** CP-008A (`c550285ba49be6f1c568e9ac6876f1e12820ea44`, Room schema 8, `app.personalsupervisor` v0.5.0 / code 5)  
**Date:** 2026-12-14  
**Governing Requirements:** Directive 002 (HA-01–HA-10; primary HA-03, HA-05, HA-07, HA-09, HA-10)  
**Persistence Status:** Zero new Room tables, zero schema migration, zero new SharedPreferences keys, zero background writes.

---

## 1. Observation Field-to-Source Map & Data Dictionary

All in-app observation views are derived read-only from existing Room schema-8 records (`domain/BehavioralObservation.kt`). Linking uses **stable `taskId` equality only**—never matching by identical titles or nearby timestamps.

| Semantic Concept | Existing Authoritative Source (Schema 8) | Source / Confidence Type | Linking & Uncertainty Rules | Supported In-App vs. Manual Note |
| --- | --- | --- | --- | --- |
| **Intended action** | `commitments.objective` (`AccountabilityStorage.kt:19-36`, `status in {Accepted, InProgress, Completed, Deferred, Cancelled, Superseded}`) | Explicit owner-endorsed commitment (`Accepted`/`InProgress`/`Completed`) vs. `Proposed` suggestion (never endorsed) vs. `Unknown` | Planned slots (`plan_revisions`) are not automatically accepted commitments; `Proposed` commitments are labeled suggestion only. | **In-app** (read-only) |
| **Intended start** | `commitments.acceptedStart` (UTC epoch ms, nullable; set only on explicit acceptance) | Explicit owner-endorsed timestamp | Never substituted with `deadline`, `proposedStart` (unaccepted), notification time, or plan generation time. Preserves local `ZoneId` / DST rules. | **In-app** when `acceptedStart != null`; else `Unknown` |
| **Actual start** | `activities.start` (`ActivityStorage.kt:16-38`, UTC epoch ms) + `activities.method` (`Timer`/`Manual`) + `activities.confidence` (`Measured`/`Estimated`/`Uncertain`) | `ObservedAppEvent` (timer) or `ExplicitOwnerReport` (manual entry) | Establishes app-recorded activity start only—not verified offline behavior. | **In-app** (read-only) |
| **Initiation difference** | Derived `actualStart - intendedStart` (signed minutes) | `DerivedEvidence` (strictly qualified by `activities.confidence`) | Computed **only** when (a) commitment is owner-endorsed with non-null `acceptedStart` and non-null `taskId`, (b) exactly one endorsed commitment on that local date references that `taskId` (unambiguous link), and (c) linked activity exists on that local date. Early starts remain **negative** (`Early by N min`). Ambiguous multi-commitment links, missing `acceptedStart`, or unlinked activities yield `null` (`Unknown` / `Ambiguous`). | **In-app** (derived, read-only, never stored) |
| **Cue** | Not persisted in schema 8 | `Unknown` in app; `ExplicitOwnerReport` in manual private note | Absence of a notification in `reminder_delivery` or `intervention_restrictions` is **never** equated with self-initiation; posted/scheduled notifications do not prove seen or acted on. | **Optional private manual note** (`docs/AGENCY_BASELINE_PROTOCOL.md`) |
| **Outcome** | `commitments.status` (`Completed`, `Deferred`, `Cancelled`, `Superseded`, `Accepted`/`InProgress` open) + `commitments.completed` | Explicit owner status transition (`ExplicitOwnerReport`) | Distinguished from elapsed time, timer stop, and checkpoint response. Open commitments show `"Open — no final outcome yet"`; non-completed outcomes are not labeled failure. | **In-app** (commitment status) + optional observable evidence in manual note |
| **Function & intent** | `activities.category` (legacy label) & `activities.intention` (`Planned`/`Unplanned`/`Unspecified`); Directive 002 8-category functional taxonomy + `Deliberate`/`Habitual`/`Unplanned`/`Unknown` not in schema 8 | `Unknown` in app for Directive 002 taxonomy; `ExplicitOwnerReport` in manual note | Never inferred from app name, category name, or missing records; `Unplanned` does not equal `Displacement`. | **Optional private manual note** (legacy category/intention shown as-is without remapping) |
| **Optional subjective observations** | Not persisted in schema 8 (`activities.evaluation` is legacy `-2..2` only; never overloaded) | `Unknown` / skipped in app; `ExplicitOwnerReport` in manual note | Individually optional (`autonomy`, `competence`, `impact`, `stimulation`, `energy`, `satisfaction`, 1–5). No default midpoint, imputation, Agency Index, or ranking use. | **Optional private manual note** |
| **Source / confidence** | Preserved separately per field (`ObservedAppEvent`, `ExplicitOwnerReport`, `DerivedEvidence`, `Unknown`; activity `Measured`/`Estimated`/`Uncertain`) | Multi-source explicit labels | Never collapsed into a single numeric confidence score that hides provenance. | **In-app** (explicit per-row labels) |

---

## 2. Privacy, Retention, Backup & Owner Metadata Control Decision (B04, B08)

### 2.1 Existing Persistence & Backup Inventory

| Store | Writer(s) | Deletion Path | Backup / D2D Exclusion (`data_extraction_rules.xml`) |
| --- | --- | --- | --- |
| Room `supervisor-tasks.db` (14 tables, schema 8) | Repositories (`Task`, `Activity`, `Planning`, `Accountability`, `Intervention`, `RecoveryHistory`, `Reminder`) | Per-record delete (`tasks`, `activities`), `AccountabilityRepository.deleteHistory()`, `InterventionRepository.deleteResolved()`, `RecoveryHistoryRepository.deleteAll()`, `ReminderCoordinator.deleteHistory()` | Excluded from both `<cloud-backup>` and `<device-transfer>` (`database`, `device_database`); `allowBackup="false"`. |
| `SharedPreferences("notification-consent")` | `SupervisorApplication` / `ReminderSettings` | No clear-all UI; individual toggles reversible | Excluded from both `<cloud-backup>` and `<device-transfer>`. |
| `SharedPreferences("personal_command_center")` | `DesignSystem.kt` / `PlanningScreen.kt` | No clear-all UI; `recovery_history_consent` reversible | Excluded from both `<cloud-backup>` and `<device-transfer>` (closed in 008A.1). |
| `noBackupFilesDir/activity-installation` | `SupervisorApplication` (random local UUID) | Retained per install | OS `noBackupFilesDir` (excluded from backup). |
| **Behavioral Observation View (008B)** | **None (strictly read-only)** | N/A — zero writes | N/A — optional owner notes stay outside app/repo under owner control. |

### 2.2 Separate Control Contracts for `intervention_restrictions` (Proposal Only — Not Implemented in 008B)

The `intervention_restrictions` table holds three semantically distinct metadata classes that must **never** be merged into an indiscriminate "clear all" button:

1. **Decline restrictions** (64-char SHA-256 hex keys):
   - *Purpose:* Prevent re-proposing declined unsolicited assignments.
   - *Proposed future owner control:* Explicit `"Reset declined assignment restrictions"` with confirmation explaining that previously declined tasks may be suggested again, while **preserving** `supervision:paused`/`resumed`, `cooldown`, notification settings, and both `history-deleted` markers. Must **never** trigger an immediate notification burst upon reset.
2. **Deletion-coverage markers** (`supervision:history-deleted`, `accountability:history-deleted`):
   - *Purpose:* Truthful analytics warning (`historyMayBeIncomplete = true`) when historical records were deleted.
   - *Proposed future contract:* Must **not** be silently erased by a restriction reset—clearing them after deleting history would fabricate false completeness. Any future owner acknowledgement must either preserve truthful range-scoped incompleteness or require an explicit "start fresh analytics window from now" baseline date.
3. **Transient delivery claims & rolling notification markers** (`supervision:claiming:*`, `supervision:notified:*`, `supervision:dismissed:*`, `supervision:last-notified`):
   - *Purpose:* Concurrency ownership (60s TTL) and rolling frequency/dedup enforcement (auto-pruned after 2 hours).
   - *Contract:* Internal operational state, not user decline history; excluded from user decline reset.

### 2.3 Migration Decision Record (No Schema 9 in 008B)

- **Decision:** **Do not introduce Room schema 9 or a new preference store in Order 008B.**
- **Missing structured fields if later justified:** Optional `cue_source`, Directive 002 `functional_category` + `intentionality`, free-text `outcome_evidence`, and individually nullable `1..5` subjective ratings.
- **Alternatives evaluated:**
  1. *Reuse existing Room records + read-only observation view + optional private manual note* (**selected for 008B**): 0 extra taps on normal start/stop/task workflows; 1 tap (`Activity History -> Behavioral evidence`) to inspect daily evidence; zero migration risk or unintended data persistence.
  2. *Overloading existing `activities.notes` or `tasks.description`*: **Rejected** (violates HA-03/HA-07 by mixing structured semantics into unstructured fields with mismatched deletion/privacy rules).
  3. *Additive schema 9 table (`behavioral_observations`)*: **Deferred** until owner actually tests the 008B workflow and confirms manual note friction warrants structured persistence. If later approved, it will require: explicit opt-in consent, nullable-by-default columns, FK-safe soft references, readable JSON/Markdown export, full delete-with-coverage-marker support, and populated `8 -> 9` migration tests.
- *Behavioral adequacy is **not** claimed prior to real owner use.*

---

## 3. Focused Inherited Notification Risk Review (B09)

Source inspection of `InterventionStorage.kt`, `SupervisionCoordinator.kt`, and `ReminderCoordinator.kt` establishes:

1. **Ownership check at finalization (`InterventionStorage.kt:283-294`):** `completeNotificationDelivery(id, claimToken, at)` writes `supervision:notified:<id>` unconditionally before calling `deleteRestrictionIfTimestamp(claimKey, claimToken)`.
   - *Feasible interleaving:* If Caller A acquires `token1`, suspends for `> 60s` (past `SUPERVISION_CLAIM_TTL_MILLIS`), Caller B acquires `token2`, and Caller A later resumes and calls `completeNotificationDelivery(id, token1, oldAt)`, Caller A would write `supervision:notified:<id>` with `oldAt` (note: `token2` is not deleted because `deleteRestrictionIfTimestamp` matches `token1`, and `SUPERVISION_LAST_NOTIFIED_KEY` uses `maxOf`).
   - *Boundedness:* `NotificationManager.notify(...)` is a millisecond-scale local IPC; in production a single `SupervisionCoordinator` `Mutex` serializes same-process calls. No authority bypass occurs.
2. **Shared-budget concurrency across pathways (`SupervisionCoordinator.kt:187-205` vs. `ReminderCoordinator.kt:162-210`):**
   - `SupervisionCoordinator` and `ReminderCoordinator` hold separate `Mutex` instances and `tryClaimNotificationDelivery` is scoped per intervention ID (`supervision:claiming:<id>`).
   - *Feasible interleaving:* In production, `SupervisionWorker` (single `SupervisionCoordinator`) and `ReminderWorker` (single `ReminderCoordinator`) can execute concurrently on separate threads. Because `SupervisionCoordinator` calls `delivery.post` outside SQLite transactions, a tight interleaving between `SupervisionCoordinator.withinFrequencyLimits` and `completeNotificationDelivery` vs. `ReminderCoordinator.deliver` could permit one supervision notification and one reminder notification to both pass the hourly/spacing check simultaneously.
   - *Boundedness:* Neither pathway can create `Accepted` commitments, bypass quiet hours/protected periods, or bypass owner consent/pause. `ProactiveSupervisionIntegrationTest` retains the existing shared-frequency and concurrent-claim tests and adds deterministic B09 checks verifying these exact boundaries without speculative refactoring.
3. **Wall-clock jumps & exception classification:**
   - A backward wall-clock jump while a claim is held extends the 60s TTL window relative to `clock.instant()` (fail-closed against duplicate posting).
   - A generic `Exception` thrown by `SupervisionDelivery.post(...)` releases the claim (safe for `SecurityException`/pre-post failures, though a hypothetical post-IPC exception cannot be proven pre-post); `CancellationException` retains the claim until TTL expiry or `delivery.isActive(tag)` reconciliation.
   - **Verdict:** No concrete authority, privacy, or data-integrity blocker prevents 008B's read-only observation workflow (which performs zero notification writes). Residual lease-finalization and cross-pathway budget interleavings are documented here for separate consideration if future orders expand background notification automation.
