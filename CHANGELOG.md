# Changelog

## 0.2.0 — Development Order 002

- Added local task editing, deadlines, lifecycle, confirmed deletion, sorting and filtering.
- Added a reactive dashboard, Room schema export and database backup exclusions.
- Added task logic tests and Android repository, persistence and backup tests.

## 0.1.0 — Development Order 001

- Initialized the native Android build and local Git repository.
- Added the offline startup dashboard and its JVM test.
- Recorded the proposed architecture, requirements, build verification and device coverage.

## 0.3.0 — Development Order 004

Added offline activity timers and manual records, activity history, editable categories, optional evaluations, task associations, and daily time accounting. Database schema 2 preserves existing tasks.

## 0.4.0 — Development Order 005

Added offline daily planning with configurable priorities, protected time, prerequisite checking, explainable recommendations and durable plan revisions. Schema 3 preserves tasks, categories, history and active timers.

## Development Order 006A

Added continuous seven-day synthetic planning coverage and a regression for deadline fragments shorter than one minute. Planner v2 skips those fragments without consuming time available to other tasks.

## Development Order 006C

- Added a functional Main Command Center for current objective, next recommendation, operational priorities, daily progress and quick actions.
- Reused existing activity timer, task summary and planner revision state.
- Added stale-plan, paused-planner, conflict, uncertainty and protected-period presentation.
- Added command-center JVM state and accounting coverage.

## Development Order 006D

- Added an integrated Daily Plan timeline with planned and actual tracks.
- Added date navigation, plan-revision selection and live active-timer context.
- Added overlap-safe daily comparison metrics and uncertainty labels.
- Added range-only activity queries, deterministic timeline tests and synthetic visual fixtures.

## Development Order 006E

- Added the "I'm losing direction" command-center recovery workflow.
- Added deterministic recovery strategies for all supported reasons.
- Preserved active timers and accepted plans.
- Added opt-in local recovery history through Room schema 4.
- Added migration, engine and instrumentation coverage.

## Development Order 006F

- Added compact, medium and expanded adaptive command-center layouts.
- Added a three-panel expanded dashboard and a two-panel medium presentation.
- Added explicit dedicated dashboard mode, optional keep-screen-awake behavior and privacy simplification.
- Added adaptive-layout and dashboard preference tests.

## 0.5.0 — Development Order 006G candidate

- Improved accepted-plan stale detection using relevant input fingerprints.
- Added qualification traceability and release-gate documentation.
- Verified 51 JVM tests and 23 API 35 instrumentation tests.
- Debug APK candidate is signed and privacy/permission audited.
- Critical API 31/API 36 and Acer qualification remains unavailable.

## Development Order 007A

- Added operational commitment lifecycle and deterministic evaluation.
- Added persistent progress checkpoints and progress reports.
- Added configurable accountability policy and Room schema 5 migration.
- Added minimal commitment proposal, acceptance, lifecycle and report interface.

## Development Order 007B

Added assignment review, checkpoint responses, progress reporting, commitment revision, accountability policy settings and privacy-aware dashboard summaries. Codex resumed primary implementation from Copilot Fusion's 007A baseline. The application version remains 0.5.0 and Room remains on schema 5.

## Order 007C notification delivery

- Added opt-in offline Android accountability reminders, protected-time and frequency checks, private notification actions, and a Room 6 delivery ledger.


## Order 007D.1

Added a clock-injected proactive supervision domain evaluator. Integration and persistent proposal lifecycle remain future work. See docs/PROACTIVE_SUPERVISION.md.


## Order 007D.1-R1

Extended the supervision domain with delegated authority and context-sensitive intervention decisions. See docs/PROACTIVE_SUPERVISION.md for traceability and limitations.


## Order 007D.1-R2

Verified supervision safeguards and corrected quiet-hour overlap, fractional-minute capacity and deterministic work-block ordering.


## Order 007D.2b

Added schema 7 intervention storage and transactional lifecycle updates. See docs/PROACTIVE_SUPERVISION.md for validation, retention and remaining integration work.

## Order 007D.4

- Added deterministic automatic supervision trigger selection from authoritative Room records without inferring distraction or inactivity from missing activity data.
- Added WorkManager periodic, event-driven, next-boundary and boot/clock-recovery background supervision evaluation (`WorkSupervisionQueue`, `SupervisionWorker`, `SupervisionCoordinator`).
- Added privacy-preserving proactive supervision notifications reusing existing channels, preferences and shared frequency limits, with proportionate urgency and Command Center navigation (`SupervisionOpenActivity`, `SupervisionDismissReceiver`) and no direct accept action.
- Enforced minimum five-minute proposal review window at generation and before notification delivery, pause/resume burst prevention, duplicate suppression and Room schema 8 retention.
- Added JVM unit tests (`SupervisionTriggersTest`), Android simulated-worker integration tests (`ProactiveSupervisionIntegrationTest`) and Command Center selection/privacy UI coverage.

## Order 007D.5

- Qualified proactive supervision (Orders 007D.1–007D.4) across scheduling, concurrency, notification consistency, millisecond timing boundaries, trigger classification, owner controls and Room schema 8 persistence.
- Fixed six defects: Room-to-WorkManager event coalescing (500 ms), suspension-aware next-boundary scheduling, bidirectional shared hourly/1-minute frequency limits across accountability reminders and supervision notifications, unused-cooldown release on delayed insufficient-review-window supersession, 30-minute `CommitmentCompleted` recency bound, and 2-hour pruning of expired notification metadata.
- Added qualification tests (101 JVM tests, 78 Android instrumentation tests) and verified live OS notification delivery, cancellation, Command Center navigation, and WorkManager process-kill survival on API 31 and API 36 AOSP emulators, plus repository/proactive qualification on Acer Iconia P10-11 (API 35).
- Traced OPPO Reno2 F's previously reported `InputManager.getInstance` Espresso exception to transitive `androidx.test.espresso:espresso-core:3.5.0` rather than application behavior.

## Order 007E

- Added offline deterministic accountability analytics (`domain/AccountabilityAnalytics.kt`, `data/AnalyticsRepository.kt`) covering commitments, progress reporting, supervision outcomes (unsolicited vs owner-requested), planning/execution accuracy with overlap-free timing confidence, and equivalent-period comparisons under Room schema 8.
- Added adaptive Material 3 `AnalyticsScreen` (compact, medium and expanded layouts) with period selector (Today, Last 7 days, Last 30 days, Current week, Previous week, Custom range), accessible progress indicators, metric definitions, deleted-history and rolling-notification caveats, privacy mode redaction, and saved state restoration.
- Added JVM (`AccountabilityAnalyticsTest`), Room (`AnalyticsRepositoryTest`) and Compose UI (`AnalyticsUiTest`) tests, synthetic screenshots (`007e-empty.png`, `007e-compact-populated.png`, `007e-expanded-populated.png`), and `docs/ACCOUNTABILITY_ANALYTICS.md`.

## Order 007F

- Completed final Milestone 007 accountability qualification under Room schema 8.
- Hardened analytics history-completeness detection (`supervision:history-deleted` marker on `deleteResolved`), per-task overlap-free activity attribution across multiple commitments, and UI notices for non-failure outcomes, partial/future period comparisons, inferred duration attribution and current-status historical semantics.
- Added `androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")` to address Android 14–16 `InputManager.getInstance()` test-framework reflection compatibility.
- Added end-to-end 10-step workflow tests, deleted-dismissed-history tests and 20/100/300-record scaled performance benchmarks (`AccountabilityEndToEndQualificationTest`), verified real API 31 emulator reboot recovery, and documented Milestone 008 boundaries in `docs/AI_INTEGRATION_READINESS.md`.

## Order 007F-R Phase Q

- Added transactional `accountability:history-deleted` completeness metadata in `AccountabilityRepository.deleteHistory()` (Room schema 8 retained, zero personal data retained) and surfaced coverage warnings in commitment and reporting analytics.
- Refined per-task activity attribution cursor in `AccountabilityAnalyticsEngine` to advance by `lastAllocatedEnd` rather than `commitment.to`, preventing double-counting on nested/overlapping windows without starving distinct subsequent activities.
- Enforced stricter owner-configured assistance intervals (`limits.gap(policy)`) across both reminder and supervision pathways for unsolicited notifications and automatic follow-ups while keeping explicitly agreed obligation reminders unblocked.
- Reconciled governance documentation to Development Program 008 — Human Agency (Directive 002), marking `docs/AI_INTEGRATION_READINESS.md` deferred to conditional Order 008H.

## Order 007F-R Phase V

- Restored official API 31 (`AXIS_V_API31`) and API 36 (`AXIS_T0_API36`) AOSP emulator environments and qualified `a7967942da5b07c145d42f1312cf73b001f8a7ed` without modifying application source code.
- Verified 112 JVM tests, API 36 full instrumentation (82 passed, 5 opt-in skipped), API 31 instrumentation (81 passed, 5 opt-in skipped, 1 reproduced phone-viewport scroll defect in `SettingsContent`), live OS notification/tap/`am kill`/reboot recovery, and reminder provenance.

## Order 007F-R Phase V.1

- Corrected **D-V01** by adding `verticalScroll(rememberScrollState())` to `SettingsContent` in `SupervisorApp.kt` so all Settings controls and privacy toggles remain reachable on compact and font-scaled viewports.
- Updated `NavigationUiTest.dashboardPreferencesAreAvailable` to scroll to all Settings controls and verify toggling `"Simplify task titles and sensitive details"`.
- Verified 112 JVM tests, 0 lint errors (20 offline warnings), and full Android instrumentation suites on both API 31 and API 36 emulators (**82 passed, 5 opt-in skipped, 0 failures** each).


## Order 008A — Human Agency checkpoint audit and authority foundation

- Added source-backed reconciliation (`docs/CP_007E_RECONCILIATION.md`), exhaustive core/mutation-authority audit (`docs/HUMAN_AGENCY_CORE_AUDIT.md`), and sanitized 30-day Phase 0 protocol (`docs/AGENCY_BASELINE_PROTOCOL.md`).
- Added pure-Kotlin read-only `domain/DecisionAuthority.kt` projection distinguishing Suggestion (with verified provenance), Owner-endorsed decision, Current recorded action (with linked/separate/unknown relationship), and Unknown state under Room schema 8.
- Updated Command Center, Adaptive Command Center, Dedicated Dashboard, SupervisionPanel, and AccountabilityScreen so active timers never hide owner-endorsed plans and unaccepted proposals are clearly labeled as suggestions with explicit provenance.
- Clarified `"Checkpoint response rate"` and neutral acceptance interpretation in `AnalyticsScreen` without altering any CP-007F-R analytics formulas or markers (A09).
- Hardened `NavigationUiTest.dashboardPreferencesAreAvailable` with semantic switch selection and always-active JUnit assertions, and verified 118 JVM tests + 90 instrumentation cases (85 passed, 5 opt-in skipped, 0 failed) on API 31 and API 36.


## Order 008A.1 & 008A.2 — Bounded closure and concurrent notification delivery correction

- Completed direct SHA-256-verified reconciliation against `02_Product_Requirements_v0.1.docx` and `03_Software_Technical_Specification_v0.1.docx` in `docs/CP_007E_RECONCILIATION.md`.
- Excluded `personal_command_center.xml` from both `<cloud-backup>` and `<device-transfer>` in `res/xml/data_extraction_rules.xml` and verified all 8 exclusions in `TaskRepositoryTest`.
- Corrected defect **D-008A-03** (concurrent duplicate supervisory notification-post calls across independent coordinator instances) using atomic schema-8 delivery claims (`supervision:claiming:<id>`, 60s TTL, token-guarded cleanup) in `InterventionStorage.kt` and `SupervisionCoordinator.kt`, without holding DB transactions during `NotificationManager.notify(...)` or inflating notification analytics counts.
- Added deterministic concurrency, pre-delivery failure/retry, and stale-token cleanup tests in `ProactiveSupervisionIntegrationTest.kt`; verified 118 JVM tests, 5/5 repeated concurrency runs on API 31 & 36, and full 92-test sequential instrumentation suites (87 passed, 5 opt-in skipped, 0 failures) on both emulators.


## Order 008B — Minimal behavioral observation and evidence

- Added `docs/BEHAVIORAL_OBSERVATION_CONTRACT.md` (source/field map, no-migration decision record, separate `intervention_restrictions` control contracts, and focused inherited notification risk review) and updated `docs/AGENCY_BASELINE_PROTOCOL.md` with the minimal owner walkthrough.
- Added pure-Kotlin read-only `domain/BehavioralObservation.kt` projection linking commitments and activities strictly by `taskId` with signed early/late initiation differences, explicit ambiguity handling, DST accuracy, neutral non-completed outcomes, and explicit `Unknown` cue semantics.
- Added opt-in collapsible `"Behavioral evidence"` panel in `ActivityHistory` (`ActivityScreens.kt` / `SupervisorApp.kt`) supporting compact and expanded layouts, privacy-mode redaction, and zero database writes under Room schema 8.
- Added `BehavioralObservationTest` (5 JVM tests) and `BehavioralObservationUiTest` (instrumentation); verified 123 JVM tests, 0 lint errors (20 offline warnings), and 93 instrumentation cases (88 passed, 5 opt-in skipped, 0 failures) sequentially on both API 31 and API 36.


## Order 008C — Notification integrity (C0) and strategic decision support (C1)

- **C0:** Hardened notification delivery ownership (`completeNotificationDelivery` token fencing + per-ID monotonic tokens) and cross-pathway shared budget enforcement (`NotificationDeliveryLock.mutex` + `activeClaimTimes` across `SupervisionCoordinator` and `ReminderCoordinator`) under Room schema 8.
- **C1:** Added `docs/STRATEGIC_DECISION_CONTRACT.md`, pure read-only `domain/StrategicDecisionSupport.kt` (`DECISION_SUPPORT_VERSION = 1`, 0–3 distinct feasible options, conditional clarification separation, excluded-task explanations, greedy competing-deadline warning, DST accuracy), and `ui/DecisionSupportScreen.kt` (reachable from Command Center `"Decision options"`, separating `"Choose for review"` from explicit `"Propose commitment"` / `"Start activity"`, with privacy redaction and an honestly labeled session-only mission draft).
- Verified 129 JVM tests, 0 lint errors (12 offline warnings), 3/3 × 5 C0 targeted runs on API 31 & 36, and full 96-test sequential instrumentation suites (91 passed, 5 opt-in skipped, 0 failures) on both emulators.


## Order 008C.1 — Durable strategic objectives and daily mission

- Executed owner-authorized additive Room migration **8 → 9** (`AutoMigration(from = 8, to = 9)`, `app/schemas/.../9.json`) adding `strategic_objectives` and `daily_missions` without destructive fallback or alteration to existing tables.
- Added `domain/StrategicMission.kt`, `data/StrategicMissionStorage.kt` (transactional compare-and-set revision checks, idempotent duplicate saves, `UNIQUE(localDate)` single-mission-per-day constraint, originating `zoneId` preservation, soft-link health & detachment), and durable Daily Mission + Strategic Objectives controls in `ui/DecisionSupportScreen.kt` with explicit `"Save daily mission"` action, yesterday's review without silent carryover, and full `simplifyPrivacy` redaction.
- Documented schema-9 contract and bounded C0 evidence clarification in `docs/STRATEGIC_DECISION_CONTRACT.md` §5.
- Added `StrategicMissionTest` (3 JVM), `StrategicMissionRepositoryTest` (populated `8 → 9` migration + restart/concurrency/link-detachment instrumentation tests), and extended `DecisionSupportUiTest`; verified 132 JVM tests, 0 lint errors (12 offline warnings), and full 98-test sequential instrumentation suites (93 passed, 5 opt-in skipped, 0 failures) on API 31 and API 36.


## Order 008D — Action, maintenance and recovery

- Reconciled original `CM01–CM10` entry-gate requirements and documented the exact C0 lock/transaction/lease trace in `docs/STRATEGIC_DECISION_CONTRACT.md` §6 (explicitly recording CM03 OS force-stop runtime gap and CM07 missing local export).
- Added pure-Kotlin `domain/ActionMaintenanceRecovery.kt` (`ACTION_MAINTENANCE_CONTRACT_VERSION = 1`) and collapsible `"Action, maintenance & recovery"` panel in `ui/DecisionSupportScreen.kt` under Room schema 9 (zero extra taps on normal flows, zero new tables/permissions/notifications, full `simplifyPrivacy` redaction):
  - **D1:** Separates mission, commitment, task status, and overlap-free session duration from explicit owner-declared outcome evidence; adds clearly labeled session-only next-action and completion-criterion drafts.
  - **D2:** Read-only `TaskPlanning.recurrenceDays` maintenance overview with DST-safe canonical occurrence key preview and zero artificial overdue debt (honestly dispositioned **PARTIAL** pending future Schema-10 approval).
  - **D3:** Neutral protected recovery & intentional recreation summary, monotonic-vs-uncertain timer resumption assessment, and preview-only 9×4 functional context selector keeping all legacy entries `Unknown` (`Unplanned != Displacement`).
- Authored `docs/ACTION_MAINTENANCE_RECOVERY_CONTRACT.md` (including bounded Schema-10 persistence proposal and walkthrough), added 4 JVM tests (`136/136` passing, 0 lint errors), and recorded physical-first device inventory/isolation status (Acer Iconia P10-11 Evolution X API 35 blocked by §3 live User-0 isolation; OPPO Reno2 F LineageOS not attached).


## Order 008D.1 — Operational persistence (Room schema 10), FR-10 export, QUAL variant & P3 lease fix

- **Q0:** Added isolated debug qualification build type `qual` (`app.personalsupervisor.qual`, `"Supervisor — QUAL"`, `-PtestBuildType=qual`) with separate sandbox, provider authority, and dynamic receiver permission.
- **P3:** Added process-wide `NotificationDeliveryLock.liveDeliveryMutex` + `liveSupervisionPostAt` to prevent duplicate OS posts or shared-budget bypass when a live claimant stalls past the 60s DB claim TTL (verified with deterministic barrier + injected-clock test).
- **P1:** Executed additive Room migration **9 → 10** (`AutoMigration(from = 9, to = 10)`, `10.json`) adding `task_execution_specs`, `recurrence_rules`, `recurrence_occurrences` (`UNIQUE(ruleId, scheduledLocalDate)`), and `activity_functional_context`, wired into `OperationalViewModel` & `DecisionSupportScreen.kt` with task/activity delete cleanup and full `simplifyPrivacy` redaction.
- **P2:** Implemented FR-10 readable UTF-8 JSON local export (`data/DataExportRepository.kt` + Settings `"Export local data (JSON)"` with explicit privacy warning, SAF document picker, excluded device IDs/transient tokens, and cancel/error reporting).
- Verified 137 JVM tests, 0 lint errors (debug & qual), all 4 APKs, and physical Acer Iconia P10-11 (Evolution X API 35) QUAL suites (**15/15** targeted + **78/81** data/migration/export/concurrency with 3 opt-in skips, 0 failures) while live `app.personalsupervisor` remained 100% untouched. Unlocked Acer UI tests and OPPO Reno2 F remain unavailable/partial.


## Order 008E — Outcome feedback and after-action review

- Authored `docs/AGENCY_FEEDBACK_CONTRACT.md` (`AGENCY_FEEDBACK_VERSION = 1`, metric dictionary, coverage/deletion semantics, and zero-schema-11 reflection decision).
- Added pure-Kotlin `domain/AgencyFeedback.kt` (`buildFeedbackRange`, `deriveAgencyFeedback`) separating domain outcomes without cross-domain summing, treating zero denominators as insufficient evidence (`null`), handling 23h/25h DST days and partial/future periods, keeping legacy `AccountabilityAnalytics` unchanged, and marking cue provenance as not measurable in schema 10.
- Added owner-invoked `ui/AfterActionReviewScreen.kt` (discoverable via `"After-action review"` in `AnalyticsScreen`) with daily/weekly views, session-only optional reflection drafts, explicit `"Skip review"` / `"No change needed"` controls, zero DB writes, and full `simplifyPrivacy` redaction.
- Extended `DataExportRepository.kt` (E4) with non-secret owner notification limit & display preferences (`notificationFollowUpsLimit`, `notificationGapMinutes`, `notificationHourlyLimit`, `dashboardDensity`, `dashboardClock`).
- Verified 140 JVM tests (+3 in `AgencyFeedbackTest`), 0 lint errors (debug & qual), all 4 APKs, and targeted physical Acer QUAL export verification (`3/3` passed, live production package untouched).


## Order 008F — Integrated Personal Command Center

- Authored `docs/INTEGRATED_COMMAND_CENTER_CONTRACT.md` (`INTEGRATED_COMMAND_CENTER_VERSION = 1`, six-question architecture, freshness/loading/error semantics, write-path map).
- Added pure-Kotlin `domain/IntegratedCommandCenter.kt` (`deriveIntegratedCommandCenterSnapshot`) consolidating all six Directive §7 questions from existing projections without duplicating timers, lifecycles, or persistence under Room schema 10.
- Wired `IntegratedAgencyOverviewCard` into `AdaptiveCommandCenter.kt` & `SupervisorApp.kt` across Compact, Medium, and Expanded layouts with direct owner-invoked navigation (`"Mission & options"`, `"After-action review"`, `"Recovery"`), full visual & semantic privacy redaction, and zero hidden writes.
- Added `IntegratedCommandCenterTest` (+3 JVM) and `IntegratedCommandCenterUiTest` (Compose); verified 143 JVM tests, 0 lint errors (debug & qual), all 4 APKs, and full 81-test `app.personalsupervisor.data` QUAL suite on physical Acer Iconia P10-11 (`78/81`, live `app.personalsupervisor` untouched). Interactive unlocked Acer UI/SAF/relaunch and OPPO Reno2 F remain explicitly blocked before pilot readiness.


## Order 008F.1 — Integrated physical qualification closure

- Removed redundant `Owner-endorsed plan` line from `IntegratedAgencyOverviewCard` (`AdaptiveCommandCenter.kt`) after unlocked physical Acer UI testing caught duplicate labels in Expanded layout (`AuthorityUiTest`).
- Completed unlocked physical QUAL qualification on **Acer Iconia P10-11 (Evolution X API 35)**: **97 passed, 6 opt-in skipped, 0 failed** (`78/81` data + `19/22` UI) + live QUAL cold relaunch (`2491–2504 ms`, `20.6°C`).
- Completed physical QUAL data & live launch qualification on **OPPO Reno2 F (LineageOS 23.2 / Android 16 / API 36)**: `78/81` data (`0` failures, `84.204s`) + live QUAL cold relaunch (`2100–2994 ms`, `24.1°C`); OPPO Compose UI suite (`22` cases) blocked by Espresso `InputManager.getInstance()` harness incompatibility on LineageOS API 36 GSI. Live `app.personalsupervisor` remained 100% untouched on both devices.
