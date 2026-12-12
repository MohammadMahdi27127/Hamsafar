# :core/sync

Sync engine boundary: Outbox/Inbox, cursor, idempotency, conflict engine. No sync implemented.

**Status:** Foundation boundary added (`SyncEngine.kt`) — interface only, no sync behavior, no build file.

**B-08 approved (architect decision):** namespace/package finalized under `app.hamsafar.android`; versions in `gradle/libs.versions.toml`; module build file present.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
