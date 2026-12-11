# :feature:chat / data

Chat feature (conversation UI over the Central Agent API) — **data** layer.

Repositories/DTO mapping over :core:network, :core:database, :core:sync, :core:tool-runtime as needed; no UI types leak upward.

**Foundation status:** directory boundary only. No Agent UI, no SSE client, no message logic. UI state only in later phases.
