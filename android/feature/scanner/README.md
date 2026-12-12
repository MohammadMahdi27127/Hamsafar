# :feature/scanner

Scanner feature boundary: scan UI/domain, local scanner tools registration. No Scanner logic implemented.

**Status:** scaffold boundary only — no code, no feature logic, no build file.

**B-08 approved (architect decision):** namespace/package finalized under `app.hamsafar.android`; versions in `gradle/libs.versions.toml`; module build file present.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
