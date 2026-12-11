// PACKAGE BLOCKED: final namespace/applicationId TBD (F.12 #5 / B-08).
// No package declaration until the architect finalizes the namespace;
// do not invent or reuse an old package name. See android/README.md.

/**
 * Top-level navigation boundary owned by :app.
 * Route names/graph are NOT defined in Foundation (no feature screens);
 * features navigate only through this boundary, never by depending on
 * each other directly (Appendix D dependency rule).
 */
interface TopLevelNavigator {
    fun navigateTo(route: String)
    fun popBackStack()
}
