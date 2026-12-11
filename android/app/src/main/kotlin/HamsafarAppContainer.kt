// PACKAGE BLOCKED: final namespace/applicationId TBD (F.12 #5 / B-08).
// No package declaration until the architect finalizes the namespace;
// do not invent or reuse an old package name. See android/README.md.

/**
 * Application-level DI boundary (composition root interface).
 * :app owns concrete bindings; features/core never construct their own
 * graph. Concrete implementations (manual DI or Hilt modules) are deferred
 * until the DI library version is finalised — no binding exists yet.
 */
interface HamsafarAppContainer {
    val clock: HamsafarClock
}
