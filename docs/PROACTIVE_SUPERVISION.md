# Proactive supervision domain

Order 007D.1 provides a pure clock-injected Kotlin evaluator. Callers supply triggers, planning blocks, eligibility, explicit obstacle reports, activity state, timing confidence, cooldown and declined task identities. The engine returns a structured decision and optional proposed assignment. It never accepts a commitment or mutates a plan or task.

Triggers cover working-day start, completion, missing active commitment, deadline, activity overrun, missed checkpoint, reported obstacle, stale or infeasible plan, changed availability and explicit review. Scheduling and context observation are future work.

The evaluator first checks assistance, quiet hours, pause, protected periods and cooldown. Immediate conflicts precede unanswered checkpoints and reported obstacles. Active activity review precedes deadline review and assignment generation. A running activity suppresses unrelated suggestions. Equal candidate blocks are ordered by start and task ID. A candidate must refer to an active eligible task, fit available minutes, meet its deadline and avoid protected blocks. Declined tasks remain excluded until an explicit review is requested. The caller supplies material changes, blocked IDs and cooldown state.

Level 0 suppresses unsolicited decisions. Level 1 provides assignment and planning advice. Level 2 adds checkpoint, obstacle and duration decisions. Level 3 adds start, transition and completion reviews. An explicit request can use these decision paths when unsolicited assistance is disabled. Quiet hours, temporary suspension and protected periods still apply. Missing activity data is not treated as avoidance. Uncertain timing requests clarification. Assignments contain planner reason, estimated duration, deadline, window, uncertainty and expiry. The planner owns candidate ranking and feasibility inputs.

The component is not connected to the interface, persistent history, background events or notifications. The caller must supply accurate context and enforce proposal lifecycle when those integrations are added. Synthetic tests validate software decisions, not behavioral effectiveness.

## Trigger and intervention traceability

| Trigger or input | Intervention and condition | Test | Limitation |
| --- | --- | --- | --- |
| WorkingDayBegins | InitialAssignment when a planner block is feasible | assignmentsAreFeasibleAndRequireExplicitAcceptance | Caller supplies planner blocks |
| CommitmentCompleted | NextAssignment with a feasible block | assignmentsAreFeasibleAndRequireExplicitAcceptance | Acceptance remains external |
| NoActiveCommitment | NextAssignment when a block fits | interventionPathsAndTriggers | Caller supplies task eligibility |
| ApproachingDeadline | PriorityReview | interventionPathsAndTriggers | Caller identifies important deadlines |
| ActivityOverrun | DurationReview, or TransitionRecommendation at level 3 with a conflicting accepted objective | activeSessionAndUncertainOverrunAreHandled, interventionPathsAndTriggers | Timing certainty and conflict are caller inputs |
| MissedCheckpoint | ClarificationRequest at level 2 or above | neutralDecisionsAndPriorityAreDeterministic | No reason for absence is inferred |
| Due checkpoint input | ProgressInquiry at level 2 or above | authorityLevelsAndExplicitRequest | Caller determines checkpoint due status |
| ReportedObstacle | ActivationSession, ObstacleResolution, or RecoveryRecommendation | neutralDecisionsAndPriorityAreDeterministic, interventionPathsAndTriggers | Caller provides reported obstacle |
| StaleOrInfeasiblePlan | ReplanningProposal | neutralDecisionsAndPriorityAreDeterministic | Does not alter accepted plans |
| ChangedAvailability | ReplanningProposal | interventionPathsAndTriggers | Caller detects changes |
| ExplicitRequest | NextAssignment or appropriate contextual review | authorityLevelsAndExplicitRequest | Protected time and suspension still apply |
| Accepted commitment at start | StartConfirmation at level 3 | interventionPathsAndTriggers | Caller supplies current commitment |
| Completion due input | CompletionConfirmation at level 3 | interventionPathsAndTriggers | Caller determines due status |
| Suppression or infeasibility | NoIntervention | boundariesCooldownAndUncertaintyAreRespected, assignmentsAreFeasibleAndRequireExplicitAcceptance | State persistence is outside this increment |

A previously declined task remains suppressed for unsolicited assignments until the caller updates the supplied decline set or the owner explicitly requests reconsideration. Cooldown, unresolved prerequisites, protected windows and availability are explicit inputs. The domain does not deliver notifications and cannot enforce platform delivery limits.
