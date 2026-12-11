// PACKAGE BLOCKED: final namespace/applicationId TBD (F.12 #5 / B-08).
// No package declaration until the architect finalizes the namespace;
// do not invent or reuse an old package name. See android/README.md.

/** Time source boundary so domain/sync logic is testable without Android framework. */
funinterface HamsafarClock {
    fun nowEpochMs(): Long
}
