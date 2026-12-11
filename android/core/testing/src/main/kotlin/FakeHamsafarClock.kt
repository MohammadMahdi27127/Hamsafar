// PACKAGE BLOCKED: final namespace/applicationId TBD (F.12 #5 / B-08).
// No package declaration until the architect finalizes the namespace;
// do not invent or reuse an old package name. See android/README.md.

/** Test-only fake clock (test source sets / :core:testing). Never used in production code paths. */
class FakeHamsafarClock(@Volatile var nowMs: Long = 0L) : HamsafarClock {
    override fun nowEpochMs(): Long = nowMs
    fun advanceBy(deltaMs: Long) { nowMs += deltaMs }
}
