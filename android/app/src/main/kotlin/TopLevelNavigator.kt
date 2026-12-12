package app.hamsafar.android

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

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

/** Route constants for the single-activity host in :app. */
object AppRoutes {
    const val HOME = "home"
    const val SCANNER = "scanner"
    const val PLANNER = "planner"
}

/**
 * Minimal stateful [TopLevelNavigator] for the single-activity host
 * (Phase 7 final integration). No navigation library is introduced;
 * route state is plain Compose state owned by MainActivity, matching
 * the existing boundary contract. Feature screens remain reachable
 * only through routes registered here.
 */
class StatefulTopLevelNavigator : TopLevelNavigator {
    var currentRoute: String by mutableStateOf(AppRoutes.HOME)
        private set

    private val backStack = mutableListOf<String>()

    override fun navigateTo(route: String) {
        if (route == currentRoute) return
        backStack += currentRoute
        currentRoute = route
    }

    override fun popBackStack() {
        currentRoute = if (backStack.isEmpty()) AppRoutes.HOME else backStack.removeAt(backStack.lastIndex)
    }
}
