package app.hamsafar.android.feature.planner

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.hamsafar.android.core.common.AppResult
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import java.time.ZoneId
import java.time.Instant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlannerScreen(
    repository: PlannerRepository,
    onBack: () -> Unit = {},
) {
    var selectedTab by remember { mutableStateOf(0) }
    var tasks by remember { mutableStateOf<List<PlannerTask>>(emptyList()) }
    var proposals by remember { mutableStateOf<List<PlanningProposal>>(emptyList()) }
    var conflicts by remember { mutableStateOf<List<PlannerConflict>>(emptyList()) }
    var recurrence by remember { mutableStateOf<List<RecurrenceRule>>(emptyList()) }
    var syncMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // Load tasks when a repository is available.
    LaunchedEffect(repository) {
        scope.launch {
            val result = repository.tasks()
            when (result) {
                is AppResult.Success -> tasks = result.value
                is AppResult.Failure -> { /* surface error via state */ }
            }
            // Fetch recurrence rules for each task (best effort).
            val rules = tasks.mapNotNull { t ->
                val r = repository.getRecurrence(t.id)
                if (r is AppResult.Success) r.value else null
            }
            recurrence = rules
            val pResult = repository.proposals()
            when (pResult) {
                is AppResult.Success -> proposals = pResult.value
                is AppResult.Failure -> { /* surface error via state */ }
            }
            val cResult = repository.conflicts()
            when (cResult) {
                is AppResult.Success -> conflicts = cResult.value
                is AppResult.Failure -> { /* surface error via state */ }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = when (selectedTab) {
                            0 -> "Today"
                            1 -> "Upcoming"
                            2 -> "Weekly"
                            3 -> "Tasks"
                            4 -> "Proposals"
                            5 -> "Recurrence"
                            6 -> "Sync"
                            7 -> "Conflicts"
                            else -> "Planner"
                        },
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        content = {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Tab buttons
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(onClick = { selectedTab = 0 }, enabled = selectedTab == 0) { Text("Today") }
                    Button(onClick = { selectedTab = 1 }) { Text("Upcoming") }
                    Button(onClick = { selectedTab = 2 }) { Text("Weekly") }
                    Button(onClick = { selectedTab = 3 }) { Text("Tasks") }
                    Button(onClick = { selectedTab = 4 }) { Text("Proposals") }
                    Button(onClick = { selectedTab = 5 }) { Text("Recurrence") }
                    Button(onClick = { selectedTab = 6 }) { Text("Sync") }
                    Button(onClick = { selectedTab = 7 }) { Text("Conflicts") }
                }

                // Content for each tab
                when (selectedTab) {
                    0 -> {
                        val todayTasks = tasks.filter { isTaskToday(it) }
                        if (todayTasks.isEmpty()) {
                            Text("No tasks for today", style = MaterialTheme.typography.bodyMedium)
                        } else {
                            todayTasks.forEach { task ->
                                PlannerTaskRow(task = task)
                            }
                        }
                    }
                    1 -> {
                        val now = System.currentTimeMillis()
                        val upcoming = tasks.filter {
                            val t = it.dueAtEpochMs ?: it.startAtEpochMs
                            t != null && t >= now
                        }
                        if (upcoming.isEmpty()) {
                            Text("No upcoming tasks", style = MaterialTheme.typography.bodyLarge)
                        } else {
                            upcoming.forEach { task ->
                                PlannerTaskRow(task = task)
                            }
                        }
                    }
                    2 -> {
                        val now = System.currentTimeMillis()
                        val weekEnd = now + 7 * 24 * 60 * 60 * 1000L
                        val weekTasks = tasks.filter {
                            val t = it.dueAtEpochMs ?: it.startAtEpochMs
                            t != null && t >= now && t < weekEnd
                        }
                        Text("Weekly overview (${weekTasks.size} tasks in next 7 days)", style = MaterialTheme.typography.bodyLarge)
                        weekTasks.forEach { task ->
                            PlannerTaskRow(task = task)
                        }
                    }
                    3 -> {
                        Text("All tasks (${tasks.size})", style = MaterialTheme.typography.bodyLarge)
                        tasks.forEach { task ->
                            PlannerTaskRow(task = task)
                        }
                    }
                    4 -> {
                        if (proposals.isEmpty()) {
                            Text("No proposals", style = MaterialTheme.typography.bodyLarge)
                        } else {
                            proposals.forEach { proposal ->
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(proposal.summary, style = MaterialTheme.typography.titleMedium)
                                        Text("Status: ${proposal.status.wire}", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                    5 -> {
                        if (recurrence.isEmpty()) {
                            Text("No recurrence rules", style = MaterialTheme.typography.bodyLarge)
                        } else {
                            recurrence.forEach { rule ->
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("Rule: ${rule.rrule} (${rule.timezone})", style = MaterialTheme.typography.titleMedium)
                                        Text("Task: ${rule.taskId}", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                    6 -> {
                        Button(onClick = {
                            scope.launch {
                                val result = repository.syncNow()
                                syncMessage = when (result) {
                                    is AppResult.Success -> "Sync complete"
                                    is AppResult.Failure -> result.error.message
                                }
                            }
                        }) { Text("Sync now") }
                        syncMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    }
                    7 -> {
                        if (conflicts.isEmpty()) {
                            Text("No conflicts", style = MaterialTheme.typography.bodyLarge)
                        } else {
                            conflicts.forEach { conflict ->
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("Conflict: ${conflict.id}", style = MaterialTheme.typography.titleMedium)
                                        Text("Entity: ${conflict.entityId} (${conflict.entityType})", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    )
}

@Composable
fun PlannerTaskRow(
    task: PlannerTask,
) {
    Card(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = task.title,
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = task.description ?: "",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = task.status.wire,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun isTaskToday(task: PlannerTask): Boolean {
    val zoneName = task.timezone.ifBlank { ZoneId.systemDefault().id }
    val zone = try { ZoneId.of(zoneName) } catch (e: Exception) { ZoneId.systemDefault() }
    val now = ZonedDateTime.now().withZoneSameInstant(zone)
    val today = now.toLocalDate()
    val instant = task.dueAtEpochMs ?: task.startAtEpochMs ?: return false
    val zdt = Instant.ofEpochMilli(instant).atZone(zone)
    return zdt.toLocalDate() == today
}
