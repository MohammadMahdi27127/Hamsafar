# :feature/chat

Chat UI and conversation repository over the provider-neutral
`ChatCompletionProvider` boundary, backed by the authenticated Hamsafar Central
Agent API. Local conversation history is persisted through Room; partial voice/
workspace surfaces exist alongside text chat.

**Status:** implemented. No direct AI provider access or provider credentials in
this module.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core
never depends on Feature; Features never depend on each other directly.
