package app.hamsafar.android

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
