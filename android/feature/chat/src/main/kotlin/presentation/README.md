# :feature:chat / presentation

Chat feature (conversation UI over the Central Agent API) — **presentation** layer.

Compose UI + UI state (ViewModel boundary). Talks to domain only; never to network/Room directly.

**Foundation status:** directory boundary only. No Agent UI, no SSE client, no message logic. UI state only in later phases.
