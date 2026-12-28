# Product Roadmap

## Shipped Releases

| Version | Highlights | Status |
| --- | --- | --- |
| **v1.0.0** | Offline-first Room foundation (schemas 1–12): tasks, timers, daily planning, recovery, accountability, analytics, sleep logs, habits, and maintenance | Shipped |
| **v2.0.0** | AI-first Home, hybrid Gemini AI Studio + Vertex AI OAuth2 routing, in-app voice input, Confirm/Cancel tool gating, 66-day habit diagnostics, local chat backups, task finish times, and Supabase lifecycle auto-sync | Shipped |
| **v2.1.0** | 5-tab bottom navigation / tablet side rail, redesigned Home timer & pill composer, unified **Today** timeline tab, data-first screens, clean clock times, and collapsible Settings | Shipped |
| **v3.0.0** | Switchable Theme Pack (**Midnight Glass**, **Obsidian Gold**, **Daylight Paper**), Hero Daily Pulse Ring, on-demand AI Morning Briefing & Evening Recap, past-day habit editing, and Maintenance (`Chores`) tab | Shipped |

---

## Next Up — v3.1 (Polish & Ergonomics)

- **Compact-Screen Micro-Polish:** Prevent metric value wrapping on narrow 3-column cards in **Today** (`1:30:00`) and tighten the `Activities` section header spacing.
- **Styled Chat Markdown:** Render `**bold**`, bullet lists, and inline code cleanly in AI chat bubbles instead of raw markdown asterisks.
- **Syncable Personal Preferences:** Include per-habit formation targets (`21d`–`120d`) and active Theme Pack in the Supabase sync envelope.
- **Credential Hardening:** Migrate locally stored API keys, Vertex service account JSON, and Supabase credentials to Android Keystore-backed encrypted storage.

---

## Future — v3.2+ (Deep Monitoring & Live Coaching)

- **Interactive Multi-Day Charts:** 7-day and 30-day visual charts for sleep consistency, category focus trends, and habit strength trajectories.
- **Focus Timer Modes:** Optional Pomodoro / countdown target sessions with gentle completion notifications.
- **Android Home Screen Widget:** Glanceable live timer, Daily Pulse Ring, and 1-tap habit check-ins from the launcher.
- **Two-Way Live Voice Coaching:** Hands-free conversational planning and reflection sessions powered by Gemini Live.
- **Row-Level Sync Merging:** Move beyond full-snapshot sync to conflict-free per-record merging when editing offline on multiple devices simultaneously.
