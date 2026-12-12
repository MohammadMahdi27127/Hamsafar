# :core/tool-runtime

Local tool runtime boundary: registry, validation, invocation lifecycle, confirmation coordination.

**Status:** Foundation boundary added (`ToolRuntime.kt`) — interface only, no invocation logic, no build file.

**B-08 approved (architect decision):** namespace/package finalized under `app.hamsafar.android`; versions in `gradle/libs.versions.toml`; module build file present.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
