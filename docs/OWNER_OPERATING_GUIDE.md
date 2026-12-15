# Owner Operating Guide & Voluntary Pilot Handoff (CP-008F)

**Primary Pocket Target:** Sony Xperia XZ3 SOV39 (`LineageOS 22.2`, Android 15 / API 35)  
**Secondary Target:** Nokia 6.1 Plus (`LineageOS 21`, Android 14 / API 34 — qualification deferred until attached)  
**Command Station:** Acer Iconia P10-11 (`Evolution X 15.0`, Android 15 / API 35 — dedicated keep-awake excluded until separately qualified)  
**Application:** `app.personalsupervisor.qual` (isolated sandbox; Room schema 10; zero network/telemetry)

---

## 1. Normal Daily Use (Zero Mandatory Extra Steps)

1. **Create / manage tasks (`Tasks` tab):** Add tasks with optional deadline, importance (`0–10`), and estimated minutes. No next-action or criterion fields are required.
2. **Track activity (`Command Center` → `Start an activity` / `Stop and save`):**
   - One active timer runs at a time (`Measured` on the same boot; labeled `Uncertain` after a reboot without inventing elapsed time).
   - Unrelated active timers never hide your owner-endorsed plan or daily mission.
3. **Optional daily direction (`Command Center` → `Mission & options`):**
   - Save **one primary daily mission** for today's local date (no automatic carryover at midnight; yesterday's mission appears for explicit review).
   - Review `0–3` deterministic feasible options (`Choose for review` writes nothing to the database). Explicitly choose **Propose commitment** or **Start activity** only when you endorse it.
   - Expand **Action, maintenance & recovery** (collapsed by default) only when useful to save a smallest next action / completion criterion, adopt/resolve a recurring responsibility (`Complete`, `Skip`, `Defer` without stacked overdue debt), or tag an activity's optional functional context (`Unknown` by default; `Unplanned` ≠ `Displacement`).
4. **Optional reflection (`Command Center` → `After-action review` or `Analytics` → `After-action review`):**
   - View Daily (today/yesterday) or Weekly (last 7 local days) domain-separated summaries.
   - Optional reflection questions stay in session memory only (never saved to the database). Tap **Skip review** or **No change needed** at any time with zero writes.
5. **Privacy & recovery (`Settings` / `Recovery`):**
   - Enable **Simplify task titles and sensitive details** in **Settings** to redact private titles, missions, criteria, and notes in both visual display and accessibility semantics.
   - **Recovery** (`I'm losing direction` / `Recovery`) and **Protected periods** never force task resumption or penalize intentional recreation.

---

## 2. Manual Data Export for AI-Assisted Analysis (FR-10)

Because the app is **100% offline** (zero `INTERNET` permission, zero cloud sync), you control when and where any snapshot leaves the device:

1. Open **Settings** → scroll to **Local data export (FR-10)** → tap **Export local data (JSON)**.
2. Read the confirmation dialog carefully:
   - The export produces a human-readable UTF-8 JSON snapshot (`exportFormatVersion = 1`, `schemaVersion = 10`) of your local tasks, plans, commitments, checkpoints, reports, activities, functional contexts, strategic objectives, daily missions, recurrence rules/occurrences, and non-secret preferences/coverage markers.
   - **Privacy warning:** Exported JSON contains **unredacted** task/mission/note text even if Privacy Mode is turned on. Device installation IDs, transient notification claim tokens, and internal delivery rows are excluded, and deleted history is never reconstructed (`historyCoverage` reports truthful deletion markers).
   - **Destination control:** Tap **Choose file** and pick a **local device folder** (e.g., `Downloads` or `Documents`) in the Android file picker. Avoid cloud-synced folders unless you intentionally want external copies, as the app cannot recall files once written to an external provider.
3. Review or redact any sensitive names in the exported `.json` file before sharing it with an external AI assistant for longitudinal analysis.

---

## 3. Voluntary Behavioral Pilot Handoff (G1)

- **Authoritative pocket recording device:** Use **one** primary recording installation (recommended: **Sony Xperia XZ3** once G0 manual checks pass) for any voluntary 008G evaluation. Keep Acer and Nokia databases independent—do not merge or double-count across devices.
- **Before entering real records:** Ensure all synthetic qualification fixtures in `app.personalsupervisor.qual` are cleared/deleted through normal in-app paths (or start from a clean sandbox), and configure your preferred notification consent and quiet/protected hours in **Settings**.
- **Sandbox boundary:** Once real personal records are entered, **stop all automated instrumentation, ADB database inspection, test seeding, screenshot captures, and log dumps** on that installation.
- **Voluntary schedule & exit:** Follow `docs/AGENCY_BASELINE_PROTOCOL.md` (Days 1–7 usual baseline, Days 8–30 gradual choices) at your own pace. You may pause, skip fields, export, or stop at any time with zero penalty.
