package app.hamsafar.android.feature.mytasks

import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.GradientButton
import app.hamsafar.android.core.designsystem.HamsafarAvatarSmall
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.IconTile
import app.hamsafar.android.core.designsystem.LocalAppColors
import app.hamsafar.android.core.designsystem.darken
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ─── Data model ───────────────────────────────────────────────────────────────

data class TaskItem(
    val id: String,
    val title: String,
    val description: String?,
    /** Human-readable Persian (Jalali) due-date label, e.g. «۲۴ آذر ۱۴۰۵». */
    val dueDate: String,
    /** ISO yyyy-MM-dd due date used to pre-fill the edit form. */
    val dueDateIso: String? = null,
    val dueTime: String?,
    val priority: TaskPriority,
    val status: TaskStatus,
    val hasReminder: Boolean,
    val reminderTime: String?,
)

enum class TaskFilter(val displayName: String) {
    ALL("همه"), PENDING("در انتظار"), COMPLETED("انجام شده"), HIGH_PRIORITY("اولویت بالا")
}

enum class TaskPriority(val displayName: String, val order: Int) {
    HIGH("بالا", 0), MEDIUM("متوسط", 1), LOW("پایین", 2)
}

enum class TaskStatus { PENDING, IN_PROGRESS, COMPLETED, CANCELLED }
enum class SortOrder  { DUE_DATE, PRIORITY, TITLE }

// ─── Screen ───────────────────────────────────────────────────────────────────

@Composable
fun MyTasksScreen(
    tasks: List<TaskItem>,
    onBack: () -> Unit,
    onAddTask: () -> Unit,
    onTaskClick: (TaskItem) -> Unit,
    onTaskEdit: (TaskItem) -> Unit,
    onTaskDelete: (TaskItem) -> Unit,
    onTaskComplete: (TaskItem) -> Unit,
    onCalendar: () -> Unit = {},
    onOpenMenu: () -> Unit = {},
) {
    val colors = LocalAppColors.current
    val done  = tasks.count { it.status == TaskStatus.COMPLETED }
    val total = tasks.size
    val progress = if (total > 0) done.toFloat() / total.toFloat() else 0f
    val animProg by animateFloatAsState(progress, tween(1000, easing = FastOutSlowInEasing), label = "prog")

    AnimatedBackground(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    CircleIconButton(Icons.Default.Menu, "منو", onOpenMenu)
                    CircleIconButton(Icons.Default.CalendarMonth, "تقویم", onCalendar)
                }
                Column(
                    modifier = Modifier.align(Alignment.Center).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("کارهای من", color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 24.sp)
                    Text("فهرست کارها و یادآوری‌های تو", color = colors.muted, fontSize = 13.sp)
                }
            }

            // Stats row
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TaskStatCard(
                    label = "باقی‌مانده",
                    value = fa(total - done),
                    color = colors.gold,
                    progress = if (total > 0) (total - done).toFloat() / total else 0f,
                    modifier = Modifier.weight(1f),
                )
                TaskStatCard(
                    label = "انجام‌شده",
                    value = fa(done),
                    color = colors.accent2,
                    progress = animProg,
                    modifier = Modifier.weight(1f),
                )
            }

            // List
            if (tasks.isEmpty()) {
                Box(Modifier.fillMaxSize().weight(1f), Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.CheckCircle, null, tint = colors.muted, modifier = Modifier.size(64.dp))
                        Text("هنوز کاری ثبت نشده", color = colors.muted, modifier = Modifier.padding(top = 12.dp))
                        Text("با دکمه + اولین کار را اضافه کنید", color = colors.muted, fontSize = 12.sp)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(tasks, key = { it.id }) { task ->
                        TaskCard(
                            task       = task,
                            onComplete = { onTaskComplete(task) },
                            onEdit     = { onTaskEdit(task) },
                            onDelete   = { onTaskDelete(task) },
                            onClick    = { onTaskClick(task) },
                        )
                    }
                }
            }

            // Gradient CTA
            Box(Modifier.fillMaxWidth().padding(16.dp)) {
                GradientButton(onClick = onAddTask) {
                    Icon(Icons.Default.Add, null, tint = colors.buttonText, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("افزودن کار جدید", color = colors.buttonText, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun CircleIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    val colors = LocalAppColors.current
    Box(
        modifier = Modifier.size(44.dp).clip(HamsafarShape.full)
            .background(colors.card.copy(0.5f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = colors.ink, modifier = Modifier.size(20.dp)) }
}

@Composable
private fun TaskStatCard(
    label: String,
    value: String,
    color: Color,
    progress: Float,
    modifier: Modifier,
) {
    val colors = LocalAppColors.current
    GlassCard(modifier = modifier.height(96.dp), glowColor = color) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconTile(color = color, size = 36.dp) {
                    Icon(if (label == "باقی‌مانده") Icons.Default.Schedule else Icons.Default.CheckCircle,
                        null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Column {
                    Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 30.sp)
                    Text(label, color = colors.muted, fontSize = 12.sp)
                }
            }
            val p = progress.coerceIn(0f, 1f)
            Canvas(modifier = Modifier.fillMaxWidth().height(6.dp)) {
                val h = size.height
                drawRoundRect(
                    color = colors.chip,
                    size = size,
                    cornerRadius = CornerRadius(h / 2),
                )
                if (p > 0f) {
                    val w = size.width * p
                    drawRoundRect(
                        brush = Brush.horizontalGradient(listOf(color.copy(alpha = 0.7f), color)),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(h / 2),
                    )
                    drawCircle(
                        color = Color.White,
                        radius = h * 0.5f,
                        center = Offset(w.coerceIn(h / 2, size.width - h / 2), h / 2),
                    )
                } else {
                    drawCircle(color = color, radius = h * 0.42f, center = Offset(h / 2, h / 2))
                }
            }
        }
    }
}

/** Convert Latin digits to Persian digits. */
private fun fa(n: Int): String = n.toString().map {
    if (it in '0'..'9') ('۰' + (it - '0')) else it
}.joinToString("")

@Composable
private fun TaskCard(
    task: TaskItem,
    onComplete: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onClick: () -> Unit,
) {
    val colors    = LocalAppColors.current
    val isDone    = task.status == TaskStatus.COMPLETED
    val checkBg   by animateColorAsState(
        if (isDone) colors.accent1 else Color.Transparent, tween(200), label = "chk"
    )

    GlassCard(
        modifier     = Modifier.fillMaxWidth().clickable(onClick = onClick),
        cornerRadius = 20.dp,
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // Checkbox
                Box(
                    modifier = Modifier.size(28.dp).clip(HamsafarShape.full)
                        .background(
                            if (isDone) Brush.linearGradient(listOf(colors.accent1, colors.accent2))
                            else Brush.radialGradient(listOf(Color.Transparent, Color.Transparent))
                        )
                        .background(if (isDone) Color.Transparent else colors.chip, HamsafarShape.full)
                        .clickable(onClick = onComplete),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isDone) Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                }

                // Title + edit btn
                Text(
                    task.title,
                    color      = if (isDone) colors.muted else colors.ink,
                    fontWeight = FontWeight.SemiBold,
                    fontSize   = 17.sp,
                    textDecoration = if (isDone) TextDecoration.LineThrough else null,
                    modifier   = Modifier.weight(1f),
                )
                IconButton(onClick = onEdit, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.Edit, "ویرایش", tint = colors.muted, modifier = Modifier.size(16.dp))
                }
            }

            // Meta chips row
            Row(
                modifier = Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Date
                MetaChip(Icons.Default.CalendarMonth, task.dueDate, colors.gold)
                // Time
                task.dueTime?.let { MetaChip(Icons.Default.Schedule, it, colors.muted) }
                // Reminder
                if (task.hasReminder) {
                    MetaChip(Icons.Default.Notifications, task.reminderTime ?: "یادآور", colors.accent1)
                }
            }
        }
    }
}

@Composable
private fun MetaChip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color) {
    Row(
        modifier = Modifier.clip(HamsafarShape.full).background(color.copy(0.12f)).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(12.dp))
        Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}
