# Proactive supervision domain

Order 007D.1 provides a pure clock-injected Kotlin evaluator. Callers supply triggers, planning blocks, eligibility, explicit obstacle reports, activity state, timing confidence, cooldown and declined task identities. The engine returns a structured decision and optional proposed assignment. It never accepts a commitment or mutates a plan or task.

Triggers cover working-day start, completion, missing active commitment, deadline, activity overrun, missed checkpoint, reported obstacle, stale or infeasible plan, changed availability and explicit review. Scheduling and context observation are future work.

The evaluator first checks assistance, quiet hours, pause, protected periods and cooldown. Immediate conflicts precede unanswered checkpoints and reported obstacles. Active activity review precedes deadline review and assignment generation. A running activity suppresses unrelated suggestions. Equal candidate blocks are ordered by start and task ID. A candidate must refer to an active eligible task, fit available minutes, meet its deadline and avoid protected blocks. Declined tasks remain excluded until an explicit review is requested. The caller supplies material changes, blocked IDs and cooldown state.

Level 0 disables supervision. Other levels use the same safe selection in this domain increment. Level-specific directness and structured follow-up behavior are future work. Missing activity data is not treated as avoidance. Uncertain timing requests clarification. Assignments contain planner reason, estimated duration, deadline, window, uncertainty and expiry. The planner owns candidate ranking and feasibility inputs.

The component is not connected to the interface, persistent history, background events or notifications. The caller must supply accurate context and enforce proposal lifecycle when those integrations are added. Synthetic tests validate software decisions, not behavioral effectiveness.
