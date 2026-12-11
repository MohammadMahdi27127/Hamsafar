# :feature:planner / presentation

Planner feature (Proposal/Task/Reminder UI + local planner tools) — **presentation** layer.

Compose UI + UI state (ViewModel boundary). Talks to domain only; never to network/Room directly.

**Foundation status:** directory boundary only. No parsing, scheduling, WorkManager alarms, or Planner logic; Planner remains a capability/tool of the single Central Agent, never an independent agent.
