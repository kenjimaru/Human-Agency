# CP-007E, CP-007F-R & 008A — Direct Source-to-Specification Reconciliation

**Project:** Personal Dashboard / Personal Command Center (`app.personalsupervisor`)  
**Reconciliation Closure Date:** 2026-12-14 (Development Order 008A.1)  
**Historical Checkpoint:** CP-007E (`80233585bf4408b944ef67ec1d0752229d36cf02`)  
**Accepted Predecessor:** CP-007F-R (`2b9c5ac83778920e7cc2b0b040441d7840532dfb`)  
**008A Candidate Source:** `d0d9a9ab33ab68b25a7253ccfae222a35e76b739` (+ 008A.1 backup-rule closure)  
**Governing Direction:** Directive 002 — Human Agency (sanitized engineering requirements HA-01–HA-10)

---

## 1. Verified Reference Inputs

Both original v0.1 specifications were read directly in full (body, headings, and all tables) from the owner-supplied local closure package outside the Git repository, with exact SHA-256 verification:

- `02_Product_Requirements_v0.1.docx` — SHA-256 `37377ce1780d800549f3b2da67293b0d6109fefd39d1eee0ccd073a6e940f3b7` (**verified**)
- `03_Software_Technical_Specification_v0.1.docx` — SHA-256 `abb8c045b834ff6f5c6187c01ef6c0f49c83d7a8de346d969d78a504858621d3` (**verified**)

No original `.docx` files or private personal narrative were copied into the repository. Status terms: `implemented` (verified in source and automated tests), `partial` (implemented within bounded scope; broader v0.1 clause or physical gate open), `missing` (absent in source), `superseded/deferred` (explicitly redirected by Directive 002 or deferred to 008B–008H), `not verified` (unavailable hardware/OS mode).

---

## 2. Historical Lineage Separation

- **CP-007E (`80233585bf4408b944ef67ec1d0752229d36cf02`):** Immutable historical checkpoint (Order 007E; 107 JVM tests, 77/82 API 31 & 36, Acer API 35 data-only 63/66, Room schema 8). Later changes are not attributed to CP-007E.
- **CP-007F-R (`2b9c5ac83778920e7cc2b0b040441d7840532dfb`):** Incorporates 007F (`e99fb306`), Phase Q (`a7967942`: `accountability:history-deleted`, `lastAllocatedEnd` cursor, cross-pathway `limits.gap(policy)` for unsolicited/follow-up notifications, Program 008 governance), Phase V (`76413bac`: restored API 31 & 36 emulators + OS runtime checks), and Phase V.1 (`2b9c5ac8`: `SettingsContent` `verticalScroll` fix for D-V01; 112 JVM, 82/87 API 31 & 36).
- **Order 008A (`d0d9a9ab33ab68b25a7253ccfae222a35e76b739` + 008A.1 closure):** Added read-only `domain/DecisionAuthority.kt` projection, explicit Suggestion / Owner-endorsed / Current action / Unknown UI labels across Command Center, Adaptive Command Center, SupervisionPanel, and AccountabilityScreen, neutral `"Checkpoint response rate"` label in `AnalyticsScreen` (preserving CP-007F-R formulas), hardened `NavigationUiTest.dashboardPreferencesAreAvailable` with semantic `contentDescription` + JUnit assertions, authored `HUMAN_AGENCY_CORE_AUDIT.md` & `AGENCY_BASELINE_PROTOCOL.md`, and in 008A.1 added `<exclude domain="sharedpref" path="personal_command_center.xml" />` to `res/xml/data_extraction_rules.xml` with regression assertion in `TaskRepositoryTest`.

---

## 3. Direct Clause-by-Clause Mapping — `02_Product_Requirements_v0.1.docx`

### 3.1 Functional Requirements (`02` §4, FR-01–FR-10)

| ID / Priority | Original v0.1 Engineering Requirement & Acceptance Criterion | Actual Source Symbols & Tests | Status | Directive 002 / Program 008 Rationale |
| --- | --- | --- | --- | --- |
| **FR-01** (`MUST`) | Create, edit, complete, defer, cancel tasks; store duration estimate, due time, priority, goal; offline CRUD survives restart. | `domain/Task.kt` (`Task`, `TaskDetails`, `TaskStatus`), `data/RoomTaskRepository.kt`, `data/TaskDatabase.kt` (`TaskRow`); `TaskLogicTest`, `TaskRepositoryTest` (API 31/36). | `partial` | Offline CRUD, lifecycle, nullable `estimatedMinutes`, UTC `deadline`, `importance 0..10`, and restart survival are `implemented`. `goalId` is stored as nullable text only with no `Goal` entity or planner weighting (deferred to 008C). |
| **FR-02** (`MUST`) | Track current activity, start/end, planned/actual duration, category, notes, estimated/exact flag; one active timer per device; editable history; no negative duration. | `domain/Activity.kt` (`ActivityRecord.timing`, `Confidence`, `allocationBetween`), `data/ActivityStorage.kt` (`index_activities_activeSlot` unique index), `ui/ActivityScreens.kt`; `ActivityLogicTest`, `ActivityRepositoryTest`. | `implemented` (core) / `partial` (008D taxonomy) | Monotonic `BOOT_COUNT`+`elapsedRealtime` timer, unique active slot, editable history, non-negative duration, and `Measured`/`Estimated`/`Uncertain` flags are verified. Functional agency categories deferred to 008D. |
| **FR-03** (`MUST`) | Display today's plan, next action, deadlines, active timer, completed tasks, time allocation; immediate local edits; unknown time remains unknown. | `ui/CommandCenter.kt`, `ui/AdaptiveCommandCenter.kt`, `ui/TimelinePresentation.kt`, `ui/AnalyticsScreen.kt`, `domain/DecisionAuthority.kt`; `CommandCenterTest`, `AuthorityUiTest`, `NavigationUiTest`. | `implemented` (emulator) / `partial` (physical) | Immediate Room Flow reflection and neutral unrecorded time verified; 008A surfaces active timer alongside owner-endorsed plan without conflation. Full 6-question agency dashboard reorganization deferred to 008F. |
| **FR-04** (`MUST`) | Ranked next action from deadlines, constraints, neglect, priorities; explain selection; protected rest/commitments override ranking; no eligible task yields rest/planning suggestion. | `domain/Planning.kt` (`DailyPlanner.generate`, `rank`, `protected`, `PLANNER_VERSION = 2`), `domain/Recovery.kt`; `PlanningEngineTest`, `WeeklyPlanningValidationTest`, `PlanningRepositoryTest`. | `implemented` (single-option) / `partial` (HA-04) | Protected sleep/commitments/breaks override ranking; 7 weighted factors with deterministic tie-breaks (`score DESC -> deadline ASC -> createdAt ASC -> id ASC`) and selection reasons verified. 3-option chooser deferred to 008C. |
| **FR-05** (`MUST`) | Assign actionable objective, success criteria, check-in time, deadline; owner accepts/renegotiates; revised plan cancels stale reminders and preserves audit history. | `domain/Accountability.kt`, `data/AccountabilityStorage.kt` (`accept`, `revise`), `data/InterventionStorage.kt` (`acceptAssignment`), `platform/ReminderCoordinator.kt`; `AccountabilityInteractionTest`, `AccountabilityEndToEndQualificationTest`. | `implemented` (core) | Explicit acceptance/renegotiation, superseded-commitment preservation, and stale-reminder cancellation verified in Room transactions. 008A explicitly labels unaccepted proposals as suggestions. |
| **FR-06** (`MUST`) | Voice and text reporting (start, stop, progress, obstacle, completion); confirm ambiguous input; no unintended task writes; typed fallback works without recognition service. | Text reporting: `domain/Accountability.kt` (`ProgressReport`), `ui/AccountabilityScreen.kt`; `AccountabilityInteractionTest`. Voice/SpeechRecognizer: absent. | `partial` (text `implemented`; voice `superseded/deferred`) | Manual text reporting and zero unintended task writes are verified. Voice-first framing is superseded by Directive 002; push-to-talk speech reporting is deferred to conditional Order 008H. |
| **FR-07** (`MUST`) | Timely reminder at agreed checkpoint; allow report, snooze, reschedule, dismiss; one reminder per checkpoint; no punitive loop; overdue state visible after restart. | `domain/Reminders.kt`, `platform/ReminderCoordinator.kt`, `platform/AndroidReminders.kt`, `platform/SupervisionCoordinator.kt`; `ReminderIntegrationTest`, `ProactiveSupervisionIntegrationTest`, Phase V OS checks. | `partial` | One-time WorkManager jobs, snooze/dismiss/report, quiet/protected hours, cross-pathway `limits.gap(policy)` (Phase Q), and restart/reboot recovery verified on API 31/36. Deep Doze unqualified on AOSP images; direct reschedule action is in-app rather than notification button; physical ROM delivery deferred. |
| **FR-08** (`MUST`) | Review daily progress and short optional mood, energy, clarity, sleep check-in; no diagnostic labels; missing check-in does not block use. | Analytics/recovery: `domain/AccountabilityAnalytics.kt`, `ui/AnalyticsScreen.kt`, `domain/Recovery.kt`. Optional daily mood/clarity/sleep check-in: absent. | `partial` (analytics `implemented`; `DailyState` `missing`/deferred) | Deterministic analytics and recovery exist without diagnostic labels. Optional daily reflection and subjective check-in are deferred to 008B/008E (`docs/AGENCY_BASELINE_PROTOCOL.md` provides optional manual workflow). |
| **FR-09** (`SHOULD`) | Opt-in app usage monitoring (`UsageStatsManager`); classify apps work/recreation/unknown; permission denial leaves manual logging usable; no screenshots/keylogging. | Confirmed absent in `AndroidManifest.xml` and all source files. | `superseded/deferred` | Intentionally omitted; Directive 002 prohibits usage surveillance in the agency core (deferred to conditional 008H). |
| **FR-10** (`MUST`) | Export/delete records, pause monitoring, revoke consent; export readable data; deletion cancels reminders and removes local records as specified. | Deletion/pause: `AccountabilityRepository.deleteHistory`, `InterventionRepository.deleteResolved`, `RecoveryHistoryRepository.deleteAll`, `ReminderCoordinator.deleteHistory`, `res/xml/data_extraction_rules.xml`; `TaskRepositoryTest`. Export: absent. | `partial` | Local deletion, reminder orphan cancellation, pause/suspension, and Android 12+ backup exclusions (`notification-consent.xml` + `personal_command_center.xml` in 008A.1) are verified. Readable user data export and separate owner controls for retained restriction/deletion metadata remain deferred to 008B. |

### 3.2 Product Principles, Releases (`02` §§2–3, 5–6)

| Original Clause | Status | Disposition under Directive 002 |
| --- | --- | --- |
| **Principles (§3):** Owner authority, no shame/punishment, sleep/recovery protection, minimal data, offline-first, uncertainty disclosure | `implemented` (core) | Retained and strengthened as normative invariants HA-01–HA-10. |
| **Vision & Interaction Policy (§§1, 5):** Voice-first framing, default "professional supervisor" tone, external-direction hypothesis | `superseded/deferred` | Superseded by Directive 002 Human Agency: app is an advisory decision-support instrument, not an authority; voice deferred to 008H; behavioral hypothesis remains exploratory. |
| **R0 — Foundation (§2, §6 exit gate)** | `partial` | Core offline tasks/timers/dashboard/reminders implemented and emulator-qualified; primary-phone exit gate (Galaxy A33 + OPPO) remains deferred. |
| **R1 — Behavioral MVP (§2)** | `partial` / `superseded/deferred` | Local planning, accountability, reminders, privacy implemented; AI supervisor & push-to-talk deferred to 008H; pilot superseded prospectively by 30-day protocol (`docs/AGENCY_BASELINE_PROTOCOL.md`). |
| **R2 — Monitoring (§2)** | `superseded/deferred` | No usage monitoring or notification mirroring; deferred to conditional 008H. |
| **R3 — Ecosystem (§2)** | `partial` (tablet) / `deferred` (sync/Windows/coop) | Adaptive tablet Command Center implemented (006F); sync, Windows client, wearables, and cooperative mode deferred. |

---

## 4. Direct Clause-by-Clause Mapping — `03_Software_Technical_Specification_v0.1.docx`

### 4.1 Architecture, Stack, Platform & Privacy (`03` §§1–4)

| v0.1 Technical Clause | Actual Code / Config Evidence | Status | Notes & Disposition |
| --- | --- | --- | --- |
| **§1 SDK & No-GMS/No-Root:** `minSdk 31`, `targetSdk/compileSdk 36`, no root/GMS, verify actual API on hardware | `app/build.gradle.kts:11-18` (`minSdk=31`, `targetSdk=36`, `compileSdk=36`), zero GMS/Firebase dependencies; `AXIS_V_API31` (`sdk=31`), `AXIS_T0_API36` (`sdk=36`). | `implemented` (build/emulator) / `not verified` (A33/Sony/Nokia) | Physical A33, OPPO (Espresso 3.6.1 retest), Acer (unlocked UI), Sony, Nokia, wearables deferred. |
| **§2 Stack:** Kotlin, Compose, ViewModel, coroutines/Flow, Room, WorkManager, Git, single modular app | `app/build.gradle.kts:1-57`: AGP 8.11.1, Kotlin 2.2.0, Compose BOM 2025.07.00, Room 2.7.2, WorkManager 2.10.1, single `:app` module (`domain`/`data`/`platform`/`ui`). | `implemented` | Exact match; `AlarmManager` intentionally not used (best-effort WorkManager only). |
| **§3 Time & State Semantics:** UTC storage, `ZoneId` display, `elapsedRealtime` + boot identity, uncertain fallback, unique active session & check-in dedup | `domain/Activity.kt:47-53`, `SupervisorApplication.kt:99-105`, `ActivityStorage.kt:16-38` (`index_activities_activeSlot`), `Accountability.kt:29-54`, `TaskDatabase.kt` (v8, no `fallbackToDestructiveMigration`). | `implemented` | All core time, reboot-uncertainty, DST, and transactional invariants verified. |
| **§3 Planner Contract:** Protected time first, weighted ranking, stable tie-break (due date then task ID), unknown stays unknown | `domain/Planning.kt:150-382` (`score DESC -> deadline ASC -> createdAt ASC -> id ASC`). | `implemented` | Verified; deterministic tie-break includes `createdAt ASC` before `id ASC`. |
| **§4 Timers / Checkpoints / Notifications:** WorkManager 15m periodic, `POST_NOTIFICATIONS`, private lock-screen, quiet/protected override, reboot recovery | `AndroidSupervision.kt`, `AndroidReminders.kt`, `SupervisionCoordinator.kt`, `ReminderCoordinator.kt`, `AndroidManifest.xml:4-23`. | `partial` | Verified on API 31/36 emulators including reboot (`API 31`) and `am kill`. Deep Doze unavailable on AOSP images; physical ROM battery/latency deferred. |
| **§4 Voice / Usage / Wearables / AI Provider** | Absent in source and manifest (`INTERNET` absent). | `superseded/deferred` | Deferred to conditional Order 008H (`docs/AI_INTEGRATION_READINESS.md` retained as historical reference). |
| **§4 Security, Privacy & Backup:** App-private storage, exclude sensitive data from automatic backup, redacted logs, no embedded API secrets | `AndroidManifest.xml:8-9` (`allowBackup="false"`), `res/xml/data_extraction_rules.xml` (excludes `database`, `device_database`, `notification-consent.xml`, and in 008A.1 `personal_command_center.xml`), zero `Log.*` calls in `app/src/main/java/`. | `implemented` (static/emulator) | 008A.1 closed the `personal_command_center.xml` D2D exclusion gap (`TaskRepositoryTest` verified). Real-device transfer/Keystore/sync deferred. |

### 4.2 Minimum Entity Model Reconciliation (`03` §3 Table)

| v0.1 Entity & Minimum Fields | Actual Schema 8 Table & Symbols | Status | Discrepancies / Notes |
| --- | --- | --- | --- |
| `Goal` (`id, label, valueWeight, archived; 0–10`) | None (`tasks.goalId: String?` only) | `missing` | Deferred to Order 008C (strategic objectives/values). |
| `Task` (`id, goalId, title, dueAt?, estimatedMin?, priority, status, dependencies, createdAt, updatedAt`) | `tasks` (`TaskRow`) + `task_planning` (`TaskPlanningRow`: `prerequisites` JSON) | `implemented` | Dependencies stored in `task_planning` with DFS cycle validation (`Planning.kt:104-115`). |
| `ActivitySession` (`id, taskId?, category, startAt, endAt?, estimatedFlag, elapsedMs?, source, deviceId; one active/device`) | `activities` (`ActivityRow`, unique `activeSlot` index) + `activity_category_names` | `implemented` | Uses 3-state `Confidence` (`Measured`/`Estimated`/`Uncertain`) and `Recording` (`Timer`/`Manual`). |
| `Commitment` (`id, taskId, acceptedAt?, plannedStart, deadline, successCriteria, state, revision`) | `commitments` (`CommitmentRow`, `Accountability.kt`) | `implemented` | Revisions create a new row and mark prior row `Superseded` transactionally (`AccountabilityStorage.kt:200-212`). |
| `CheckIn` (`id, commitmentId?, dueAt, deliveredAt?, responseAt?, progress?, obstacle?, outcome; unique key`) | `progress_checkpoints` + `progress_reports` + `reminder_delivery` (SHA-256 key) | `implemented` | Cleanly normalized across checkpoints, reports, and delivery ledger. |
| `DailyState` (`date, timeZone, sleepMin?, energy?, mood?, clarity?, concentration?, notes?`) | None (`planning_settings.energy` is a single nullable int; `recovery_history` stores opt-in recovery picks) | `missing` | Deferred to 008B/008E; manual optional template in `docs/AGENCY_BASELINE_PROTOCOL.md`. |
| `InterventionEvent` (`id, type, style, trigger, issuedAt, actionTaken?, outcome?, latency?, relatedId`) | `interventions` (`InterventionRow`) + `intervention_restrictions` (`InterventionRestriction`) | `implemented` | Deduplicated via SHA-256 `equivalenceKey`; notification metadata pruned after 2h (rolling, not lifetime ledger). |
| `Preferences / consent` (sleep, quiet, budgets, tone, cadence, monitoring, cloud, retention) | `planning_settings`, `accountability_policy`, `SharedPreferences("notification-consent")`, `SharedPreferences("personal_command_center")` | `partial` | Local sleep/quiet/budgets/directness/cadence/consent implemented; cloud/monitoring flags absent (deferred); 008A.1 excludes both SharedPreferences files from backup/D2D transfer. |

### 4.3 Technical Milestones (`03` §5, T0–T5)

| Milestone | Status | Actual Verification Evidence |
| --- | --- | --- |
| **T0 — Bootstrap** | `partial` | Clean Android 31–36 build & emulator verification complete; physical A33 & OPPO install gate deferred. |
| **T1 — Local foundation** | `implemented` (emulator) / `partial` (physical) | Room schemas 1–8, migrations, task CRUD, monotonic timer, planner, and restart/reboot recovery verified on API 31/36 emulators. |
| **T2 — Accountability** | `partial` | Commitments, checkpoints, reminders, quiet hours, process-kill/reboot recovery, and stale notification cancellation verified on API 31/36; deep Doze unavailable on AOSP images; `DailyState` reflection deferred. |
| **T3 — Voice / AI** | `superseded/deferred` | Zero voice or AI provider code; deferred to conditional Order 008H. |
| **T4 — Pilot / monitoring** | `superseded/deferred` | Usage monitoring deferred; 30-day behavioral baseline protocol prepared in `docs/AGENCY_BASELINE_PROTOCOL.md`, pilot not started. |
| **T5 — Sync / expansion** | `partial` (tablet) / `deferred` (sync/Windows/coop) | Adaptive tablet UI implemented (006F); sync/backend/Windows/cooperative mode deferred. |

---

## 5. Subsequent Program 008 Schema Delta (Order 008C.1)

Historical sections 1–4 above remain preserved as the immutable CP-007E / CP-007F-R / 008A baseline reconciliation. Under owner-authorized **Development Order 008C.1** (additive Room migration **8 → 9**), the following entity delta applies:

- **`Goal` (`03` §3) → `strategic_objectives` (`StrategicObjectiveRow`, schema 9):** Lightweight owner-authored strategic objectives (`id`, `label`, `rationale`, `status`, `revision`, `createdAt`, `updatedAt`) are now durably persisted without altering existing `tasks.goalId` or planner weights.
- **Independent daily mission (`daily_missions`, `DailyMissionRow`, schema 9):** One primary owner-authored daily mission per `localDate` (`UNIQUE` index on `localDate`, originating `zoneId`, `intention`, `completionCriterion`, optional soft links `objectiveId`/`taskId`, `status`, `revision`) is now durably persisted in `supervisor-tasks.db` (covered by existing `database` / `device_database` backup exclusions) without creating commitments, tasks, or notifications.

## 6. Subsequent Program 008 Schema 10 & FR-10 Export Closure (Order 008D.1)

- **Room schema 10 (`AutoMigration(from = 9, to = 10)`, `10.json`):** Added `task_execution_specs`, `recurrence_rules`, `recurrence_occurrences` (`UNIQUE(ruleId, scheduledLocalDate)`), and `activity_functional_context` in `supervisor-tasks.db` (covered by existing `database`/`device_database` backup exclusions).
- **FR-10 readable local export (`02` §4):** Closed via `data/DataExportRepository.kt` and Settings `"Export local data (JSON)"` (SAF `CreateDocument("application/json")`, consistent transactional read snapshot across all schema-10 user domains + `historyCoverage`, excluding `deviceId` and transient delivery tokens, with explicit privacy warning and cancel/error reporting). Import/sync/auto-backup remain intentionally absent.
