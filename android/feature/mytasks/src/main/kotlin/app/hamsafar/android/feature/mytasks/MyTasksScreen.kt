package app.hamsafar.android.feature.mytasks

import app.hamsafar.android.core.designsystem.HamsafarScaffold
import app.hamsafar.android.core.designsystem.HamsafarScrollableContent
import app.hamsafar.android.core.designsystem.HamsafarSectionHeader
import app.hamsafar.android.core.designsystem.HamsafarCard
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.HamsafarPrimaryButton
import app.hamsafar.android.core.designsystem.HamsafarSecondaryButton
import app.hamsafar.android.core.designsystem.HamsafarText
import app.hamsafar.android.core.designsystem.HamsafarEmptyState
import app.hamsafar.android.core.designsystem.HamsafarChip
import app.hamsafar.android.core.designsystem.HamsafarStatusIndicator
import app.hamsafar.android.core.designsystem.HamsafarTextField
import app.hamsafar.android.core.designsystem.HamsafarSearchField
import app.hamsafar.android.core.designsystem.HamsafarSpacing
import app.hamsafar.android.core.designsystem.TopAppBarAction
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * My Tasks screen - task list with filtering
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyTasksScreen(
    tasks: List<TaskItem>,
    onBack: () -> Unit,
    onAddTask: () -> Unit,
    onTaskClick: (TaskItem) -> Unit,
    onTaskEdit: (TaskItem) -> Unit,
    onTaskDelete: (TaskItem) -> Unit,
    onTaskComplete: (TaskItem) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(TaskFilter.ALL) }

    // Filter tasks
    val filteredTasks = tasks.filter { task ->
        val matchesFilter = when (selectedFilter) {
            TaskFilter.ALL -> true
            TaskFilter.PENDING -> task.status == TaskStatus.PENDING
            TaskFilter.COMPLETED -> task.status == TaskStatus.COMPLETED
            TaskFilter.HIGH_PRIORITY -> task.priority == TaskPriority.HIGH
        }
        val matchesSearch = task.title.lowercase().contains(searchQuery.lowercase()) ||
            task.description?.lowercase()?.contains(searchQuery.lowercase()) == true
        matchesFilter && matchesSearch
    }.sortedWith(compareByDescending<TaskItem> { it.priority.order }.thenBy { it.dueDate })

    HamsafarScaffold(
        title = "کارهای من",
        leadingIcon = Icons.Default.ArrowBack,
        onLeadingClick = onBack,
        trailingActions = listOf(
            app.hamsafar.android.core.designsystem.TopAppBarAction(
                icon = Icons.Default.Add,
                description = "افزودن کار",
                onClick = onAddTask
            )
        )
    ) { innerPadding ->
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Search and filters
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = innerPadding.calculateTopPadding() + 8.dp, end = 16.dp, bottom = 8.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shape = app.hamsafar.android.core.designsystem.HamsafarShape.large
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp)
                    ) {
                        // Search field
                        app.hamsafar.android.core.designsystem.HamsafarSearchField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = "جستجو در کارها..."
                        )

                        // Filter chips
                        androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TaskFilter.entries.forEach { filter ->
                                val isSelected = selectedFilter == filter
                                app.hamsafar.android.core.designsystem.HamsafarChip(
                                    text = filter.displayName,
                                    selected = isSelected,
                                    onClick = { selectedFilter = filter },
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                            }
                        }
                    }
                }

                // Task list
                if (tasks.isEmpty()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        app.hamsafar.android.core.designsystem.HamsafarEmptyState(
                            icon = Icons.Default.Assignment,
                            title = "هنوز کارهایی ثبت نشده",
                            message = "با دکمه + اولین کار خود را اضافه کنید",
                            actionText = "افزودن کار",
                            onAction = onAddTask
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(filteredTasks) { task ->
                            TaskItemCard(
                                task = task,
                                onClick = { onTaskClick(task) },
                                onEdit = { onTaskEdit(task) },
                                onDelete = { onTaskDelete(task) },
                                onComplete = { onTaskComplete(task) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskItemCard(
    task: TaskItem,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onComplete: () -> Unit
) {
    val (icon, priorityColor) = when (task.priority) {
        TaskPriority.HIGH -> Icons.Default.PriorityHigh to MaterialTheme.colorScheme.error
        TaskPriority.MEDIUM -> Icons.Default.Flag to MaterialTheme.colorScheme.tertiary
        TaskPriority.LOW -> Icons.Default.WatchLater to MaterialTheme.colorScheme.onSurfaceVariant
    }

    val isCompleted = task.status == TaskStatus.COMPLETED

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = app.hamsafar.android.core.designsystem.HamsafarShape.large,
        color = if (isCompleted) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        else MaterialTheme.colorScheme.surface,
        onClick = onClick
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Priority indicator
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(
                                when (task.priority) {
                                    TaskPriority.HIGH -> MaterialTheme.colorScheme.error
                                    TaskPriority.MEDIUM -> MaterialTheme.colorScheme.tertiary
                                    TaskPriority.LOW -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                RoundedCornerShape(4.dp)
                            )
                    )
                    // Title
                    app.hamsafar.android.core.designsystem.HamsafarText(
                        text = task.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            textDecoration = if (isCompleted) androidx.compose.ui.text.style.TextDecoration.LineThrough else null
                        ),
                        color = if (isCompleted) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface
                    )
                }

                // Status badge
                if (isCompleted) {
                    app.hamsafar.android.core.designsystem.HamsafarChip(
                        text = "انجام شده",
                        modifier = Modifier.padding(start = 8.dp),
                        selected = true,
                        enabled = false,
                        leadingIcon = { Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(16.dp)) }
                    )
                }

                androidx.compose.material3.IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "حذف کار",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Description
            task.description?.let {
                androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 8.dp))
                app.hamsafar.android.core.designsystem.HamsafarText(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Meta info row
            androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Due date
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CalendarMonth,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    app.hamsafar.android.core.designsystem.HamsafarText(
                        text = task.dueDate,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Due time
                task.dueTime?.let { time ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        app.hamsafar.android.core.designsystem.HamsafarText(
                            text = time,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Reminder
                if (task.hasReminder) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        app.hamsafar.android.core.designsystem.HamsafarStatusIndicator(
                            color = MaterialTheme.colorScheme.tertiary,
                            size = 6.dp
                        )
                        app.hamsafar.android.core.designsystem.HamsafarText(
                            text = "یادآوری: ${task.reminderTime}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }

                // Priority chip
                app.hamsafar.android.core.designsystem.HamsafarChip(
                    text = task.priority.displayName,
                    leadingIcon = { Icon(imageVector = icon, contentDescription = null, tint = if (task.priority == TaskPriority.HIGH) Color.White else priorityColor) },
                    selected = false,
                    onClick = null,
                    enabled = false
                )
            }

            // Action buttons (only for incomplete tasks)
            if (!isCompleted) {
                androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    app.hamsafar.android.core.designsystem.HamsafarSecondaryButton(
                        onClick = onEdit,
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(imageVector = Icons.Default.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp).padding(end = 4.dp))
                            app.hamsafar.android.core.designsystem.HamsafarText(text = "ویرایش")
                        }
                    }
                    app.hamsafar.android.core.designsystem.HamsafarPrimaryButton(
                        onClick = onComplete,
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(imageVector = Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp).padding(end = 4.dp))
                            app.hamsafar.android.core.designsystem.HamsafarText(text = "انجام")
                        }
                    }
                }
            }
        }
    }
}

// Data classes
data class TaskItem(
    val id: String,
    val title: String,
    val description: String?,
    val dueDate: String,
    val dueTime: String?,
    val priority: TaskPriority,
    val status: TaskStatus,
    val hasReminder: Boolean,
    val reminderTime: String?
)

enum class TaskFilter(val displayName: String) {
    ALL("همه"),
    PENDING("در انتظار"),
    COMPLETED("انجام شده"),
    HIGH_PRIORITY("اولویت بالا")
}

enum class TaskPriority(val displayName: String, val order: Int) {
    HIGH("بالا", 0),
    MEDIUM("متوسط", 1),
    LOW("پایین", 2)
}

enum class TaskStatus {
    PENDING,
    IN_PROGRESS,
    COMPLETED,
    CANCELLED
}

enum class SortOrder {
    DUE_DATE,
    PRIORITY,
    TITLE
}