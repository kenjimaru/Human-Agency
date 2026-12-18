# Prioritized backlog

| Priority | Assignment | Status |
| --- | --- | --- |
| P0 | Offline task management, Room schema and backup protection | See Development Order 002 build log |
| P1 | Qualify T1 on the Samsung and OPPO primary targets and verify the minimum API | Pending device availability |
| P1 | Define daily planning acceptance criteria and reuse the offline task data model | Proposed next assignment |
| Later | Refine remaining product features and peripheral requirements | Pending scope |
| P1 | Order 006A continuous weekly simulation and planner correction | Implemented. See [weekly validation](WEEKLY_PLANNING_VALIDATION.md). |
| Later | Consider multiple independent work windows and deadline-aware backtracking | Documented limitations. Existing conflicts and explicit alternatives remain available. |
| P1 | Order 006B visual design system and navigation | Implemented. Shared themes, status indicators, adaptive navigation and reusable presentation components preserve existing workflows. |
| P1 | Order 006C main command center | Implemented. The dashboard now presents current objective, recommendation, priorities, progress and quick actions from existing state. |
| P1 | Order 006D integrated daily timeline | Implemented. Daily Plan now combines planned revisions and actual activity in a navigable, testable timeline. |
| P1 | Order 006E immediate recovery system | Implemented. Recovery assessment, deterministic interventions, timer safeguards and opt-in history are available. |
| P1 | Order 006F adaptive tablet command center | Implemented. Expanded and medium panels, dedicated dashboard mode and display privacy preferences are available. |
| P1 | Order 006G final qualification | In progress as a partially qualified 0.5.0 candidate. Critical emulator and Acer qualification remain unavailable. |
| P1 | Order 007A commitment and accountability engine | Implemented. Commitments, checkpoints, reports, policy and Room schema 5 foundation are available; notification delivery remains subsequent scope. |

| P1 | 007B Progress reporting and checkpoint interaction | See [interaction documentation](ACCOUNTABILITY_INTERACTION.md) and build verification. |

## Order 007C notification delivery

Order 007C implementation and qualification evidence are recorded in [Notification scheduling](NOTIFICATION_SCHEDULING.md), the [build log](BUILD_LOG.md) and the [device matrix](DEVICE_MATRIX.md).


## Order 007D.1

Added a clock-injected proactive supervision domain evaluator. Integration and persistent proposal lifecycle remain future work. See docs/PROACTIVE_SUPERVISION.md.


## Order 007D.1-R1

Extended the supervision domain with delegated authority and context-sensitive intervention decisions. See docs/PROACTIVE_SUPERVISION.md for traceability and limitations.


## Order 007D.1-R2

Pure-domain safeguard verification is recorded in PROACTIVE_SUPERVISION.md. Caller integration and persistence remain future assignment requirements.


## Order 007D.2b

Added schema 7 intervention storage and transactional lifecycle updates. See docs/PROACTIVE_SUPERVISION.md for validation, retention and remaining integration work.

## Order 007D.2c.1

Proposal identity and transactional deduplication verified. Durable decline and cooldown enforcement and transactional commitment acceptance remain subsequent assignments. See [proactive supervision](PROACTIVE_SUPERVISION.md).

## Order 007D.2c.2

Persistent decline, cooldown and history deletion safeguards are implemented and verified. Transactional acceptance remains 007D.2c.3. Add legacy opaque-key cases to 007D.2e reconciliation testing.

## Order 007D.2c.3

Repository acceptance is implemented and verified. Authoritative revalidation remains 007D.2d and is required before exposing proactive acceptance in the production interface.

## Order 007D.2d

Authoritative supervision context and assignment revalidation are verified. Reconciliation, trigger scheduling and production UI integration remain subsequent work.

## Order 007D.2e

Explicit reconciliation and bounded persistence qualification are complete. Later integration must decide when to call reconciliation and handle unsupported historical context for non-assignment records.

## Order 007D.3

Command Center supervision review and assignment actions are implemented. Automatic trigger scheduling and proactive notification integration remain later assignments.

## Order 007D.4

Automatic supervision trigger selection, background WorkManager evaluation, privacy-preserving notification delivery, timing safeguards and Command Center notification navigation are implemented and verified under Room schema 8. Physical OPPO Reno2 F verification remains pending device availability; Galaxy A33 5G remains deferred by owner instruction.

## Order 007D.5

Proactive supervision qualification (Orders 007D.1–007D.4) is complete under Room schema 8. Six scheduling, notification-frequency, timing, trigger-recency and persistence-retention defects were identified and corrected. Full JVM (101), API 31/36 instrumentation (78 each), live OS notification/navigation/process-kill verification and Acer Iconia P10-11 repository/proactive verification (65) passed. Interactive unlocked tablet UI tests and OPPO Reno2 F live testing remain pending physical device availability/unlock; OPPO Espresso root cause was traced to transitive `espresso-core:3.5.0`. Galaxy A33 5G remains deferred.

## Order 007E

Offline deterministic accountability analytics (`domain/AccountabilityAnalytics.kt`, `data/AnalyticsRepository.kt`, `ui/AnalyticsScreen.kt`) are implemented and verified under Room schema 8. JVM (107), API 31/36 instrumentation (82 each), synthetic emulator screenshots and Acer Iconia P10-11 repository/analytics tests (66) passed. Unlocked physical tablet UI and OPPO Reno2 F live testing remain pending device unlock/attachment; Galaxy A33 5G remains deferred.

## Order 007F

Final Milestone 007 qualification was executed at `e99fb306d3550787116e12e4d1e53c8e07df71cc` under Room schema 8. Under Program 008 governance, `CP-007E` (`80233585bf4408b944ef67ec1d0752229d36cf02`) remains the established historical checkpoint pending formal successor sign-off.

## Order 007F-R — Phase Q

Revised inherited qualification resolved accountability history-deletion completeness (`accountability:history-deleted`), refined per-task overlap-free activity attribution (`lastAllocatedEnd`), enforced stricter owner-configured assistance intervals (`limits.gap(policy)`) across reminder and supervision pathways for unsolicited notifications and automatic follow-ups without delaying explicitly agreed obligation reminders, and reconciled governance documentation to Program 008 — Human Agency (deferring `docs/AI_INTEGRATION_READINESS.md` to conditional Order 008H). Fresh offline JVM suite (112 passed), debug/test APKs and lint (0 errors, 20 offline warnings) passed. Live API 31/36 emulator instrumentation was blocked in this workstation session by missing `kernel-ranchu` in `system-images/android-36/default/x86_64` and absence of an API 31 AVD; physical Acer/OPPO/A33 deployment remained deferred/untouched. Order 008A is not started and awaits Chief Constructor authorization.

## Order 007F-R — Phase V

Restored API 31 (`AXIS_V_API31`) and API 36 (`AXIS_T0_API36`) AOSP emulators and completed runtime qualification against `a7967942da5b07c145d42f1312cf73b001f8a7ed` (no application source changes). JVM (112 passed), API 36 (82 passed, 5 opt-in skipped, 0 failures), live OS notification/tap/`am kill`/reboot recovery, and reminder provenance audit passed. API 31 (`pixel_5` phone viewport) passed 81, skipped 5 opt-in, and reproduced 1 UI layout defect in `NavigationUiTest.dashboardPreferencesAreAvailable` (`SettingsContent` in `SupervisorApp.kt` lacks `verticalScroll`). Physical devices remained outside scope.

## Order 007F-R — Phase V.1

Corrected **D-V01** (`SettingsContent` `verticalScroll(rememberScrollState())` in `SupervisorApp.kt`) and updated `NavigationUiTest.dashboardPreferencesAreAvailable` to exercise scrolling and toggling of `"Simplify task titles and sensitive details"`. Verified JVM (112 passed), lint (0 errors, 20 offline warnings), targeted compact/font-scaled/expanded Settings tests on API 31, and full instrumentation suites on both API 31 and API 36 (**82 passed, 5 opt-in skipped, 0 failures** on each). Room schema 8 and all authority/privacy safeguards remain unchanged. Physical devices remain outside scope.


## Order 008A — Human Agency checkpoint audit and authority foundation

Completed exhaustive source-level audit (`docs/CP_007E_RECONCILIATION.md`, `docs/HUMAN_AGENCY_CORE_AUDIT.md`), sanitized 30-day Phase 0 protocol (`docs/AGENCY_BASELINE_PROTOCOL.md`), read-only `DecisionAuthority` projection (`domain/DecisionAuthority.kt`), UI authority/provenance labels across Command Center/Supervision/Accountability, neutral `"Checkpoint response rate"` label in Analytics (preserving CP-007F-R formulas), and Settings privacy-switch semantic hardening (`NavigationUiTest`). Verified 118 JVM tests, 0 lint errors (20 offline warnings), and 90 instrumentation cases (85 passed, 5 opt-in skipped, 0 failed) on both API 31 and API 36 emulators under Room schema 8. Original `02_Product_Requirements_v0.1.docx` and `03_Software_Technical_Specification_v0.1.docx` were unavailable on the workstation and remain explicitly marked not directly verified. Orders 008B–008H are not started.


## Order 008A.1 & 008A.2 — Bounded closure and concurrent notification delivery correction

Closed A12 with direct SHA-256-verified mapping of `02_Product_Requirements_v0.1.docx` and `03_Software_Technical_Specification_v0.1.docx` in `docs/CP_007E_RECONCILIATION.md`; added explicit `<exclude domain="sharedpref" path="personal_command_center.xml" />` to `res/xml/data_extraction_rules.xml` with packaged-XML regression test in `TaskRepositoryTest`; and corrected defect **D-008A-03** via atomic schema-8 delivery ownership (`supervision:claiming:<id>`) in `InterventionStorage.kt` and `SupervisionCoordinator.kt`. Verified 118 JVM tests, 0 lint errors (20 offline warnings), 5/5 repeated concurrency iterations on both API 31 and API 36, and full sequential instrumentation suites (**92 discovered: 87 passed, 5 opt-in skipped, 0 failures**) on both emulators. Order 008B is not started.


## Order 008B — Minimal behavioral observation and evidence

Implemented read-only `domain/BehavioralObservation.kt` and collapsible `"Behavioral evidence"` view in `ActivityHistory`, authored `docs/BEHAVIORAL_OBSERVATION_CONTRACT.md` (field/source map, metadata control contracts, no-migration decision, focused B09 notification risk review), updated `docs/AGENCY_BASELINE_PROTOCOL.md` with owner walkthrough, and added `BehavioralObservationTest` (5 JVM) + `BehavioralObservationUiTest` (instrumentation). Verified 123 JVM tests, 0 lint errors (20 offline warnings), and 93 instrumentation cases (88 passed, 5 opt-in skipped, 0 failures) sequentially on both API 31 and API 36 under Room schema 8. Order 008C is not started.


## Order 008C — Strategic direction and decision support

- **C0 (`7a6ad3d`):** Closed N-01 (fenced `completeNotificationDelivery` + per-ID monotonic anti-ABA tokens) and N-02 (process-wide `NotificationDeliveryLock.mutex` + `activeClaimTimes` shared-budget serialization across `SupervisionCoordinator` and `ReminderCoordinator`), verified 3/3 × 5 tests on both API 31 and API 36.
- **C1:** Authored `docs/STRATEGIC_DECISION_CONTRACT.md`, implemented pure `domain/StrategicDecisionSupport.kt` (`DECISION_SUPPORT_VERSION = 1`) and `ui/DecisionSupportScreen.kt` (0–3 feasible options, conditional clarification, excluded explanations, competing-deadline warning, session-only mission draft, privacy redaction), and added `StrategicDecisionSupportTest` (6 JVM) + `DecisionSupportUiTest` (instrumentation). Verified 129 JVM tests, 0 lint errors (12 offline warnings), and 96 instrumentation cases (91 passed, 5 opt-in skipped, 0 failures) sequentially on both API 31 and API 36 under Room schema 8. C01 is explicitly dispositioned **partial** pending separate owner approval of schema-9 independent mission persistence. Order 008D is not started.


## Order 008C.1 — Durable strategic objectives and daily mission

Executed owner-authorized additive Room migration **8 → 9** (`AutoMigration(from = 8, to = 9)`, `app/schemas/.../9.json`), implementing `domain/StrategicMission.kt`, `data/StrategicMissionStorage.kt`, `StrategicMissionViewModel`, and explicit save/edit/defer/clear/detach/delete controls for durable strategic objectives and one primary daily mission per `localDate` inside `ui/DecisionSupportScreen.kt` (closing C01 and amending C09). Added `StrategicMissionTest` (3 JVM), `StrategicMissionRepositoryTest` (2 instrumentation: populated `8 → 9` migration + persistence/restart/revision/dangling-link tests), and extended `DecisionSupportUiTest`. Documented bounded C0 evidence clarification in `docs/STRATEGIC_DECISION_CONTRACT.md` §5.3. Verified 132 JVM tests, 0 lint errors (12 offline warnings), and 98 instrumentation cases (93 passed, 5 opt-in skipped, 0 failures) sequentially on both API 31 and API 36. Order 008D is not started.


## Order 008D — Action, maintenance and recovery

Completed D0 entry-gate reconciliation of original `CM01–CM10` and exact C0 lock/transaction/lease trace in `docs/STRATEGIC_DECISION_CONTRACT.md` §6 (honestly recording CM03 OS force-stop runtime gap and CM07 missing local export). Implemented `domain/ActionMaintenanceRecovery.kt`, collapsible `"Action, maintenance & recovery"` panel in `ui/DecisionSupportScreen.kt`, `docs/ACTION_MAINTENANCE_RECOVERY_CONTRACT.md` (including bounded Schema-10 persistence proposal), `ActionMaintenanceRecoveryTest` (3 JVM), and CM05 DST/midnight/travel test in `StrategicMissionTest` (+1 JVM). Verified 136 JVM tests, 0 lint errors (12 offline warnings), APK builds, and unchanged schema 9 / 5 permissions. Physical runtime instrumentation was **blocked** by §3 isolation safeguards (Acer Iconia P10-11 Evolution X API 35 has live `app.personalsupervisor` v0.5.0 on User 0 and locked keyguard; OPPO Reno2 F LineageOS not attached over ADB; Galaxy A33 untouched; emulators discontinued per owner policy). Durable per-occurrence recurrence (D2/D03) is honestly dispositioned **PARTIAL** pending Schema-10 approval. Order 008E is not started.


## Order 008D.1 — Operational persistence (Room schema 10), FR-10 export, QUAL variant & P3 lease fix

Completed Q0 (`app.personalsupervisor.qual`, commit `23a682d3`), P3 (live notification lease serialization + barrier test, commit `cf15d7c7`), P1 (additive Room `9→10` migration `10.json` + durable `task_execution_specs`, `recurrence_rules`, `recurrence_occurrences`, `activity_functional_context` + UI + task/activity delete cleanup), and P2 (`DataExportRepository` FR-10 local UTF-8 JSON export + Settings SAF flow & warning dialog). Verified 137 JVM tests, 0 lint errors (debug 12 / qual 8 offline warnings), all 4 APKs (`debug`/`qual` + test APKs), and real physical QUAL runs on Acer Iconia P10-11 (Evolution X API 35): targeted **15/15 passed** (`12.107s`) and full `app.personalsupervisor.data` **81 discovered (78 passed, 3 opt-in skipped, 0 failed)** (`73.117s`) while live `app.personalsupervisor` (`appId=10595`, `ceDataInode=2338861`) remained 100% untouched. Unlocked Acer UI tests (`app.personalsupervisor.ui`, keyguard locked) and OPPO Reno2 F LineageOS (not attached) remain explicitly unavailable/partial. Order 008E is not started.


## Order 008E — Outcome feedback and after-action review

Authored `docs/AGENCY_FEEDBACK_CONTRACT.md`, implemented pure `domain/AgencyFeedback.kt` (`AGENCY_FEEDBACK_VERSION = 1`), added owner-invoked `ui/AfterActionReviewScreen.kt` (discoverable via `"After-action review"` in `AnalyticsScreen`, zero extra taps on normal flows, session-only optional reflection drafts, zero DB writes, full privacy redaction), extended `DataExportRepository.kt` with non-secret owner notification limit & display preferences (E4), and added `AgencyFeedbackTest` (+3 JVM tests including DST 23h/25h & 500-activity synthetic performance check). Verified 140 JVM tests, 0 lint errors (debug 12 / qual 8 offline warnings), all 4 APKs, unchanged Room schema 10, and targeted E4 export verification on physical Acer QUAL (`3/3` passed, live `app.personalsupervisor` untouched). Interactive unlocked Acer UI/SAF/relaunch and OPPO Reno2 F qualification remain deferred to the integrated 008F gate at latest. Order 008F is not started.


## Order 008F — Integrated Personal Command Center

Authored `docs/INTEGRATED_COMMAND_CENTER_CONTRACT.md`, implemented pure `domain/IntegratedCommandCenter.kt` (`INTEGRATED_COMMAND_CENTER_VERSION = 1`) answering all six Directive §7 questions, wired `IntegratedAgencyOverviewCard` into `AdaptiveCommandCenter.kt` / `SupervisorApp.kt` across Compact/Medium/Expanded with full visual & semantic privacy redaction, and added `IntegratedCommandCenterTest` (+3 JVM) + `IntegratedCommandCenterUiTest` (Compose). Verified 143 JVM tests, 0 lint errors (debug 12 / qual 8 offline warnings), all 4 APKs, unchanged Room schema 10 / 5 permissions, and full 81-test `app.personalsupervisor.data` QUAL suite on physical Acer Iconia P10-11 (Evolution X API 35) while live `app.personalsupervisor` remained untouched. Interactive unlocked Acer UI/SAF/relaunch (keyguard locked) and OPPO Reno2 F (not attached) remain **explicitly blocked**; integrated pilot readiness is **not** declared and Order 008G is not started.


## Order 008G — Device Amendment 01

Completed full automated QUAL qualification (`97 passed, 6 opt-in skipped, 0 failed` across `data` 78/81 + `ui` 19/22 + awake cold launch `1139 ms`) on primary permanent pocket device **Sony Xperia XZ3 SOV39** (LineageOS 22.2 / Android 15 / API 35) using ratified CP-008F (`0eccb651`) with zero code changes. **Nokia 6.1 Plus** (LineageOS 21 / API 34) deferred per owner (`"nokia later"`). **Acer Iconia P10-11** retains ratified `97/103` automated evidence. **OPPO Reno2 F** reassigned to entertainment/experimental. Manual G0 SAF/state-continuity/dedicated-keep-awake checks remain open prior to any voluntary real-data pilot.


## Order 008G — Sony Xperia XZ3 G0/T02 Manual Readiness & Pilot Handoff

Completed G0/T02 synthetic manual readiness walkthrough on **Sony Xperia XZ3 SOV39** (`app.personalsupervisor.qual`, `app.personalsupervisor` absent): verified manual timer + mission save, `am force-stop` + relaunch state continuity (`663 ms`, `Timing confidence: Measured`), `After-action review` + `Skip review`, live Privacy Mode redaction, Settings FR-10 SAF export (`2275 bytes`) + cancel, and synthetic record cleanup. Authored `docs/OWNER_OPERATING_GUIDE.md` for normal use, manual JSON export for AI-assisted analysis, and voluntary G1 pilot handoff. Nokia 6.1 Plus remains deferred; real-data collection has **not** started.


## Order 008F.2 — CP-008F.2 Corrective Command Center Polish & Universal Deployment

Completed Phases P1.1–P1.3b and P2.1–P2.2b on `polish/008f2-p1.1`..`p1.3`, fast-forward merged into `main` (`ffc0f0cd`), and deployed `Human Agency` (`app-debug.apk`, `0.5.0`/`5`, Room schema 10) to **Sony Xperia XZ3 SOV39** (`QUAL` removed) and **Acer Iconia P10-11** (`QUAL` retained untouched). Host verification: 148/148 JVM tests, 0 lint errors; physical UI QUAL: 24/27 (+3 opt-in skips, 0 failures) on both devices. Voluntary 008G field evaluation remains `NOT STARTED / NOT ASSESSED`; 008H.1 one-way sync not started.


## Order 008F.3, 008H.1 & 008I.1 — `CP-008I.1` Design System, Local Sync, Sleep Logs & Maintenance Tab

Fast-forward merged `008F.3` (Calm Precision design system + D1.2 micro-polish), `008H.1` (deterministic SAF snapshot sync export/import overwrite), and `008I.1` (Room schema 10→11 `sleep_logs` + `MIGRATION_10_11`, Sleep Logs & Analysis, Dedicated Maintenance Tab, Sync v11) into `main` (`dcbe771f`, `156/156` JVM, `0` lint errors, `SleepMigrationTest` `1/1` & `24/27` UI QUAL on Acer). In-place upgraded `Human Agency` (`E898B56C...`) on **Acer Iconia P10-11** (`ceDataInode=2338861` preserved, clean launch `3645 ms`); **Sony Xperia XZ3 SOV39** (`QV713TCL1L`) is pending reconnection for its in-place upgrade.


## Order 008J.1 — `CP-008J.1` 1-Tap Habit Tracker & Plain-English UX Simplification

Fast-forward merged `feat/008j1-habits-ux-simplification` (`3ff8f3b2`, schema 11→12 `habits`/`habit_checkins` + `MIGRATION_11_12`, Sync v12, `HabitsScreen`, `TodayHabitsCard`, collapsible `"More tools & supervision"`, plain-English copy cleanup; `161/161` JVM, `0` lint errors, `HabitMigrationTest` `1/1` & `24/27` UI QUAL on Acer) into `main`. In-place upgraded `Human Agency` (`856E4D88...`) on both **Acer Iconia P10-11** (`ceDataInode=2338861` preserved, `3435 ms`) and **Sony Xperia XZ3 SOV39** (`ceDataInode=1876518` preserved, `1506 ms`).
