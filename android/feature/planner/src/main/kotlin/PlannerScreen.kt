package app.hamsafar.android.feature.planner

import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.hamsafar.android.feature.planner.*
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.common.AppError
import kotlinx.coroutines.LaunchedEffect
import kotlinx.coroutines.async
import kotlinx.coroutines.await
import app.hamsafar.android.feature.planner.PlannerTask

@Composable
fun PlannerScreen(
    onBack: () -> Unit = {},
    repository: PlannerRepository? = null,
) {
    val context = LocalContext.current
    val selectedTab = remember { mutableStateOf<Int>(0) }
    val tasks by remember { mutableStateOf<List<PlannerTask>>(emptyList()) }
    val proposals by remember { mutableStateOf<List<PlanningProposal>>(emptyList()) }
    val conflicts by remember { mutableStateOf<List<PlannerConflict>>(emptyList()) }
    val syncStatus by remember { mutableStateOf<String?>("") }
    var showingError by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }

    // Load data when repository is available
    LaunchedEffect(repository) {
        if (repository != null) {
            val taskResult = repository.tasks().await()
            when (taskResult) {
                is AppResult.Success -> tasks = taskResult.value
                is AppResult.Failure -> {
                    showingError.value = true
                    errorMessage.value = taskResult.error.message
                }
            }
            val propResult = repository.proposals().await()
            when (propResult) {
                is AppResult.Success -> proposals = propResult.value
                is AppResult.Failure -> {
                    showingError.value = true
                    errorMessage.value = propResult.error.message
                }
            }
            val conflictResult = repository.conflicts().await()
            when (conflictResult) {
                is AppResult.Success -> conflicts = conflictResult.value
                is AppResult.Failure -> {
                    showingError.value = true
                    errorMessage.value = conflictResult.error.message
                }
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // Top bar with title and back button
        Box(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (selectedTab.value != 0) {
                    OutlinedButton(onClick = onBack) {
                        Text("Back")
                    }
                }
                Text(
                    text = when (selectedTab.value) {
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
                    style = MaterialTheme.typography.h5,
                )
            }
        }

        // Bottom navigation
        Box(modifier = Modifier.fillMaxSize().padding(8.dp)) {
            BottomNavigation(
                selectedItem = selectedTab.value,
                onItemClick = { tabIndex ->
                    selectedTab.value = tabIndex
                },
                backgroundColor = MaterialTheme.colorScheme.surface,
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                BottomNavigationItem(
                    icon = { Icon(Icons.Default.CalendarMonth, contentDescription = null) },
                    label = { Text("Today") },
                    selected = selectedTab.value == 0,
                    onClick = { selectedTab.value = 0 },
                )
                BottomNavigationItem(
                    icon = { Icon(Icons.Default.Schedule, contentDescription = null) },
                    label = { Text("Upcoming") },
                    selected = selectedTab.value == 1,
                    onClick = { selectedTab.value = 1 },
                )
                BottomNavigationItem(
                    icon = { Icon(Icons.Default.DayHistory, contentDescription = null) },
                    label = { Text("Weekly") },
                    selected = selectedTab.value == 2,
                    onClick = { selectedTab.value = 2 },
                )
                BottomNavigationItem(
                    icon = { Icon(Icons.Default.List, contentDescription = null) },
                    label = { Text("Tasks") },
                    selected = selectedTab.value == 3,
                    onClick = { selectedTab.value = 3 },
                )
                BottomNavigationItem(
                    icon = { Icon(Icons.Default.Event, contentDescription = null) },
                    label = { Text("Proposals") },
                    selected = selectedTab.value == 4,
                    onClick = { selectedTab.value = 4 },
                )
                BottomNavigationItem(
                    icon = { Icon(Icons.Default.Repeat, contentDescription = null) },
                    label = { Text("Recurrence") },
                    selected = selectedTab.value == 5,
                    onClick = { selectedTab.value = 5 },
                )
                BottomNavigationItem(
                    icon = { Icon(Icons.Default.Sync, contentDescription = null) },
                    label = { Text("Sync") },
                    selected = selectedTab.value == 6,
                    onClick = { selectedTab.value = 6 },
                )
                BottomNavigationItem(
                    icon = { Icon(Icons.Default.Error, contentDescription = null) },
                    label = { Text("Conflicts") },
                    selected = selectedTab.value == 7,
                    onClick = { selectedTab.value = 7 },
                )
            }
        }

        // Content area showing the selected tab
        Box(modifier = Modifier.fillMaxSize()) {
            when (selectedTab.value) {
                0 -> {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.Start,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Today view: shows tasks due today",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        if (tasks.isEmpty()) {
                            Text("No tasks for today", style = MaterialTheme.typography.body2)
                        } else {
                            tasks.forEach { task ->
                                PlannerTaskRow(task = task, onDelete = { /* TODO */ })
                            }
                        }
                        if (showingError) {
                            OutlinedButton(onClick = { showingError.value = false }) {
                                Text(errorMessage.value)
                            }
                        }
                    }
                }
                1 -> {
                    Column(
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Text("Upcoming view placeholder", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                2 -> {
                    Column(
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Text("Weekly view placeholder", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                3 -> {
                    Column(
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Text("Tasks view placeholder", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                4 -> {
                    Column(
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Text("Proposals view placeholder", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                5 -> {
                    Column(
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Text("Recurrence view placeholder", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                6 -> {
                    Column(
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Text("Sync view placeholder", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                7 -> {
                    Column(
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Text("Conflicts view placeholder", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                else -> {
                    Text("Planner home", style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (showingError) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showingError.value = false },
                    style = OutlinedButtonStyle.OutlinedButtonStyle3,
                ) {
                    Text("Dismiss error: ${errorMessage.value}")
                }
            }
        }
    }
}

@Composable
fun PlannerTaskRow(
    task: PlannerTask,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = task.title,
                style = MaterialTheme.typography.h6,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = task.description ?: "",
                style = MaterialTheme.typography.body2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                OutlinedButton(
                    onClick = onDelete,
                    style = OutlinedButtonStyle.OutlinedButtonStyle3,
                ) {
                    Text("Delete")
                }
            }
        }
    }
}

@Composable
fun EmptyTaskRow() {
    Text("No tasks", style = MaterialTheme.typography.body2)
}
