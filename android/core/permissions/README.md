# :core/permissions

Permission Gateway boundary: OS permission check/request via UI only. No permissions requested in scaffold.

**Status:** Foundation boundary added (`PermissionGateway.kt`) — interface only, no permission is ever requested in Foundation, no build file.

**B-08 approved (architect decision):** namespace/package finalized under `app.hamsafar.android`; versions in `gradle/libs.versions.toml`; module build file present.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
