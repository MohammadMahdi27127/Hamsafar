package app.hamsafar.android

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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

    /** Opens an existing normal conversation in the chat route. */
    fun openConversation(conversationId: String)

    /** Opens an existing Planner conversation in the planner route. */
    fun openPlannerConversation(conversationId: String)

    /** Starts a fresh chat (never reuses the previous conversation). */
    fun newChat()

    val isDrawerOpen: Boolean
    val currentRoute: String
}

class StatefulTopLevelNavigator : TopLevelNavigator {
    override var currentRoute: String by mutableStateOf(AppRoutes.HOME)
        private set

    override var isDrawerOpen: Boolean by mutableStateOf(false)
        private set

    /**
     * One-shot handoff for "open this conversation" navigation. Consumed
     * exactly once by the destination route host, then cleared so an
     * app restart or a plain drawer visit starts a fresh chat.
     */
    var pendingConversationId: String? = null
        private set

    var pendingPlannerConversationId: String? = null
        private set

    /** Bumped when a new chat is requested while already on the chat route. */
    var chatResetTick by mutableIntStateOf(0)
        private set

    /**
     * Conversation currently shown by each chat route. The route hosts are
     * disposed when the user navigates away, so this lives at app level:
     * returning to Chat restores the same conversation; a process restart
     * starts from null (a fresh chat) while History keeps everything.
     */
    var activeChatConversationId: String? = null
    var activePlannerConversationId: String? = null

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

    override fun openConversation(conversationId: String) {
        pendingConversationId = conversationId
        pendingPlannerConversationId = null
        navigateTo(AppRoutes.CHAT)
    }

    override fun openPlannerConversation(conversationId: String) {
        pendingPlannerConversationId = conversationId
        pendingConversationId = null
        navigateTo(AppRoutes.PLANNER)
    }

    override fun newChat() {
        pendingConversationId = null
        pendingPlannerConversationId = null
        activeChatConversationId = null
        if (currentRoute == AppRoutes.CHAT) chatResetTick++ else navigateTo(AppRoutes.CHAT)
    }

    fun consumePendingConversation(): String? {
        val value = pendingConversationId
        pendingConversationId = null
        return value
    }

    fun consumePendingPlannerConversation(): String? {
        val value = pendingPlannerConversationId
        pendingPlannerConversationId = null
        return value
    }
}
