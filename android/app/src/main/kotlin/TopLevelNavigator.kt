package app.hamsafar.android

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.hamsafar.android.feature.chat.ChatWorkspaceMode

/** Route constants for the single-activity host in :app. */
object AppRoutes {
    const val CHAT      = "chat"
    const val TASKS     = "tasks"
    const val ADD_TASK  = "add_task"
    const val SETTINGS  = "settings"
    const val SETTINGS_THEME = "settings/theme"
    const val SCANNER   = "scanner"
    const val PLANNER   = "planner"
    const val PLANNER_SCREEN = "planner_screen"
    const val GOOGLE_CALENDAR = "google_calendar"
    const val CONNECTED_ACCOUNTS = "connected_accounts"
    const val GMAIL = "gmail"
    const val MESSAGES  = "messages"
    const val CALENDAR  = "calendar"
    const val PLUGINS   = "plugins"
    const val HISTORY   = "history"
    const val SMS       = "sms"
    const val SEARCH    = "search"
    const val VOICE     = "voice"
}

interface TopLevelNavigator {
    fun navigateTo(route: String)
    fun popBackStack()

    /** Back always lands on the home (chat) route, clearing the stack. */
    fun goHome()
    fun openDrawer()
    fun closeDrawer()

    /** Opens an existing normal conversation in the chat route. */
    fun openConversation(conversationId: String)

    /** Opens an existing Planner conversation in the unified workspace. */
    fun openPlannerConversation(conversationId: String)

    /** Opens the unified workspace directly in Planner mode. */
    fun openPlannerWorkspace()

    /** Switches the unified workspace mode in place. */
    fun switchWorkspaceMode(mode: ChatWorkspaceMode)

    /** Starts a fresh chat (never reuses the previous conversation). */
    fun newChat()

    val isDrawerOpen: Boolean
    val currentRoute: String
}

class StatefulTopLevelNavigator : TopLevelNavigator {
    override var currentRoute: String by mutableStateOf(AppRoutes.CHAT)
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

    /** Bumped to rebuild the unified workspace (new chat / mode reset). */
    var workspaceResetTick by mutableIntStateOf(0)
        private set

    /** Currently selected mode of the single unified workspace. */
    var workspaceMode by mutableStateOf(ChatWorkspaceMode.CHAT)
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

    /** Task currently being edited in the Add/Edit task form, if any. */
    var editingTaskId: String? by mutableStateOf(null)

    override fun popBackStack() {
        if (backStack.isEmpty()) return
        currentRoute = backStack.removeAt(backStack.lastIndex)
    }

    override fun goHome() {
        backStack.clear()
        currentRoute = AppRoutes.CHAT
        closeDrawer()
    }

    override fun openDrawer()  { isDrawerOpen = true  }
    override fun closeDrawer() { isDrawerOpen = false }

    override fun openConversation(conversationId: String) {
        workspaceMode = ChatWorkspaceMode.CHAT
        pendingConversationId = conversationId
        pendingPlannerConversationId = null
        navigateTo(AppRoutes.CHAT)
    }

    override fun openPlannerConversation(conversationId: String) {
        workspaceMode = ChatWorkspaceMode.PLANNER
        pendingPlannerConversationId = conversationId
        pendingConversationId = null
        navigateTo(AppRoutes.CHAT)
    }

    override fun openPlannerWorkspace() {
        workspaceMode = ChatWorkspaceMode.PLANNER
        pendingPlannerConversationId = null
        pendingConversationId = null
        navigateTo(AppRoutes.CHAT)
    }

    override fun switchWorkspaceMode(mode: ChatWorkspaceMode) {
        workspaceMode = mode
        if (currentRoute != AppRoutes.CHAT) navigateTo(AppRoutes.CHAT)
    }

    override fun newChat() {
        pendingConversationId = null
        pendingPlannerConversationId = null
        when (workspaceMode) {
            ChatWorkspaceMode.PLANNER -> activePlannerConversationId = null
            else -> activeChatConversationId = null
        }
        workspaceResetTick++
        if (currentRoute != AppRoutes.CHAT) navigateTo(AppRoutes.CHAT)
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
