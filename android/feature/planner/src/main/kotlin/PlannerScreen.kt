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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlannerScreen(
    onBack: () -> Unit = {},
    repository: PlannerRepository? = null,
) {
    var selectedTab by remember { mutableStateOf(0) }
    var tasks by remember { mutableStateOf<List<PlannerTask>>(emptyList()) }
    val scope = rememberCoroutineScope()

    // Load tasks when a repository is available.
    LaunchedEffect(repository) {
        if (repository != null) {
            scope.launch {
                val result = repository.tasks()
                when (result) {
                    is AppResult.Success -> tasks = result.value
                    is AppResult.Failure -> { /* surface error via state */ }
                }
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
                        Text("Today view: tasks due today and reminders", style = MaterialTheme.typography.bodyLarge)
                        if (tasks.isEmpty()) {
                            Text("No tasks for today", style = MaterialTheme.typography.bodyMedium)
                        } else {
                            tasks.forEach { task ->
                                PlannerTaskRow(task = task)
                            }
                        }
                    }
                    1 -> Text("Upcoming view placeholder", style = MaterialTheme.typography.bodyLarge)
                    2 -> Text("Weekly view placeholder", style = MaterialTheme.typography.bodyLarge)
                    3 -> Text("Tasks view placeholder", style = MaterialTheme.typography.bodyLarge)
                    4 -> Text("Proposals view placeholder", style = MaterialTheme.typography.bodyLarge)
                    5 -> Text("Recurrence view placeholder", style = MaterialTheme.typography.bodyLarge)
                    6 -> Text("Sync view placeholder", style = MaterialTheme.typography.bodyLarge)
                    7 -> Text("Conflicts view placeholder", style = MaterialTheme.typography.bodyLarge)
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
