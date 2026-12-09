package com.hamsafar.app.feature.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hamsafar.app.core.ui.AmbientBackground
import com.hamsafar.app.core.ui.AuraLoadingIndicator
import com.hamsafar.app.core.ui.AppIconButton
import com.hamsafar.app.core.ui.EmptyState
import com.hamsafar.app.core.ui.GlassCard
import com.hamsafar.app.core.ui.GradientButton
import com.hamsafar.app.core.ui.SoftChip
import com.hamsafar.app.domain.model.Task
import com.hamsafar.app.theme.LocalAppColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun CalendarScreen(
    viewModel: CalendarViewModel,
    tasks: List<Task>,
    onBack: () -> Unit,
    onConnectGoogle: () -> Unit,
    onDisconnectGoogle: () -> Unit,
    onAddTask: (LocalDate) -> Unit
) {
    val c = LocalAppColors.current
    val anchor by viewModel.monthAnchor.collectAsState()
    val selected by viewModel.selectedDate.collectAsState()
    val month = remember(anchor) { CalendarEngine.monthFor(anchor) }
    val token by viewModel.accessToken.collectAsState()
    val remoteState by viewModel.remoteState.collectAsState()
    val googleEvents = remoteState.events
    val syncing = remoteState.isSyncing
    val syncMessage = remoteState.message.orEmpty()

    LaunchedEffect(token, month.year, month.month) {
        if (token != null) {
            val firstDay = month.cells.first { it.inDisplayedMonth }.date
            val lastDay = month.cells.last { it.inDisplayedMonth }.date.plusDays(1)
            val from = firstDay.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val until = lastDay.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            viewModel.loadEvents(from, until)
        } else {
            viewModel.clearRemoteEvents()
        }
    }

    fun syncCalendar() {
        val firstDay = month.cells.first { it.inDisplayedMonth }.date
        val lastDay = month.cells.last { it.inDisplayedMonth }.date.plusDays(1)
        val from = firstDay.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val until = lastDay.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        viewModel.syncTasks(tasks, from, until)
    }

    val taskCountsByDate = remember(tasks) {
        tasks.mapNotNull { task ->
            task.dueAtMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() }
        }.groupingBy { it }.eachCount()
    }
    val holidaysByDate = remember(month.cells) {
        month.cells.associate { cell -> cell.date to CalendarEngine.holidays(cell.date) }
    }
    val selectedTasks = remember(tasks, selected) {
        tasks.filter { task ->
            task.dueAtMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() == selected } == true
        }
    }
    val selectedGoogleEvents = remember(googleEvents, selected) {
        googleEvents.filter {
            Instant.ofEpochMilli(it.startAtMillis).atZone(ZoneId.systemDefault()).toLocalDate() == selected
        }
    }
    val holidays = holidaysByDate[selected].orEmpty()
    val triplet = remember(selected) { CalendarEngine.dateTriplet(selected) }

    Box(Modifier.fillMaxSize()) {
        AmbientBackground()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 15.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(Icons.Outlined.ArrowBack, "بازگشت", onBack, tint = c.accent1)
                Column(Modifier.weight(1f)) {
                    Text("تقویم هم‌سفر", color = c.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("شمسی · قمری · میلادی", color = c.muted, fontSize = 11.sp)
                }
                TextButton(onClick = viewModel::today) { Text("امروز", fontSize = 11.sp) }
            }
            Spacer(Modifier.height(12.dp))
            GlassCard(Modifier.fillMaxWidth(), padding = 13.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIconButton(Icons.Outlined.ChevronRight, "ماه قبل", onClick = viewModel::previousMonth, tint = c.accent1)
                    Text(month.title, color = c.ink, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                    AppIconButton(Icons.Outlined.ChevronLeft, "ماه بعد", onClick = viewModel::nextMonth, tint = c.accent1)
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    CalendarEngine.weekdayShort.forEach { day ->
                        Text(day, modifier = Modifier.weight(1f), color = c.muted, textAlign = TextAlign.Center, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(6.dp))
                month.cells.chunked(7).forEach { week ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        week.forEach { cell ->
                            val dayTasks = taskCountsByDate[cell.date] ?: 0
                            val hasHoliday = holidaysByDate[cell.date].orEmpty().isNotEmpty()
                            val active = cell.date == selected
                            val dayNumber = CalendarEngine.persianParts(cell.date).day
                            Box(
                                Modifier.weight(1f).height(43.dp).padding(1.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (active) Brush.linearGradient(listOf(c.accent1, c.accent2)) else Brush.linearGradient(listOf(c.card.copy(alpha = .7f), c.card.copy(alpha = .35f))))
                                    .border(if (active) 1.dp else .5.dp, if (active) Color.White.copy(alpha = .8f) else c.line, RoundedCornerShape(12.dp))
                                    .clickable { viewModel.select(cell.date) },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                    Text(CalendarEngine.digits(dayNumber), color = when { active -> Color.White; !cell.inDisplayedMonth -> c.muted.copy(alpha = .45f); else -> c.ink }, fontSize = 12.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        if (hasHoliday) Box(Modifier.size(4.dp).clip(CircleShape).background(if (active) Color.White else c.accent2))
                                        if (dayTasks > 0) Box(Modifier.size(4.dp).clip(CircleShape).background(if (active) Color.White else c.accent1))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            GlassCard(Modifier.fillMaxWidth(), padding = 13.dp) {
                Text(CalendarEngine.weekday(selected), color = c.accent1, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(CalendarEngine.fullDate(selected), color = c.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DateValue("شمسی", triplet.first, Modifier.weight(1f))
                    DateValue("میلادی", triplet.second, Modifier.weight(1f))
                    DateValue("قمری", triplet.third, Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(8.dp))
            GradientButton("＋  افزودن کار برای این روز", Modifier.fillMaxWidth()) { onAddTask(selected) }
            Spacer(Modifier.height(10.dp))
            GlassCard(Modifier.fillMaxWidth(), padding = 13.dp) {
                Text("مناسبت‌های این روز", color = c.ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                if (holidays.isEmpty()) {
                    Text("مناسبت ثبت‌شده‌ای برای این تاریخ در فهرست داخلی نیست.", color = c.muted, fontSize = 11.sp)
                } else {
                    holidays.forEach { holiday ->
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(c.accent2))
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(holiday.title, color = c.ink, fontSize = 12.sp)
                                Text(holiday.category, color = c.muted, fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            GlassCard(Modifier.fillMaxWidth(), padding = 13.dp) {
                Text("رویدادها و کارهای من", color = c.ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                if (selectedTasks.isEmpty() && selectedGoogleEvents.isEmpty()) {
                    EmptyState("برای این روز کاری ثبت نشده", "کارهای زمان‌بندی‌شده در این بخش نمایش داده می‌شوند.")
                } else {
                    selectedTasks.forEach { task ->
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("•", color = c.accent1, fontSize = 18.sp)
                            Spacer(Modifier.width(7.dp))
                            Column(Modifier.weight(1f)) {
                                Text(task.title, color = c.ink, fontSize = 12.sp)
                                task.dueAtMillis?.let { millis ->
                                    val time = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalTime()
                                    Text("${CalendarEngine.digits(time.hour)}:${CalendarEngine.digits(time.minute)}", color = c.muted, fontSize = 10.sp)
                                }
                            }
                            SoftChip(if (task.isDone) "انجام‌شده" else "کار هم‌سفر")
                        }
                    }
                    selectedGoogleEvents.forEach { event ->
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("•", color = c.accent2, fontSize = 18.sp)
                            Spacer(Modifier.width(7.dp))
                            Text(event.title, modifier = Modifier.weight(1f), color = c.ink, fontSize = 12.sp)
                            SoftChip("Google")
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            GlassCard(Modifier.fillMaxWidth(), padding = 13.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(Icons.Outlined.Sync, contentDescription = "Google Calendar", tint = c.accent1)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Google Calendar", color = c.ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(if (token != null) "حساب متصل است" else "اتصال اختیاری و با اجازه شما", color = c.muted, fontSize = 10.sp)
                    }
                    if (token == null) {
                        TextButton(onClick = onConnectGoogle) { Text("اتصال") }
                    } else {
                        TextButton(onClick = onDisconnectGoogle) { Text("قطع") }
                    }
                }
                if (token != null) {
                    Spacer(Modifier.height(8.dp))
                    if (syncing) {
                        AuraLoadingIndicator(
                            "در حال همگام‌سازی Google Calendar…",
                            modifier = Modifier.padding(vertical = 8.dp),
                            markSize = 28.dp
                        )
                    }
                    GradientButton("همگام‌سازی این ماه", Modifier.fillMaxWidth(), enabled = !syncing, onClick = ::syncCalendar)
                    if (syncMessage.isNotBlank()) Text(syncMessage, color = c.muted, fontSize = 10.sp, modifier = Modifier.padding(top = 7.dp))
                }
                Text("رویدادهای تقویم اصلی خوانده می‌شوند؛ کارهای زمان‌دار هم‌سفر با همگام‌سازی ایجاد یا به‌روزرسانی می‌شوند. رویدادهای گوگل در این نسخه به‌صورت خودکار به تسک محلی تبدیل نمی‌شوند.", color = c.muted, fontSize = 10.sp, modifier = Modifier.padding(top = 8.dp))
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun DateValue(label: String, value: String, modifier: Modifier) {
    val c = LocalAppColors.current
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(c.chip.copy(alpha = .55f)).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = c.muted, fontSize = 9.sp)
        Spacer(Modifier.height(3.dp))
        Text(value, color = c.ink, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}
