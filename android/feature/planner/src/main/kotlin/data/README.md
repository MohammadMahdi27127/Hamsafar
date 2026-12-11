# :feature:planner / data

Planner feature (Proposal/Task/Reminder UI + local planner tools) — **data** layer.

Repositories/DTO mapping over :core:network, :core:database, :core:sync, :core:tool-runtime as needed; no UI types leak upward.

**Foundation status:** directory boundary only. No parsing, scheduling, WorkManager alarms, or Planner logic; Planner remains a capability/tool of the single Central Agent, never an independent agent.
