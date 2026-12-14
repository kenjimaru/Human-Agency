# CP-007E & CP-007F-R — Source-Backed Product and Technical Reconciliation

**Project:** Personal Dashboard / Personal Command Center (`app.personalsupervisor`)  
**Audit Date:** 2026-12-14  
**Historical Checkpoint:** CP-007E (`80233585bf4408b944ef67ec1d0752229d36cf02`)  
**Current Qualified Baseline:** CP-007F-R (`2b9c5ac83778920e7cc2b0b040441d7840532dfb`)  
**Governing Direction:** Directive 002 — Human Agency (sanitized engineering requirements HA-01–HA-10)

## 1. Evidence Scope and Missing Input Disclosure

- **Direct source and test inspection:** Performed on the live local repository at `C:\Users\Isamu\Documents\ChatGPT\App dev` (`HEAD = 2b9c5ac83778920e7cc2b0b040441d7840532dfb`, clean `main`, Room schema 8, 41 Kotlin files under `app/src/main/java/app/personalsupervisor/`).
- **Missing input disclosure (Development Order 008A §2.6):** The original owner-supplied `.docx` specifications `02_Product_Requirements_v0.1.docx` and `03_Software_Technical_Specification_v0.1.docx` were **not present** on the workstation (searched repository, `Downloads`, `Documents`, `Desktop`, and `C:\Project\Productivity`). Direct clause-by-clause review of those two `.docx` files is therefore **not verified (source `.docx` unavailable)**. This reconciliation cross-checks the companion `CP-007E_Reconciliation.md`, in-repo `docs/PRD.md`, and `docs/SRS.md` against actual code and tests, without claiming complete reconciliation against the uninspected `.docx` originals.
- **Status terminology:** `verified` (confirmed in source and automated tests), `partial` (implemented within bounded scope; broader original criteria or physical qualification open), `not implemented` (absent in source), `deferred` (explicitly deferred by roadmap/owner), `not verified` (cannot be verified due to missing `.docx` input or unavailable hardware/OS mode).

## 2. Historical CP-007E State (Immutable Baseline)

CP-007E (`80233585bf4408b944ef67ec1d0752229d36cf02`, `Implement offline accountability analytics (Order 007E)`) is preserved as an immutable historical checkpoint:

- **Application & Schema:** `app.personalsupervisor`, version `0.5.0` (`versionCode = 5`), Room schema `8`, `minSdk = 31`, `targetSdk = 36`, `compileSdk = 36`.
- **Recorded CP-007E Verification (historical):** 107 JVM tests passed; API 31 and API 36 AOSP each 82 discovered (77 passed, 5 opt-in skipped); Acer Iconia P10-11 (API 35, locked) 66 repository/analytics cases (63 passed, 3 skipped); lint 0 errors / 22 warnings; `app-debug.apk` 33,438,489 bytes, SHA-256 `A2E3778525F9CFA391EC886500043F866299BB1099D170EA1F28519E1F51C99D`.
- Later changes from 007F, Phase Q, Phase V, and Phase V.1 are **not** attributed to CP-007E.

## 3. Dated Successor-Baseline Delta: CP-007F-R (2026-12-14)

Ancestry verified via `git merge-base --is-ancestor`: both CP-007E (`80233585bf4408b944ef67ec1d0752229d36cf02`) and Phase Q (`a7967942da5b07c145d42f1312cf73b001f8a7ed`) are direct ancestors of CP-007F-R (`2b9c5ac83778920e7cc2b0b040441d7840532dfb`).

| Stage | Commit | Actual Repository Delta (Source-Verified) |
| --- | --- | --- |
| Original 007F | `e99fb306d3550787116e12e4d1e53c8e07df71cc` | Added `supervision:history-deleted` marker on `InterventionRepository.deleteResolved()`, per-task overlap-free activity attribution, analytics partial/future/non-failure UI caveats, `espresso-core:3.6.1` in `androidTestImplementation`, E2E + scaled performance tests, and `docs/AI_INTEGRATION_READINESS.md`. |
| 007F-R Phase Q | `a7967942da5b07c145d42f1312cf73b001f8a7ed` | Added transactional `accountability:history-deleted` marker in `AccountabilityRepository.deleteHistory()` (`AccountabilityStorage.kt:349-356`); refined per-task activity cursor to advance by `lastAllocatedEnd` (`AccountabilityAnalytics.kt:357-397, 681-693`); enforced cross-pathway `limits.gap(policy)` for unsolicited supervision notifications (`SupervisionCoordinator.kt:201-218`) and automatic reminder follow-ups (`Reminders.kt:88`) while keeping agreed initial reminders unblocked; reconciled docs to Program 008 (deferring `AI_INTEGRATION_READINESS.md` to conditional Order 008H). |
| 007F-R Phase V | `76413bac61332466d2ada9bf9095acb9d376fa82` | Documentation-only runtime qualification commit (zero application source changes). Restored `AXIS_V_API31` (API 31) and `AXIS_T0_API36` (API 36), verified live OS notifications, process-kill/reboot WorkManager recovery, reminder provenance, and reproduced defect **D-V01** (`SettingsContent` non-scrollable on Pixel 5 viewport). |
| 007F-R Phase V.1 | `2b9c5ac83778920e7cc2b0b040441d7840532dfb` | Fixed **D-V01** by adding `verticalScroll(rememberScrollState())` to `SettingsContent` (`SupervisorApp.kt:371-374`) and updating `NavigationUiTest.dashboardPreferencesAreAvailable`. Verified 112 JVM tests (fresh pre-008A rerun passed), API 31 & API 36 full instrumentation (87 discovered: 82 passed, 5 opt-in skipped, 0 failed each), lint 0 errors / 20 offline warnings. |

## 4. Product Requirements Reconciliation (FR-01–FR-10)

*(Direct `.docx` wording of `02_Product_Requirements_v0.1.docx` is unverified due to missing file; status below reflects actual CP-007F-R source and tests mapped against companion FR summaries.)*

| ID | Status | Source Inspection | Automated Tests | Physical Qualification | Supported Boundaries & Actual Behavior |
| --- | --- | --- | --- | --- | --- |
| **FR-01** (Tasks & lifecycle) | `partial` | `domain/Task.kt`, `data/TaskDatabase.kt`, `data/RoomTaskRepository.kt`, `ui/TaskEditor.kt` | JVM + API 31/36 (`TaskRepositoryTest`) | Prior 002–005 on Acer/OPPO; deferred in 007F-R/008A | 5 statuses (`Pending`, `InProgress`, `Completed`, `Deferred`, `Cancelled`), `importance 0..10`, nullable `estimatedMinutes >= 0`, UTC `deadline` + local display, `goalId` stored as nullable text only (no `Goal` entity or planner weighting). |
| **FR-02** (Activity tracking & timer) | `partial` | `domain/Activity.kt`, `data/ActivityStorage.kt`, `ui/ActivityScreens.kt` | JVM + API 31/36 (`ActivityRepositoryTest`) | Prior 004 on Acer/OPPO; deferred in 007F-R/008A | Monotonic `BOOT_COUNT` + `elapsedRealtime` timer (`Measured` / `Estimated` / `Uncertain`), unique `activeSlot` index, overlap-free `allocationBetween`, manual entry with DST-gap rejection. No Directive 002 functional categories/intentionality taxonomy yet (deferred to 008D). |
| **FR-03** (Command Center & timeline) | `partial` | `ui/CommandCenter.kt`, `ui/AdaptiveCommandCenter.kt`, `ui/TimelinePresentation.kt`, `ui/AnalyticsScreen.kt` | JVM + API 31/36 (`NavigationUiTest`, `AnalyticsUiTest`, `SupervisionUiTest`) | Acer locked in 007E/007F; interactive tablet/phone deferred | Compact/medium/expanded adaptive layouts, dedicated dashboard mode (`FLAG_KEEP_SCREEN_ON` window-scoped), privacy simplification, range-only timeline, neutral unrecorded time. 008A clarifies authority roles without full 008F layout reorganization. |
| **FR-04** (Deterministic planning) | `partial` | `domain/Planning.kt`, `data/PlanningStorage.kt`, `ui/PlanningScreen.kt` | JVM + API 31/36 (`PlanningRepositoryTest`) | Prior 005 on Acer/OPPO; deferred in 007F-R/008A | `PLANNER_VERSION = 2`, 7-factor weighted greedy scheduler, tie-breaks `score DESC -> deadline ASC -> createdAt ASC -> id ASC`, protected sleep/commitments/breaks, recreation & buffer reservation, SHA-256 stale fingerprint. Single next recommendation (3-option ranker deferred to 008C). |
| **FR-05** (Commitments & accountability) | `verified` (core) / `partial` (physical) | `domain/Accountability.kt`, `data/AccountabilityStorage.kt`, `ui/AccountabilityScreen.kt`, `ui/AccountabilityViewModel.kt` | JVM + API 31/36 (`AccountabilityInteractionTest`, `AccountabilityEndToEndQualificationTest`) | Acer data-only in 007F; physical UI deferred | Explicit `Proposed -> Accepted -> InProgress -> Completed/Deferred/Cancelled/Superseded` lifecycle, transactional revision & checkpoint generation, zero non-owner writers of `Accepted`/`InProgress`. |
| **FR-06** (Progress reporting / voice) | `partial` / `deferred` (voice) | `domain/Accountability.kt:150-167`, `ui/AccountabilityScreen.kt` | JVM + API 31/36 (`AccountabilityInteractionTest`) | Data-only on Acer | Manual progress reports with `ProgressExecutionStatus`, `ObstacleClassification`, `progressPercent 0..100`, `remainingMinutes`, `note <= 500`. Speech/voice recognition is **not implemented** and deferred to conditional Order 008H. |
| **FR-07** (Background reminders & proactive supervision) | `partial` | `domain/Reminders.kt`, `domain/Supervision.kt`, `domain/SupervisionTriggers.kt`, `platform/ReminderCoordinator.kt`, `platform/SupervisionCoordinator.kt`, `platform/Android*.kt` | JVM + API 31/36 (`ReminderIntegrationTest`, `ProactiveSupervisionIntegrationTest`) + Phase V OS checks | Deferred; deep Doze unavailable on AOSP emulators | Best-effort WorkManager 2.10.1 (`KEEP`/`REPLACE`), 500 ms Room coalescing, 5-min review window, quiet/protected hours, cross-pathway `limits.gap(policy)` for unsolicited/follow-ups, private lock-screen notifications, no direct accept action. |
| **FR-08** (Reviews & analytics) | `partial` | `domain/AccountabilityAnalytics.kt`, `data/AnalyticsRepository.kt`, `domain/Recovery.kt`, `ui/AnalyticsScreen.kt` | JVM + API 31/36 (`AccountabilityAnalyticsTest`, `AnalyticsRepositoryTest`, `AnalyticsUiTest`) | Acer data-only in 007E/007F | Deterministic offline analytics (commitments, reporting, supervision, planning, period comparisons) + recovery engine. Dedicated daily/weekly reflection & optional subjective observations are **not implemented** (deferred to 008B/008E). |
| **FR-09** (Usage monitoring) | `not implemented` / `deferred` | Confirmed absent in `AndroidManifest.xml` and source | N/A | N/A | No `UsageStatsManager` or `PACKAGE_USAGE_STATS`. Deferred by Directive 002. |
| **FR-10** (Privacy, deletion, backup, export) | `partial` | `AndroidManifest.xml`, `res/xml/data_extraction_rules.xml`, `data/*Storage.kt`, `ui/DesignSystem.kt` | JVM + API 31/36 (`AccountabilityEndToEndQualificationTest`, `InterventionRepositoryTest`) | Deferred | `allowBackup="false"`, DB & `notification-consent.xml` excluded in `data_extraction_rules.xml`, zero `Log.*` calls, privacy mode redaction. **Gaps:** `personal_command_center.xml` not excluded in `data_extraction_rules.xml`; no full user data export or retained-metadata reset UI. |

## 5. Technical Specification, Gates (T0–T5), Releases (R0–R3), and v0.1 Entity Inventory

*(Direct `.docx` wording of `03_Software_Technical_Specification_v0.1.docx` is `not verified — source .docx unavailable`.)*

### 5.1 Original Entity Model Mapping (Schema 8)

| v0.1 Entity | Status | Actual Schema 8 Table / Type | Key Fields & Gaps |
| --- | --- | --- | --- |
| `Goal` | `not implemented` | None (`tasks.goalId: String?` only) | No `Goal` table, `valueWeight`, archive state, or planner linkage. |
| `Task` | `verified` | `tasks` (`TaskRow`, `Task.kt`) + `task_planning` (`TaskPlanningRow`) | UUID `id`, `title`, `description?`, `category?`, `goalId?`, `importance (0..10)`, `estimatedMinutes?`, `deadline?`, `status`, `createdAt`, `updatedAt`, `completedAt?`. |
| `ActivitySession` | `verified` | `activities` (`ActivityRow`, `Activity.kt`) + `activity_category_names` | UUID `id`, `taskId?`, `title`, `category`, `start`, `end?`, `actual?`, `method`, `confidence`, `activeSlot` (unique), `deviceId`, `elapsedAtStart?`, `boot?`. |
| `Commitment` | `verified` | `commitments` (`CommitmentRow`, `Accountability.kt`) | UUID `id`, `taskId?`, `planRevisionId?`, `objective`, `successCriteria?`, `proposedStart?`, `acceptedStart?`, `expectedDurationMinutes?`, `targetCompletion?`, `status`, `origin`, `created`, `accepted?`, `updated`, `completed?`. |
| `CheckIn` | `verified` (mapped) | `progress_checkpoints` + `progress_reports` (`AccountabilityStorage.kt`) | Mapped cleanly onto checkpoints (`scheduled`, `purpose`, `status`, `reportId?`, `responseWindowMinutes`) and reports (`executionStatus`, `obstacle?`, `progressPercent?`, `remainingMinutes?`, `note?`). |
| `DailyState` | `not implemented` | None (`recovery_history` stores opt-in recovery selections only) | No daily energy/mood/autonomy observation table; `planning_settings.energy` is a single nullable preference. |
| `InterventionEvent` | `verified` | `interventions` + `intervention_restrictions` (`InterventionStorage.kt`) | Interventions store `type`, `trigger`, `equivalenceKey`, `status`, `proposal` JSON, `expires`, `snoozedUntil?`, `resultingCommitmentId?`; restrictions store `cooldown`, decline keys, pause/resume, rolling notification metadata (2h pruned), and history-deleted timestamps. |
| `Preferences/consent` | `partial` | `planning_settings`, `accountability_policy`, `SharedPreferences("notification-consent")`, `SharedPreferences("personal_command_center")` | Split across 2 Room singletons and 2 SharedPreferences files; `personal_command_center.xml` missing from `data_extraction_rules.xml`. |

### 5.2 Historical Gates (T0–T5) & Releases (R0–R3) Disposition

| Gate / Release | Status | Source & Qualification Evidence |
| --- | --- | --- |
| **T0 / R0** (Bootstrap & foundation) | `partial` | Core Android 31–36 offline Kotlin/Compose/Room build verified; Samsung Galaxy A33 primary-phone deployment remains owner-deferred. |
| **T1** (Tasks, activity, dashboard, planner) | `verified` (emulator) / `partial` (physical) | Implemented in schemas 1–3 with full auto-migrations 1→8 verified in instrumentation; physical re-qualification deferred. |
| **T2 / R1** (Accountability, reminders, supervision, analytics) | `partial` | Implemented in schemas 4–8 with CP-007F-R emulator qualification; deep Doze unavailable on AOSP images; voice/AI and behavioral pilot not implemented. |
| **T3** (Voice & AI provider) | `not implemented` / `deferred` | Zero AI client, API key, voice, or `INTERNET` permission; deferred to conditional Order 008H. |
| **T4 / R2** (Behavioral pilot & usage monitoring) | `not implemented` / `deferred` | No usage monitoring; behavioral baseline protocol authored in 008A (`docs/AGENCY_BASELINE_PROTOCOL.md`), pilot not yet started. |
| **T5 / R3** (Tablet & ecosystem) | `partial` (tablet) / `deferred` (sync/desktop/wearables) | Adaptive compact/medium/expanded & dedicated dashboard implemented (006F); sync, Windows client, wearables, and shared-life features deferred. |
