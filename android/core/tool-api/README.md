# :core/tool-api

Tool contract boundary: manifest, schema version, request/result envelope, executor interface.

**Status:** Foundation contract added (`LocalTool.kt`: manifest/envelopes/`LocalToolExecutor`) — no tool implementation, no build file.

**B-08 approved (architect decision):** namespace/package finalized under `app.hamsafar.android`; versions in `gradle/libs.versions.toml`; module build file present.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
