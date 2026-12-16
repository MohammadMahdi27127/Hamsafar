package app.hamsafar.android.feature.addtask

import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.AppChip
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.GradientButton
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.IconTile
import app.hamsafar.android.core.designsystem.LocalAppColors
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

// ─── Data model ───────────────────────────────────────────────────────────────

data class TaskData(
    val title: String,
    val description: String,
    val dueDate: String?,
    val dueTime: String?,
    val priority: TaskPriority,
    val hasReminder: Boolean,
    val reminderTime: String?,
)

enum class TaskPriority(val displayName: String, val order: Int) {
    HIGH("بالا", 0), MEDIUM("متوسط", 1), LOW("پایین", 2)
}

// ─── Screen ───────────────────────────────────────────────────────────────────

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AddTaskScreen(
    onBack: () -> Unit,
    onSave: (TaskData) -> Unit,
    initialTitle: String = "",
    initialDescription: String = "",
    initialDueDateIso: String? = null,
    initialDueTime: String? = null,
    initialPriority: TaskPriority = TaskPriority.MEDIUM,
    initialReminder: String? = null,
    isEditing: Boolean = false,
) {
    val colors = LocalAppColors.current
    var title       by remember { mutableStateOf(initialTitle) }
    var description by remember { mutableStateOf(initialDescription) }
    var dueDate     by remember { mutableStateOf(initialDueDateIso ?: java.time.LocalDate.now().toString()) }
    val initialHour = initialDueTime?.split(":")?.firstOrNull()?.toIntOrNull() ?: 8
    val initialMinute = initialDueTime?.split(":")?.getOrNull(1)?.toIntOrNull() ?: 0
    var hourIndex   by remember { mutableIntStateOf(initialHour) }
    var minuteIndex by remember { mutableIntStateOf(initialMinute) }
    var noTime      by remember { mutableStateOf(initialDueTime == null && isEditing) }
    var priority    by remember { mutableStateOf(initialPriority) }
    var reminder    by remember { mutableStateOf(initialReminder ?: REMINDER_30MIN) }
    var showDatePicker by remember { mutableStateOf(false) }
    val isValid = title.trim().isNotEmpty()

    AnimatedBackground(modifier = Modifier.fillMaxSize().imePadding()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(44.dp).clip(HamsafarShape.full)
                        .background(colors.card.copy(0.5f)).clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.material3.Icon(Icons.Default.ArrowBack, "بازگشت", tint = colors.ink, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    androidx.compose.material3.Text(if (isEditing) "ویرایش کار" else "افزودن کار جدید", color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    androidx.compose.material3.Text("جزئیات و زمان‌بندی کار را مشخص کن", color = colors.muted, fontSize = 12.sp)
                }
                IconTile(colors.accent2, size = 40.dp, cornerRadius = 12.dp) {
                    androidx.compose.material3.Icon(Icons.Default.CalendarMonth, null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }

            // Scrollable form
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // ── Title ──────────────────────────────────────────────────────
                SectionLabel("عنوان کار *")
                GlassCard(glowColor = colors.accent1) {
                    BasicTextField(
                        value         = title,
                        onValueChange = { title = it },
                        textStyle     = TextStyle(color = colors.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium),
                        modifier      = Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 16.dp, vertical = 16.dp),
                        decorationBox = { inner ->
                            if (title.isEmpty()) androidx.compose.material3.Text("مثلاً: ارسال فایل نهایی برای تیم", color = colors.muted)
                            inner()
                        },
                    )
                }

                // ── Description ────────────────────────────────────────────────
                SectionLabel("توضیحات (اختیاری)")
                GlassCard {
                    BasicTextField(
                        value         = description,
                        onValueChange = { description = it },
                        textStyle     = TextStyle(color = colors.ink, fontSize = 15.sp),
                        modifier      = Modifier.fillMaxWidth().height(80.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                        decorationBox = { inner ->
                            if (description.isEmpty()) androidx.compose.material3.Text("توضیحات بیشتر…", color = colors.muted)
                            inner()
                        },
                    )
                }

                // ── Date & time wheel ──────────────────────────────────────────
                SectionLabel("زمان انجام")
                GlassCard(glowColor = colors.accent1.copy(0.1f)) {
                    Column(Modifier.padding(16.dp)) {
                        // Date row
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(HamsafarShape.md)
                                .background(colors.chip).clickable { showDatePicker = true }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.Icon(Icons.Default.CalendarMonth, null, tint = colors.accent1, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            androidx.compose.material3.Text("تاریخ", color = colors.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            androidx.compose.material3.Text(jalaliLabel(dueDate), color = colors.ink, fontSize = 13.sp)
                        }

                        Spacer(Modifier.height(16.dp))

                        // Time wheel (inline per spec)
                        if (!noTime) {
                            TimeWheelPicker(
                                hourIndex    = hourIndex,
                                minuteIndex  = minuteIndex,
                                onHourChange = { hourIndex = it },
                                onMinChange  = { minuteIndex = it },
                            )
                        }

                        // No-time chip
                        Row(Modifier.padding(top = 8.dp)) {
                            NoTimeChip(selected = noTime, onClick = { noTime = !noTime })
                        }
                    }
                }

                // ── Reminder radio ─────────────────────────────────────────────
                SectionLabel("یادآوری")
                GlassCard {
                    Column(Modifier.selectableGroup().padding(vertical = 8.dp)) {
                        reminderOptions.forEach { opt ->
                            ReminderRadioRow(
                                opt      = opt,
                                selected = reminder == opt.key,
                                onClick  = { reminder = opt.key },
                            )
                        }
                    }
                }
            }

            // Save CTA
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                GradientButton(
                    onClick  = {
                        if (isValid) onSave(TaskData(
                            title       = title.trim(),
                            description = description.trim(),
                            dueDate     = dueDate.ifBlank { null },
                            dueTime     = if (!noTime) "%02d:%02d".format(hourIndex, minuteIndex) else null,
                            priority    = priority,
                            hasReminder = reminder != REMINDER_NONE,
                            reminderTime = reminder,
                        ))
                    },
                    enabled  = isValid,
                    height   = 56.dp,
                ) {
                    androidx.compose.material3.Text(if (isEditing) "ذخیره تغییرات" else "ذخیره کار", color = colors.buttonText, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier          = Modifier.fillMaxWidth().clickable(onClick = onBack),
                    contentAlignment  = Alignment.Center,
                ) {
                    androidx.compose.material3.Text("انصراف", color = colors.accent1, fontSize = 15.sp, modifier = Modifier.padding(12.dp))
                }
            }
        }

        if (showDatePicker) {
            val initialMillis = java.time.LocalDate.parse(dueDate)
                .atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
            val dateState = androidx.compose.material3.rememberDatePickerState(
                initialSelectedDateMillis = initialMillis,
            )
            androidx.compose.material3.DatePickerDialog(
                onDismissRequest = { showDatePicker = false },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        dateState.selectedDateMillis?.let { millis ->
                            val picked = java.time.Instant.ofEpochMilli(millis)
                                .atZone(java.time.ZoneOffset.UTC).toLocalDate()
                            dueDate = picked.toString()
                        }
                        showDatePicker = false
                    }) {
                        androidx.compose.material3.Text("تأیید", color = colors.accent1)
                    }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { showDatePicker = false }) {
                        androidx.compose.material3.Text("انصراف", color = colors.muted)
                    }
                },
            ) {
                androidx.compose.material3.DatePicker(state = dateState)
            }
        }
    }
}

// ─── Jalali date helpers ─────────────────────────────────────────────────────

private val persianMonths = listOf(
    "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
    "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند",
)

private fun toPersianDigits(value: String): String {
    val map = "۰۱۲۳۴۵۶۷۸۹"
    return value.map { c -> if (c in '0'..'9') map[c - '0'] else c }.joinToString("")
}

/** Format an ISO yyyy-MM-dd [iso] date as a Jalali label like «۱۱ آذر ۱۴۰۴». */
private fun jalaliLabel(iso: String): String {
    val date = runCatching { java.time.LocalDate.parse(iso) }.getOrNull() ?: java.time.LocalDate.now()
    val (jy, jm, jd) = gregorianToJalali(date.year, date.monthValue, date.dayOfMonth)
    return toPersianDigits("$jd ${persianMonths[jm - 1]} $jy")
}

/** Standard Gregorian→Jalali conversion. */
private fun gregorianToJalali(gy: Int, gm: Int, gd: Int): Triple<Int, Int, Int> {
    val gDaysInMonth = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
    val gy2 = if (gm > 2) gy + 1 else gy
    var days = 355666 + (365 * gy) + ((gy2 + 3) / 4) - ((gy2 + 99) / 100) +
        ((gy2 + 399) / 400) + gd + gDaysInMonth[gm - 1]
    var jy = -1595 + (33 * (days / 12053))
    days %= 12053
    jy += 4 * (days / 1461)
    days %= 1461
    if (days > 365) {
        jy += (days - 1) / 365
        days = (days - 1) % 365
    }
    val jm: Int
    val jd: Int
    if (days < 186) {
        jm = 1 + (days / 31)
        jd = 1 + (days % 31)
    } else {
        jm = 7 + ((days - 186) / 30)
        jd = 1 + ((days - 186) % 30)
    }
    return Triple(jy, jm, jd)
}

// ─── Section label ───────────────────────────────────────────────────────────

@Composable
private fun SectionLabel(text: String) {
    androidx.compose.material3.Text(text, color = LocalAppColors.current.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
}

// ─── Time wheel picker ────────────────────────────────────────────────────────

private const val ITEM_HEIGHT_DP = 40
private const val VISIBLE_ITEMS  = 5   // odd number so selected is in center
private const val PAD            = VISIBLE_ITEMS / 2

@Composable
fun TimeWheelPicker(
    hourIndex: Int,
    minuteIndex: Int,
    onHourChange: (Int) -> Unit,
    onMinChange: (Int) -> Unit,
) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier.fillMaxWidth().height((ITEM_HEIGHT_DP * VISIBLE_ITEMS).dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Hour column
        WheelColumn(
            count    = 24,
            selected = hourIndex,
            label    = { h -> "%02d".format(h) },
            onChange = onHourChange,
            modifier = Modifier.weight(1f),
        )

        // Separator
        Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            androidx.compose.material3.Text(
                ":",
                color = colors.accent1,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.drawBehind {
                    drawCircle(Brush.radialGradient(listOf(colors.accent1.copy(0.3f), Color.Transparent)), center = center, radius = 16.dp.toPx())
                }
            )
        }

        // Minute column
        WheelColumn(
            count    = 60,
            selected = minuteIndex,
            label    = { m -> "%02d".format(m) },
            onChange = onMinChange,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun WheelColumn(
    count: Int,
    selected: Int,
    label: (Int) -> String,
    onChange: (Int) -> Unit,
    modifier: Modifier,
) {
    val colors    = LocalAppColors.current
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selected)
    val fling     = rememberSnapFlingBehavior(listState)
    val itemPx    = ITEM_HEIGHT_DP.dp

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }.collect { idx ->
            onChange(idx.coerceIn(0, count - 1))
        }
    }

    LazyColumn(
        state          = listState,
        flingBehavior  = fling,
        modifier       = modifier.height((ITEM_HEIGHT_DP * VISIBLE_ITEMS).dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = (ITEM_HEIGHT_DP * PAD).dp),
    ) {
        items(count) { idx ->
            val offset = abs(idx - (listState.firstVisibleItemIndex + PAD))
            val scale  = 1f - offset * 0.08f
            val alpha  = 1f - offset * 0.22f
            val isSel  = idx == selected

            Box(
                modifier = Modifier.fillMaxWidth().height(itemPx)
                    .then(if (isSel) Modifier.drawBehind {
                        drawRoundRect(
                            brush = Brush.horizontalGradient(listOf(colors.accent1.copy(0.18f), colors.accent2.copy(0.18f))),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()),
                        )
                    } else Modifier)
                    .graphicsLayer { scaleX = scale; scaleY = scale; this.alpha = alpha },
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.material3.Text(
                    text       = label(idx),
                    color      = if (isSel) colors.accent1 else colors.muted,
                    fontSize   = if (isSel) 34.sp else 20.sp,
                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}

// ─── No-time chip ─────────────────────────────────────────────────────────────

@Composable
private fun NoTimeChip(selected: Boolean, onClick: () -> Unit) {
    val colors = LocalAppColors.current
    Box(
        modifier = Modifier.clip(HamsafarShape.full)
            .background(if (selected) colors.accent1.copy(0.18f) else colors.chip)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Text(
            "بدون زمان‌بندی",
            color      = if (selected) colors.accent1 else colors.muted,
            fontSize   = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

// ─── Reminder radio ───────────────────────────────────────────────────────────

private const val REMINDER_NONE     = "none"
private const val REMINDER_ON_TIME  = "on_time"
private const val REMINDER_30MIN    = "30min"
private const val REMINDER_1HOUR    = "1hour"
private const val REMINDER_1DAY     = "1day"

private data class ReminderOpt(val key: String, val label: String, val recommended: Boolean = false)

private val reminderOptions = listOf(
    ReminderOpt(REMINDER_NONE,    "بدون یادآوری"),
    ReminderOpt(REMINDER_ON_TIME, "در لحظه انجام"),
    ReminderOpt(REMINDER_30MIN,   "۳۰ دقیقه قبل", recommended = true),
    ReminderOpt(REMINDER_1HOUR,   "۱ ساعت قبل"),
    ReminderOpt(REMINDER_1DAY,    "۱ روز قبل"),
)

@Composable
private fun ReminderRadioRow(opt: ReminderOpt, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier.fillMaxWidth().height(50.dp)
            .clip(HamsafarShape.sm)
            .background(if (selected) colors.accent1.copy(0.1f) else Color.Transparent)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Radio dot
        Box(
            modifier = Modifier.size(24.dp).clip(HamsafarShape.full)
                .background(if (selected) Color.Transparent else colors.chip)
                .then(if (!selected) Modifier else Modifier)
                .drawBehind {
                    if (selected) {
                        drawCircle(Brush.radialGradient(listOf(colors.accent1, colors.accent2)), center = center, radius = 12.dp.toPx())
                        drawCircle(Color.White, center = center, radius = 5.dp.toPx())
                    } else {
                        drawCircle(colors.chip, center = center, radius = 12.dp.toPx())
                        drawCircle(colors.line, center = center, radius = 10.dp.toPx(), style = Stroke(1.5.dp.toPx()))
                    }
                },
        )
        androidx.compose.material3.Text(opt.label, color = if (selected) colors.accent1 else colors.ink, fontSize = 15.sp, modifier = Modifier.weight(1f))
        if (opt.recommended) {
            Box(
                modifier = Modifier.clip(HamsafarShape.full).background(colors.accent1.copy(0.15f)).padding(horizontal = 8.dp, vertical = 2.dp)
            ) { androidx.compose.material3.Text("پیشنهادی", color = colors.accent1, fontSize = 10.sp) }
        }
    }
}
