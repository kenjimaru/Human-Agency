# Weekly planning validation

Development Order 006A extends the original seven-day smoke test with a continuous synthetic week, 23–29 March 2026 in Europe/Prague. The harness injects a fixed clock at each evaluation and retains task IDs, actual records, explicit remaining estimates, settings and accepted snapshots between days. Rerun it with:

```powershell
.\gradlew.bat :app:testDebugUnitTest --offline --tests '*WeeklyPlanningTest' --tests '*ContinuousWeeklyPlanningTest'
```

The JVM report records the local evaluation time, scheduled work by objective, next action, recorded time and conflict messages. The figures below are simulated inputs and observed planner outputs. Behavioral and psychological effectiveness requires separate evidence.

| Day and scenario | Initial proposal | Simulated actuals and changed inputs | Expected and observed replanning |
| --- | --- | --- | --- |
| Mon 23 · Academic and household work | Household 30 min first, academic 100 min | Household work 30 min, then explicit completion | Academic became next. Household disappeared from candidates. No conflict. |
| Tue 24 · Competing deadlines and interruption | Competing assignment 45 min before its 10:30 deadline, academic 100 min | Assignment work 15 min. A fixed call was added at 09:15–10:00. The owner entered 30 min remaining. | The call became next. The proposal fit the remaining 30 min before the deadline and kept the task pending. The 09:00 snapshot stayed intact. |
| Wed 25 · Missed daily objective | Overdue assignment 30 min first, academic 100 min | No more assignment work on Tuesday. Wednesday added 30 min with uncertain duration. Explicit completion followed the replan. | The assignment stayed overdue and next until completion. The uncertain record did not reduce the 30-minute estimate. Academic work shrank to 70 min, with 30 min unscheduled. |
| Thu 26 · Reduced capacity and missing information | Academic 100 min first. Short errand unscheduled. Missing estimate flagged. | Work end moved to 10:30. Reported energy was 3 and academic effort was 8. The 20-minute errand was completed after replanning. | The errand became next and fit. The academic effort conflict and missing estimate stayed visible. |
| Fri 27 · Recreation above budget | Academic 100 min first, with recreation budget of 45 min | Logged 85 estimated recreation minutes, restored normal hours and left energy unknown. | Academic stayed next. The planner retained all 85 recorded minutes, proposed no additional recreation and disclosed uncertainty. |
| Sat 28 · Irregular hours and early completion | Work window 11:00–15:00. Academic 100 min first. Major objective received 5 of 120 min in the proposal. | The owner chose the major objective, logged 25 min and explicitly completed it ahead of its Sunday deadline. A separate 30-minute record began at 23:45. | The completed objective left the queue. The revised plan fit 90 academic minutes and flagged the remaining 10. Accounting allocated 15 overnight minutes to Saturday. |
| Sun 29 · Infeasible workload and midnight carryover | Academic 100 min first. The 600-minute workload had 120 nominal minutes available before its deadline and received no slot. | The previous night's record contributed 15 min. The owner logged 20 min on the oversized objective and requested a replan. | Recorded time rose to 35 min. The nominal shortfall grew from 480 to 500 min and all 600 min remained unscheduled. Academic work shrank to 95 min. Recorded effort alone did not alter the estimate. |

Every initial and revised schedule is checked against sleep, fixed commitments and recovery periods. The JVM harness retains accepted snapshots separately from proposals. The Android repository test separately checks that recalculation preserves the actual accepted row and its payload until explicit replacement.

## Defect and remaining limits

A focused regression first failed against planner v1. A ranked candidate with 30 seconds before its deadline advanced the cursor 30 seconds even though the planner could allocate no whole minute to it. Planner v2 checks whether a candidate fits at least one minute before selecting it. The next feasible task now starts at the original cursor, and the short-deadline task remains visible as unscheduled.

Greedy allocation can still miss a feasible deadline. In the focused 09:00–10:00 test, 30 minutes of higher-ranked work and a break occupy the time before a shorter task's 09:35 deadline. Selecting the shorter task explicitly fits both. The automatic proposal exposes the omission. The scheduler has no backtracking, and nominal deadline slack excludes competition, breaks, recreation and buffers.

Saturday and Sunday use a shortened 11:00–15:00 window. Commitments can split that window, but independent morning and evening work sessions and recurring weekday-specific windows cannot be represented directly. The fixture applies the weekend availability explicitly. Changing this model is a separate scheduling decision.
