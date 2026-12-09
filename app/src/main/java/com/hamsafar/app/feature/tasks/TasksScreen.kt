package com.hamsafar.app.feature.tasks

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import android.animation.ValueAnimator
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hamsafar.app.core.ui.AmbientBackground
import com.hamsafar.app.core.ui.AppIconButton
import com.hamsafar.app.core.ui.EmptyState
import com.hamsafar.app.core.ui.GlassCard
import com.hamsafar.app.core.ui.GradientButton
import com.hamsafar.app.core.ui.GradientCheckbox
import com.hamsafar.app.core.ui.IconTile
import com.hamsafar.app.core.ui.MetaChip
import com.hamsafar.app.core.ui.SoftChip
import com.hamsafar.app.core.ui.StaggeredEntrance
import com.hamsafar.app.domain.model.Task
import com.hamsafar.app.feature.calendar.CalendarEngine
import com.hamsafar.app.theme.LocalAppColors
import com.hamsafar.app.viewmodel.TaskViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun TasksScreen(
    taskViewModel: TaskViewModel,
    onOpenCalendar: () -> Unit,
    onMenu: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    initialDate: LocalDate? = null,
    onInitialDateConsumed: () -> Unit = {}
) {
    val c = LocalAppColors.current
    val tasks by taskViewModel.tasks.collectAsState()
    var editing by remember { mutableStateOf<Task?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var prefillDate by remember { mutableStateOf<LocalDate?>(null) }
    val visibleTasks = tasks

    LaunchedEffect(initialDate) {
        if (initialDate != null) {
            editing = null
            prefillDate = initialDate
            showEditor = true
            onInitialDateConsumed()
        }
    }

    if (showEditor) {
        TaskEditorScreen(
            initial = editing,
            mockInitial = false,
            prefillDate = prefillDate,
            onDismiss = {
                showEditor = false
                prefillDate = null
                editing = null
            },
            onDelete = {
                editing?.let(taskViewModel::delete)
                showEditor = false
                prefillDate = null
                editing = null
            },
            onSave = { task, hasReminder ->
                if (hasReminder) onRequestNotificationPermission()
                taskViewModel.save(task)
                showEditor = false
                prefillDate = null
                editing = null
            }
        )
    } else {
        Box(Modifier.fillMaxSize()) {
            AmbientBackground()
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
                StaggeredEntrance(0, Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIconButton(Icons.Outlined.Menu, "باز کردن منو", onMenu, tint = c.accent1)
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text("برنامه‌های من", color = c.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Text("کارها، مهلت‌ها و یادآوری‌های تو", color = c.muted, fontSize = 11.sp)
                        }
                        AppIconButton(Icons.Outlined.CalendarMonth, "باز کردن تقویم", onOpenCalendar, tint = c.accent2)
                    }
                }

                Spacer(Modifier.height(14.dp))
                val pending = visibleTasks.count { !it.isDone }
                val done = visibleTasks.count { it.isDone }
                val completion = if (visibleTasks.isEmpty()) 0f else done.toFloat() / visibleTasks.size.toFloat()

                StaggeredEntrance(1, Modifier.fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TaskStatCard(
                            title = "باقی‌مانده",
                            value = CalendarEngine.digits(pending),
                            progress = if (visibleTasks.isEmpty()) 0f else pending.toFloat() / visibleTasks.size,
                            accent = c.gold,
                            modifier = Modifier.weight(1f)
                        )
                        TaskStatCard(
                            title = "انجام‌شده",
                            value = CalendarEngine.digits(done),
                            progress = completion,
                            accent = c.accent2,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                if (visibleTasks.isEmpty()) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                        GlassCard(Modifier.fillMaxWidth(), glow = c.accent1) {
                            EmptyState("هنوز کاری ثبت نکرده‌ای", "با دکمه افزودن، اولین کار خودت را بساز.")
                        }
                    }
                } else {
                    LazyColumn(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 14.dp)
                    ) {
                        itemsIndexed(visibleTasks, key = { _, task -> task.id }) { index, task ->
                            StaggeredEntrance(index + 2, Modifier.fillMaxWidth()) {
                                TaskCard(
                                    task = task,
                                    onToggle = {
                                        taskViewModel.toggle(task)
                                    },
                                    onEdit = {
                                        editing = task
                                        showEditor = true
                                    }
                                )
                            }
                        }
                    }
                }

                StaggeredEntrance(2, Modifier.fillMaxWidth()) {
                    GradientButton("＋  افزودن کار جدید", Modifier.fillMaxWidth()) {
                        editing = null
                        prefillDate = null
                        showEditor = true
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskStatCard(
    title: String,
    value: String,
    progress: Float,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier
) {
    val c = LocalAppColors.current
    val motion = remember { ValueAnimator.areAnimatorsEnabled() }
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(if (motion) 420 else 1),
        label = "task-stat-progress"
    )
    GlassCard(modifier, padding = 14.dp, glow = accent) {
        Text(value, color = accent, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(title, color = c.muted, fontSize = 11.sp)
        Spacer(Modifier.height(9.dp))
        Box(
            Modifier.fillMaxWidth().height(6.dp).clip(CircleShape)
                .background(Color.White.copy(alpha = .09f))
        ) {
            Box(
                Modifier.fillMaxWidth(animatedProgress.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(accent, c.accent2)))
            )
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TaskCard(
    task: Task,
    onToggle: () -> Unit,
    onEdit: () -> Unit
) {
    val c = LocalAppColors.current
    val due = task.dueAtMillis?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
    }
    val relative = due?.let { relativeDateLabel(it.toLocalDate()) }
    val time = due?.format(DateTimeFormatter.ofPattern("HH:mm", Locale.US))?.let(CalendarEngine::digits)
    val reminderLabel = if (task.reminderAtMillis != null && task.dueAtMillis != null) {
        val minutes = ((task.dueAtMillis - task.reminderAtMillis) / 60_000L).toInt()
        when (minutes) {
            0 -> "در لحظه انجام"
            30 -> "۳۰ دقیقه قبل"
            60 -> "۱ ساعت قبل"
            1440 -> "۱ روز قبل"
            else -> "${CalendarEngine.digits(minutes)} دقیقه قبل"
        }
    } else null

    GlassCard(Modifier.fillMaxWidth(), padding = 12.dp, glow = if (task.isDone) c.accent2 else c.accent1) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GradientCheckbox(
                checked = task.isDone,
                onCheckedChange = { onToggle() },
                description = "تغییر وضعیت ${task.title}"
            )
            Text(
                task.title,
                modifier = Modifier.weight(1f).padding(horizontal = 5.dp),
                color = if (task.isDone) c.muted else c.ink,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                textDecoration = if (task.isDone) TextDecoration.LineThrough else TextDecoration.None,
                maxLines = 2
            )
            AppIconButton(
                Icons.Outlined.Edit,
                "ویرایش ${task.title}",
                onEdit,
                modifier = Modifier.size(48.dp),
                tint = c.accent1
            )
        }
        if (due != null || reminderLabel != null) {
            Spacer(Modifier.height(7.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                if (relative != null) MetaChip(relative, gold = true)
                if (due != null) MetaChip(CalendarEngine.fullDate(due.toLocalDate()), Icons.Outlined.CalendarMonth)
                if (time != null) MetaChip(time, Icons.Outlined.Schedule)
                if (reminderLabel != null) MetaChip(reminderLabel, Icons.Outlined.NotificationsActive)
            }
        } else {
            Spacer(Modifier.height(6.dp))
            SoftChip("بدون زمان‌بندی")
        }
    }
}

private fun relativeDateLabel(date: LocalDate): String {
    val days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), date).toInt()
    return when (days) {
        -1 -> "دیروز"
        0 -> "امروز"
        1 -> "فردا"
        else -> if (days > 1) "${CalendarEngine.digits(days)} روز دیگر" else "${CalendarEngine.digits(-days)} روز قبل"
    }
}
