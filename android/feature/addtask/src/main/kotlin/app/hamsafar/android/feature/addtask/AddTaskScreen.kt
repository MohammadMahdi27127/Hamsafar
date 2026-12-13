package app.hamsafar.android.feature.addtask

import app.hamsafar.android.core.designsystem.HamsafarScaffold
import app.hamsafar.android.core.designsystem.HamsafarScrollableContent
import app.hamsafar.android.core.designsystem.HamsafarPrimaryButton
import app.hamsafar.android.core.designsystem.HamsafarText
import app.hamsafar.android.core.designsystem.HamsafarTextField
import app.hamsafar.android.core.designsystem.HamsafarMultilineTextField
import app.hamsafar.android.core.designsystem.HamsafarCard
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.HamsafarChip
import app.hamsafar.android.core.designsystem.HamsafarSectionHeader
import app.hamsafar.android.core.designsystem.TopAppBarAction
import app.hamsafar.android.core.designsystem.HamsafarSpacing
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.Schedule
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
 * Add Task screen - comprehensive task creation form
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTaskScreen(
    onBack: () -> Unit,
    onSave: (TaskData) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var dueDate by remember { mutableStateOf("") }
    var dueTime by remember { mutableStateOf("") }
    var priority by remember { mutableStateOf(TaskPriority.MEDIUM) }
    var hasReminder by remember { mutableStateOf(false) }
    var reminderTime by remember { mutableStateOf("") }
    var isSaving by remember { mutableStateOf(false) }

    val isValid = title.trim().isNotEmpty()

    HamsafarScaffold(
        title = "کار جدید",
        leadingIcon = Icons.Default.ArrowBack,
        onLeadingClick = onBack,
        trailingActions = listOf(
            app.hamsafar.android.core.designsystem.TopAppBarAction(
                icon = Icons.Default.Check,
                description = "ذخیره",
                onClick = {
                    if (isValid && !isSaving) {
                        isSaving = true
                        val data = TaskData(
                            title = title.trim(),
                            description = description.trim(),
                            dueDate = if (dueDate.isNotBlank()) dueDate else null,
                            dueTime = if (dueTime.isNotBlank()) dueTime else null,
                            priority = priority,
                            hasReminder = hasReminder,
                            reminderTime = if (hasReminder && reminderTime.isNotBlank()) reminderTime else null
                        )
                        onSave(data)
                    }
                }
            )
        )
    ) { innerPadding ->
      Box(modifier = Modifier.fillMaxSize()) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            HamsafarScrollableContent(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp,
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    end = 16.dp,
                    bottom = 100.dp // Space for bottom action
                )
            ) {
                // Title field (required)
                TitleSection(
                    title = title,
                    onTitleChange = { title = it }
                )

                // Description
                DescriptionSection(
                    description = description,
                    onDescriptionChange = { description = it }
                )

                // Date & Time
                DateTimeSection(
                    dueDate = dueDate,
                    onDueDateChange = { dueDate = it },
                    dueTime = dueTime,
                    onDueTimeChange = { dueTime = it }
                )

                // Priority
                PrioritySection(
                    priority = priority,
                    onPriorityChange = { priority = it }
                )

                // Reminder
                ReminderSection(
                    hasReminder = hasReminder,
                    onHasReminderChange = { hasReminder = it },
                    reminderTime = reminderTime,
                    onReminderTimeChange = { reminderTime = it }
                )

                // Save button at bottom
                androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 32.dp))
            }
        }

        // Bottom fixed save button
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(16.dp)
                .background(MaterialTheme.colorScheme.surface),
            shape = app.hamsafar.android.core.designsystem.HamsafarShape.large
        ) {
            HamsafarPrimaryButton(
                onClick = {
                    if (isValid && !isSaving) {
                        isSaving = true
                        val data = TaskData(
                            title = title.trim(),
                            description = description.trim(),
                            dueDate = if (dueDate.isNotBlank()) dueDate else null,
                            dueTime = if (dueTime.isNotBlank()) dueTime else null,
                            priority = priority,
                            hasReminder = hasReminder,
                            reminderTime = if (hasReminder && reminderTime.isNotBlank()) reminderTime else null
                        )
                        onSave(data)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = isValid && !isSaving
            ) {
                if (isSaving) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        androidx.compose.material3.CircularProgressIndicator(
                            modifier = Modifier.size(20.dp).padding(end = 8.dp),
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        app.hamsafar.android.core.designsystem.HamsafarText(text = "ذخیره...")
                    }
                } else {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp).padding(end = 8.dp)
                        )
                        app.hamsafar.android.core.designsystem.HamsafarText(text = "ذخیره کار")
                    }
                }
            }
        }
      }
    }
}

@Composable
fun TitleSection(
    title: String,
    onTitleChange: (String) -> Unit
) {
    app.hamsafar.android.core.designsystem.HamsafarSectionHeader(
        title = "عنوان کار *"
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = app.hamsafar.android.core.designsystem.HamsafarShape.medium
    ) {
        app.hamsafar.android.core.designsystem.HamsafarTextField(
            value = title,
            onValueChange = onTitleChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = "عنوان کار را وارد کنید",
            singleLine = true
        )
    }
}

@Composable
fun DescriptionSection(
    description: String,
    onDescriptionChange: (String) -> Unit
) {
    app.hamsafar.android.core.designsystem.HamsafarSectionHeader(
        title = "توضیحات (اختیاری)"
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = app.hamsafar.android.core.designsystem.HamsafarShape.medium
    ) {
        app.hamsafar.android.core.designsystem.HamsafarMultilineTextField(
            value = description,
            onValueChange = onDescriptionChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = "توضیحات بیشتر در مورد کار...",
            minHeight = 100.dp
        )
    }
}

@Composable
fun DateTimeSection(
    dueDate: String,
    onDueDateChange: (String) -> Unit,
    dueTime: String,
    onDueTimeChange: (String) -> Unit
) {
    app.hamsafar.android.core.designsystem.HamsafarSectionHeader(
        title = "تاریخ و ساعت (اختیاری)"
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            modifier = Modifier.weight(1f),
            shape = app.hamsafar.android.core.designsystem.HamsafarShape.medium
        ) {
            app.hamsafar.android.core.designsystem.HamsafarTextField(
                value = dueDate,
                onValueChange = onDueDateChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = "تاریخ (مثال: ۱۴۰۳/۰۹/۱۵)",
                leadingIcon = { Icon(imageVector = Icons.Default.CalendarMonth, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                singleLine = true
            )
        }
        Surface(
            modifier = Modifier.weight(1f),
            shape = app.hamsafar.android.core.designsystem.HamsafarShape.medium
        ) {
            app.hamsafar.android.core.designsystem.HamsafarTextField(
                value = dueTime,
                onValueChange = onDueTimeChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = "ساعت (مثال: ۱۴:۳۰)",
                leadingIcon = { Icon(imageVector = Icons.Default.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                singleLine = true
            )
        }
    }
}

@Composable
fun PrioritySection(
    priority: TaskPriority,
    onPriorityChange: (TaskPriority) -> Unit
) {
    app.hamsafar.android.core.designsystem.HamsafarSectionHeader(
        title = "اولویت"
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TaskPriority.entries.forEach { p ->
            val isSelected = p == priority
            val (icon, color) = when (p) {
                TaskPriority.HIGH -> Icons.Default.PriorityHigh to MaterialTheme.colorScheme.error
                TaskPriority.MEDIUM -> Icons.Default.Flag to MaterialTheme.colorScheme.tertiary
                TaskPriority.LOW -> Icons.Default.WatchLater to MaterialTheme.colorScheme.onSurfaceVariant
            }
            app.hamsafar.android.core.designsystem.HamsafarChip(
                text = p.displayName,
                leadingIcon = { Icon(imageVector = icon, contentDescription = null, tint = if (isSelected) Color.White else color) },
                selected = isSelected,
                onClick = { onPriorityChange(p) }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderSection(
    hasReminder: Boolean,
    onHasReminderChange: (Boolean) -> Unit,
    reminderTime: String,
    onReminderTimeChange: (String) -> Unit
) {
    app.hamsafar.android.core.designsystem.HamsafarSectionHeader(
        title = "یادآوری"
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = app.hamsafar.android.core.designsystem.HamsafarShape.medium
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                app.hamsafar.android.core.designsystem.HamsafarText(
                    text = "یادآوری برای این کار",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                app.hamsafar.android.core.designsystem.HamsafarText(
                    text = "ساعت یادآوری را تعیین کنید",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            androidx.compose.material3.Switch(
                checked = hasReminder,
                onCheckedChange = onHasReminderChange,
                colors = androidx.compose.material3.SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.primary,
                    checkedTrackColor = MaterialTheme.colorScheme.primaryContainer,
                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    uncheckedTrackColor = MaterialTheme.colorScheme.outlineVariant
                )
            )
        }
    }

    if (hasReminder) {
        androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 8.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = app.hamsafar.android.core.designsystem.HamsafarShape.medium
        ) {
            app.hamsafar.android.core.designsystem.HamsafarTextField(
                value = reminderTime,
                onValueChange = onReminderTimeChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = "ساعت یادآوری (مثال: ۰۹:۰۰)",
                leadingIcon = { Icon(imageVector = Icons.Default.WatchLater, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                singleLine = true
            )
        }
    }
}

@Composable
fun TagsSection(
    tags: List<String>,
    onTagClick: (String) -> Unit,
    onAddTag: () -> Unit
) {
    app.hamsafar.android.core.designsystem.HamsafarSectionHeader(
        title = "برچسب‌ها",
        action = onAddTag,
        actionText = "افزودن"
    )

    if (tags.isEmpty()) {
        app.hamsafar.android.core.designsystem.HamsafarChip(
            text = "برچسبی وجود ندارد",
            modifier = Modifier.fillMaxWidth(),
            enabled = false
        )
    } else {
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tags.forEach { tag ->
                app.hamsafar.android.core.designsystem.HamsafarChip(
                    text = tag,
                    trailingIcon = { Icon(imageVector = Icons.Default.Close, contentDescription = "حذف", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp)) },
                    onClick = { onTagClick(tag) }
                )
            }
        }
    }
}

data class TaskData(
    val title: String,
    val description: String,
    val dueDate: String?,
    val dueTime: String?,
    val priority: TaskPriority,
    val hasReminder: Boolean,
    val reminderTime: String?
)

enum class TaskPriority(val displayName: String, val order: Int) {
    HIGH("بالا", 0),
    MEDIUM("متوسط", 1),
    LOW("پایین", 2)
}