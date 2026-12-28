package app.hamsafar.android.feature.calendar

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import app.hamsafar.android.core.common.AppResult
import kotlinx.coroutines.launch

/**
 * Backend-mediated Google Calendar connection screen.
 *
 * OAuth custody lives on the backend: this screen only fetches the
 * authorization URL, opens it in the browser, and refreshes connection
 * state afterwards (the registered redirect lands on the backend).
 * No tokens or client secrets ever reach Android. Calendar selection
 * is persisted through the backend; the UI derives "selected" from
 * the backend connection state, never from a diverging local copy.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoogleCalendarScreen(
    repository: CalendarRepository,
    onBack: () -> Unit = {},
    onOpenConnectedAccounts: (() -> Unit)? = null,
) {
    var connection by remember { mutableStateOf<CalendarConnection?>(null) }
    var calendars by remember { mutableStateOf<List<GoogleCalendarOption>>(emptyList()) }
    var records by remember { mutableStateOf<List<CalendarSyncRecordOut>>(emptyList()) }
    var authUrl by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var loadingConnections by remember { mutableStateOf(true) }
    var syncing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableStateOf(0) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    fun refreshConnections() { refreshKey++ }

    LaunchedEffect(repository, refreshKey) {
        loadingConnections = true
        when (val result = repository.listConnections()) {
            is AppResult.Success -> {
                connection = result.value.firstOrNull()
                error = null
            }
            is AppResult.Failure -> error = result.error.message
        }
        loadingConnections = false
    }

    // Skip the very first ON_RESUME fired immediately after initial mount so
    // it does not cancel the initial connection load coroutine mid-flight.
    var sawInitialResume by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalContext.current as? LifecycleOwner
    DisposableEffect(lifecycleOwner) {
        if (lifecycleOwner == null) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (sawInitialResume) {
                    refreshConnections()
                } else {
                    sawInitialResume = true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun loadRecords(connId: String) {
        scope.launch {
            val result = repository.listRecords(connId)
            when (result) {
                is AppResult.Success -> records = result.value.filter {
                    it.status == CalendarRecordStatus.CONFLICT || it.status == CalendarRecordStatus.FAILED ||
                        it.errorCode == "external_deleted"
                }
                is AppResult.Failure -> error = result.error.message
            }
        }
    }

    if (confirmDisconnect) {
        val conn = connection
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text("Disconnect Google Calendar?") },
            text = { Text("The backend will remove this connection. Tasks already synced locally are not deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDisconnect = false
                    if (conn != null) {
                        loading = true; error = null
                        scope.launch {
                            when (val r = repository.disconnect(conn.id)) {
                                is AppResult.Success -> { connection = null; calendars = emptyList(); records = emptyList(); message = "Disconnected" }
                                is AppResult.Failure -> error = r.error.message
                            }
                            loading = false
                        }
                    }
                }) { Text("Disconnect") }
            },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("Cancel") } },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Google Calendar", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = { refreshConnections() }) { Text("Refresh") }
                },
            )
        },
        content = { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    loadingConnections -> CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                    connection == null -> {
                        Text("هیچ اتصال فعالی به تقویم گوگل ثبت نشده است.", style = MaterialTheme.typography.bodyLarge)
                        if (onOpenConnectedAccounts != null) {
                            Button(onClick = onOpenConnectedAccounts) { Text("اتصال از صفحه حساب‌های متصل") }
                        }
                        OutlinedButton(onClick = {
                            loading = true; error = null; message = null
                            scope.launch {
                                when (val r = repository.beginConnect()) {
                                    is AppResult.Success -> authUrl = r.value
                                    is AppResult.Failure -> error = r.error.message
                                }
                                loading = false
                            }
                        }) { Text("اتصال مستقیم تقویم گوگل") }
                    }
                    else -> {
                        val conn = connection!!
                        Text(
                            text = when (conn.status) {
                                CalendarConnectionStatus.CONNECTED -> "Connected to Google Calendar"
                                CalendarConnectionStatus.EXPIRED -> "Connection expired — reconnect to refresh access"
                                CalendarConnectionStatus.REVOKED -> "Connection revoked by Google — reconnect required"
                                CalendarConnectionStatus.ERROR -> "Connection error"
                                CalendarConnectionStatus.UNKNOWN -> "Unknown status"
                            },
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        conn.accountEmail?.let { Text("Verified Google account: $it", style = MaterialTheme.typography.bodyMedium) }
                        conn.calendarId?.let { Text("Selected calendar: $it", style = MaterialTheme.typography.bodyMedium) }
                        if (conn.canWrite) {
                            Text("Write access: enabled (backend enforces this on every write)", style = MaterialTheme.typography.bodyMedium)
                        } else {
                            Text("Write access: disabled (read-only). Enabling write lets Hamsafar create/update Google events for your tasks, after you reauthorize with the write scope.", style = MaterialTheme.typography.bodyMedium)
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                loading = true; error = null
                                scope.launch {
                                    when (val r = repository.listCalendars(conn.id)) {
                                        is AppResult.Success -> calendars = r.value
                                        is AppResult.Failure -> error = r.error.message
                                    }
                                    loading = false
                                }
                            }) { Text("List Calendars") }
                            if (!conn.canWrite) {
                                OutlinedButton(onClick = {
                                    loading = true; error = null
                                    scope.launch {
                                        when (val r = repository.beginEnableWrite(conn.id)) {
                                            is AppResult.Success -> authUrl = r.value
                                            is AppResult.Failure -> error = r.error.message
                                        }
                                        loading = false
                                    }
                                }) { Text("Enable Write") }
                            }
                            OutlinedButton(onClick = { confirmDisconnect = true }) { Text("Disconnect") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !syncing,
                                onClick = {
                                    syncing = true; error = null; message = null
                                    scope.launch {
                                        when (val r = repository.syncNow(conn.id)) {
                                            is AppResult.Success -> {
                                                val o = r.value
                                                message = "Sync queued (job ${o.jobId.ifBlank { "pending" }}); " +
                                                    "the backend worker is running it. Refresh in a moment."
                                                loadRecords(conn.id)
                                            }
                                            is AppResult.Failure -> error = r.error.message
                                        }
                                        syncing = false
                                    }
                                },
                            ) { Text(if (syncing) "Syncing…" else "Sync now") }
                            OutlinedButton(onClick = { loadRecords(conn.id) }) { Text("Load conflicts") }
                        }

                        if (calendars.isNotEmpty()) {
                            Text("Select a calendar (saved through the backend):", style = MaterialTheme.typography.bodyMedium)
                            LazyColumn(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(8.dp)) {
                                items(calendars) { calendar ->
                                    CalendarOptionItem(
                                        calendar = calendar,
                                        // Backend is the source of truth for selection.
                                        isSelected = conn.calendarId == calendar.id || (conn.calendarId == null && calendar.selected),
                                        onSelect = {
                                            if (conn.calendarId != calendar.id) {
                                                loading = true; error = null
                                                scope.launch {
                                                    when (val r = repository.selectCalendar(conn.id, calendar.id)) {
                                                        is AppResult.Success -> {
                                                            connection = r.value
                                                            message = "Calendar selected"
                                                        }
                                                        is AppResult.Failure -> error = r.error.message
                                                    }
                                                    loading = false
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        if (records.isNotEmpty()) {
                            Text("Sync conflicts / failed records (${records.size}):", style = MaterialTheme.typography.titleMedium)
                            LazyColumn(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(8.dp)) {
                                items(records, key = { it.id }) { record ->
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text("Record ${record.id} · ${record.status.wire} · ${record.direction}", style = MaterialTheme.typography.titleSmall)
                                            Text("Task: ${record.taskId ?: "-"} · Event: ${record.remoteEventId ?: "-"} · ${record.errorCode ?: ""}", style = MaterialTheme.typography.bodySmall)
                                            val resolutions = if (record.errorCode == "external_deleted" || record.status == CalendarRecordStatus.DELETED) {
                                                listOf(CalendarResolution.KEEP_LOCAL, CalendarResolution.KEEP_DELETED)
                                            } else {
                                                listOf(CalendarResolution.KEEP_LOCAL, CalendarResolution.KEEP_REMOTE)
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                resolutions.forEach { resolution ->
                                                    Button(onClick = {
                                                        scope.launch {
                                                            when (val r = repository.resolveRecord(conn.id, record.id, resolution)) {
                                                                is AppResult.Success -> { message = "Conflict resolved (${resolution.wire})"; loadRecords(conn.id) }
                                                                is AppResult.Failure -> error = r.error.message
                                                            }
                                                        }
                                                    }) { Text(resolution.wire) }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (authUrl != null) {
                    Text("Complete authorization in the browser, then return here:", style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = {
                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
                            .setData(android.net.Uri.parse(authUrl!!))
                        context.startActivity(intent)
                    }) { Text("Open in Browser") }
                    OutlinedButton(onClick = {
                        authUrl = null
                        // Backend owns the redirect; refresh to read the real result.
                        refreshConnections()
                    }) { Text("Done — refresh status") }
                }

                if (loading || syncing) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                }
                message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                error?.let { msg ->
                    Text("Error: $msg", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    Button(onClick = { error = null; refreshConnections() }) { Text("Retry") }
                }
            }
        },
    )
}

@Composable
fun CalendarOptionItem(
    calendar: GoogleCalendarOption,
    isSelected: Boolean,
    onSelect: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onSelect() },
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(calendar.summary ?: "Unnamed calendar", style = MaterialTheme.typography.titleMedium)
            if (calendar.primary) Text("Primary", style = MaterialTheme.typography.bodySmall)
            if (isSelected) Text("Selected", style = MaterialTheme.typography.bodySmall)
        }
    }
}
