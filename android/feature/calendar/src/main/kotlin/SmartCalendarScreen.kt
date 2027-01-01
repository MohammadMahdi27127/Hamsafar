package app.hamsafar.android.feature.calendar

/**
 * Smart Calendar home screen — redesigned "day" surface.
 *
 * Layout (top → bottom): rounded header (back · Hamsafar emblem ·
 * menu), a month card (Jalali/Persian by default, with a Saturday-first
 * grid where today/selection is a filled capsule), a section title for
 * the chosen day, a two-option segmented control ("کارهای من" /
 * "رویدادهای بین‌المللی"), and the day's agenda.
 *
 * Everything is real data:
 *  - "کارهای من" merges the Planner task projection and personal
 *    calendar events for the selected day
 *    ([LocalCalendarRepository.tasksBetween] / [occurrencesBetween]).
 *  - "رویدادهای بین‌المللی" reads the versioned local occasions
 *    catalog ([OccasionsCatalog]).
 *  - The month grid is built by the Persian/Jalali conversion engine
 *    ([CalendarConversions]); "today" is the device's current date.
 *
 * No parallel navigation, calendar engine or task store: the bottom
 * bar only forwards taps to the app navigator, and event editing reuses
 * the existing local event repository. Prayer times, the calendar-system
 * switch and event editing are preserved from the previous screen.
 */

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Brightness3
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.AppColors
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.HamsafarAvatarSmall
import app.hamsafar.android.core.designsystem.HamsafarBottomNav
import app.hamsafar.android.core.designsystem.HamsafarBottomNavItem
import app.hamsafar.android.core.designsystem.LocalAppColors
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

private enum class DayTab(val labelFa: String) {
    MY_TASKS("کارهای من"),
    INTERNATIONAL_EVENTS("رویدادهای بین‌المللی"),
}

private fun faDigits(text: String): String {
    val digits = "۰۱۲۳۴۵۶۷۸۹"
    return text.map { c -> if (c in '0'..'9') digits[c - '0'] else c }.joinToString("")
}

private fun faNum(value: Int): String = faDigits(value.toString())

private val WEEKDAY_NAMES_FA = listOf("شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه")

/** Single-letter weekday hints, Saturday first (rightmost in RTL). */
private val WEEKDAY_LETTERS_FA = listOf("ش", "ی", "د", "س", "چ", "پ", "ج")

private data class CalendarDayData(
    val occurrences: List<EventOccurrence> = emptyList(),
    val tasks: List<CalendarTaskRef> = emptyList(),
    val occasions: List<OccasionOccurrence> = emptyList(),
)

private enum class AgendaKind { EVENT, TASK }

private data class AgendaItem(
    val title: String,
    val sortMs: Long,
    val timeLabel: String,
    val kind: AgendaKind,
    val event: LocalCalendarEvent? = null,
    val task: CalendarTaskRef? = null,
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
    onNavigateHome: () -> Unit = {},
    onNavigateTasks: () -> Unit = {},
    onNavigateMessages: () -> Unit = {},
) {
    val colors = LocalAppColors.current
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    val reduceMotion = rememberSystemReduceMotion()

    // Today comes from the device clock — never a hardcoded date.
    val todayEpochDay = remember { LocalDate.now(zone).toEpochDay() }

    var system by remember { mutableStateOf(CalendarSystemId.PERSIAN) }
    var tab by remember { mutableStateOf(DayTab.MY_TASKS) }
    var selectedDay by remember { mutableLongStateOf(todayEpochDay) }
    var anchorDay by remember { mutableLongStateOf(todayEpochDay) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var prayerCity by remember { mutableStateOf(PrayerLocations.TEHRAN) }
    var dayData by remember { mutableStateOf(CalendarDayData()) }
    var editingEvent by remember { mutableStateOf<LocalCalendarEvent?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var showSystemMenu by remember { mutableStateOf(false) }

    val monthStart = remember(anchorDay, system) {
        val d = CalendarConversions.fromEpochDay(anchorDay, system)
        CalendarConversions.firstEpochDayOfMonth(system, d.year, d.month)
    }
    val monthDate = remember(monthStart, system) { CalendarConversions.fromEpochDay(monthStart, system) }
    val monthLength = remember(system, monthDate.year, monthDate.month) {
        CalendarConversions.lengthOfMonth(system, monthDate.year, monthDate.month)
    }

    // Only the selected day's agenda is needed; the grid shows no event dots.
    LaunchedEffect(selectedDay, refreshKey) {
        dayData = CalendarDayData(
            occurrences = repository.occurrencesBetween(selectedDay, selectedDay),
            tasks = repository.tasksBetween(selectedDay, selectedDay),
            occasions = OccasionsCatalog.occurrencesBetween(selectedDay, selectedDay),
        )
    }

    fun goToMonth(delta: Int) {
        val (y, m) = shiftMonth(monthDate.year, monthDate.month, delta)
        val first = CalendarConversions.firstEpochDayOfMonth(system, y, m)
        val length = CalendarConversions.lengthOfMonth(system, y, m)
        val dayInMonth = (selectedDay - monthStart).toInt().coerceIn(0, monthLength - 1)
        anchorDay = first
        selectedDay = first + minOf(dayInMonth, length - 1).toLong()
    }

    val selectedFa = CalendarConversions.fromEpochDay(selectedDay, system)
    val isToday = selectedDay == todayEpochDay
    val sectionTitle = buildString {
        append("رویدادهای ")
        append(if (isToday) "امروز" else WEEKDAY_NAMES_FA[CalendarConversions.saturdayFirstOffset(selectedDay)])
        append(" (")
        append(faNum(selectedFa.day))
        append(" ")
        append(CalendarConversions.monthNameFa(system, selectedFa.month))
        append(")")
    }

    AnimatedBackground {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                ) {
                    Spacer(Modifier.height(10.dp))
                    CalendarTopBar(
                        colors = colors,
                        onBack = onBack,
                        onMenu = onOpenDrawer,
                    )
                    Spacer(Modifier.height(12.dp))

                    MonthCard(
                        colors = colors,
                        system = system,
                        monthDate = monthDate,
                        monthStart = monthStart,
                        monthLength = monthLength,
                        selectedDay = selectedDay,
                        todayDay = todayEpochDay,
                        showSystemMenu = showSystemMenu,
                        onSystemMenuChange = { showSystemMenu = it },
                        onPickSystem = { picked ->
                            showSystemMenu = false
                            if (picked != system) {
                                system = picked
                                anchorDay = run {
                                    val d = CalendarConversions.fromEpochDay(selectedDay, picked)
                                    CalendarConversions.firstEpochDayOfMonth(picked, d.year, d.month)
                                }
                            }
                        },
                        onPrev = { goToMonth(-1) },
                        onNext = { goToMonth(1) },
                        onSelectDay = { day ->
                            selectedDay = day
                            if (day !in monthStart until (monthStart + monthLength)) {
                                anchorDay = day
                            }
                        },
                    )

                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = sectionTitle,
                        color = colors.ink,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Start,
                    )
                    Spacer(Modifier.height(10.dp))

                    DayTabSwitcher(colors = colors, selected = tab, onSelect = { tab = it })

                    Spacer(Modifier.height(12.dp))

                    when (tab) {
                        DayTab.MY_TASKS -> MyTasksList(
                            colors = colors,
                            zone = zone,
                            data = dayData,
                            onEventClick = { event ->
                                editingEvent = event
                                showEditor = true
                            },
                            onCompleteTask = { taskId ->
                                onCompleteTask(taskId)
                                refreshKey++
                            },
                            onAskAssistant = onAskAssistant,
                        )
                        DayTab.INTERNATIONAL_EVENTS -> InternationalEventsList(
                            colors = colors,
                            occasions = dayData.occasions,
                        )
                    }

                    Spacer(Modifier.height(18.dp))

                    // Preserved from the previous screen: prayer times, city
                    // selection and moon phase for the selected day.
                    PrayerTabContent(
                        colors = colors,
                        epochDay = selectedDay,
                        zone = zone,
                        city = prayerCity,
                        onCityChange = { prayerCity = it },
                    )

                    Spacer(Modifier.height(96.dp))
                }

                FloatingActionButton(
                    onClick = {
                        editingEvent = null
                        showEditor = true
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(16.dp),
                    containerColor = colors.accent1,
                    contentColor = colors.buttonText,
                ) {
                    Icon(Icons.Default.Add, contentDescription = "افزودن رویداد")
                }
            }

            HamsafarBottomNav(
                items = listOf(
                    HamsafarBottomNavItem(Icons.Default.Home, "خانه"),
                    HamsafarBottomNavItem(Icons.Default.Assignment, "کارها"),
                    HamsafarBottomNavItem(Icons.Default.Message, "پیام‌ها"),
                ),
                selectedIndex = 1,
                onSelect = { index ->
                    when (index) {
                        0 -> onNavigateHome()
                        2 -> onNavigateMessages()
                        else -> onNavigateTasks()
                    }
                },
                reduceMotion = reduceMotion,
            )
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

// ─── Header ───────────────────────────────────────────────────────────────────

@Composable
private fun CalendarTopBar(
    colors: AppColors,
    onBack: () -> Unit,
    onMenu: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // RTL: the menu sits at the start (right), back at the end (left),
        // the emblem is centred between two equal-weight slots.
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            CircularHeaderButton(colors, onClick = onMenu) {
                TwoLineMenuIcon(colors)
            }
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.card)
                .shadow(6.dp, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            HamsafarAvatarSmall(size = 28.dp)
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            CircularHeaderButton(colors, onClick = onBack) {
                Icon(
                    Icons.Default.KeyboardArrowRight,
                    contentDescription = "بازگشت",
                    tint = colors.ink,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun CircularHeaderButton(
    colors: AppColors,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .shadow(6.dp, CircleShape)
            .clip(CircleShape)
            .background(colors.card)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** Two horizontal lines, the upper one longer (brand menu glyph). */
@Composable
private fun TwoLineMenuIcon(colors: AppColors) {
    Column(
        verticalArrangement = Arrangement.spacedBy(5.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Box(
            Modifier
                .width(18.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(colors.ink)
        )
        Box(
            Modifier
                .width(11.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(colors.ink)
        )
    }
}

// ─── Month card ───────────────────────────────────────────────────────────────

@Composable
private fun MonthCard(
    colors: AppColors,
    system: CalendarSystemId,
    monthDate: CalendarDate,
    monthStart: Long,
    monthLength: Int,
    selectedDay: Long,
    todayDay: Long,
    showSystemMenu: Boolean,
    onSystemMenuChange: (Boolean) -> Unit,
    onPickSystem: (CalendarSystemId) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSelectDay: (Long) -> Unit,
) {
    GlassCard(cornerRadius = 26.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // RTL: right chevron = previous month, left chevron = next.
                MonthNavButton(colors, Icons.Default.KeyboardArrowRight, "ماه قبل", onPrev)
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    // Tapping the title switches the display calendar system
                    // (Persian / Hijri / Gregorian) without extra chrome.
                    Text(
                        text = "${CalendarConversions.monthNameFa(system, monthDate.month)} ${faNum(monthDate.year)}",
                        color = colors.ink,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSystemMenuChange(true) }
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                    DropdownMenu(
                        expanded = showSystemMenu,
                        onDismissRequest = { onSystemMenuChange(false) },
                    ) {
                        CalendarSystemId.entries.forEach { s ->
                            DropdownMenuItem(
                                text = { Text(s.displayNameFa) },
                                onClick = { onPickSystem(s) },
                            )
                        }
                    }
                }
                MonthNavButton(colors, Icons.Default.KeyboardArrowLeft, "ماه بعد", onNext)
            }

            Spacer(Modifier.height(6.dp))
            WeekdayLettersRow(colors)
            Spacer(Modifier.height(2.dp))

            MonthGrid(
                colors = colors,
                monthStart = monthStart,
                monthLength = monthLength,
                selectedDay = selectedDay,
                todayDay = todayDay,
                onSelectDay = onSelectDay,
            )
        }
    }
}

@Composable
private fun MonthNavButton(
    colors: AppColors,
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(colors.chip)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = colors.ink, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun WeekdayLettersRow(colors: AppColors) {
    Row(modifier = Modifier.fillMaxWidth()) {
        WEEKDAY_LETTERS_FA.forEach { letter ->
            Text(
                text = letter,
                color = colors.muted,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun MonthGrid(
    colors: AppColors,
    monthStart: Long,
    monthLength: Int,
    selectedDay: Long,
    todayDay: Long,
    onSelectDay: (Long) -> Unit,
) {
    val offset = CalendarConversions.saturdayFirstOffset(monthStart)
    val weeks = (offset + monthLength + 6) / 7
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (week in 0 until weeks) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (col in 0 until 7) {
                    val index = week * 7 + col
                    val dayNumber = index - offset + 1
                    if (dayNumber in 1..monthLength) {
                        val epochDay = monthStart + (dayNumber - 1)
                        DayCell(
                            colors = colors,
                            dayNumber = dayNumber,
                            isSelected = epochDay == selectedDay,
                            isToday = epochDay == todayDay,
                            modifier = Modifier.weight(1f),
                            onClick = { onSelectDay(epochDay) },
                        )
                    } else {
                        // Out-of-month cells stay blank, as in the reference.
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    colors: AppColors,
    dayNumber: Int,
    isSelected: Boolean,
    isToday: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val textColor = when {
        isSelected -> colors.buttonText
        isToday -> colors.accent1
        else -> colors.ink
    }
    Box(
        modifier = modifier.height(34.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 38.dp, height = 30.dp)
                .clip(RoundedCornerShape(50))
                .background(if (isSelected) colors.accent1 else Color.Transparent)
                .then(
                    if (isToday && !isSelected) {
                        Modifier.border(1.dp, colors.accent1.copy(alpha = 0.6f), RoundedCornerShape(50))
                    } else {
                        Modifier
                    }
                )
                .clickable { onClick() },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = faNum(dayNumber),
                color = textColor,
                fontSize = 14.sp,
                fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal,
            )
        }
    }
}

// ─── Day tab switcher + agenda ────────────────────────────────────────────────

@Composable
private fun DayTabSwitcher(
    colors: AppColors,
    selected: DayTab,
    onSelect: (DayTab) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(colors.chip)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        DayTab.entries.forEach { option ->
            val isSelected = option == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(if (isSelected) colors.accent1 else Color.Transparent)
                    .clickable { onSelect(option) }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = option.labelFa,
                    color = if (isSelected) colors.buttonText else colors.ink,
                    fontSize = 14.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun MyTasksList(
    colors: AppColors,
    zone: ZoneId,
    data: CalendarDayData,
    onEventClick: (LocalCalendarEvent) -> Unit,
    onCompleteTask: (String) -> Unit,
    onAskAssistant: (String) -> Unit,
) {
    val agenda = buildAgenda(data, zone)
    if (agenda.isEmpty()) {
        EmptyHint(
            colors = colors,
            text = "برای این روز موردی ثبت نشده است.",
            actionLabel = "پرسش از دستیار",
            onAction = { onAskAssistant("برنامه امروز من چیست؟") },
        )
        return
    }
    agenda.forEach { item ->
        AgendaCard(
            colors = colors,
            title = item.title,
            trailing = item.timeLabel,
            dotColor = if (item.kind == AgendaKind.TASK) colors.accent1 else colors.accent2,
            completed = item.task?.completed == true,
            onClick = {
                when {
                    item.task != null && !item.task.completed -> onCompleteTask(item.task.taskId)
                    item.event != null -> onEventClick(item.event)
                }
            },
        )
    }
}

@Composable
private fun InternationalEventsList(
    colors: AppColors,
    occasions: List<OccasionOccurrence>,
) {
    if (occasions.isEmpty()) {
        EmptyHint(
            colors = colors,
            text = "مناسبتی برای این روز ثبت نشده است.",
        )
        return
    }
    occasions.forEach { occ ->
        AgendaCard(
            colors = colors,
            title = occ.template.title,
            trailing = occ.template.category.displayNameFa,
            dotColor = colors.gold,
        )
    }
}

@Composable
private fun AgendaCard(
    colors: AppColors,
    title: String,
    trailing: String,
    dotColor: Color,
    completed: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    GlassCard(cornerRadius = 20.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = title,
                color = if (completed) colors.muted else colors.ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                textDecoration = if (completed) TextDecoration.LineThrough else null,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = trailing,
                color = colors.muted,
                fontSize = 13.sp,
            )
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun EmptyHint(
    colors: AppColors,
    text: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    GlassCard(cornerRadius = 20.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(18.dp)) {
            Text(text, color = colors.muted, fontSize = 13.sp)
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) {
                    Text(actionLabel, color = colors.accent1, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

private fun buildAgenda(data: CalendarDayData, zone: ZoneId): List<AgendaItem> {
    val items = ArrayList<AgendaItem>()
    data.occurrences.forEach { occ ->
        items.add(
            AgendaItem(
                title = occ.event.title,
                sortMs = occ.startAtEpochMs ?: Long.MIN_VALUE,
                timeLabel = eventTimeLabel(occ.event, occ, zone),
                kind = AgendaKind.EVENT,
                event = occ.event,
            )
        )
    }
    data.tasks.forEach { task ->
        items.add(
            AgendaItem(
                title = task.title,
                sortMs = task.atEpochMs ?: Long.MIN_VALUE,
                timeLabel = task.atEpochMs?.let { formatTimeFa(it, zone) } ?: "تمام‌روز",
                kind = AgendaKind.TASK,
                task = task,
            )
        )
    }
    return items.sortedBy { it.sortMs }
}

// ─── Prayer times (preserved from the previous screen) ────────────────────────

private fun prayerIcon(id: PrayerTimeId): ImageVector = when (id) {
    PrayerTimeId.IMSAK -> Icons.Default.Brightness3
    PrayerTimeId.FAJR -> Icons.Default.WbTwilight
    PrayerTimeId.SUNRISE -> Icons.Default.WbSunny
    PrayerTimeId.DHUHR -> Icons.Default.BrightnessHigh
    PrayerTimeId.ASR -> Icons.Default.BrightnessMedium
    PrayerTimeId.SUNSET -> Icons.Default.BrightnessLow
    PrayerTimeId.MAGHRIB -> Icons.Default.NightsStay
    PrayerTimeId.ISHA -> Icons.Default.Bedtime
    PrayerTimeId.MIDNIGHT -> Icons.Default.DarkMode
}

private fun prayerTint(id: PrayerTimeId, colors: AppColors): Color = when (id) {
    PrayerTimeId.SUNRISE, PrayerTimeId.DHUHR -> colors.gold
    PrayerTimeId.FAJR, PrayerTimeId.MAGHRIB, PrayerTimeId.ISHA -> colors.accent1
    PrayerTimeId.ASR, PrayerTimeId.SUNSET -> colors.accent2
    else -> colors.muted
}

@Composable
private fun PrayerTabContent(
    colors: AppColors,
    epochDay: Long,
    zone: ZoneId,
    city: PrayerLocation,
    onCityChange: (PrayerLocation) -> Unit,
) {
    val gregDate = LocalDate.ofEpochDay(epochDay)
    val dayTimes = remember(epochDay, city) {
        PrayerTimesCalculator.calculate(gregDate, zone, city)
    }
    val weekday = WEEKDAY_NAMES_FA[CalendarConversions.saturdayFirstOffset(epochDay)]
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(weekday, color = colors.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(
                CalendarConversions.formatFa(CalendarConversions.fromEpochDay(epochDay, CalendarSystemId.PERSIAN)),
                color = colors.muted, fontSize = 13.sp,
            )
        }
        Text(city.nameFa, color = colors.gold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
    Spacer(Modifier.height(10.dp))
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PrayerLocations.ALL.forEach { loc ->
            val selected = loc.nameFa == city.nameFa
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selected) colors.accent1 else colors.chip)
                    .clickable { onCityChange(loc) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(
                    loc.nameFa,
                    color = if (selected) colors.buttonText else colors.muted,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
    Spacer(Modifier.height(12.dp))

    val now = LocalTime.now(zone)
    val isTodaySelected = gregDate == LocalDate.now(zone)
    val nextId = if (isTodaySelected) {
        PrayerTimeId.entries.firstOrNull { id ->
            val t = dayTimes[id]
            t != null && t.isAfter(now)
        }
    } else null

    GlassCard(cornerRadius = 22.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
            PrayerTimeId.entries.forEachIndexed { index, id ->
                val time = dayTimes[id]
                val isNext = id == nextId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isNext) colors.chip else Color.Transparent)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(prayerTint(id, colors).copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(prayerIcon(id), contentDescription = id.labelFa, tint = prayerTint(id, colors), modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.size(12.dp))
                    Text(
                        id.labelFa,
                        color = colors.ink,
                        fontSize = 15.sp,
                        fontWeight = if (isNext) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    if (isNext) {
                        Text("بعدی", color = colors.accent1, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.size(8.dp))
                    }
                    Text(
                        time?.let { faDigits("%02d:%02d".format(it.hour, it.minute)) } ?: "—",
                        color = if (isNext) colors.accent1 else colors.ink,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (index < PrayerTimeId.entries.size - 1) {
                    Box(Modifier.fillMaxWidth().height(1.dp).padding(horizontal = 8.dp).background(colors.line))
                }
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    MoonPhaseCard(colors, gregDate)
    Spacer(Modifier.height(6.dp))
    Text(
        "اوقات شرعی به روش دانشگاه تهران، بر اساس مختصات ${city.nameFa}.",
        color = colors.muted, fontSize = 11.sp,
    )
}

@Composable
private fun MoonPhaseCard(colors: AppColors, date: LocalDate) {
    val phase = MoonPhaseCalculator.phaseFraction(date)
    val illumination = MoonPhaseCalculator.illumination(date)
    val phaseName = when {
        phase < 0.03 || phase > 0.97 -> "ماه نو"
        phase < 0.22 -> "هلال افزاینده"
        phase < 0.28 -> "تربیع اول"
        phase < 0.47 -> "کوژ افزاینده"
        phase < 0.53 -> "بدر کامل"
        phase < 0.72 -> "کوژ کاهنده"
        phase < 0.78 -> "تربیع آخر"
        else -> "هلال کاهنده"
    }
    GlassCard(cornerRadius = 22.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.foundation.Canvas(modifier = Modifier.size(56.dp)) {
                val radius = size.minDimension / 2f
                val center = Offset(size.width / 2f, size.height / 2f)
                drawCircle(color = colors.gold, radius = radius, center = center)
                val shift = (illumination * size.minDimension).toFloat()
                val shadowCenter = if (phase <= 0.5f) {
                    Offset(center.x + shift, center.y)
                } else {
                    Offset(center.x - shift, center.y)
                }
                drawCircle(color = colors.card, radius = radius, center = shadowCenter)
            }
            Spacer(Modifier.size(16.dp))
            Column {
                Text("فاز ماه", color = colors.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(phaseName, color = colors.gold, fontSize = 14.sp)
                Text(
                    "نور ماه: ${faNum((illumination * 100).toInt())}٪",
                    color = colors.muted, fontSize = 13.sp,
                )
            }
        }
    }
}

// ─── Event editor (unchanged behaviour) ───────────────────────────────────────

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

// ─── Accessibility: system reduced motion ─────────────────────────────────────

/**
 * System reduced-motion proxy: an animator duration scale of 0 (accessibility
 * tooling / developer options) disables the non-essential nav animation.
 */
@Composable
private fun rememberSystemReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
}
