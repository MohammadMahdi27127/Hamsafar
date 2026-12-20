# :core/network

Transport and session-aware API boundary over relative `/api/v1` paths.

**Status:** implemented — `OkHttpHamsafarApiTransport`, `AuthenticatedApiTransport`
(access token + refresh rotation), `SessionManager`, and the provider-neutral
chat contract. `BackendChatCompletionProvider` starts backend agent runs, polls
their status, and reads the completed assistant reply; Android contains no AI
provider endpoint or key.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core
never depends on Feature; Features never depend on each other directly.
