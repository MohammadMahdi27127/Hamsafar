# :core/security

Keystore-backed token vault, encryption and redaction boundary. No secrets stored.

**Status:** Foundation boundary added (`SecureTokenStore.kt`) — interface only, no Keystore implementation, no tokens stored, no build file.

**BLOCKED/TBD:** Gradle module build file intentionally not created with invented plugin/Kotlin/AGP/Compose versions or namespace/applicationId (F.12 #5 / B-08). Add `build.gradle.kts` only after the architect finalizes namespace and versions in the Version Catalog.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
