package app.hamsafar.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Visibility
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.work.WorkManager
import app.hamsafar.android.core.designsystem.HamsafarDrawerDivider
import app.hamsafar.android.core.designsystem.HamsafarDrawerHeader
import app.hamsafar.android.core.designsystem.HamsafarDrawerItem
import app.hamsafar.android.core.designsystem.HamsafarDrawerSectionHeader
import app.hamsafar.android.core.designsystem.HamsafarTheme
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
import app.hamsafar.android.feature.settings.SettingsScreen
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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Single-activity host (:app composition root consumer).
 * Route state is owned by [StatefulTopLevelNavigator]; the drawer is a
 * Material3 [ModalNavigationDrawer] synced with the navigator's drawer
 * state. Planner/Scanner destinations host their existing screens fed by
 * the container controllers; the new UI screens are wired to the same
 * Planner repository (no second task storage).
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as HamsafarApplication).container
        setContent {
            HamsafarTheme {
                HamsafarAppHost(container)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HamsafarAppHost(container: DefaultHamsafarAppContainer) {
    val navigator = remember { StatefulTopLevelNavigator() }
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    LaunchedEffect(navigator.isDrawerOpen) {
        if (navigator.isDrawerOpen) {
            drawerState.open()
        } else {
            drawerState.close()
        }
    }
    LaunchedEffect(drawerState.currentValue) {
        when (drawerState.currentValue) {
            DrawerValue.Open -> navigator.openDrawer()
            DrawerValue.Closed -> navigator.closeDrawer()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = { DrawerContent(navigator) },
        gesturesEnabled = true
    ) {
        when (navigator.currentRoute) {
            AppRoutes.HOME -> HomeRouteHost(
                container = container,
                navigator = navigator
            )
            AppRoutes.CHAT -> ChatRouteHost(
                container = container,
                navigator = navigator
            )
            AppRoutes.TASKS -> TasksRouteHost(
                container = container,
                navigator = navigator
            )
            AppRoutes.ADD_TASK -> AddTaskRouteHost(
                container = container,
                navigator = navigator
            )
            AppRoutes.SETTINGS -> SettingsRouteHost(navigator = navigator)
            AppRoutes.SCANNER -> ScannerRouteHost(
                container = container,
                onBack = { navigator.popBackStack() }
            )
            AppRoutes.PLANNER -> PlannerRouteHost(
                container = container,
                onBack = { navigator.popBackStack() }
            )
            else -> HomeRouteHost(
                container = container,
                navigator = navigator
            )
        }
    }
}

@Composable
private fun DrawerContent(navigator: StatefulTopLevelNavigator) {
    Column(modifier = Modifier.fillMaxHeight()) {
        HamsafarDrawerHeader(
            userName = "کاربر هم‌سفر",
            userEmail = "user@hamsafar.app",
            avatarInitials = "کس",
            onClick = { navigator.navigateTo(AppRoutes.SETTINGS) }
        )

        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            HamsafarDrawerItem(
                icon = Icons.Default.Home,
                text = "خانه",
                selected = navigator.currentRoute == AppRoutes.HOME,
                onClick = { navigator.navigateTo(AppRoutes.HOME) }
            )
            HamsafarDrawerItem(
                icon = Icons.Default.Chat,
                text = "چت",
                selected = navigator.currentRoute == AppRoutes.CHAT,
                onClick = { navigator.navigateTo(AppRoutes.CHAT) }
            )
            HamsafarDrawerItem(
                icon = Icons.Default.CheckCircle,
                text = "کارهای من",
                selected = navigator.currentRoute == AppRoutes.TASKS ||
                    navigator.currentRoute == AppRoutes.ADD_TASK,
                onClick = { navigator.navigateTo(AppRoutes.TASKS) }
            )
            HamsafarDrawerItem(
                icon = Icons.Default.Flag,
                text = "پلانر",
                selected = navigator.currentRoute == AppRoutes.PLANNER,
                onClick = { navigator.navigateTo(AppRoutes.PLANNER) }
            )
            HamsafarDrawerItem(
                icon = Icons.Default.Visibility,
                text = "اسکنر",
                selected = navigator.currentRoute == AppRoutes.SCANNER,
                onClick = { navigator.navigateTo(AppRoutes.SCANNER) }
            )
        }

        HamsafarDrawerDivider()

        HamsafarDrawerSectionHeader(text = "تنظیمات")
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            HamsafarDrawerItem(
                icon = Icons.Default.Notifications,
                text = "اعلان‌ها",
                onClick = { navigator.navigateTo(AppRoutes.SETTINGS) }
            )
            HamsafarDrawerItem(
                icon = Icons.Default.Storage,
                text = "فضای ذخیره‌سازی",
                onClick = { navigator.navigateTo(AppRoutes.SETTINGS) }
            )
            HamsafarDrawerItem(
                icon = Icons.Default.Palette,
                text = "تم برنامه",
                onClick = { navigator.navigateTo(AppRoutes.SETTINGS) }
            )
            HamsafarDrawerItem(
                icon = Icons.Default.Language,
                text = "زبان",
                onClick = { navigator.navigateTo(AppRoutes.SETTINGS) }
            )
        }

        HamsafarDrawerDivider()

        HamsafarDrawerSectionHeader(text = "سایر")
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            HamsafarDrawerItem(
                icon = Icons.Default.Settings,
                text = "تنظیمات",
                selected = navigator.currentRoute == AppRoutes.SETTINGS,
                onClick = { navigator.navigateTo(AppRoutes.SETTINGS) }
            )
            HamsafarDrawerItem(
                icon = Icons.Default.Person,
                text = "پروفایل",
                onClick = { navigator.navigateTo(AppRoutes.SETTINGS) }
            )
        }
    }
}

@Composable
private fun HomeRouteHost(
    container: DefaultHamsafarAppContainer,
    navigator: StatefulTopLevelNavigator
) {
    val controller = container.plannerController
    val tasksState by produceState<PlannerScreenState<TaskListUiState>>(
        initialValue = PlannerScreenState.Loading
    ) { value = controller.taskListState() }
    val recentTitles = (tasksState as? PlannerScreenState.Content)
        ?.value?.tasks?.take(3)?.map { it.title } ?: emptyList()
    HomeScreen(
        recentTasks = recentTitles,
        onNavigateToChat = { navigator.navigateTo(AppRoutes.CHAT) },
        onNavigateToTasks = { navigator.navigateTo(AppRoutes.TASKS) },
        onNavigateToScanner = { navigator.navigateTo(AppRoutes.SCANNER) },
        onNavigateToPlanner = { navigator.navigateTo(AppRoutes.PLANNER) },
        onNavigateToSettings = { navigator.navigateTo(AppRoutes.SETTINGS) },
        onAddTask = { navigator.navigateTo(AppRoutes.ADD_TASK) },
        onProfileClick = { navigator.openDrawer() }
    )
}

@Composable
private fun ChatRouteHost(
    container: DefaultHamsafarAppContainer,
    navigator: StatefulTopLevelNavigator
) {
    ChatScreen(
        onBack = { navigator.popBackStack() },
        onNavigateToSettings = { navigator.navigateTo(AppRoutes.SETTINGS) },
        chatRepository = container.chatRepository
    )
}

@Composable
private fun TasksRouteHost(
    container: DefaultHamsafarAppContainer,
    navigator: StatefulTopLevelNavigator
) {
    val controller = container.plannerController
    val repository = container.plannerRepository
    val scope = rememberCoroutineScope()
    var refreshKey by remember { mutableIntStateOf(0) }

    val tasksState by produceState<PlannerScreenState<TaskListUiState>>(
        initialValue = PlannerScreenState.Loading,
        refreshKey
    ) { value = controller.taskListState() }

    val uiTasks = ((tasksState as? PlannerScreenState.Content)?.value?.tasks
        ?: emptyList()).map { it.toTaskItem() }

    MyTasksScreen(
        tasks = uiTasks,
        onBack = { navigator.popBackStack() },
        onAddTask = { navigator.navigateTo(AppRoutes.ADD_TASK) },
        onTaskClick = { navigator.navigateTo(AppRoutes.PLANNER) },
        onTaskEdit = { navigator.navigateTo(AppRoutes.PLANNER) },
        onTaskDelete = { task ->
            scope.launch {
                repository.deleteTask(task.id)
                refreshKey++
            }
        },
        onTaskComplete = { task ->
            scope.launch {
                repository.completeTask(task.id)
                refreshKey++
            }
        }
    )
}

@Composable
private fun AddTaskRouteHost(
    container: DefaultHamsafarAppContainer,
    navigator: StatefulTopLevelNavigator
) {
    val repository = container.plannerRepository
    val scope = rememberCoroutineScope()
    AddTaskScreen(
        onBack = { navigator.popBackStack() },
        onSave = { taskData ->
            scope.launch {
                repository.createTask(
                    PlannerTask(
                        id = UUID.randomUUID().toString(),
                        title = taskData.title,
                        description = taskData.description.ifBlank { null },
                        priority = when (taskData.priority) {
                            AddTaskPriority.HIGH -> 5
                            AddTaskPriority.MEDIUM -> 3
                            AddTaskPriority.LOW -> 1
                        },
                        timezone = ZoneId.systemDefault().id
                    )
                )
                navigator.popBackStack()
            }
        }
    )
}

@Composable
private fun SettingsRouteHost(navigator: StatefulTopLevelNavigator) {
    SettingsScreen(onBack = { navigator.popBackStack() })
}

private fun PlannerTask.toTaskItem(): TaskItem {
    val zone = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneId.systemDefault())
    val dateFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd")
    val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    val dueDateTime = dueAtEpochMs?.let { Instant.ofEpochMilli(it).atZone(zone) }
    return TaskItem(
        id = id,
        title = title,
        description = description,
        dueDate = dueDateTime?.format(dateFormatter) ?: "بدون موعد",
        dueTime = dueDateTime?.format(timeFormatter),
        priority = when {
            priority >= 4 -> MyTasksPriority.HIGH
            priority == 3 -> MyTasksPriority.MEDIUM
            else -> MyTasksPriority.LOW
        },
        status = when (status) {
            PlannerTaskStatus.COMPLETED -> MyTasksStatus.COMPLETED
            PlannerTaskStatus.IN_PROGRESS -> MyTasksStatus.IN_PROGRESS
            PlannerTaskStatus.CANCELLED,
            PlannerTaskStatus.ARCHIVED -> MyTasksStatus.CANCELLED
            PlannerTaskStatus.PENDING -> MyTasksStatus.PENDING
        },
        hasReminder = false,
        reminderTime = null
    )
}

@Composable
private fun ScannerRouteHost(
    container: DefaultHamsafarAppContainer,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val controller = container.scannerController
    var refreshKey by remember { mutableIntStateOf(0) }
    var lastSessionId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            refreshKey++
        }
    }

    val overview by produceState<ScannerSectionState<OverviewUi>>(
        initialValue = ScannerSectionState.Loading, refreshKey,
    ) { value = controller.overview() }
    val device by produceState<ScannerSectionState<DeviceUi>>(
        initialValue = ScannerSectionState.Loading, refreshKey,
    ) { value = controller.device() }
    val apps by produceState<ScannerSectionState<AppsUi>>(
        initialValue = ScannerSectionState.Loading, refreshKey,
    ) { value = controller.apps() }
    val permissions by produceState<ScannerSectionState<PermissionsUi>>(
        initialValue = ScannerSectionState.Loading, refreshKey,
    ) { value = controller.permissions() }
    val storage by produceState<ScannerSectionState<StorageUi>>(
        initialValue = ScannerSectionState.Loading, refreshKey,
    ) { value = controller.storage() }
    val findings by produceState<ScannerSectionState<FindingsUi>>(
        initialValue = ScannerSectionState.Loading, refreshKey,
    ) { value = controller.findings() }
    val access by produceState<ScannerSectionState<AccessUi>>(
        initialValue = ScannerSectionState.Loading, refreshKey,
    ) { value = controller.access() }

    Column {
        Button(onClick = onBack, modifier = Modifier.padding(8.dp)) {
            Text("Back")
        }
        ScannerScreen(
            overview = overview,
            device = device,
            apps = apps,
            permissions = permissions,
            storage = storage,
            findings = findings,
            access = access,
            onRunScan = { reportType: ScanReportType ->
                val sessionId = UUID.randomUUID().toString()
                lastSessionId = sessionId
                ScannerScheduler.enqueueScan(
                    context = context,
                    ownerKey = container.scannerOwnerKey,
                    sessionId = sessionId,
                    reportType = reportType,
                )
                refreshKey++
            },
            onCancelScan = {
                lastSessionId?.let { sessionId ->
                    WorkManager.getInstance(context.applicationContext)
                        .cancelUniqueWork("scanner-scan-$sessionId")
                }
                refreshKey++
            },
        )
    }
}

/**
 * Planner destination: reads go through [PlannerScreenState] via
 * `produceState` (cancelled when leaving the route); writes use the
 * existing repository operations. Remote proposal/sync operations stay
 * unavailable (transport null until B-12) and the banner says so
 * explicitly instead of implying success.
 */
@Composable
private fun PlannerRouteHost(
    container: DefaultHamsafarAppContainer,
    onBack: () -> Unit
) {
    val controller = container.plannerController
    val repository = container.plannerRepository
    val scope = rememberCoroutineScope()
    var refreshKey by remember { mutableIntStateOf(0) }
    var newTaskTitle by remember { mutableStateOf("") }

    val tasksState by produceState<PlannerScreenState<TaskListUiState>>(
        initialValue = PlannerScreenState.Loading,
        refreshKey,
    ) { value = controller.taskListState() }

    Column(
        modifier = Modifier
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Button(onClick = onBack) {
            Text("Back")
        }
        Text(
            text = "Remote proposals and synchronization are unavailable " +
                "until sign-in (B-12) is implemented. Tasks below are " +
                "stored locally on this device.",
            modifier = Modifier.padding(top = 12.dp),
        )
        OutlinedTextField(
            value = newTaskTitle,
            onValueChange = { newTaskTitle = it },
            label = { Text("New task") },
            modifier = Modifier.padding(top = 12.dp),
        )
        Button(
            onClick = {
                val title = newTaskTitle.trim()
                if (title.isNotEmpty()) {
                    newTaskTitle = ""
                    scope.launch {
                        repository.createTask(
                            PlannerTask(
                                id = UUID.randomUUID().toString(),
                                title = title,
                                timezone = ZoneId.systemDefault().id,
                            ),
                        )
                        refreshKey++
                    }
                }
            },
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Text("Add task")
        }

        when (val state = tasksState) {
            is PlannerScreenState.Loading -> {
                CircularProgressIndicator(modifier = Modifier.padding(top = 16.dp))
                Text("Loading tasks…")
            }
            is PlannerScreenState.ErrorState -> {
                Text(text = state.message, modifier = Modifier.padding(top = 16.dp))
                Button(
                    onClick = { refreshKey++ },
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    Text("Retry")
                }
            }
            is PlannerScreenState.Content -> {
                val ui = state.value
                if (ui.pendingSyncCount > 0) {
                    Text(
                        text = "${ui.pendingSyncCount} change(s) waiting to sync.",
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
                if (ui.tasks.isEmpty()) {
                    Text("No tasks yet.", modifier = Modifier.padding(top = 16.dp))
                }
                ui.tasks.forEach { task ->
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        Text(task.title)
                        Text("Status: ${task.status.wire} · Priority: ${task.priority}")
                        task.dueAtEpochMs?.let { due ->
                            val date = Instant.ofEpochMilli(due)
                                .atZone(ZoneId.systemDefault())
                                .toLocalDate()
                            Text("Due: $date")
                        }
                        if (task.status != PlannerTaskStatus.COMPLETED) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        repository.completeTask(task.id)
                                        refreshKey++
                                    }
                                },
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                Text("Complete")
                            }
                        }
                    }
                }
            }
        }
    }
}
