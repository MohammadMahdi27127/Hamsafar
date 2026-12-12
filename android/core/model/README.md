# :core/model

UI/Android-independent shared models (UserId, DeviceId, SyncCursor). Feature models stay in their feature.

**Status:** Foundation models added (`SharedIds.kt`) — IDs only, no feature models, no build file.

**B-08 approved (architect decision):** namespace/package finalized under `app.hamsafar.android`; versions in `gradle/libs.versions.toml`; module build file present.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
