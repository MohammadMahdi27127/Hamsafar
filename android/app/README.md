# :app

Application/composition root boundary (Architecture Appendix D §D.2.1):
`HamsafarApplication`, single `MainActivity`, DI container
(`DefaultHamsafarAppContainer`), top-level navigation, and startup session
bootstrap. No business logic here.

**Status:** implemented with build files; composition wires Room, Keystore-backed
session storage, authenticated backend transport, features, and the
backend-backed chat provider.

**B-08 approved:** namespace/applicationId `app.hamsafar.android`; versions in
`gradle/libs.versions.toml`.
