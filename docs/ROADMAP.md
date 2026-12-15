# Roadmap

| Milestone | Outcome | Status |
| --- | --- | --- |
| T0 | Native bootstrap, startup dashboard, debug APK, host tests and hardware evidence | Delivered in Development Order 001 |
| T1 | Offline Room-backed task workflow and reactive dashboard | Development Order 002 |
| Proposed next | Qualify T1 on the primary phones and define the first daily planning workflow | Awaiting authorization and acceptance criteria |
| Later | Timers, activity tracking, inspections, voice, adaptive support, synchronization and device integrations | Order and scope to be confirmed |

Order 007B adds touch-based accountability interaction and typed commands. Proactive notifications and voice reporting remain subsequent assignments. See [Accountability interaction](ACCOUNTABILITY_INTERACTION.md).

## Order 007C notification delivery

Order 007C adds opt-in local notification delivery and one-time background scheduling to accountability. Device-specific qualification remains tracked in the [device matrix](DEVICE_MATRIX.md).


## Order 007D.1

Added a clock-injected proactive supervision domain evaluator. Integration and persistent proposal lifecycle remain future work. See docs/PROACTIVE_SUPERVISION.md.


## Order 007D.1-R1

Extended the supervision domain with delegated authority and context-sensitive intervention decisions. See docs/PROACTIVE_SUPERVISION.md for traceability and limitations.


## Order 007D.2b

Added schema 7 intervention storage and transactional lifecycle updates. See docs/PROACTIVE_SUPERVISION.md for validation, retention and remaining integration work.

## Order 007D.2e

007D.2 repository implementation has been qualified through explicit reconciliation. Command Center and automatic background or delivery integration remain later milestones.

## Order 007D.3

007D.3 adds the owner-operated supervision workflow to the existing Command Center. Background trigger generation and notification integration remain subsequent milestones.

007D.4 connects automatic supervision triggers, WorkManager background evaluation and privacy-preserving notification delivery to the Command Center while preserving Room schema 8 and owner-controlled acceptance.

007D.5 qualifies the proactive supervision subsystem (007D.1–007D.4), resolves six scheduling, notification-consistency, timing, trigger and persistence defects, and confirms readiness for bounded Milestone 007D acceptance subject to physical unlocked/attached device limitations.

007E adds offline deterministic accountability analytics over Room schema 8 with commitment, progress reporting, supervision outcome, planning/execution and period-comparison views across compact, medium and expanded layouts.

007F completed inherited Milestone 007 qualification and performance benchmarking under Room schema 8 (`e99fb30`).

007F-R Phase Q reconciles inherited analytics integrity, unsolicited notification cadence authority, and governance transition to **Development Program 008 — Human Agency** (Directive 002). Prior conversational AI 008 planning is deferred to conditional Order 008H. Next bounded engineering order after Chief Constructor sign-off is Order 008A (checkpoint audit and authority foundation).


## Order 008A — Human Agency foundation

Order 008A establishes the verified CP-007F-R core audit, read-only decision-authority distinction (Suggestion vs Owner-endorsed vs Current recorded action vs Unknown), neutral analytics wording (A09 parity with CP-007F-R), and sanitized Phase 0 behavioral baseline protocol under Room schema 8 (`app.personalsupervisor` v0.5.0). Proposed next bounded order (awaiting owner authorization): **008B — Minimal Behavioral Observation & Evidence Hygiene** (backup XML hardening for `personal_command_center.xml`, deletion/metadata-reset clarity, and manual baseline friction review before any schema 9 proposal).


## Order 008B — Minimal behavioral observation and evidence

Order 008B delivers a zero-migration, zero-write read-only behavioral evidence view inside `ActivityHistory`, strict `taskId`-only linking with ambiguity/early-start/DST honesty, private manual-note baseline walkthrough, metadata control contracts, and focused inherited notification risk review under Room schema 8. Proposed next bounded order (awaiting owner authorization): **008C — Strategic Direction and Decision Support** (minimal daily mission, up to three feasible options with rationale/uncertainty, and explicit choose/modify/defer without AI).


## Order 008C — Strategic direction and decision support

Order 008C closes inherited notification risks N-01/N-02 (Work Package C0) and delivers a deterministic, owner-invoked 0–3 option strategic decision workflow (`domain/StrategicDecisionSupport.kt`, `ui/DecisionSupportScreen.kt`, `docs/STRATEGIC_DECISION_CONTRACT.md`) under Room schema 8 (Work Package C1; C01 partial pending separate approval of independent durable mission/objective storage). Proposed next step: owner review of CP-008C and disposition of optional schema-9 mission/objective persistence before authorizing **Order 008D — Action, Maintenance and Recovery**.


## Order 008C.1 — Durable strategic objectives and daily mission

Order 008C.1 closes C01 (and amends C09) through an owner-authorized additive Room schema **8 → 9** migration adding `strategic_objectives` and `daily_missions` (`domain/StrategicMission.kt`, `data/StrategicMissionStorage.kt`, `StrategicMissionViewModel` in `ui/DecisionSupportScreen.kt`) with compare-and-set revision checks, soft-link detachment, privacy redaction, and zero new notifications/commitments/permissions. Proposed next bounded order (awaiting owner sign-off of CP-008C): **Order 008D — Action, Maintenance and Recovery**.


## Order 008D — Action, maintenance and recovery

Order 008D reconciles original `CM01–CM10` and C0 traces, adds pure-Kotlin execution/outcome review, read-only `recurrenceDays` maintenance overview, and recovery/recreation/optional-functional-context preview under Room schema 9 (`domain/ActionMaintenanceRecovery.kt`, collapsible panel in `ui/DecisionSupportScreen.kt`, `docs/ACTION_MAINTENANCE_RECOVERY_CONTRACT.md`), and adopts the owner-directed physical-device-first qualification strategy. Durable recurrence occurrences, persistent next-action/functional-context fields (proposed Schema 10), readable local export (FR-10/CM07), and isolated physical instrumentation (separate test `applicationIdSuffix` or explicit Acer upgrade authorization + OPPO attachment) await owner disposition before Order 008E.


## Order 008D.1 — Operational persistence (Room schema 10), FR-10 export & physical QUAL

Order 008D.1 delivers the isolated `app.personalsupervisor.qual` qualification package, closes P3 live notification lease serialization, executes additive Room migration **9 → 10** (`task_execution_specs`, `recurrence_rules`, `recurrence_occurrences`, `activity_functional_context`), closes FR-10 readable UTF-8 JSON local export, and qualifies the full 81-test data/migration/export/concurrency suite on physical Acer Iconia P10-11 (Evolution X API 35) without touching live `app.personalsupervisor`. Unlocked Acer UI qualification and OPPO Reno2 F (LineageOS) runtime qualification await device unlock/attachment before owner ratification of CP-008D and authorization of **Order 008E — Reflection, Analytics and Longitudinal Agency Review**.


## Order 008E — Outcome feedback and after-action review

Order 008E delivers `AGENCY_FEEDBACK_VERSION = 1` (`domain/AgencyFeedback.kt`), the optional daily/weekly `AfterActionReviewScreen` (reachable from `AnalyticsScreen`, zero DB writes, full privacy redaction), and E4 FR-10 export completeness for non-secret owner notification limit & display preferences under Room schema 10. Outstanding interactive physical UI/SAF/relaunch gates on Acer and OPPO remain explicitly carried forward to the integrated **Order 008F** qualification gate at latest (awaiting Chief Constructor review and owner authorization).


## Order 008F — Integrated Personal Command Center

Order 008F consolidates Orders 008A–008E into one shared six-question `IntegratedCommandCenterSnapshot` (`domain/IntegratedCommandCenter.kt`, `AdaptiveCommandCenter.kt`, `docs/INTEGRATED_COMMAND_CENTER_CONTRACT.md`) under Room schema 10 and passes full host JVM (`143/143`), lint (`0` errors), and physical Acer `data` QUAL verification (`78/81`). Integrated pilot readiness and **Order 008G** field evaluation remain **blocked** until unlocked Acer UI/SAF/relaunch and OPPO Reno2 F compact QUAL qualification complete (or the owner explicitly amends hardware coverage).


## Order 008G — Device Amendment 01

Primary permanent pocket device **Sony Xperia XZ3 SOV39** (LineageOS 22.2 / API 35) passed full automated QUAL qualification (**`97/103`**, `0` failures) on ratified CP-008F (`0eccb651`), matching **Acer Iconia P10-11** (`97/103`). **OPPO Reno2 F** is reassigned to experimental/entertainment hardware. **Nokia 6.1 Plus** (LineageOS 21 / API 34) qualification and manual G0 SAF/state-continuity checks remain open before voluntary real-data field evaluation (008G).


## Order 008G — Ready for Voluntary Pocket Pilot (Sony Xperia XZ3)

**Sony Xperia XZ3 SOV39** (`app.personalsupervisor.qual`, Room schema 10) completed G0/T02 manual readiness (force-stop/relaunch continuity, FR-10 SAF export/cancel, live privacy redaction, review/skip, synthetic cleanup) and [Owner Operating Guide](OWNER_OPERATING_GUIDE.md) is ready. Voluntary real-data pilot start remains at owner discretion; **Nokia 6.1 Plus** remains deferred until attached. Order 008H is not started.
