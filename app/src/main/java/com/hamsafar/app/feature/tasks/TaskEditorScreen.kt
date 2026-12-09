package com.hamsafar.app.feature.tasks

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowForward
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hamsafar.app.core.ui.AmbientBackground
import com.hamsafar.app.core.ui.AppIconButton
import com.hamsafar.app.core.ui.GlassCard
import com.hamsafar.app.core.ui.GradientButton
import com.hamsafar.app.core.ui.GradientRadioButton
import com.hamsafar.app.core.ui.IconTile
import com.hamsafar.app.core.ui.SelectableChip
import com.hamsafar.app.core.ui.SoftChip
import com.hamsafar.app.core.ui.StaggeredEntrance
import com.hamsafar.app.domain.model.Task
import com.hamsafar.app.feature.calendar.CalendarEngine
import com.hamsafar.app.feature.calendar.PersianMonth
import com.hamsafar.app.theme.LocalAppColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.snapshotFlow
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

private data class ReminderChoice(val minutes: Int, val title: String, val recommended: Boolean = false)

private val reminderChoices = listOf(
    ReminderChoice(-1, "بدون یادآوری"),
    ReminderChoice(0, "در لحظه انجام"),
    ReminderChoice(30, "۳۰ دقیقه قبل", true),
    ReminderChoice(60, "۱ ساعت قبل"),
    ReminderChoice(1440, "۱ روز قبل")
)

@Composable
fun TaskEditorScreen(
    initial: Task?,
    mockInitial: Boolean = false,
    prefillDate: LocalDate?,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onSave: (Task, Boolean) -> Unit
) {
    val c = LocalAppColors.current
    var title by remember(initial?.id, mockInitial) { mutableStateOf(initial?.title.orEmpty()) }
    var dueDate by remember(initial?.id, prefillDate) {
        mutableStateOf(initial?.dueAtMillis?.let {
            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()
        } ?: prefillDate ?: LocalDate.now().plusDays(1))
    }
    var dueTime by remember(initial?.id, prefillDate) {
        mutableStateOf(initial?.dueAtMillis?.let {
            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalTime()
        } ?: LocalTime.of(6, 5))
    }
    var hasDue by remember(initial?.id, prefillDate) {
        mutableStateOf(initial?.dueAtMillis != null || prefillDate != null)
    }
    var reminderOffset by remember(initial?.id) {
        mutableIntStateOf(
            if (initial == null) 30
            else initial.reminderAtMillis?.let { reminder ->
                initial.dueAtMillis?.let { ((it - reminder) / 60_000L).toInt() } ?: 30
            } ?: -1
        )
    }
    var showPersianDatePicker by remember { mutableStateOf(false) }

    BackHandler(onBack = onDismiss)

    Box(Modifier.fillMaxSize()) {
        AmbientBackground()
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .imePadding().padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            StaggeredEntrance(0, Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIconButton(Icons.Outlined.ArrowForward, "بازگشت", onDismiss, tint = c.accent1)
                    Column(Modifier.weight(1f).padding(horizontal = 9.dp)) {
                        Text("افزودن کار جدید", color = c.ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                        Text("جزئیات و زمان‌بندی کار را مشخص کن", color = c.muted, fontSize = 11.sp)
                    }
                    IconTile(Icons.Outlined.CalendarMonth, size = 44.dp, contentDescription = "تقویم")
                }
            }

            Spacer(Modifier.height(12.dp))
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(13.dp)
            ) {
                StaggeredEntrance(1, Modifier.fillMaxWidth()) {
                    GlassCard(Modifier.fillMaxWidth(), padding = 15.dp, glow = c.accent1) {
                        Text("عنوان کار", color = c.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(9.dp))
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp),
                            placeholder = { Text("مثلاً: ارسال فایل نهایی برای تیم", color = c.muted) },
                            singleLine = true,
                            shape = RoundedCornerShape(18.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = c.accent1,
                                unfocusedBorderColor = c.accent1.copy(alpha = .42f),
                                focusedContainerColor = Color.Black.copy(alpha = .16f),
                                unfocusedContainerColor = Color.Black.copy(alpha = .12f),
                                cursorColor = c.accent1,
                                focusedTextColor = c.ink,
                                unfocusedTextColor = c.ink
                            )
                        )
                        Spacer(Modifier.height(6.dp))
                        Text("عنوان را کوتاه و روشن بنویس تا بعداً راحت پیدایش کنی.", color = c.muted, fontSize = 10.sp)
                    }
                }

                StaggeredEntrance(2, Modifier.fillMaxWidth()) {
                    GlassCard(Modifier.fillMaxWidth(), padding = 15.dp, glow = c.accent2) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconTile(Icons.Outlined.CalendarMonth, size = 40.dp, contentDescription = "زمان انجام")
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("زمان انجام", color = c.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text("برای برنامه‌ریزی و نمایش در تقویم", color = c.muted, fontSize = 10.sp)
                            }
                            SoftChip(
                                CalendarEngine.digits("%02d:%02d".format(Locale.US, dueTime.hour, dueTime.minute)),
                                selected = true
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("تاریخ", color = c.muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { showPersianDatePicker = true }) {
                                Icon(Icons.Outlined.CalendarMonth, contentDescription = "انتخاب تاریخ شمسی", tint = c.accent1)
                                Spacer(Modifier.width(5.dp))
                                Text(CalendarEngine.fullDate(dueDate), color = c.ink)
                            }
                        }
                        TimeWheelPicker(
                            hour = dueTime.hour,
                            minute = dueTime.minute,
                            onHourChange = { dueTime = dueTime.withHour(it); hasDue = true },
                            onMinuteChange = { dueTime = dueTime.withMinute(it); hasDue = true }
                        )
                        SelectableChip(
                            text = "بدون زمان‌بندی",
                            selected = !hasDue,
                            onClick = { hasDue = !hasDue }
                        )
                    }
                }

                StaggeredEntrance(3, Modifier.fillMaxWidth()) {
                    GlassCard(Modifier.fillMaxWidth(), padding = 15.dp, glow = c.gold) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconTile(Icons.Outlined.NotificationsActive, size = 40.dp, contentDescription = "یادآوری")
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("یادآوری", color = c.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text("چه زمانی به تو اطلاع بدهم؟", color = c.muted, fontSize = 10.sp)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("زمان یادآوری", color = c.muted, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                        Column(Modifier.selectableGroup()) {
                            reminderChoices.forEach { choice ->
                                val selected = reminderOffset == choice.minutes
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
                                        .background(if (selected) Brush.linearGradient(listOf(c.accent1.copy(alpha = .18f), c.accent2.copy(alpha = .12f))) else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent)))
                                        .then(if (selected) Modifier.border(1.dp, c.accent1.copy(alpha = .38f), RoundedCornerShape(15.dp)) else Modifier)
                                        .selectable(selected = selected, role = androidx.compose.ui.semantics.Role.RadioButton) { reminderOffset = choice.minutes }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    GradientRadioButton(selected = selected)
                                Text(
                                    choice.title,
                                    color = if (selected) c.ink else c.muted,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f)
                                )
                                    if (choice.recommended) SoftChip("پیشنهادی", gold = true)
                                }
                            }
                        }
                        if (!hasDue && reminderOffset >= 0) {
                            Text("برای فعال شدن یادآوری، ابتدا زمان انجام را فعال کن.", color = c.muted, fontSize = 10.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            GradientButton(
                text = if (initial == null || mockInitial) "ذخیره کار" else "ذخیره تغییرات",
                modifier = Modifier.fillMaxWidth(),
                enabled = title.isNotBlank()
            ) {
                val due = if (hasDue) dueDate.atTime(dueTime)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() else null
                val reminder = due?.let { dueMillis ->
                    if (reminderOffset >= 0) dueMillis - reminderOffset.toLong() * 60_000L else null
                }
                onSave(
                    Task(
                        id = if (mockInitial) 0 else (initial?.id ?: 0),
                        title = title.trim(),
                        dueAtMillis = due,
                        reminderAtMillis = reminder,
                        isDone = initial?.isDone ?: false,
                        createdAtMillis = initial?.createdAtMillis ?: System.currentTimeMillis(),
                        googleEventId = initial?.googleEventId
                    ),
                    reminder != null
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (initial != null && !mockInitial) {
                    TextButton(onClick = onDelete) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "حذف کار", tint = c.muted)
                        Spacer(Modifier.width(4.dp))
                        Text("حذف کار", color = c.muted, fontSize = 12.sp)
                    }
                } else Spacer(Modifier.width(1.dp))
                TextButton(onClick = onDismiss) { Text("انصراف", color = c.accent1, fontSize = 12.sp) }
            }
        }
    }

    if (showPersianDatePicker) {
        PersianDatePickerDialog(
            selectedDate = dueDate,
            onDismiss = { showPersianDatePicker = false },
            onSelect = {
                dueDate = it
                hasDue = true
                showPersianDatePicker = false
            }
        )
    }
}

@Composable
private fun TimeWheelPicker(
    hour: Int,
    minute: Int,
    onHourChange: (Int) -> Unit,
    onMinuteChange: (Int) -> Unit
) {
    val c = LocalAppColors.current
    Row(
        Modifier.fillMaxWidth().height(190.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("ساعت", color = c.muted, fontSize = 11.sp)
                WheelColumn(values = (0..23).toList(), selected = hour, onSelected = onHourChange)
            }
            Text(":", color = c.accent1, fontSize = 27.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("دقیقه", color = c.muted, fontSize = 11.sp)
                WheelColumn(values = (0..59).toList(), selected = minute, onSelected = onMinuteChange)
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun WheelColumn(
    values: List<Int>,
    selected: Int,
    onSelected: (Int) -> Unit
) {
    val c = LocalAppColors.current
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selected)
    LaunchedEffect(selected) {
        if (!state.isScrollInProgress && state.firstVisibleItemIndex != selected) {
            state.animateScrollToItem(selected)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }
            .distinctUntilChanged()
            .collectLatest { scrolling ->
                if (!scrolling) {
                    delay(100)
                    val info = state.layoutInfo
                    val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
                    val nearest = info.visibleItemsInfo.minByOrNull {
                        abs((it.offset + it.size / 2) - center)
                    }?.index
                    if (nearest != null && nearest in values.indices) onSelected(values[nearest])
                }
            }
    }
    Box(Modifier.fillMaxWidth().height(156.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxWidth(.92f).height(48.dp).clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(c.accent1.copy(alpha = .22f), c.accent2.copy(alpha = .15f))))
                .border(1.dp, c.accent1.copy(alpha = .26f), RoundedCornerShape(14.dp))
        )
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 54.dp),
            flingBehavior = rememberSnapFlingBehavior(lazyListState = state, snapPosition = SnapPosition.Center)
        ) {
            items(values) { value ->
                val isSelected = value == selected
                Box(
                    Modifier.fillMaxWidth().height(48.dp).clickable { onSelected(value) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        CalendarEngine.digits("%02d".format(Locale.US, value)),
                        color = if (isSelected) c.ink else c.muted.copy(alpha = .56f),
                        fontSize = if (isSelected) 34.sp else 22.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }
        Canvas(Modifier.matchParentSize()) {
            drawRect(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0f to c.bg.copy(alpha = .88f),
                        .22f to Color.Transparent,
                        .78f to Color.Transparent,
                        1f to c.bg.copy(alpha = .88f)
                    )
                )
            )
        }
    }
}

@Composable
private fun PersianDatePickerDialog(
    selectedDate: LocalDate,
    onDismiss: () -> Unit,
    onSelect: (LocalDate) -> Unit
) {
    val c = LocalAppColors.current
    var anchor by remember { mutableStateOf(selectedDate) }
    val month: PersianMonth = CalendarEngine.monthFor(anchor)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        GlassCard(
            Modifier.fillMaxWidth(.92f),
            padding = 16.dp,
            glow = c.accent1
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(month.title, color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { anchor = CalendarEngine.addPersianMonths(anchor, -1) }) { Text("‹", fontSize = 22.sp) }
                TextButton(onClick = { anchor = CalendarEngine.addPersianMonths(anchor, 1) }) { Text("›", fontSize = 22.sp) }
            }
            val weekdays = listOf("ش", "ی", "د", "س", "چ", "پ", "ج")
            Row(Modifier.fillMaxWidth()) {
                weekdays.forEach { day ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(day, color = c.muted, fontSize = 11.sp)
                    }
                }
            }
            month.cells.chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth()) {
                    week.forEach { cell ->
                        val day = CalendarEngine.persianParts(cell.date).day
                        val chosen = cell.date == selectedDate
                        Box(
                            Modifier.weight(1f).aspectRatio(1f).padding(2.dp)
                                .clip(CircleShape)
                                .background(if (chosen) Brush.linearGradient(listOf(c.accent1, c.accent2)) else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent)))
                                .clickable(enabled = cell.inDisplayedMonth) { onSelect(cell.date) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                CalendarEngine.digits(day),
                                color = when {
                                    chosen -> c.buttonText
                                    cell.inDisplayedMonth -> c.ink
                                    else -> c.muted.copy(alpha = .35f)
                                },
                                fontSize = 12.sp,
                                fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("انصراف") }
                TextButton(onClick = { onSelect(LocalDate.now()) }) { Text("امروز") }
            }
        }
    }
}
