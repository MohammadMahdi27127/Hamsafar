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
    fun openDrawer()
    fun closeDrawer()
    val isDrawerOpen: Boolean
}

/** Route constants for the single-activity host in :app. */
object AppRoutes {
    const val HOME = "home"
    const val CHAT = "chat"
    const val TASKS = "tasks"
    const val ADD_TASK = "add_task"
    const val SETTINGS = "settings"
    const val SCANNER = "scanner"
    const val PLANNER = "planner"
}

/**
 * Minimal stateful [TopLevelNavigator] for the single-activity host
 * with drawer support.
 */
class StatefulTopLevelNavigator : TopLevelNavigator {
    var currentRoute: String by mutableStateOf(AppRoutes.HOME)
        private set

    override var isDrawerOpen: Boolean by mutableStateOf(false)
        private set

    private val backStack = mutableListOf<String>()

    override fun navigateTo(route: String) {
        if (route == currentRoute) return
        backStack += currentRoute
        currentRoute = route
        closeDrawer()
    }

    override fun popBackStack() {
        currentRoute = if (backStack.isEmpty()) AppRoutes.HOME else backStack.removeAt(backStack.lastIndex)
    }

    override fun openDrawer() {
        isDrawerOpen = true
    }

    override fun closeDrawer() {
        isDrawerOpen = false
    }
}