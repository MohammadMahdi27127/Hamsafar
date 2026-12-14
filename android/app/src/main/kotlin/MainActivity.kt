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
            AppRoutes.PLANNER  -> PlannerRouteHost(container, onBack = { navigator.popBackStack() })
            AppRoutes.MESSAGES -> ImportantMessagesScreen(
                onBack = { navigator.popBackStack() },
                onConvertToTask = { navigator.navigateTo(AppRoutes.ADD_TASK) },
            )
            AppRoutes.CALENDAR -> PlaceholderScreen("تقویم", onBack = { navigator.popBackStack() })
            AppRoutes.PLUGINS  -> PluginsScreen(onBack = { navigator.popBackStack() })
            AppRoutes.HISTORY  -> PlaceholderScreen("تاریخچه گفتگوها", onBack = { navigator.popBackStack() })
            else               -> HomeRouteHost(container, navigator)
        }
    }
}

// ─── Placeholder for screens not yet implemented ─────────────────────────────

@Composable
private fun PlaceholderScreen(title: String, onBack: () -> Unit) {
    val colors = LocalAppColors.current
    AnimatedBackground {
        Column(
            modifier          = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Button(onClick = onBack, modifier = Modifier.align(Alignment.Start)) {
                Text("← بازگشت")
            }
            HamsafarLogo(size = 80.dp, modifier = Modifier.padding(top = 48.dp))
            Text(
                text     = title,
                color    = colors.ink,
                modifier = Modifier.padding(top = 24.dp),
                style    = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
            )
            Text(
                text     = "به‌زودی…",
                color    = colors.muted,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

// ─── Route hosts ─────────────────────────────────────────────────────────────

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
    ChatScreen(
        onBack               = { navigator.popBackStack() },
        onNavigateToSettings = { navigator.navigateTo(AppRoutes.SETTINGS) },
        chatRepository       = container.chatRepository,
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
    onBack: () -> Unit,
) {
    val controller = container.plannerController
    val repository = container.plannerRepository
    val scope      = rememberCoroutineScope()
    var refreshKey by remember { mutableIntStateOf(0) }
    var newTaskTitle by remember { mutableStateOf("") }
    val tasksState by produceState<PlannerScreenState<TaskListUiState>>(
        PlannerScreenState.Loading, refreshKey
    ) { value = controller.taskListState() }

    val colors = LocalAppColors.current
    AnimatedBackground {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())
        ) {
            Button(onClick = onBack) { Text("← بازگشت") }
            Text(
                text     = "برنامه‌ریز من",
                color    = colors.ink,
                modifier = Modifier.padding(top = 16.dp),
                style    = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
            )
            Text(
                "همگام‌سازی از راه دور در نسخه بعد اضافه می‌شود. کارها فعلاً فقط روی این گوشی ذخیره می‌شوند.",
                color    = colors.muted,
                modifier = Modifier.padding(top = 8.dp),
            )
            OutlinedTextField(
                value  = newTaskTitle,
                onValueChange = { newTaskTitle = it },
                label  = { Text("کار جدید") },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
            Button(
                onClick  = {
                    val t = newTaskTitle.trim()
                    if (t.isNotEmpty()) {
                        newTaskTitle = ""
                        scope.launch {
                            repository.createTask(PlannerTask(id = UUID.randomUUID().toString(), title = t, timezone = ZoneId.systemDefault().id))
                            refreshKey++
                        }
                    }
                },
                modifier = Modifier.padding(top = 8.dp),
            ) { Text("افزودن") }

            when (val s = tasksState) {
                is PlannerScreenState.Loading -> CircularProgressIndicator(modifier = Modifier.padding(top = 16.dp))
                is PlannerScreenState.ErrorState -> {
                    Text(s.message, color = colors.muted, modifier = Modifier.padding(top = 16.dp))
                    Button(onClick = { refreshKey++ }, modifier = Modifier.padding(top = 8.dp)) { Text("تلاش دوباره") }
                }
                is PlannerScreenState.Content -> {
                    s.value.tasks.forEach { task ->
                        Column(modifier = Modifier.padding(top = 12.dp)) {
                            Text(task.title, color = colors.ink)
                            if (task.status != PlannerTaskStatus.COMPLETED) {
                                Button(onClick = { scope.launch { repository.completeTask(task.id); refreshKey++ } }, modifier = Modifier.padding(top = 4.dp)) {
                                    Text("انجام شد")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ─── Helper ───────────────────────────────────────────────────────────────────

private fun PlannerTask.toTaskItem(): TaskItem {
    val zone          = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneId.systemDefault())
    val dateFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd")
    val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    val dueDateTime   = dueAtEpochMs?.let { Instant.ofEpochMilli(it).atZone(zone) }
    return TaskItem(
        id         = id,
        title      = title,
        description= description,
        dueDate    = dueDateTime?.format(dateFormatter) ?: "بدون موعد",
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
