package app.hamsafar.android

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Route constants for the single-activity host in :app. */
object AppRoutes {
    const val HOME      = "home"
    const val CHAT      = "chat"
    const val TASKS     = "tasks"
    const val ADD_TASK  = "add_task"
    const val SETTINGS  = "settings"
    const val SETTINGS_THEME = "settings/theme"
    const val SCANNER   = "scanner"
    const val PLANNER   = "planner"
    const val MESSAGES  = "messages"
    const val CALENDAR  = "calendar"
    const val PLUGINS   = "plugins"
    const val HISTORY   = "history"
}

interface TopLevelNavigator {
    fun navigateTo(route: String)
    fun popBackStack()
    fun openDrawer()
    fun closeDrawer()
    val isDrawerOpen: Boolean
    val currentRoute: String
}

class StatefulTopLevelNavigator : TopLevelNavigator {
    override var currentRoute: String by mutableStateOf(AppRoutes.HOME)
        private set

    override var isDrawerOpen: Boolean by mutableStateOf(false)
        private set

    private val backStack = mutableListOf<String>()

    override fun navigateTo(route: String) {
        if (route == currentRoute) { closeDrawer(); return }
        backStack += currentRoute
        currentRoute = route
        closeDrawer()
    }

    override fun popBackStack() {
        currentRoute = if (backStack.isEmpty()) AppRoutes.HOME
        else backStack.removeAt(backStack.lastIndex)
    }

    override fun openDrawer()  { isDrawerOpen = true  }
    override fun closeDrawer() { isDrawerOpen = false }
}
