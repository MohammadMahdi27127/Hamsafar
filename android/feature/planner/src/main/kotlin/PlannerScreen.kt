package app.hamsafar.android.feature.planner

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.hamsafar.android.feature.planner.TaskStatus
import androidx.compose.material3.icons.filled.NavigateBack

@Composable
fun PlannerScreen(
    onBack: () -> Unit = {},
) {
    val selectedTab = remember { mutableStateOf<Int>(0) }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "Planner",
                style = MaterialTheme.typography.h4,
                modifier = Modifier.padding(bottom = 16.dp),
            )
        }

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
                icon = { Icon(Icons.Default.Assignment, contentDescription = null) },
                label = { Text("Upcoming") },
                selected = selectedTab.value == 1,
                onClick = { selectedTab.value = 1 },
            )
            BottomNavigationItem(
                icon = { Icon(Icons.Default.Schedule, contentDescription = null) },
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
                icon = { Icon(Icons.Default.Sync, contentDescription = null) },
                label = { Text("Sync") },
                selected = selectedTab.value == 5,
                onClick = { selectedTab.value = 5 },
            )
        }

        when (selectedTab.value) {
            0 -> Text("Today view placeholder", style = MaterialTheme.typography.bodyLarge)
            1 -> Text("Upcoming view placeholder", style = MaterialTheme.typography.bodyLarge)
            2 -> Text("Weekly view placeholder", style = MaterialTheme.typography.bodyLarge)
            3 -> Text("Tasks view placeholder", style = MaterialTheme.typography.bodyLarge)
            4 -> Text("Proposals view placeholder", style = MaterialTheme.typography.bodyLarge)
            5 -> Text("Sync settings placeholder", style = MaterialTheme.typography.bodyLarge)
        }

        OutlinedButton(
            onClick = onBack,
        ) {
            Text("Back")
        }
    }
}
