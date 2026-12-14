package app.hamsafar.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.work.WorkManager
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.GradientButton
import app.hamsafar.android.core.designsystem.HamsafarDrawerSheet
import app.hamsafar.android.core.designsystem.HamsafarLogo
import app.hamsafar.android.core.designsystem.HamsafarAppTheme
import app.hamsafar.android.core.designsystem.HamsafarTheme
import app.hamsafar.android.core.designsystem.HamsafarThemeManager
import app.hamsafar.android.core.designsystem.LocalAppColors
import app.hamsafar.android.feature.addtask.AddTaskScreen
import app.hamsafar.android.feature.addtask.TaskPriority as AddTaskPriority
import app.hamsafar.android.feature.chat.ChatScreen
import app.hamsafar.android.feature.chat.ConversationHistoryScreen
import app.hamsafar.android.feature.chat.ConversationType
import app.hamsafar.android.feature.home.HomeScreen
import app.hamsafar.android.feature.mytasks.MyTasksScreen
import app.hamsafar.android.feature.mytasks.TaskItem
import app.hamsafar.android.feature.mytasks.TaskPriority as MyTasksPriority
import app.hamsafar.android.feature.mytasks.TaskStatus as MyTasksStatus
import app.hamsafar.android.feature.planner.PlannerScreenState
import app.hamsafar.android.feature.planner.PlannerTask
import app.hamsafar.android.feature.planner.TaskListUiState
import app.hamsafar.android.feature.planner.TaskStatus as PlannerTaskStatus
import app.hamsafar.android.feature.scanner.AccessUi
import app.hamsafar.android.feature.scanner.AppsUi
import app.hamsafar.android.feature.scanner.DeviceUi
import app.hamsafar.android.feature.scanner.FindingsUi
import app.hamsafar.android.feature.scanner.OverviewUi
import app.hamsafar.android.feature.scanner.PermissionsUi
import app.hamsafar.android.feature.scanner.ScanReportType
import app.hamsafar.android.feature.scanner.ScannerScheduler
import app.hamsafar.android.feature.scanner.ScannerScreen
import app.hamsafar.android.feature.scanner.ScannerSectionState
import app.hamsafar.android.feature.scanner.StorageUi
import app.hamsafar.android.feature.settings.SettingsScreen
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var themeManager: HamsafarThemeManager

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Reminders.ensureChannel(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        val prefs = getSharedPreferences("hamsafar_settings", MODE_PRIVATE)
        val savedName = prefs.getString("theme", null)
        val initial = HamsafarAppTheme.entries.firstOrNull { it.name == savedName }
            ?: HamsafarAppTheme.NIGHT_TEAL
        themeManager = HamsafarThemeManager(initial) { theme ->
            prefs.edit().putString("theme", theme.name).apply()
        }

        val container = (application as HamsafarApplication).container
        setContent {
            HamsafarTheme(themeManager = themeManager) {
                HamsafarAppHost(container, themeManager)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HamsafarAppHost(
    container: DefaultHamsafarAppContainer,
    themeManager: HamsafarThemeManager,
) {
    val navigator   = remember { StatefulTopLevelNavigator() }
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    LaunchedEffect(navigator.isDrawerOpen) {
        if (navigator.isDrawerOpen) drawerState.open() else drawerState.close()
    }
    LaunchedEffect(drawerState.currentValue) {
        when (drawerState.currentValue) {
            DrawerValue.Open   -> navigator.openDrawer()
            DrawerValue.Closed -> navigator.closeDrawer()
        }
    }

    ModalNavigationDrawer(
        drawerState   = drawerState,
        gesturesEnabled = true,
        drawerContent = {
            HamsafarDrawerSheet(
                currentRoute = navigator.currentRoute,
                onNavigate   = { navigator.navigateTo(it) },
            )
        },
    ) {
        when (navigator.currentRoute) {
            AppRoutes.HOME     -> HomeRouteHost(container, navigator)
            AppRoutes.CHAT     -> ChatRouteHost(container, navigator)
            AppRoutes.TASKS    -> TasksRouteHost(container, navigator)
            AppRoutes.ADD_TASK -> AddTaskRouteHost(container, navigator)
            AppRoutes.SETTINGS -> SettingsRouteHost(navigator, themeManager)
            AppRoutes.SETTINGS_THEME -> ThemePickerScreen(
                themeManager = themeManager,
                onBack = { navigator.popBackStack() },
            )
            AppRoutes.SCANNER  -> ScannerRouteHost(container, onBack = { navigator.popBackStack() })
            AppRoutes.PLANNER  -> PlannerRouteHost(
                container,
                navigator,
                onBack = { navigator.popBackStack() },
                onNavigateToSettings = { navigator.navigateTo(AppRoutes.SETTINGS) },
            )
            AppRoutes.MESSAGES -> ImportantMessagesScreen(
                onBack = { navigator.popBackStack() },
                onConvertToTask = { navigator.navigateTo(AppRoutes.ADD_TASK) },
            )
            AppRoutes.CALENDAR -> PlaceholderScreen("ŘŞŮ‚ŮŰŚŮ…", onBack = { navigator.popBackStack() })
            AppRoutes.PLUGINS  -> PluginsScreen(onBack = { navigator.popBackStack() })
            AppRoutes.HISTORY  -> HistoryRouteHost(container, navigator)
            else               -> HomeRouteHost(container, navigator)
        }
    }
}

// â”€â”€â”€ Placeholder for screens not yet implemented â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

@Composable
private fun PlaceholderScreen(title: String, onBack: () -> Unit) {
    val colors = LocalAppColors.current
    AnimatedBackground {
        Column(
            modifier          = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Button(onClick = onBack, modifier = Modifier.align(Alignment.Start)) {
                Text("â† Ř¨Ř§Ř˛ÚŻŘ´ŘŞ")
            }
            HamsafarLogo(size = 80.dp, modifier = Modifier.padding(top = 48.dp))
            Text(
                text     = title,
                color    = colors.ink,
                modifier = Modifier.padding(top = 24.dp),
                style    = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
            )
            Text(
                text     = "Ř¨Ů‡â€ŚŘ˛ŮŘŻŰŚâ€¦",
                color    = colors.muted,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

// â”€â”€â”€ Route hosts â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

@Composable
private fun HomeRouteHost(
    container: DefaultHamsafarAppContainer,
    navigator: StatefulTopLevelNavigator,
) {
    val controller = container.plannerController
    val tasksState by produceState<PlannerScreenState<TaskListUiState>>(
        initialValue = PlannerScreenState.Loading
    ) { value = controller.taskListState() }
    val recentTitles = (tasksState as? PlannerScreenState.Content)
        ?.value?.tasks?.take(3)?.map { it.title } ?: emptyList()
    HomeScreen(
        recentTasks          = recentTitles,
        onNavigateToChat     = { navigator.navigateTo(AppRoutes.CHAT) },
        onNavigateToTasks    = { navigator.navigateTo(AppRoutes.TASKS) },
        onNavigateToScanner  = { navigator.navigateTo(AppRoutes.SCANNER) },
        onNavigateToPlanner  = { navigator.navigateTo(AppRoutes.PLANNER) },
        onNavigateToSettings = { navigator.navigateTo(AppRoutes.SETTINGS) },
        onAddTask            = { navigator.navigateTo(AppRoutes.ADD_TASK) },
        onProfileClick       = { navigator.openDrawer() },
    )
}

@Composable
private fun ChatRouteHost(
    container: DefaultHamsafarAppContainer,
    navigator: StatefulTopLevelNavigator,
) {
    // One-shot target from History first, otherwise resume the conversation
    // this route was showing before it was disposed by navigation.
    var activeConversationId by remember {
        mutableStateOf(navigator.consumePendingConversation() ?: navigator.activeChatConversationId)
    }
    LaunchedEffect(Unit) { navigator.activeChatConversationId = activeConversationId }
    ChatScreen(
        onBack               = { navigator.popBackStack() },
        onNavigateToSettings = { navigator.navigateTo(AppRoutes.SETTINGS) },
        chatRepository       = container.chatRepository,
        conversationRepository = container.conversationRepository,
        attachmentRepository = container.attachmentRepository,
        conversationType     = ConversationType.NORMAL,
        initialConversationId = activeConversationId,
        onConversationIdChanged = {
            activeConversationId = it
            navigator.activeChatConversationId = it
        },
        onNewChat            = {},
        onOpenHistory        = { navigator.navigateTo(AppRoutes.HISTORY) },
    )
}

@Composable
private fun HistoryRouteHost(
    container: DefaultHamsafarAppContainer,
    navigator: StatefulTopLevelNavigator,
) {
    ConversationHistoryScreen(
        repository = container.conversationRepository,
        onBack = { navigator.popBackStack() },
        onOpenConversation = { conversation ->
            when (conversation.type) {
                ConversationType.PLANNER -> navigator.openPlannerConversation(conversation.id)
                ConversationType.NORMAL -> navigator.openConversation(conversation.id)
            }
        },
        onNewChat = { navigator.newChat() },
    )
}

@Composable
private fun TasksRouteHost(
    container: DefaultHamsafarAppContainer,
    navigator: StatefulTopLevelNavigator,
) {
    val controller = container.plannerController
    val repository = container.plannerRepository
    val scope      = rememberCoroutineScope()
    val context    = LocalContext.current
    var refreshKey by remember { mutableIntStateOf(0) }
    val tasksState by produceState<PlannerScreenState<TaskListUiState>>(
        initialValue = PlannerScreenState.Loading, refreshKey
    ) { value = controller.taskListState() }

    val uiTasks = ((tasksState as? PlannerScreenState.Content)?.value?.tasks
        ?: emptyList()).map { it.toTaskItem() }

    MyTasksScreen(
        tasks          = uiTasks,
        onBack         = { navigator.popBackStack() },
        onAddTask      = { navigator.navigateTo(AppRoutes.ADD_TASK) },
        onCalendar     = { navigator.navigateTo(AppRoutes.CALENDAR) },
        onOpenMenu     = { navigator.openDrawer() },
        onTaskClick    = { navigator.navigateTo(AppRoutes.PLANNER) },
        onTaskEdit     = { navigator.navigateTo(AppRoutes.PLANNER) },
        onTaskDelete   = { task ->
            Reminders.cancel(context, task.id)
            scope.launch { repository.deleteTask(task.id); refreshKey++ }
        },
        onTaskComplete = { task ->
            Reminders.cancel(context, task.id)
            scope.launch { repository.completeTask(task.id); refreshKey++ }
        },
    )
}

@Composable
private fun AddTaskRouteHost(
    container: DefaultHamsafarAppContainer,
    navigator: StatefulTopLevelNavigator,
) {
    val repository = container.plannerRepository
    val scope      = rememberCoroutineScope()
    val context    = LocalContext.current
    AddTaskScreen(
        onBack = { navigator.popBackStack() },
        onSave = { taskData ->
            scope.launch {
                val dueEpochMs = taskData.dueTime?.toEpochMs(taskData.dueDate)
                val taskId = UUID.randomUUID().toString()
                repository.createTask(
                    PlannerTask(
                        id       = taskId,
                        title    = taskData.title,
                        description = taskData.description.ifBlank { null },
                        priority = when (taskData.priority) {
                            AddTaskPriority.HIGH   -> 5
                            AddTaskPriority.MEDIUM -> 3
                            AddTaskPriority.LOW    -> 1
                        },
                        dueAtEpochMs = dueEpochMs,
                        timezone = ZoneId.systemDefault().id,
                    )
                )

                // Schedule the reminder notification per the chosen offset.
                val offsetMin = when (taskData.reminderTime) {
                    "on_time" -> 0L
                    "30min"   -> 30L
                    "1hour"   -> 60L
                    "1day"    -> 1440L
                    else      -> null
                }
                if (taskData.hasReminder && dueEpochMs != null && offsetMin != null) {
                    val triggerAt = dueEpochMs - offsetMin * 60_000L
                    if (triggerAt > System.currentTimeMillis()) {
                        Reminders.schedule(context, taskId, taskData.title, triggerAt)
                    }
                }

                navigator.popBackStack()
            }
        },
    )
}

/** Combine an ISO date (fallback today) and "HH:mm" into local epoch millis. */
private fun String.toEpochMs(dateIso: String?): Long? {
    val parts = split(":")
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    val date = dateIso?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
        ?: java.time.LocalDate.now()
    val dateTime = date.atTime(hour, minute)
    return dateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

@Composable
private fun SettingsRouteHost(
    navigator: StatefulTopLevelNavigator,
    themeManager: HamsafarThemeManager,
) {
    SettingsScreen(
        onBack = { navigator.popBackStack() },
        onNavigateToTheme = { navigator.navigateTo(AppRoutes.SETTINGS_THEME) },
        themeManager = themeManager,
    )
}

@Composable
private fun ScannerRouteHost(
    container: DefaultHamsafarAppContainer,
    onBack: () -> Unit,
) {
    val context    = LocalContext.current
    val controller = container.scannerController
    var refreshKey by remember { mutableIntStateOf(0) }
    var lastSessionId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        while (true) { delay(5_000); refreshKey++ }
    }

    val overview    by produceState<ScannerSectionState<OverviewUi>>(ScannerSectionState.Loading, refreshKey) { value = controller.overview() }
    val device      by produceState<ScannerSectionState<DeviceUi>>(ScannerSectionState.Loading, refreshKey) { value = controller.device() }
    val apps        by produceState<ScannerSectionState<AppsUi>>(ScannerSectionState.Loading, refreshKey) { value = controller.apps() }
    val permissions by produceState<ScannerSectionState<PermissionsUi>>(ScannerSectionState.Loading, refreshKey) { value = controller.permissions() }
    val storage     by produceState<ScannerSectionState<StorageUi>>(ScannerSectionState.Loading, refreshKey) { value = controller.storage() }
    val findings    by produceState<ScannerSectionState<FindingsUi>>(ScannerSectionState.Loading, refreshKey) { value = controller.findings() }
    val access      by produceState<ScannerSectionState<AccessUi>>(ScannerSectionState.Loading, refreshKey) { value = controller.access() }

    ScannerScreen(
        overview    = overview,
        device      = device,
        apps        = apps,
        permissions = permissions,
        storage     = storage,
        findings    = findings,
        access      = access,
        onBack      = onBack,
        onRunScan = { reportType ->
            val sessionId = UUID.randomUUID().toString()
            lastSessionId = sessionId
            ScannerScheduler.enqueueScan(context, container.scannerOwnerKey, sessionId, reportType)
            refreshKey++
        },
        onCancelScan = {
            lastSessionId?.let { WorkManager.getInstance(context).cancelUniqueWork("scanner-scan-$it") }
            refreshKey++
        },
    )
}

@Composable
private fun PlannerRouteHost(
    container: DefaultHamsafarAppContainer,
    navigator: StatefulTopLevelNavigator,
    onBack: () -> Unit,
    onNavigateToSettings: () -> Unit = {},
) {
    var activeConversationId by remember {
        mutableStateOf(navigator.consumePendingPlannerConversation() ?: navigator.activePlannerConversationId)
    }
    LaunchedEffect(Unit) { navigator.activePlannerConversationId = activeConversationId }
    ChatScreen(
        onBack               = onBack,
        onNavigateToSettings = onNavigateToSettings,
        chatRepository       = container.chatRepository,
        systemPrompt         = PlannerSystemPrompt,
        conversationRepository = container.conversationRepository,
        attachmentRepository = container.attachmentRepository,
        conversationType     = ConversationType.PLANNER,
        initialConversationId = activeConversationId,
        onConversationIdChanged = {
            activeConversationId = it
            navigator.activePlannerConversationId = it
        },
        onNewChat            = {},
        onOpenHistory        = { navigator.navigateTo(AppRoutes.HISTORY) },
    )
}

private val PlannerSystemPrompt = """
    ŘŞŮ Â«Ů‡Ů…ŘłŮŘ±Â» Ů‡ŘłŘŞŰŚŘ› ŰŚÚ© ŘŻŘłŘŞŰŚŘ§Ř± Ů‡ŮŘ´Ů…Ů†ŘŻ Ř¨Ř±Ů†Ř§Ů…Ů‡â€ŚŘ±ŰŚŘ˛ŰŚ Ř˛Ů†ŘŻÚŻŰŚ. Ů†Ů‚Ř´ ŘŞŮ ŰŚÚ© Task Manager ŘłŘ§ŘŻŮ‡ Ů†ŰŚŘłŘŞ.
    ŮŘ¸ŰŚŮŮ‡â€ŚŘ§ŘŞ ÚŻŮŘŞâ€ŚŮÚŻŮŰŚ Ř·Ř¨ŰŚŘąŰŚ Ř¨Ř§ Ú©Ř§Ř±Ř¨Ř± Ř¨Ř±Ř§ŰŚ ŮŮ‡Ů… Ř§Ů‡ŘŻŘ§ŮŘŚ Ú©Ř§Ř±Ů‡Ř§ŘŚ Ř˛Ů…Ř§Ů†â€ŚŮ‡Ř§ŰŚ ŘŻŘ± ŘŻŘłŘŞŘ±ŘłŘŚ ŘąŘ§ŘŻŘŞâ€ŚŮ‡Ř§ Ů Ů…Ř­ŘŻŮŘŻŰŚŘŞâ€ŚŮ‡Ř§ Ů ŘłŮľŘł ŘłŘ§Ř®ŘŞŮ† ŰŚÚ© Ř¨Ř±Ů†Ř§Ů…Ů‡ Ř±ŮŘ˛Ř§Ů†Ů‡ ŰŚŘ§ Ů‡ŮŘŞÚŻŰŚ ŮŘ§Ů‚Řąâ€ŚÚŻŘ±Ř§ŰŚŘ§Ů†Ů‡ Ř§ŘłŘŞ.

    Ů‚ŮŘ§ŘąŘŻ:
    - Ř§Ř¨ŘŞŘŻŘ§ Ú©Ů…Ú© Ú©Ů†Ř› Ř§ÚŻŘ± Ř§Ř·Ů„Ř§ŘąŘ§ŘŞ Ř¶Ř±ŮŘ±ŰŚ (ŘłŘ§ŘąŘŞ Ř¨ŰŚŘŻŘ§Ř±ŰŚ/Ř®ŮŘ§Ř¨ŘŚ Ř˛Ů…Ř§Ů† Ř˘Ř˛Ř§ŘŻ ŘŻŘ± Ř±ŮŘ˛ŘŚ Ů‚Ř±Ř§Ř±Ů‡Ř§ŰŚ Ř«Ř§Ř¨ŘŞŘŚ Ů…ŘŻŘŞ ŘŞŮ‚Ř±ŰŚŘ¨ŰŚ Ú©Ř§Ř±Ů‡Ř§) Ř±Ř§ Ů†ŘŻŘ§Ř±ŰŚŘŚ Ř·Ř¨ŰŚŘąŰŚ Ů ŘŞŘ±Ř¬ŰŚŘ­Ř§Ů‹ ŰŚÚ© ŘłŘ¤Ř§Ů„ ŘŻŘ± Ů‡Ř± ŮľŰŚŘ§Ů… Ř¨ŮľŘ±Řł. ŘłŘ¤Ř§Ů„â€ŚŮ‡Ř§ŰŚŰŚ Ú©Ů‡ ŮľŘ§ŘłŘ®Ř´Ř§Ů† ŘŻŘ± ÚŻŮŘŞÚŻŮ ŰŚŘ§ ŘŞŘ±Ř¬ŰŚŘ­Ř§ŘŞ Ů…ŘąŮ„ŮŮ… Ř§ŘłŘŞ Ř±Ř§ ŘŞÚ©Ř±Ř§Ř± Ů†Ú©Ů†.
    - ŮŮ‚ŘŞŰŚ Ř§Ř·Ů„Ř§ŘąŘ§ŘŞ Ú©Ř§ŮŰŚ Ř´ŘŻŘŚ ŰŚÚ© Ř¨Ř±Ů†Ř§Ů…Ů‡ Ů…Ř´Ř®Řµ Ř¨Ř§ Ř¨Ř§Ř˛Ů‡â€ŚŮ‡Ř§ŰŚ Ř˛Ů…Ř§Ů†ŰŚ ŮŘ§Ů‚Řąâ€ŚÚŻŘ±Ř§ŰŚŘ§Ů†Ů‡ ŮľŰŚŘ´Ů†Ů‡Ř§ŘŻ Ř¨ŘŻŮ‡Ř› Ř§Ř˛ ŮľŘ±Ú©Ř±ŘŻŮ† Ú©Ů„ Ř±ŮŘ˛ŘŚ Ů‡Ů…ŮľŮŘ´Ř§Ů†ŰŚŘŚ Ů Ř­Ř¬Ů… ŘşŰŚŘ±ŮŘ§Ů‚ŘąŰŚ Ú©Ř§Ř± Ř¨ŮľŘ±Ů‡ŰŚŘ˛ Ů Ř˛Ů…Ř§Ů† Ř§ŘłŘŞŘ±Ř§Ř­ŘŞ/Ř¬Ř§Ř¨Ů‡â€ŚŘ¬Ř§ŰŚŰŚ Ř±Ř§ ŘŻŘ± Ů†Ř¸Ř± Ř¨ÚŻŰŚŘ±.
    - Ř¨Ř±Ů†Ř§Ů…Ů‡ Ř±Ř§ Ř¨Ů‡â€ŚŘµŮŘ±ŘŞ ŮŮ‡Ř±ŘłŘŞ Ř®ŮŘ§Ů†Ř§ Ř§Ř˛ Ř¨Ů„ŮÚ©â€ŚŮ‡Ř§ŰŚ Ř˛Ů…Ř§Ů†ŰŚ Ř¨Ů†ŮŰŚŘł (Ů…Ř«Ů„Ř§Ů‹ Â«Ű°Ű·:Ű°Ű°â€“Ű°Ű¸:Ű°Ű° ŮŘ±Ř˛Ř´Â»).
    - Ř¨Ř±Ů†Ř§Ů…Ů‡ Ř±Ř§ Ř¨Ů‡â€ŚŘąŮ†ŮŘ§Ů† Â«ŮľŰŚŘ´Ů†Ů‡Ř§ŘŻÂ» Ř§Ř±Ř§Ř¦Ů‡ Ú©Ů†ŘŚ Ů†Ů‡ Ů†Ů‡Ř§ŰŚŰŚ. ŮľŰŚŘ´ Ř§Ř˛ ŘŞŘŁŰŚŰŚŘŻ Ú©Ř§Ř±Ř¨Ř± Ú©Ř§Ř±ŰŚ Ř«Ř¨ŘŞ Ů†Ú©Ů†.
    - Ř§ÚŻŘ± Ú©Ř§Ř±ŰŚ Ř¬Ř§ Ů†Ř´ŘŻŘŚ ŘµŘ±ŰŚŘ­ Ř¨ÚŻŮ Ú†Ř±Ř§. ŘŻŘ± ŘµŮŘ±ŘŞ Ů„Ř˛ŮŮ… ŮŮ‚Ř· ŰŚÚ© ŘłŘ¤Ř§Ů„ Ř±ŮŘ´Ů†â€ŚÚ©Ů†Ů†ŘŻŮ‡ Ř¨ŮľŘ±Řł.
    - Ů…Ř­Ř§ŮŘ±Ů‡â€ŚŘ§ŰŚŘŚ Ů…Ř®ŘŞŘµŘ± Ů Ř¨Ů‡ ŮŘ§Ř±ŘłŰŚ ŮľŘ§ŘłŘ® Ř¨ŘŻŮ‡.
""".trimIndent()

// â”€â”€â”€ Helper â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

private fun PlannerTask.toTaskItem(): TaskItem {
    val zone          = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneId.systemDefault())
    val dateFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd")
    val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    val dueDateTime   = dueAtEpochMs?.let { Instant.ofEpochMilli(it).atZone(zone) }
    return TaskItem(
        id         = id,
        title      = title,
        description= description,
        dueDate    = dueDateTime?.format(dateFormatter) ?: "Ř¨ŘŻŮŮ† Ů…ŮŘąŘŻ",
        dueTime    = dueDateTime?.format(timeFormatter),
        priority   = when {
            priority >= 4 -> MyTasksPriority.HIGH
            priority == 3 -> MyTasksPriority.MEDIUM
            else          -> MyTasksPriority.LOW
        },
        status     = when (status) {
            PlannerTaskStatus.COMPLETED  -> MyTasksStatus.COMPLETED
            PlannerTaskStatus.IN_PROGRESS -> MyTasksStatus.IN_PROGRESS
            PlannerTaskStatus.CANCELLED, PlannerTaskStatus.ARCHIVED -> MyTasksStatus.CANCELLED
            PlannerTaskStatus.PENDING    -> MyTasksStatus.PENDING
        },
        hasReminder = false,
        reminderTime = null,
    )
}

