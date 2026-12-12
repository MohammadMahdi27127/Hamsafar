package app.hamsafar.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import app.hamsafar.android.feature.planner.PlannerScreenState
import app.hamsafar.android.feature.planner.PlannerTask
import app.hamsafar.android.feature.planner.TaskListUiState
import app.hamsafar.android.feature.planner.TaskStatus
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
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Single-activity host (:app composition root consumer).
 *
 * Phase 7 final integration: route state is owned by
 * [StatefulTopLevelNavigator] (existing boundary, no navigation
 * library). The Scanner destination hosts the feature's
 * `ScannerScreen` (all seven B.12 sections) fed by the
 * Room-backed [app.hamsafar.android.feature.scanner.ScannerController];
 * "run scan" enqueues real WorkManager work bound to the current
 * account key, and section states refresh while the screen is
 * visible as background jobs progress.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as HamsafarApplication).container
        setContent {
            MaterialTheme {
                HamsafarAppHost(container)
            }
        }
    }
}

@Composable
private fun HamsafarAppHost(container: DefaultHamsafarAppContainer) {
    val navigator = remember { StatefulTopLevelNavigator() }
    when (navigator.currentRoute) {
        AppRoutes.SCANNER -> ScannerRouteHost(
            container = container,
            onBack = { navigator.popBackStack() },
        )
        AppRoutes.PLANNER -> PlannerRouteHost(
            container = container,
            onBack = { navigator.popBackStack() },
        )
        else -> Column(modifier = Modifier.padding(16.dp)) {
            Text("Hamsafar")
            Button(
                onClick = { navigator.navigateTo(AppRoutes.SCANNER) },
                modifier = Modifier.padding(top = 12.dp),
            ) {
                Text("Scanner")
            }
            Button(
                onClick = { navigator.navigateTo(AppRoutes.PLANNER) },
                modifier = Modifier.padding(top = 12.dp),
            ) {
                Text("Planner")
            }
        }
    }
}

@Composable
private fun ScannerRouteHost(
    container: DefaultHamsafarAppContainer,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val controller = container.scannerController
    var refreshKey by remember { mutableIntStateOf(0) }
    var lastSessionId by remember { mutableStateOf<String?>(null) }

    // Reflect background WorkManager progress while the screen is open.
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
 * Planner destination (Phase 2 integration — minimal functional host,
 * NOT final UI design). Reads go through [PlannerScreenState] via
 * `produceState` (cancelled when leaving the route — no leaked jobs,
 * no duplicate loads on recomposition); writes use the existing
 * repository operations. All Room access happens inside
 * `RoomPlannerLocalStore` on Dispatchers.IO (Phase 1), so nothing here
 * touches the database on the Main thread. Remote proposal/sync
 * operations stay unavailable (transport null until B-12) and the
 * banner says so explicitly instead of implying success.
 */
@Composable
private fun PlannerRouteHost(
    container: DefaultHamsafarAppContainer,
    onBack: () -> Unit,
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
                        if (task.status != TaskStatus.COMPLETED) {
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
