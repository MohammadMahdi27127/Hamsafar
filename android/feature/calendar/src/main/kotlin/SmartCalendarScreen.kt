package app.hamsafar.android.feature.calendar

/**
 * Smart Calendar home screen (Phases 6–7): three-system (Persian
 * default / Hijri / Gregorian) month, week, day and agenda views.
 *
 * Display-system switching is presentation-only: every stored event
 * keeps its canonical epoch placement. Planner tasks are projected
 * read-only (existing Task ids); occasions come from the versioned
 * local catalog with their confidence tier shown, never presented
 * as confirmed when lunar-estimated.
 */

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.AppColors
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.LocalAppColors
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

private enum class CalendarView(val labelFa: String) {
    MONTH("ماهانه"), WEEK("هفتگی"), DAY("روزانه"), AGENDA("برنامه");
}

private fun faDigits(text: String): String {
    val digits = "۰۱۲۳۴۵۶۷۸۹"
    return text.map { c -> if (c in '0'..'9') digits[c - '0'] else c }.joinToString("")
}

private fun faNum(value: Int): String = faDigits(value.toString())

private val WEEKDAY_NAMES_FA = listOf("شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه")

private data class CalendarDayData(
    val occurrences: List<EventOccurrence> = emptyList(),
    val tasks: List<CalendarTaskRef> = emptyList(),
    val occasions: List<OccasionOccurrence> = emptyList(),
)

@Composable
fun SmartCalendarScreen(
    repository: LocalCalendarRepository,
    onBack: () -> Unit,
    onOpenDrawer: () -> Unit = {},
    onCompleteTask: (taskId: String) -> Unit = {},
    onScheduleReminder: (id: String, title: String, triggerAtMs: Long) -> Unit = { _, _, _ -> },
    onCancelReminder: (id: String) -> Unit = {},
    onAskAssistant: (prompt: String) -> Unit = {},
) {
    val colors = LocalAppColors.current
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    val todayEpochDay = remember { LocalDate.now(zone).toEpochDay() }

    var system by remember { mutableStateOf(CalendarSystemId.PERSIAN) }
    var view by remember { mutableStateOf(CalendarView.MONTH) }
    var selectedDay by remember { mutableLongStateOf(todayEpochDay) }
    var anchorDay by remember { mutableLongStateOf(todayEpochDay) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var editingEvent by remember { mutableStateOf<LocalCalendarEvent?>(null) }
    var showEditor by remember { mutableStateOf(false) }

    fun anchorMonthStart(day: Long, sys: CalendarSystemId): Long {
        val d = CalendarConversions.fromEpochDay(day, sys)
        return CalendarConversions.firstEpochDayOfMonth(sys, d.year, d.month)
    }

    fun navigateMonths(delta: Int) {
        val cur = CalendarConversions.fromEpochDay(anchorDay, system)
        val (y, m) = shiftMonth(cur.year, cur.month, delta)
        val first = CalendarConversions.firstEpochDayOfMonth(system, y, m)
        val length = CalendarConversions.lengthOfMonth(system, y, m)
        anchorDay = first
        selectedDay = first + minOf(cur.day - 1, length - 1).toLong()
    }

    fun goToday() {
        selectedDay = todayEpochDay
        anchorDay = anchorMonthStart(todayEpochDay, system)
    }

    // Visible range depends on the current view.
    val monthStart = anchorMonthStart(anchorDay, system)
    val monthDate = CalendarConversions.fromEpochDay(monthStart, system)
    val monthLength = CalendarConversions.lengthOfMonth(system, monthDate.year, monthDate.month)
    val weekStart = selectedDay - CalendarConversions.saturdayFirstOffset(selectedDay)
    val (loadFrom, loadTo) = when (view) {
        CalendarView.MONTH -> monthStart to (monthStart + monthLength - 1)
        CalendarView.WEEK -> weekStart to (weekStart + 6)
        CalendarView.DAY -> selectedDay to selectedDay
        CalendarView.AGENDA -> todayEpochDay to (todayEpochDay + 29)
    }

    var daysByEpochDay by remember { mutableStateOf(emptyMap<Long, CalendarDayData>()) }
    LaunchedEffect(loadFrom, loadTo, refreshKey) {
        val occs = repository.occurrencesBetween(loadFrom, loadTo)
        val tasks = repository.tasksBetween(loadFrom, loadTo)
        val occ = OccasionsCatalog.occurrencesBetween(loadFrom, loadTo)
        val byDay = HashMap<Long, CalendarDayData>()
        for (day in loadFrom..loadTo) {
            byDay[day] = CalendarDayData(
                occurrences = occs.filter { it.epochDay == day },
                tasks = tasks.filter { it.epochDay == day },
                occasions = occ.filter { it.epochDay == day },
            )
        }
        daysByEpochDay = byDay
    }

    fun dataFor(day: Long): CalendarDayData = daysByEpochDay[day] ?: CalendarDayData()

    val upcomingOccasions = remember(todayEpochDay, refreshKey) {
        OccasionsCatalog.upcoming(todayEpochDay, limit = 5)
    }

    AnimatedBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            // Header (RTL: menu at start/right, back at end/left)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onOpenDrawer) {
                    Icon(Icons.Default.Menu, contentDescription = "منو", tint = colors.ink)
                }
                Text(
                    text = "تقویم هوشمند",
                    color = colors.ink,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت", tint = colors.ink)
                }
            }

            Spacer(Modifier.height(10.dp))

            // Display-system selector (presentation only)
            SegmentedRow(
                colors = colors,
                options = CalendarSystemId.entries.map { it.displayNameFa },
                selectedIndex = system.ordinal,
                onSelect = { idx ->
                    system = CalendarSystemId.entries[idx]
                    anchorDay = anchorMonthStart(anchorDay, CalendarSystemId.entries[idx])
                },
            )

            Spacer(Modifier.height(8.dp))

            SegmentedRow(
                colors = colors,
                options = CalendarView.entries.map { it.labelFa },
                selectedIndex = view.ordinal,
                onSelect = { view = CalendarView.entries[it] },
            )

            Spacer(Modifier.height(12.dp))

            if (view == CalendarView.MONTH) {
                MonthHeader(
                    colors = colors,
                    system = system,
                    monthStart = monthStart,
                    onPrev = { navigateMonths(-1) },
                    onNext = { navigateMonths(1) },
                    onToday = { goToday() },
                )
                WeekdayHeader(colors)
                MonthGrid(
                    colors = colors,
                    system = system,
                    monthStart = monthStart,
                    selectedDay = selectedDay,
                    todayDay = todayEpochDay,
                    dataFor = { dataFor(it) },
                    onSelectDay = { day ->
                        selectedDay = day
                        anchorDay = anchorMonthStart(day, system)
                    },
                )
            } else if (view == CalendarView.WEEK) {
                WeekList(
                    colors = colors,
                    system = system,
                    weekStart = weekStart,
                    selectedDay = selectedDay,
                    todayDay = todayEpochDay,
                    dataFor = { dataFor(it) },
                    onSelectDay = { selectedDay = it },
                )
            } else if (view == CalendarView.AGENDA) {
                AgendaList(
                    colors = colors,
                    system = system,
                    fromDay = todayEpochDay,
                    days = 30,
                    dataFor = { dataFor(it) },
                    onSelectDay = { day ->
                        selectedDay = day
                        anchorDay = anchorMonthStart(day, system)
                    },
                )
            }

            Spacer(Modifier.height(12.dp))

            DayPanel(
                colors = colors,
                epochDay = selectedDay,
                zone = zone,
                data = dataFor(selectedDay),
                onEventClick = { event ->
                    editingEvent = event
                    showEditor = true
                },
                onCompleteTask = { taskId ->
                    onCompleteTask(taskId)
                    refreshKey++
                },
            )

            Spacer(Modifier.height(12.dp))

            UpcomingOccasions(colors, upcomingOccasions, todayEpochDay)

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = {
                        editingEvent = null
                        showEditor = true
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("افزودن رویداد")
                }
                Button(
                    onClick = { onAskAssistant("برنامه امروز من چیست؟") },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("پرسش از دستیار")
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showEditor) {
        CalendarEventEditorDialog(
            colors = colors,
            initial = editingEvent,
            initialDay = selectedDay,
            zone = zone,
            onDismiss = { showEditor = false },
            onSave = { event ->
                scope.launch {
                    val saved = if (event.id.isBlank()) {
                        repository.createEvent(event.copy(id = UUID.randomUUID().toString()))
                    } else {
                        repository.updateEvent(event) ?: event
                    }
                    onCancelReminder(saved.id)
                    val trigger = reminderTrigger(saved)
                    if (trigger != null && trigger > System.currentTimeMillis()) {
                        onScheduleReminder(saved.id, saved.title, trigger)
                    }
                    refreshKey++
                }
                showEditor = false
            },
            onDelete = { id ->
                scope.launch {
                    repository.deleteEvent(id)
                    onCancelReminder(id)
                    refreshKey++
                }
                showEditor = false
            },
        )
    }
}

@Composable
private fun SegmentedRow(
    colors: AppColors,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.chip)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) colors.accent1 else Color.Transparent)
                    .clickable { onSelect(index) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (selected) colors.buttonText else colors.muted,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun MonthHeader(
    colors: AppColors,
    system: CalendarSystemId,
    monthStart: Long,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
) {
    val date = CalendarConversions.fromEpochDay(monthStart, system)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onPrev) { Text("ماه قبل", color = colors.accent1) }
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "${CalendarConversions.monthNameFa(system, date.month)} ${faNum(date.year)}",
                color = colors.ink,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = system.displayNameFa,
                color = colors.muted,
                fontSize = 12.sp,
            )
        }
        TextButton(onClick = onToday) { Text("امروز", color = colors.accent1) }
        TextButton(onClick = onNext) { Text("ماه بعد", color = colors.accent1) }
    }
}

@Composable
private fun WeekdayHeader(colors: AppColors) {
    Row(modifier = Modifier.fillMaxWidth()) {
        WEEKDAY_NAMES_FA.forEach { name ->
            Text(
                text = name,
                color = colors.muted,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
        }
    }
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun MonthGrid(
    colors: AppColors,
    system: CalendarSystemId,
    monthStart: Long,
    selectedDay: Long,
    todayDay: Long,
    dataFor: (Long) -> CalendarDayData,
    onSelectDay: (Long) -> Unit,
) {
    val startDate = CalendarConversions.fromEpochDay(monthStart, system)
    val cells = monthGrid(system, startDate.year, startDate.month)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        cells.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                week.forEach { cell ->
                    val date = cell.date
                    if (date == null) {
                        Spacer(Modifier.weight(1f).aspectRatio(1f))
                    } else {
                        DayCell(
                            colors = colors,
                            date = date,
                            isSelected = date.epochDay == selectedDay,
                            isToday = date.epochDay == todayDay,
                            data = dataFor(date.epochDay),
                            modifier = Modifier.weight(1f),
                            onClick = { onSelectDay(date.epochDay) },
                        )
                    }
                }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f).aspectRatio(1f)) }
            }
        }
    }
}

@Composable
private fun DayCell(
    colors: AppColors,
    date: CalendarDate,
    isSelected: Boolean,
    isToday: Boolean,
    data: CalendarDayData,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val isHoliday = data.occasions.any { it.template.officialHoliday }
    val dayColor = when {
        isToday -> colors.buttonText
        isHoliday -> colors.accent2
        else -> colors.ink
    }
    Column(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isToday) colors.accent1 else Color.Transparent)
            .then(if (isSelected && !isToday) Modifier.border(1.5.dp, colors.accent1, RoundedCornerShape(12.dp)) else Modifier)
            .clickable { onClick() }
            .padding(top = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = faNum(date.day),
            color = dayColor,
            fontSize = 15.sp,
            fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal,
        )
        Spacer(Modifier.height(3.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (data.occurrences.isNotEmpty()) {
                DayDot(if (isToday) colors.buttonText else colors.accent1)
            }
            if (data.tasks.isNotEmpty()) {
                DayDot(if (isToday) colors.buttonText else colors.accent2)
            }
            if (data.occasions.isNotEmpty()) {
                DayDot(if (isToday) colors.buttonText else colors.gold)
            }
        }
    }
}

@Composable
private fun DayDot(color: Color) {
    Box(
        Modifier
            .size(6.dp)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
private fun WeekList(
    colors: AppColors,
    system: CalendarSystemId,
    weekStart: Long,
    selectedDay: Long,
    todayDay: Long,
    dataFor: (Long) -> CalendarDayData,
    onSelectDay: (Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (i in 0..6) {
            val day = weekStart + i
            val data = dataFor(day)
            val date = CalendarConversions.fromEpochDay(day, system)
            val isHoliday = data.occasions.any { it.template.officialHoliday }
            GlassCard(cornerRadius = 18.dp, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectDay(day) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    day == todayDay -> colors.accent1
                                    day == selectedDay -> colors.chip
                                    else -> Color.Transparent
                                }
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = faNum(date.day),
                            color = when {
                                day == todayDay -> colors.buttonText
                                isHoliday -> colors.accent2
                                else -> colors.ink
                            },
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                        )
                    }
                    Spacer(Modifier.size(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = WEEKDAY_NAMES_FA[i] + " — " + CalendarConversions.formatFa(date),
                            color = colors.ink,
                            fontWeight = FontWeight.Bold,
                        )
                        val summary = listOfNotNull(
                            data.occasions.firstOrNull()?.template?.title,
                            "${data.occurrences.size} رویداد".takeIf { data.occurrences.isNotEmpty() },
                            "${data.tasks.size} تسک".takeIf { data.tasks.isNotEmpty() },
                        ).joinToString(" • ")
                        Text(
                            text = summary.ifBlank { "بدون برنامه" },
                            color = colors.muted,
                            fontSize = 13.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AgendaList(
    colors: AppColors,
    system: CalendarSystemId,
    fromDay: Long,
    days: Int,
    dataFor: (Long) -> CalendarDayData,
    onSelectDay: (Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        var shown = 0
        for (offset in 0 until days) {
            val day = fromDay + offset
            val data = dataFor(day)
            if (data.occurrences.isEmpty() && data.tasks.isEmpty() && data.occasions.isEmpty()) continue
            shown++
            val date = CalendarConversions.fromEpochDay(day, system)
            GlassCard(cornerRadius = 18.dp, modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectDay(day) }
                        .padding(14.dp)
                ) {
                    Text(
                        text = CalendarConversions.formatFa(date),
                        color = colors.ink,
                        fontWeight = FontWeight.Bold,
                    )
                    data.occasions.forEach { occ ->
                        Text("• ${occ.template.title}", color = colors.gold, fontSize = 13.sp)
                    }
                    data.occurrences.forEach { occ ->
                        Text("• ${occ.event.title}", color = colors.accent1, fontSize = 13.sp)
                    }
                    data.tasks.forEach { task ->
                        Text(
                            text = "• ${task.title}",
                            color = if (task.completed) colors.muted else colors.accent2,
                            fontSize = 13.sp,
                            textDecoration = if (task.completed) TextDecoration.LineThrough else null,
                        )
                    }
                }
            }
        }
        if (shown == 0) {
            Text("در ۳۰ روز آینده برنامه‌ای ثبت نشده است.", color = colors.muted)
        }
    }
}

@Composable
private fun DayPanel(
    colors: AppColors,
    epochDay: Long,
    zone: ZoneId,
    data: CalendarDayData,
    onEventClick: (LocalCalendarEvent) -> Unit,
    onCompleteTask: (String) -> Unit,
) {
    GlassCard(cornerRadius = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = "برنامهٔ روز انتخاب‌شده",
                color = colors.ink,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(6.dp))
            CalendarSystemId.entries.forEach { sys ->
                val d = CalendarConversions.fromEpochDay(epochDay, sys)
                Text(
                    text = "${sys.displayNameFa}: ${CalendarConversions.formatFa(d)}",
                    color = colors.muted,
                    fontSize = 13.sp,
                )
            }

            if (data.occasions.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                data.occasions.forEach { occ ->
                    val t = occ.template
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DayDot(colors.gold)
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = t.title + if (t.officialHoliday) " (تعطیل رسمی)" else "",
                            color = if (t.officialHoliday) colors.accent2 else colors.ink,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(
                        text = t.category.displayNameFa + " • " + t.confidence.displayNameFa +
                            " • v" + OccasionsCatalog.DATASET_VERSION,
                        color = colors.muted,
                        fontSize = 11.sp,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            if (data.occurrences.isEmpty() && data.tasks.isEmpty()) {
                Text("برای این روز برنامه‌ای ثبت نشده است.", color = colors.muted, fontSize = 13.sp)
            }
            data.occurrences.forEach { occ ->
                val event = occ.event
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEventClick(event) }
                        .padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DayDot(colors.accent1)
                    Spacer(Modifier.size(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(event.title, color = colors.ink, fontWeight = FontWeight.Bold)
                        Text(
                            text = eventTimeLabel(event, occ, zone),
                            color = colors.muted,
                            fontSize = 12.sp,
                        )
                        event.location?.let {
                            Text(it, color = colors.muted, fontSize = 12.sp)
                        }
                    }
                }
            }
            data.tasks.forEach { task ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(if (task.completed) colors.accent1 else colors.chip)
                            .clickable(enabled = !task.completed) { onCompleteTask(task.taskId) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (task.completed) {
                            Icon(Icons.Default.Check, contentDescription = "انجام شد", tint = colors.buttonText, modifier = Modifier.size(16.dp))
                        }
                    }
                    Spacer(Modifier.size(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = task.title,
                            color = if (task.completed) colors.muted else colors.ink,
                            fontWeight = FontWeight.Bold,
                            textDecoration = if (task.completed) TextDecoration.LineThrough else null,
                        )
                        Text(
                            text = (if (task.completed) "انجام‌شده" else "تسک برنامه‌ریز") +
                                " • " + task.atEpochMs?.let { formatTimeFa(it, zone) }.orEmpty(),
                            color = colors.muted,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UpcomingOccasions(colors: AppColors, occasions: List<OccasionOccurrence>, todayDay: Long) {
    if (occasions.isEmpty()) return
    GlassCard(cornerRadius = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("مناسبت‌های پیش رو", color = colors.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            occasions.forEach { occ ->
                val d = CalendarConversions.fromEpochDay(occ.epochDay, CalendarSystemId.PERSIAN)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DayDot(colors.gold)
                    Spacer(Modifier.size(10.dp))
                    Text(
                        text = occ.template.title,
                        color = colors.ink,
                        modifier = Modifier.weight(1f),
                    )
                    Text(CalendarConversions.formatFa(d), color = colors.muted, fontSize = 12.sp)
                }
                if (occ.template.confidence == OccasionConfidence.OFFICIAL_LUNAR_ESTIMATED) {
                    Text(
                        text = "تاریخ قمری برآوردی است و ممکن است با اعلام رسمی یک روز فرق کند.",
                        color = colors.muted,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(start = 16.dp),
                    )
                }
            }
        }
    }
}

private fun formatTimeFa(epochMs: Long, zone: ZoneId): String {
    val t = java.time.Instant.ofEpochMilli(epochMs).atZone(zone).toLocalTime()
    return faDigits("%02d:%02d".format(t.hour, t.minute))
}

private fun eventTimeLabel(event: LocalCalendarEvent, occ: EventOccurrence, zone: ZoneId): String {
    if (event.allDay || occ.startAtEpochMs == null) return "تمام‌روز"
    val start = occ.startAtEpochMs
    val end = occ.endAtEpochMs
    return if (end != null) "${formatTimeFa(start, zone)} تا ${formatTimeFa(end, zone)}"
    else formatTimeFa(start, zone)
}

private fun reminderTrigger(event: LocalCalendarEvent): Long? {
    val offsetMin = event.reminderOffsetMinutes ?: return null
    val base = event.startAtEpochMs
        ?: LocalDate.ofEpochDay(event.dateEpochDay)
            .atTime(9, 0)
            .atZone(ZoneId.of(event.timezone))
            .toInstant().toEpochMilli()
    return base - offsetMin * 60_000L
}

private val REMINDER_OPTIONS: List<Pair<String, Long?>> = listOf(
    "بدون یادآوری" to null,
    "به‌موقع" to 0L,
    "۳۰ دقیقه قبل" to 30L,
    "۱ ساعت قبل" to 60L,
    "۱ روز قبل" to 1440L,
)

private fun parseTimeOrNull(text: String): LocalTime? {
    val parts = text.trim().split(":")
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    if (h !in 0..23 || m !in 0..59) return null
    return LocalTime.of(h, m)
}

@Composable
private fun CalendarEventEditorDialog(
    colors: AppColors,
    initial: LocalCalendarEvent?,
    initialDay: Long,
    zone: ZoneId,
    onDismiss: () -> Unit,
    onSave: (LocalCalendarEvent) -> Unit,
    onDelete: (String) -> Unit,
) {
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var description by remember { mutableStateOf(initial?.description.orEmpty()) }
    var location by remember { mutableStateOf(initial?.location.orEmpty()) }
    var allDay by remember { mutableStateOf(initial?.allDay ?: false) }
    var day by remember { mutableLongStateOf(initial?.dateEpochDay ?: initialDay) }
    var startText by remember {
        mutableStateOf(
            initial?.startAtEpochMs?.let {
                val t = java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalTime()
                "%02d:%02d".format(t.hour, t.minute)
            } ?: "09:00"
        )
    }
    var endText by remember {
        mutableStateOf(
            initial?.endAtEpochMs?.let {
                val t = java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalTime()
                "%02d:%02d".format(t.hour, t.minute)
            } ?: "10:00"
        )
    }
    var recurrence by remember { mutableStateOf(initial?.recurrence ?: EventRecurrence.NONE) }
    var reminderOffset by remember { mutableStateOf<Long?>(initial?.reminderOffsetMinutes) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val isEdit = initial != null

    fun buildEvent(): LocalCalendarEvent? {
        val trimmed = title.trim()
        if (trimmed.isBlank()) {
            error = "عنوان رویداد را وارد کنید."
            return null
        }
        var startMs: Long? = null
        var endMs: Long? = null
        if (!allDay) {
            val startTime = parseTimeOrNull(startText)
            val endTime = parseTimeOrNull(endText)
            if (startTime == null || endTime == null) {
                error = "ساعت باید به شکل HH:mm باشد (مثل 09:30)."
                return null
            }
            startMs = LocalDate.ofEpochDay(day).atTime(startTime).atZone(zone).toInstant().toEpochMilli()
            endMs = LocalDate.ofEpochDay(day).atTime(endTime).atZone(zone).toInstant().toEpochMilli()
            if (endMs <= startMs) {
                error = "ساعت پایان باید بعد از ساعت شروع باشد."
                return null
            }
        }
        error = null
        return LocalCalendarEvent(
            id = initial?.id.orEmpty(),
            title = trimmed,
            description = description.trim().ifBlank { null },
            location = location.trim().ifBlank { null },
            allDay = allDay,
            dateEpochDay = day,
            startAtEpochMs = startMs,
            endAtEpochMs = endMs,
            timezone = zone.id,
            recurrence = recurrence,
            reminderOffsetMinutes = reminderOffset,
            createdAtEpochMs = initial?.createdAtEpochMs ?: 0L,
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEdit) "ویرایش رویداد" else "رویداد جدید") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("عنوان") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("زمان روز انتخاب‌شده", color = colors.ink, modifier = Modifier.weight(1f))
                    TextButton(onClick = { day -= 1 }) { Text("روز قبل") }
                    Text(
                        CalendarConversions.formatFa(
                            CalendarConversions.fromEpochDay(day, CalendarSystemId.PERSIAN)
                        ),
                        color = colors.ink,
                    )
                    TextButton(onClick = { day += 1 }) { Text("روز بعد") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("تمام‌روز", color = colors.ink, modifier = Modifier.weight(1f))
                    Switch(checked = allDay, onCheckedChange = { allDay = it })
                }
                if (!allDay) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startText,
                            onValueChange = { startText = it },
                            label = { Text("شروع HH:mm") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = endText,
                            onValueChange = { endText = it },
                            label = { Text("پایان HH:mm") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text("مکان (اختیاری)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("توضیحات (اختیاری)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("تکرار", color = colors.ink, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        EventRecurrence.NONE to "بدون تکرار",
                        EventRecurrence.DAILY to "روزانه",
                        EventRecurrence.WEEKLY to "هفتگی",
                    ).forEach { (value, label) ->
                        ChoiceChip(label, selected = recurrence == value, colors = colors, modifier = Modifier.weight(1f)) {
                            recurrence = value
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        EventRecurrence.YEARLY_PERSIAN to "سالانه (خورشیدی)",
                        EventRecurrence.YEARLY_HIJRI to "سالانه (قمری)",
                        EventRecurrence.YEARLY_GREGORIAN to "سالانه (میلادی)",
                    ).forEach { (value, label) ->
                        ChoiceChip(label, selected = recurrence == value, colors = colors, modifier = Modifier.weight(1f)) {
                            recurrence = value
                        }
                    }
                }
                Text("یادآوری", color = colors.ink, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    REMINDER_OPTIONS.take(3).forEach { (label, value) ->
                        ChoiceChip(label, selected = reminderOffset == value, colors = colors, modifier = Modifier.weight(1f)) {
                            reminderOffset = value
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    REMINDER_OPTIONS.drop(3).forEach { (label, value) ->
                        ChoiceChip(label, selected = reminderOffset == value, colors = colors, modifier = Modifier.weight(1f)) {
                            reminderOffset = value
                        }
                    }
                    Spacer(Modifier.weight(1f))
                }
                error?.let { Text(it, color = colors.accent2) }
                if (isEdit && !confirmDelete) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("حذف رویداد", color = colors.accent2)
                    }
                }
                if (confirmDelete) {
                    Text("این رویداد حذف شود؟", color = colors.ink)
                }
            }
        },
        confirmButton = {
            if (confirmDelete && initial != null) {
                TextButton(onClick = { onDelete(initial.id) }) { Text("بله، حذف کن", color = colors.accent2) }
            } else {
                TextButton(onClick = { buildEvent()?.let(onSave) }) { Text("ذخیره") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
    )
}

@Composable
private fun ChoiceChip(
    label: String,
    selected: Boolean,
    colors: AppColors,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.accent1 else colors.chip)
            .clickable { onClick() }
            .padding(vertical = 9.dp, horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) colors.buttonText else colors.muted,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            textAlign = TextAlign.Center,
        )
    }
}

