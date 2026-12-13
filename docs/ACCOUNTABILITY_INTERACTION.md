# Accountability interaction

Development Order 007B returns primary implementation responsibility to Codex after VS Code Copilot Fusion's accepted 007A commit, `0d98f50324270ed3b0bac693c64039a97b3e928c`. Both orders share the same repository and schema 5.

Open **Accountability** in the Command Center or **Accountability commitments** in Daily Plan. Select an existing task to propose a commitment. The accepted plan supplies the planned block and reasoning when it contains that task. The proposal shows the task, timing, criteria, and eligible checkpoint preview. Choose Accept, Accept with modifications, Decline, Defer, or Request an alternative. The alternative action asks Daily Plan for a new proposal using other objectives.

After acceptance, Start commitment marks execution as started. Open activity timer opens the existing timer workflow for the task. Progress reports offer Not started, Started, Progressing, Blocked, Interrupted, Completed, Need more time and Reschedule. Optional inputs include percentage, remaining minutes, a revised completion estimate, an obstacle and a note of up to 500 characters. A blank number stays unknown. Started and Progressing begin an accepted commitment. Completed closes the commitment and its open checkpoints while task completion and timer controls remain separate user actions. Need more time uses Progressing with the reported underestimate classification unless you choose another obstacle.

Open a checkpoint for its purpose, time, response window, task activity and previous report. Respond now links one report. A missed checkpoint can still be answered. Snooze moves an open checkpoint once by up to the configured response window. The new time must fit permitted hours, quiet hours, the commitment target and protected periods. Dismiss closes the checkpoint and preserves its history. Explicit checkpoint times are validated during acceptance and revision. Generated times that conflict with protected or excluded hours are omitted. Existing checkpoint times remain historical when the policy changes.

Revision creates a replacement commitment with new terms and marks the prior commitment Superseded in one transaction. Open checkpoints on the prior commitment are cancelled. Already missed and answered checkpoints and submitted reports stay attached to the prior commitment, which can be inspected through the commitment selector. Each replacement retains the task and plan references. Schema 5 does not provide a separate revision lineage field. A changed schedule can be reconciled by explicitly generating a new daily plan.

The evaluator checks policy, protected time, prerequisites, the latest report, checkpoint state, the associated activity and plan context. Reduced capacity can open the existing recovery workflow with an explicit low-capacity reason. Neither the evaluator nor a report starts a timer or another commitment automatically.

Settings expose assistance, accountability level, checkpoint spacing, response window, permitted hours, quiet hours, suspension and communication directness. Equal range endpoints mean all hours permitted or no quiet hours, respectively. Advisory proposes at most one checkpoint, Structured at most two and High at most three. The reminder frequency field carried by schema 5 is reserved for notification delivery.

`AccountabilityCommand` carries typed inputs for acceptance, transition, revision, report, snooze, dismissal, policy and deletion. The Android ViewModel dispatches those commands to the existing repository. A future voice adapter can construct the same commands and use the same validated actions. The alternative command invokes planning explicitly. The report draft and submission UUID survive an adaptive layout change within the current app session. Repeating that UUID returns the existing report, and a different UUID for an already answered checkpoint is rejected.

Simplified dashboard mode renders generic accountability text without commitment titles, criteria, notes, obstacles or checkpoint details in its UI or accessibility nodes. The dedicated dashboard shows only a summary when privacy mode is off. Deletion requires confirmation and only clears accountability history. App-private database and backup policies remain in force.

## Screenshot reproduction

Use a disposable emulator with a clean installation of the debug and test APKs. Run the synthetic fixture and then capture the screenshots from the repository root.

```powershell
adb -s emulator-5580 shell am instrument -w -e seed007b true -e class 'app.personalsupervisor.data.AccountabilityInteractionTest#seedScreenshotsOnlyWhenExplicitlyRequestedOnDisposableEmulator' app.personalsupervisor.test/androidx.test.runner.AndroidJUnitRunner
python tools/capture_accountability.py
```

The capture script checks expected labels before each image and rejects sensitive synthetic fields in the simplified view. The landscape report shows the selected response restored after the window changed size. Report forms persist through configuration changes within the process. Report and revision drafts are ephemeral after process termination.

Captured views are [proposed assignment](screenshots/007b-proposed-assignment.png), [accepted commitment](screenshots/007b-accepted-commitment.png), [due checkpoint](screenshots/007b-due-checkpoint.png), [progress report](screenshots/007b-progress-report.png), [landscape report](screenshots/007b-progress-report-landscape.png), [obstacle report](screenshots/007b-obstacle-report.png), [revision](screenshots/007b-commitment-revision.png), [expanded panel](screenshots/007b-expanded-accountability.png) and [simplified privacy](screenshots/007b-simplified-privacy.png).

## Order 007C notification delivery

Android notification Review opens the matching commitment or checkpoint. Report progress opens the existing validated form. Snooze remains available in checkpoint details. Android dismissal affects only the delivery ledger. See [Notification scheduling](NOTIFICATION_SCHEDULING.md).
