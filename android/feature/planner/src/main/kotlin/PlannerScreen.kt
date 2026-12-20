package app.hamsafar.android.feature.planner

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.hamsafar.android.core.common.AppResult
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

/**
 * Planner feature screen (functional tabs, repository-backed).
 *
 * State is held in plain Compose state refreshed via [refreshKey];
 * every mutation goes through [PlannerRepository] and reloads before
 * any success is shown. Proposal approval is a backend operation —
 * this screen never inserts Task/Reminder rows itself.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlannerScreen(
    repository: PlannerRepository,
    onBack: () -> Unit = {},
) {
    var selectedTab by remember { mutableStateOf(0) }
    var refreshKey by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var tasks by remember { mutableStateOf<List<PlannerTask>>(emptyList()) }
    var proposals by remember { mutableStateOf<List<PlanningProposal>>(emptyList()) }
    var conflicts by remember { mutableStateOf<List<PlannerConflict>>(emptyList()) }
    var rules by remember { mutableStateOf<List<RecurrenceRule>>(emptyList()) }
    var remindersByTask by remember { mutableStateOf<Map<String, List<PlannerReminder>>>(emptyMap()) }
    var syncMessage by remember { mutableStateOf<String?>(null) }
    var weekOffset by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    fun refresh() { refreshKey++ }

    LaunchedEffect(repository, refreshKey) {
        loading = true
        val t = repository.tasks()
        when (t) {
            is AppResult.Success -> {
                tasks = t.value
                error = null
                val loadedReminders = mutableMapOf<String, List<PlannerReminder>>()
                for (task in t.value) {
                    val r = repository.remindersFor(task.id)
                    if (r is AppResult.Success) loadedReminders[task.id] = r.value
                }
                remindersByTask = loadedReminders
                rules = t.value.mapNotNull { task ->
                    val r = repository.getRecurrence(task.id)
                    if (r is AppResult.Success) r.value else null
                }
            }
            is AppResult.Failure -> error = t.error.message
        }
        val p = repository.proposals()
        if (p is AppResult.Success) proposals = p.value
        val c = repository.conflicts()
        if (c is AppResult.Success) conflicts = c.value
        loading = false
    }

    fun runAction(block: suspend () -> AppResult<*>, onDone: String) {
        scope.launch {
            when (val result = block()) {
                is AppResult.Success -> { syncMessage = onDone; refresh() }
                is AppResult.Failure -> syncMessage = "Failed: ${result.error.message}"
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = when (selectedTab) {
                            0 -> "Today"; 1 -> "Upcoming"; 2 -> "Weekly"; 3 -> "Tasks"
                            4 -> "Proposals"; 5 -> "Recurrence"; 6 -> "Sync"; 7 -> "Conflicts"
                            else -> "Planner"
                        },
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = { refresh() }) { Text("Refresh") }
                },
            )
        },
        content = { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            val labels = listOf("Today", "Upcoming", "Weekly", "Tasks", "Proposals", "Recurrence", "Sync", "Conflicts")
                            labels.forEachIndexed { index, label ->
                                FilterChip(
                                    selected = selectedTab == index,
                                    onClick = { selectedTab = index },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                    if (loading) {
                        item { CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally)) }
                    }
                    error?.let { msg ->
                        item {
                            Text("Error: $msg", color = MaterialTheme.colorScheme.error)
                            Button(onClick = { refresh() }) { Text("Retry") }
                        }
                    }
                    syncMessage?.let { msg ->
                        item { Text(msg, style = MaterialTheme.typography.bodyMedium) }
                    }
                    when (selectedTab) {
                        0 -> todayItems(tasks, remindersByTask, rules)
                        1 -> upcomingItems(tasks, remindersByTask)
                        2 -> weeklyItems(tasks, rules, weekOffset,
                            onPrev = { weekOffset-- }, onNext = { weekOffset++ })
                        3 -> taskItems(tasks, onComplete = { runAction({ repository.completeTask(it) }, "Task completed") },
                            onReopen = { runAction({ repository.reopenTask(it) }, "Task reopened") },
                            onDelete = { runAction({ repository.deleteTask(it) }, "Task deleted") },
                            onPostpone = { task ->
                                runAction({
                                    repository.updateTask(task.copy(dueAtEpochMs = (task.dueAtEpochMs ?: task.startAtEpochMs ?: System.currentTimeMillis()) + 86_400_000L))
                                }, "Task postponed by one day")
                            })
                        4 -> proposalItems(proposals,
                            onApprove = { runAction({ repository.approveProposal(it) }, "Proposal approved") },
                            onReject = { runAction({ repository.rejectProposal(it, null) }, "Proposal rejected") })
                        5 -> recurrenceItems(repository, tasks, rules, scope, onChanged = { refresh() })
                        6 -> syncItems(repository, tasks.size, proposals.size, conflicts.size,
                            syncMessage, onSync = {
                                scope.launch {
                                    syncMessage = when (val r = repository.syncNow()) {
                                        is AppResult.Success -> "Sync complete"; is AppResult.Failure -> "Sync failed: ${r.error.message}"
                                    }
                                    refresh()
                                }
                            })
                        else -> conflictItems(conflicts,
                            onResolve = { conflict, keepClient ->
                                runAction({ repository.resolveConflict(conflict.id, keepClient) }, "Conflict resolved")
                            })
                    }
                }
            }
        },
    )
}

// ---- tab content (LazyColumn scopes) ---------------------------------------

private fun androidx.compose.foundation.lazy.LazyListScope.todayItems(
    tasks: List<PlannerTask>,
    remindersByTask: Map<String, List<PlannerReminder>>,
    rules: List<RecurrenceRule>,
) {
    val now = ZonedDateTime.now()
    val today = tasks.filter { isTaskForLocalDay(it, now.toLocalDate(), now) || isOverdue(it, now) }
        .sortedBy { it.dueAtEpochMs ?: it.startAtEpochMs ?: Long.MAX_VALUE }
    val todayReminders = remindersByTask.values.flatten().filter { reminder ->
        val zone = zoneOf(reminder.timezone)
        Instant.ofEpochMilli(reminder.remindAtEpochMs).atZone(zone).toLocalDate() == now.withZoneSameInstant(zone).toLocalDate()
    }
    if (today.isEmpty() && todayReminders.isEmpty()) {
        item { Text("No tasks for today", style = MaterialTheme.typography.bodyLarge) }
        return
    }
    item { Text("Today (${today.size} tasks, ${todayReminders.size} reminders)", style = MaterialTheme.typography.titleMedium) }
    items(today, key = { "today-${it.id}" }) { task -> PlannerTaskRow(task) }
    items(todayReminders, key = { "rem-${it.id}" }) { reminder ->
        Text("Reminder at ${Instant.ofEpochMilli(reminder.remindAtEpochMs)} (${reminder.timezone})", style = MaterialTheme.typography.bodyMedium)
    }
    if (rules.isNotEmpty()) {
        item { Text("Recurring tasks: ${rules.map { it.taskId }.distinct().size}", style = MaterialTheme.typography.bodyMedium) }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.upcomingItems(
    tasks: List<PlannerTask>,
    remindersByTask: Map<String, List<PlannerReminder>>,
) {
    val nowMs = System.currentTimeMillis()
    val upcoming = tasks.filter {
        it.status != TaskStatus.COMPLETED && it.status != TaskStatus.CANCELLED && it.status != TaskStatus.ARCHIVED &&
            ((it.dueAtEpochMs ?: it.startAtEpochMs) ?: -1L) >= nowMs
    }
    if (upcoming.isEmpty()) {
        item { Text("No upcoming tasks", style = MaterialTheme.typography.bodyLarge) }
        return
    }
    val grouped = upcoming.groupBy { task ->
        val zone = zoneOf(task.timezone)
        Instant.ofEpochMilli(task.dueAtEpochMs ?: task.startAtEpochMs ?: nowMs).atZone(zone).toLocalDate()
    }.entries.sortedBy { it.key }
    for ((day, dayTasks) in grouped) {
        item(key = "upcoming-day-$day") { Text(day.toString(), style = MaterialTheme.typography.titleMedium) }
        items(dayTasks, key = { "up-${it.id}" }) { task -> PlannerTaskRow(task) }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.weeklyItems(
    tasks: List<PlannerTask>,
    rules: List<RecurrenceRule>,
    weekOffset: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    val firstDay = WeekFields.of(Locale.getDefault()).firstDayOfWeek
    val weekStart = weekStartDate(LocalDate.now(), firstDay).plusWeeks(weekOffset.toLong())
    val weekEnd = weekStart.plusDays(6)
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onPrev) { Text("Previous week") }
            Text("$weekStart — $weekEnd", style = MaterialTheme.typography.titleMedium)
            Button(onClick = onNext) { Text("Next week") }
        }
    }
    for (offset in 0..6) {
        val day = weekStart.plusDays(offset.toLong())
        val dayTasks = tasks.filter { isTaskForLocalDay(it, day, ZonedDateTime.now()) }
        val ruleCount = rules.count { it.taskId in dayTasks.map { t -> t.id } }
        item(key = "week-$day") {
            Text("${day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())} $day (${dayTasks.size} tasks${if (ruleCount > 0) ", $ruleCount recurring" else ""})",
                style = MaterialTheme.typography.titleSmall)
        }
        items(dayTasks, key = { "week-${day}-${it.id}" }) { task -> PlannerTaskRow(task) }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.taskItems(
    tasks: List<PlannerTask>,
    onComplete: (String) -> Unit,
    onReopen: (String) -> Unit,
    onDelete: (String) -> Unit,
    onPostpone: (PlannerTask) -> Unit,
) {
    if (tasks.isEmpty()) {
        item { Text("No tasks", style = MaterialTheme.typography.bodyLarge) }
        return
    }
    items(tasks, key = { it.id }) { task ->
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PlannerTaskRow(task)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (task.status != TaskStatus.COMPLETED) {
                        Button(onClick = { onComplete(task.id) }) { Text("Complete") }
                    } else {
                        Button(onClick = { onReopen(task.id) }) { Text("Reopen") }
                    }
                    OutlinedButton(onClick = { onPostpone(task) }) { Text("Postpone +1d") }
                    OutlinedButton(onClick = { onDelete(task.id) }) { Text("Delete") }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.proposalItems(
    proposals: List<PlanningProposal>,
    onApprove: (PlanningProposal) -> Unit,
    onReject: (PlanningProposal) -> Unit,
) {
    if (proposals.isEmpty()) {
        item { Text("No proposals", style = MaterialTheme.typography.bodyLarge) }
        return
    }
    items(proposals, key = { it.id }) { proposal ->
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(proposal.summary.ifBlank { "(proposal)" }, style = MaterialTheme.typography.titleMedium)
                Text("Status: ${proposal.status.wire} · v${proposal.version}", style = MaterialTheme.typography.bodySmall)
                proposal.items.forEach { item ->
                    Text("• ${item.itemType.wire}: ${item.payload.title ?: item.payload.remindAtEpochMs?.toString() ?: ""}", style = MaterialTheme.typography.bodyMedium)
                }
                val actionable = proposal.status == ProposalStatus.PENDING_APPROVAL || proposal.status == ProposalStatus.DRAFT
                if (actionable) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onApprove(proposal) }) { Text("Approve") }
                        OutlinedButton(onClick = { onReject(proposal) }) { Text("Reject") }
                    }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.recurrenceItems(
    repository: PlannerRepository,
    tasks: List<PlannerTask>,
    rules: List<RecurrenceRule>,
    scope: kotlinx.coroutines.CoroutineScope,
    onChanged: () -> Unit,
) {
    item { Text("Recurrence rules (${rules.size})", style = MaterialTheme.typography.titleMedium) }
    if (rules.isEmpty()) {
        item { Text("No recurrence rules", style = MaterialTheme.typography.bodyLarge) }
    } else {
        items(rules, key = { it.id }) { rule ->
            var preview by remember(rule.id) { mutableStateOf<String?>(null) }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(rule.rrule, style = MaterialTheme.typography.titleMedium)
                    Text("Task: ${rule.taskId} · ${rule.timezone} · v${rule.version} · exceptions: ${rule.exceptions.size}", style = MaterialTheme.typography.bodySmall)
                    preview?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                val now = System.currentTimeMillis()
                                val result = repository.getOccurrences(rule.taskId, now, now + 30 * 86_400_000L)
                                preview = when (result) {
                                    is AppResult.Success -> {
                                        val occ = (result.value["items"] as? List<*>)?.size ?: 0
                                        "$occ occurrence(s) in the next 30 days"
                                    }
                                    is AppResult.Failure -> "Preview failed: ${result.error.message}"
                                }
                            }
                        }) { Text("Preview occurrences") }
                        Button(onClick = {
                            scope.launch {
                                val data = mapOf<String, Any?>("rrule" to rule.rrule, "timezone" to rule.timezone,
                                    "starts_at" to PlannerWireTime.epochMsToWire(rule.startsAtEpochMs),
                                    "exceptions" to rule.exceptions.map { mapOf("occurrence_id" to it.occurrenceId, "starts_at" to PlannerWireTime.epochMsToWire(it.startsAtEpochMs), "action" to it.action) })
                                val r = repository.updateRecurrence(rule.taskId, rule.version, data)
                                if (r is AppResult.Success) onChanged()
                            }
                        }) { Text("Save") }
                        OutlinedButton(onClick = {
                            scope.launch {
                                val r = repository.deleteRecurrence(rule.taskId, rule.version)
                                if (r is AppResult.Success) onChanged()
                            }
                        }) { Text("Delete") }
                    }
                }
            }
        }
    }
    // Create form for the first task without a rule (no fabricated fields:
    // rrule/timezone/starts_at only, which the backend accepts).
    val taskWithoutRule = tasks.firstOrNull { t -> rules.none { it.taskId == t.id } }
    if (taskWithoutRule != null) {
        item(key = "rec-create") {
            var rrule by remember(taskWithoutRule.id) { mutableStateOf("FREQ=WEEKLY") }
            var tz by remember(taskWithoutRule.id) { mutableStateOf(taskWithoutRule.timezone) }
            var msg by remember(taskWithoutRule.id) { mutableStateOf<String?>(null) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Create recurrence for \"${taskWithoutRule.title}\"", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(value = rrule, onValueChange = { rrule = it }, label = { Text("RRULE (e.g. FREQ=WEEKLY;BYDAY=MO,WE)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = tz, onValueChange = { tz = it }, label = { Text("IANA timezone") }, modifier = Modifier.fillMaxWidth())
                msg?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                Button(onClick = {
                    scope.launch {
                        val starts = PlannerWireTime.epochMsToWire(taskWithoutRule.startAtEpochMs ?: taskWithoutRule.dueAtEpochMs ?: System.currentTimeMillis())
                        val r = repository.createRecurrence(taskWithoutRule.id,
                            mapOf("rrule" to rrule, "timezone" to tz, "starts_at" to starts))
                        msg = when (r) {
                            is AppResult.Success -> "Recurrence created (v${r.value.version})"
                            is AppResult.Failure -> "Failed: ${r.error.message}"
                        }
                        if (r is AppResult.Success) onChanged()
                    }
                }) { Text("Create recurrence") }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.syncItems(
    repository: PlannerRepository,
    taskCount: Int,
    proposalCount: Int,
    conflictCount: Int,
    lastMessage: String?,
    onSync: () -> Unit,
) {
    item {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Tasks: $taskCount · Proposals: $proposalCount · Open conflicts: $conflictCount", style = MaterialTheme.typography.bodyLarge)
            lastMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            Button(onClick = onSync) { Text("Sync now") }
            Text("Sync uses the shared sync engine; success is shown only after the backend confirms.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.conflictItems(
    conflicts: List<PlannerConflict>,
    onResolve: (PlannerConflict, Boolean) -> Unit,
) {
    if (conflicts.isEmpty()) {
        item { Text("No conflicts", style = MaterialTheme.typography.bodyLarge) }
        return
    }
    items(conflicts, key = { it.id }) { conflict ->
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Conflict on ${conflict.entityType} ${conflict.entityId}", style = MaterialTheme.typography.titleMedium)
                Text("Server v${conflict.serverVersion} · fields: ${conflict.conflictingFields.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onResolve(conflict, true) }) { Text("Keep mine") }
                    OutlinedButton(onClick = { onResolve(conflict, false) }) { Text("Keep server") }
                }
            }
        }
    }
}

@Composable
fun PlannerTaskRow(task: PlannerTask) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(task.title, style = MaterialTheme.typography.titleMedium)
        Text(task.description ?: "", style = MaterialTheme.typography.bodyMedium)
        Text(
            "${task.status.wire} · v${task.version}" + (task.dueAtEpochMs?.let { " · due ${Instant.ofEpochMilli(it)}" } ?: ""),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

// ---- pure date helpers (unit-tested) ---------------------------------------

fun zoneOf(timezone: String): ZoneId = try {
    ZoneId.of(timezone.ifBlank { ZoneId.systemDefault().id })
} catch (e: Exception) {
    ZoneId.systemDefault()
}

fun isTaskForLocalDay(task: PlannerTask, day: LocalDate, now: ZonedDateTime): Boolean {
    val zone = zoneOf(task.timezone)
    val instant = task.dueAtEpochMs ?: task.startAtEpochMs ?: return false
    val taskDay = Instant.ofEpochMilli(instant).atZone(zone).toLocalDate()
    return taskDay == day
}

fun isOverdue(task: PlannerTask, now: ZonedDateTime): Boolean {
    if (task.status == TaskStatus.COMPLETED || task.status == TaskStatus.CANCELLED || task.status == TaskStatus.ARCHIVED) return false
    val due = task.dueAtEpochMs ?: return false
    val zone = zoneOf(task.timezone)
    val dueDay = Instant.ofEpochMilli(due).atZone(zone).toLocalDate()
    return dueDay.isBefore(now.withZoneSameInstant(zone).toLocalDate())
}

fun weekStartDate(day: LocalDate, firstDayOfWeek: DayOfWeek): LocalDate =
    day.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
