# Integrated Personal Command Center Contract (Order 008F)

**Contract Version:** `INTEGRATED_COMMAND_CENTER_VERSION = 1`  
**Schema Baseline:** Room schema 10 (`identityHash = 148aa18229474049dc51bab6e328529e`, unchanged; zero schema-11 changes)  
**Governing Direction:** Directive 002 — Human Agency (§5, §7 six-question command center, HA-01–HA-10)

---

## 1. Shared Snapshot Architecture & Freshness Semantics

`domain/IntegratedCommandCenter.kt` (`deriveIntegratedCommandCenterSnapshot`) constructs one immutable, deterministic derived snapshot from existing authoritative ViewModel/repository state without creating a second persisted mirror or mutating any database row.

- **Reused Projections (single source of truth):**
  - `deriveDecisionAuthority` (`domain/DecisionAuthority.kt`)
  - `deriveStrategicDecisionSupport` (`domain/StrategicDecisionSupport.kt`, `DECISION_SUPPORT_VERSION = 1` / `PLANNER_VERSION = 2`)
  - `deriveMaintenanceOverview` (`domain/ActionMaintenanceRecovery.kt`, `ACTION_MAINTENANCE_CONTRACT_VERSION = 2`)
  - `deriveRecoveryAndRecreationSummary` & `assessTimerResumption` (`domain/ActionMaintenanceRecovery.kt`)
  - `deriveAgencyFeedback` (`domain/AgencyFeedback.kt`, `AGENCY_FEEDBACK_VERSION = 1`, daily range only)
- **Separation of stable evidence from live timer ticks:** `IntegratedCommandCenterSnapshot` is memoized on authoritative repository state + minute-level `now` (`DashboardViewModel.now`), NOT recomputed on every 1-second `ActivityViewModel.reading` timer tick. Live elapsed timer duration and same-boot vs uncertain-reboot confidence read directly from `ActivityViewModel.reading` and `ActivityRecord.timing(reading)`.
- **Loading / error ≠ empty day:** `dataState` (`Ready`, `Loading`, `Error(message)`) explicitly prevents a loading or failed task stream from rendering as `"No tasks"` or `"Day complete"`.
- **Multi-flow consistency honesty:** Independent Room/ViewModel flows (`tasks`, `records`, `revisions`, `commitments`, `missions`, `objectives`, `rules`, `occurrences`, `activityContexts`) are observed lifecycle-aware and are not assumed to share a single SQLite snapshot; every authoritative write path revalidates live constraints, dependencies, and compare-and-set revisions inside its Room transaction.

---

## 2. Six-Question Information Architecture (Directive §7)

| Question | Snapshot Section | Authoritative Sources | Neutral Empty / Unknown Semantics |
|---|---|---|---|
| **1. Where am I now?** | `whereAmI` | `now`, `zone`, active `ActivityRecord`, `PlanningSettings`, `DecisionAuthority.currentAction` | Shows local date/zone, live timer (or `"No active timer"`), protected-window flag, and explicit relationship to accepted plan/mission. |
| **2. What matters?** | `whatMatters` | Today's `DailyMission` (`daily_missions`), linked `StrategicObjective` (`strategic_objectives`), `DecisionAuthority.endorsedDecision` | `"No daily mission selected"` (no silent carryover); shows owner-endorsed plan/commitment even when an unrelated timer runs; flags unavailable/archived soft links. |
| **3. What can I do next?** | `whatNext` | `StrategicDecisionSupportSnapshot` (0–3 feasible `DecisionCandidate`s, `conditionalOptions`, `neutralGuidance`) | Separates feasible options from unknown-estimate conditional items; choosing for review never creates a commitment or starts a timer; manual task/timer/recovery routes always unobstructed. |
| **4. What resources are available?** | `resources` | `availableMinutes`, `PlanningSettings.energy`, protected recovery blocks, `recreationMinutes` vs recorded recreation, `competingDeadlineWarning` | `knownCapacity == null` displays `"Unknown (not reported)"`; never invents energy/attention. |
| **5. What has changed?** | `whatChanged` | Today's `AgencyFeedbackSnapshot` (`outcomes`, `missions`, `commitments`, `maintenance`, `coverage`) | Domain-separated counts only (`crossDomainMilestoneTotalAvailable = false`); zero denominators show `"Insufficient evidence"`, never `0%`; deleted history warnings preserved. |
| **6. What must I protect or maintain?** | `protectAndMaintain` | Open `RecurrenceOccurrence` rows for today (`recurrence_occurrences`), active `RecurrenceRule`s, legacy `recurrenceDays` items, protected recovery blocks, recreation budget | Neutral statuses (`Open`, `ReviewDue`, `UnknownCadenceAnchor`); zero artificial overdue debt; zero pressure against rest or intentional recreation. |

---

## 3. Authoritative Write-Path Map (Zero Hidden Writes)

Opening, viewing, resizing, rotating, switching compact/medium/expanded/dedicated layouts, or skipping after-action review performs **zero** database writes. All mutations route strictly through existing validated owner-invoked controls:
- Mission / Objective / Execution Spec / Recurrence / Functional Context → `"Mission & options"` (`DecisionSupportScreen`, CAS revision checks).
- Commitment proposal / acceptance / reporting → `"Accountability"` (`AccountabilityScreen`, transactional revalidation).
- Activity start / stop / cancel / manual edit → `ActivityViewModel` (single active slot, overlap confirmation).
- Daily Plan generation / acceptance → `PlanningViewModel` (snapshot fingerprint stale check).
- Recovery → `"I'm losing direction"` / `"Recovery"` (`RecoveryEngine`, preserves active timer).
- After-Action Review & Analytics → `"After-action review"` / `"Analytics"` (read-only; optional session-only reflection drafts).
- Export & Privacy → Settings (`DataExportRepository` SAF flow; `simplifyPrivacy` redacts all sensitive visual text and Compose semantics across Compact, Medium, Expanded, and Dedicated layouts).
