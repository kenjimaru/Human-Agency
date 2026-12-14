# Human Agency Behavioral Baseline Protocol (Phase 0 — Sanitized)

**Project:** Personal Dashboard / Personal Command Center (`app.personalsupervisor`)  
**Governing Basis:** Directive 002 (sanitized Phase 0 exploratory validation, HA-03, HA-05, HA-06, HA-07, HA-09)  
**Status:** Ready for optional owner-initiated start; **no behavioral pilot has been executed and no efficacy claim is made.**

---

## 1. Purpose and Scientific Guardrails

This protocol establishes a minimal, low-friction, **owner-controlled** 30-day exploratory observation workflow to compare usual behavior against incremental Human Agency practices before authorizing complex automation, AI integration, or new persistence schemas.

- **Owner control:** The owner chooses whether and when to start, may pause, revise, or stop at any time, and sets evaluation thresholds **after** completing Days 1–7 usual-behavior observation and **before** evaluating follow-up periods.
- **No new collection or permissions:** Uses existing manual app logging (Tasks, Activity Timer, Daily Plan, Accountability) plus an optional private local note/file outside the repository. Zero new Android permissions, zero usage-stats monitoring, zero Room migrations, and zero automatic background policy changes.
- **No forced ratings:** Every subjective rating is optional. Leaving any field blank is valid and recorded as `unknown` / `not reported`—never imputed as a midpoint or failure.
- **Evidence vs. subjective report:** Observed/recorded facts (timestamps, activity confidence, explicit completion evidence) are kept strictly separate from subjective self-reports (perceived choice, stimulation, energy, satisfaction).
- **No causal overclaiming:** A single-person sequential observation cannot prove causation. Report observed counts, denominators, coverage, missingness, adverse/null results, and confounders alongside any pattern.
- **Recovery protection:** No sleep deprivation, artificial urgency, or suppression of legitimate recovery/recreation. Stop or simplify immediately if burden, sleep, or wellbeing deteriorates.

---

## 2. Four-Stage Exploratory Schedule (30 Days)

Keep existing app settings unchanged during Days 1–7. Document any setting or tooling change if it occurs.

| Window | Phase | Workflow Condition | Focus of Observation |
| --- | --- | --- | --- |
| **Days 1–7** | **Usual Behavior Baseline** | Keep current CP-007F-R settings unchanged; do not enable new interventions or reset consent. | Establish baseline initiation timing, cue sources, recovery patterns, missingness, and logging friction. |
| **Days 8–14** | **Meaningful Choice & Ownership** | Explicitly choose daily intention/action from available tasks rather than treating system suggestions as orders; keep comparable recurring tasks where feasible. | Compare initiation delay, self-chosen starts, and friction under explicit choice. |
| **Days 15–21** | **Smallest Next Actions & Outcome Feedback** | Define a concrete smallest next step and observable completion criterion when starting a chosen action; review recorded outcomes rather than hours alone. | Observe whether smaller entry steps and outcome clarity reduce friction or increase follow-through. |
| **Days 22–30** | **Proactive Responsibility & Review** | Practice owner-initiated maintenance/prevention actions and brief optional end-of-day review; evaluate combined burden vs. usefulness. | Assess sustainability, cue dependence, recovery protection, and whether app attention burden is declining. |

---

## 3. Minimal Optional Daily Record Fields

Record only what is practical (typically 1–3 comparable daily actions plus recovery context). All subjective fields are optional.

| Field | Type / Values | Semantics & Missingness Rule |
| --- | --- | --- |
| `date_and_zone` | `YYYY-MM-DD` + IANA zone (e.g., `Europe/Prague`) | Local calendar attribution; preserves DST transitions. |
| `intended_action` | Short label or `none` / `unknown` | Owner-selected intention (distinct from unaccepted suggestions). |
| `intended_start` | Local `HH:MM` or `unknown` | Only when an explicit target start was chosen; blank if none. |
| `actual_start` & `confidence` | Local `HH:MM` + `Measured` / `Estimated` / `Uncertain` / `NotStarted` / `Unknown` | Preserves app timer confidence or manual estimate honesty. |
| `outcome` | `Completed (evidenced)` / `Partial` / `Deferred` / `Cancelled` / `NotStarted` / `Unknown` + brief observable evidence | Elapsed time alone is not completion evidence. |
| `known_cue_source` | `owner-chosen` / `reported-prompt` / `external-obligation` / `other` / `unknown` | Absence of a notification record is **not** proof of `owner-chosen`. |
| `functional_category_and_intent` | Optional: `Development`, `Execution`, `Maintenance`, `Connection`, `Recovery`, `Recreation`, `Exploration`, `Displacement`, or `Unknown`; Intent: `Deliberate`, `Habitual`, `Unplanned`, or `Unknown` | Functional, non-moral; `Unplanned` does not automatically equal `Displacement`. |
| `optional_subjective_ratings` | Optional 1–5 each: `perceived_choice`, `stimulation`, `energy`, `satisfaction` | Individually optional; omit if skipped (no default midpoint). |
| `recovery_context` | Brief note on sleep/rest/protected recovery (e.g., `protected rest kept`, `short sleep`, `unknown`) | Tracks recovery integrity and key confounders. |
| `confounders_and_notes` | Optional free text (fatigue, illness, competing deadlines, schedule disruption, tool friction) | Context only; no psychological diagnosis or causal attribution. |

---

## 4. Cohort Comparison, Missingness, and Predeclared Targets

- **Comparable cohorts:** Compare similar recurring tasks/responsibilities across stages (e.g., routine weekly maintenance vs. routine weekly maintenance), not dissimilar one-off projects.
- **Missingness reporting:** Report total scheduled days, days with records, and fraction of actions with known `intended_start`, `actual_start`, and `known_cue_source`. Never treat unrecorded days as zero effort or failure.
- **Predeclared targets (owner-approved after Day 7):** Before reviewing Days 8–30 outcomes, the owner writes down explicit practical criteria (for example: acceptable daily logging time `< 3 min`, preserved sleep/recovery windows, and whether next-action selection feels clearer without extra prompt pressure). Record null or adverse outcomes honestly.

---

## 5. Synthetic Worked Example (Fictional Data Only)

```yaml
date_and_zone: 2026-01-12 Europe/Prague
protocol_stage: Days 1-7 (Usual Behavior Baseline)
entries:
  - intended_action: "Prepare monthly utility meter readings"
    intended_start: "09:30"
    actual_start: "09:42"
    confidence: Measured
    outcome: "Completed (evidenced: readings submitted on utility portal)"
    known_cue_source: owner-chosen
    functional_category: Maintenance
    intent: Deliberate
    optional_subjective_ratings:
      perceived_choice: 4
      stimulation: 2
      energy: 3
      satisfaction: 4
    notes: "Started 12 min after intended time after finishing breakfast."
  - intended_action: "Evening co-op strategy match"
    intended_start: "20:00"
    actual_start: "20:05"
    confidence: Estimated
    outcome: "Completed (evidenced: stopped at agreed 21:00 boundary)"
    known_cue_source: owner-chosen
    functional_category: Recreation
    intent: Deliberate
    optional_subjective_ratings:
      perceived_choice: 5
      stimulation: 4
      energy: null
      satisfaction: 5
    notes: "Intentional recreation; energy skipped."
recovery_context: "Protected rest window 22:30-07:00 kept."
confounders: "Mild afternoon fatigue; no app setting changes."
```

---

## 6. Blank Daily Recording Template

```yaml
date_and_zone: ""          # YYYY-MM-DD Area/Location
protocol_stage: ""         # Days 1-7 | Days 8-14 | Days 15-21 | Days 22-30
entries:
  - intended_action: ""    # Owner intention or "unknown"
    intended_start: ""     # HH:MM or "" (unknown)
    actual_start: ""       # HH:MM or "" (not started / unknown)
    confidence: ""         # Measured | Estimated | Uncertain | NotStarted | Unknown
    outcome: ""            # Completed (evidenced) | Partial | Deferred | Cancelled | NotStarted | Unknown
    known_cue_source: ""   # owner-chosen | reported-prompt | external-obligation | other | unknown
    functional_category: ""# Development | Execution | Maintenance | Connection | Recovery | Recreation | Exploration | Displacement | Unknown
    intent: ""             # Deliberate | Habitual | Unplanned | Unknown
    optional_subjective_ratings:
      perceived_choice: null   # optional 1-5
      stimulation: null        # optional 1-5
      energy: null             # optional 1-5
      satisfaction: null       # optional 1-5
    notes: ""
recovery_context: ""
confounders: ""
```


---

## 7. Minimal Owner Walkthrough (Order 008B Workflow)

- **Normal manual workflow (0 additional required interactions):** Create/edit tasks, start/stop the activity timer, log manual activities, and use recovery/planning exactly as before. Every optional observation field can be skipped with zero prompts, streaks, or completion gates.
- **Optional in-app evidence review (2 taps: `Activity History` → `Behavioral evidence`):**
  1. Open **Activity History** and select any local date (defaults to today).
  2. Tap **Behavioral evidence** to reveal the read-only daily observation panel (performs zero database writes; tap **Hide behavioral evidence** to return immediately).
  3. Inspect each derived entry:
     - **Linked pair (valid):** Shows owner-endorsed commitment, explicit `acceptedStart`, observed activity start + confidence (`Measured`/`Estimated`/`Uncertain`), signed initiation difference (`Early by N min` or `+N min`), recorded outcome status, and explicit `"Cue: Unknown (not stored in app; optional in private manual note)"`.
     - **Ambiguous link:** When multiple endorsed commitments on the same date share the same `taskId`, the view explicitly labels `"Ambiguous link — multiple commitments share this task"` and does **not** guess an initiation difference.
     - **Activity without commitment:** Shows observed app activity (`Observed app event` or `Explicit owner report`) with `"No linked owner-endorsed commitment"`.
     - **Commitment without recorded start:** Shows owner-endorsed commitment with `"No recorded activity start"` and current outcome status (`Completed`, `Deferred`, `Cancelled`, `Superseded`, or `Open — no final outcome yet`).
     - **Privacy mode (`simplifyPrivacy = true`):** Redacts all task/activity/commitment titles and notes in both visual text and accessibility semantics, showing only generic labels and non-sensitive evidence types/unknowns.
- **Optional private note (outside the app & repository):** Copy Section 6's blank template into a private local note if you wish to record cue source, Directive 002 functional category/intent, observable outcome evidence, or optional 1–5 subjective ratings. Skipping any or all fields is valid.
- *Note:* These synthetic interaction counts describe the technical workflow only and are **not** evidence of real-world burden or behavioral efficacy.
