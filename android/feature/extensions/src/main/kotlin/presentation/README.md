# :feature:extensions / presentation

Extensions feature (external-service connection status / OAuth handoff UI) — **presentation** layer.

Compose UI + UI state (ViewModel boundary). Talks to domain only; never to network/Room directly.

**Foundation status:** directory boundary only. No OAuth flow, no connectors, no tokens.
