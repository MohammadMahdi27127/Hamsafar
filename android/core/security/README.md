# :core/security

Keystore-backed token vault, encryption and redaction boundary. No secrets stored.

**Status:** Foundation boundary added (`SecureTokenStore.kt`) — interface only, no Keystore implementation, no tokens stored, no build file.

**B-08 approved (architect decision):** namespace/package finalized under `app.hamsafar.android`; versions in `gradle/libs.versions.toml`; module build file present.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
