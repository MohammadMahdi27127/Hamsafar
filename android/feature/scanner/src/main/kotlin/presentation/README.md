# :feature:scanner / presentation

Scanner feature (scan UI/domain + local scanner tool registration) — **presentation** layer.

Compose UI + UI state (ViewModel boundary). Talks to domain only; never to network/Room directly.

**Foundation status:** directory boundary only. No device scanning, no permission requests, no finding logic; Scanner is a local tool of the Central Agent, never an independent agent.
