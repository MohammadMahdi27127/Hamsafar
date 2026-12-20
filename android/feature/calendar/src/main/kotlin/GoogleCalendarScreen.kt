package app.hamsafar.android.feature.calendar

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.hamsafar.android.core.common.AppResult
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoogleCalendarScreen(
    repository: CalendarRepository,
    onBack: () -> Unit = {},
) {
    var connection by remember { mutableStateOf<CalendarConnection?>(null) }
    var calendars by remember { mutableStateOf<List<GoogleCalendarOption>>(emptyList()) }
    var selectedCalendar by remember { mutableStateOf<GoogleCalendarOption?>(null) }
    var authUrl by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var loadingConnections by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // Load connection state on entry (with retry support).
    LaunchedEffect(repository) {
        loadingConnections = true
        scope.launch {
            val result = repository.listConnections()
            when (result) {
                is AppResult.Success -> connection = result.value.firstOrNull()
                is AppResult.Failure -> error = result.error.message
            }
            loadingConnections = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Google Calendar", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        content = {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (loadingConnections) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                } else if (connection == null) {
                    Text(
                        text = "No connection. Use \"Connect\" to start.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Button(onClick = {
                        loading = true
                        error = null
                        scope.launch {
                            val result = repository.beginConnect()
                            when (result) {
                                is AppResult.Success -> authUrl = result.value
                                is AppResult.Failure -> error = result.error.message
                            }
                            loading = false
                        }
                    }) {
                        Text("Connect Google Calendar")
                    }
                    error?.let { msg ->
                        Text("Error: $msg", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    val conn = connection
                    Text(
                        text = when (conn?.status) {
                            CalendarConnectionStatus.CONNECTED -> "Connected to Google Calendar"
                            CalendarConnectionStatus.EXPIRED -> "Connection expired"
                            CalendarConnectionStatus.REVOKED -> "Connection revoked"
                            CalendarConnectionStatus.ERROR -> "Connection error"
                            CalendarConnectionStatus.UNKNOWN -> "Unknown status"
                            else -> "No connection"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    if (conn?.calendarId != null) {
                        Text("Selected calendar: ${conn.calendarId}", style = MaterialTheme.typography.bodyMedium)
                    }
                    if (conn?.writeEnabled == true) {
                        Text("Write access: enabled", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text("Write access: disabled (read-only)", style = MaterialTheme.typography.bodyMedium)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            if (conn != null) {
                                loading = true
                                error = null
                                scope.launch {
                                    val result = repository.listCalendars(conn.id)
                                    when (result) {
                                        is AppResult.Success -> calendars = result.value
                                        is AppResult.Failure -> error = result.error.message
                                    }
                                    loading = false
                                }
                            }
                        }) { Text("List Calendars") }

                        Button(onClick = {
                            selectedCalendar?.let { cal ->
                                if (conn != null) {
                                    loading = true
                                    error = null
                                    scope.launch {
                                        val result = repository.selectCalendar(conn.id, cal.id)
                                        when (result) {
                                            is AppResult.Success -> connection = result.value
                                            is AppResult.Failure -> error = result.error.message
                                        }
                                        loading = false
                                    }
                                }
                            }
                        }) { Text("Select Calendar") }

                        Button(onClick = {
                            if (conn != null && !conn.writeEnabled) {
                                loading = true
                                error = null
                                scope.launch {
                                    val result = repository.beginEnableWrite(conn.id)
                                    when (result) {
                                        is AppResult.Success -> authUrl = result.value
                                        is AppResult.Failure -> error = result.error.message
                                    }
                                    loading = false
                                }
                            }
                        }) { Text("Enable Write") }

                        Button(onClick = {
                            if (conn != null) {
                                loading = true
                                error = null
                                scope.launch {
                                    val result = repository.disconnect(conn.id)
                                    when (result) {
                                        is AppResult.Success -> connection = null
                                        is AppResult.Failure -> error = result.error.message
                                    }
                                    loading = false
                                }
                            }
                        }) { Text("Disconnect") }
                    }

                    if (calendars.isNotEmpty()) {
                        Text("Select a calendar:", style = MaterialTheme.typography.bodyMedium)
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(8.dp),
                        ) {
                            items(calendars) { calendar ->
                                CalendarOptionItem(
                                    calendar = calendar,
                                    isSelected = conn?.calendarId == calendar.id,
                                    onSelect = {
                                        selectedCalendar = calendar
                                        if (conn != null) {
                                            scope.launch {
                                                val result = repository.selectCalendar(conn.id, calendar.id)
                                                when (result) {
                                                    is AppResult.Success -> connection = result.value
                                                    is AppResult.Failure -> error = result.error.message
                                                }
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                if (authUrl != null) {
                    val context = androidx.compose.ui.platform.LocalContext.current
                    Text("Open authorization URL:", style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = {
                        val intent = android.content.Intent(
                            android.content.Intent.ACTION_VIEW
                        ).setData(android.net.Uri.parse(authUrl!!))
                        context.startActivity(intent)
                    }) { Text("Open in Browser") }
                    Button(onClick = { authUrl = null }) { Text("Done") }
                }

                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                }

                error?.let { msg ->
                    Text("Error: $msg", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    )
}

@Composable
fun CalendarOptionItem(
    calendar: GoogleCalendarOption,
    isSelected: Boolean,
    onSelect: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect() }
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = calendar.summary ?: "Unnamed calendar",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = if (calendar.primary) "Primary" else "",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = if (isSelected) "Selected" else "",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
