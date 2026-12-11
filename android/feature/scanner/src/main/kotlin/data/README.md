# :feature:scanner / data

Scanner feature (scan UI/domain + local scanner tool registration) — **data** layer.

Repositories/DTO mapping over :core:network, :core:database, :core:sync, :core:tool-runtime as needed; no UI types leak upward.

**Foundation status:** directory boundary only. No device scanning, no permission requests, no finding logic; Scanner is a local tool of the Central Agent, never an independent agent.
