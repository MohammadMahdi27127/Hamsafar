package app.hamsafar.android.feature.calendar

import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.activityResult
import androidx.activity.ui.setContent

@Composable
fun GoogleCalendarScreen(
    repository: CalendarRepository,
    onBack: () -> Unit = {},
) {
    val context = LocalContext.current

    var connection by remember { mutableStateOf<CalendarConnection?>(null) }
    var calendars by remember { mutableStateOf<List<GoogleCalendarOption>>(emptyList()) }
    var selectedCalendar by remember { mutableStateOf<GoogleCalendarOption?>(null) }
    var authUrl by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var outcome by remember { mutableStateOf<String?>(null) }

    // Load connection status when screen is shown
    if (repository != null) {
        // No side-effect here; loading triggered by user action
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Card(modifier = Modifier.padding(16.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.Start,
            ) {
                Text(
                    text = "Google Calendar",
                    style = MaterialTheme.typography.h5,
                    modifier = Modifier.padding(bottom = 8.dp),
                )

                // Connection status
                connection?.let { conn ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.Start,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (conn.status == CalendarConnectionStatus.CONNECTED) "Connected to Google Calendar"
                            else if (conn.status == CalendarConnectionStatus.EXPIRED) "Connection expired"
                            else "Connection status: ${conn.status.wire}",
                            style = MaterialTheme.typography.body2,
                        )

                        if (conn.calendarId != null) {
                            Text(
                                text = "Selected calendar: ${conn.calendarId}",
                                style = MaterialTheme.typography.body2,
                            )
                        }

                        if (conn.writeEnabled) {
                            Text(
                                text = "Write access: enabled",
                                style = MaterialTheme.typography.body2,
                            )
                        } else {
                            Text(
                                text = "Write access: disabled (read-only)",
                                style = MaterialTheme.typography.body2,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            if (conn.status == CalendarConnectionStatus.CONNECTED) {
                                OutlinedButton(
                                    onClick = {
                                        loading.value = true
                                        error.value = null
                                        val result = repository.listCalendars(conn.id).await()
                                        when (result) {
                                            is AppResult.Success -> calendars = result.value
                                            is AppResult.Failure -> error.value = result.error.message
                                        }
                                        loading.value = false
                                    },
                                    style = OutlinedButtonStyle.OutlinedButtonStyle3,
                                ) { Text("List Calendars") }

                                OutlinedButton(
                                    onClick = {
                                        selectedCalendar?.let { cal ->
                                            loading.value = true
                                            error.value = null
                                            val result = repository.selectCalendar(conn.id, cal.id).await()
                                            when (result) {
                                                is AppResult.Success -> connection = result.value
                                                is AppResult.Failure -> error.value = result.error.message
                                            }
                                            loading.value = false
                                        }
                                    },
                                    style = OutlinedButtonStyle.OutlinedButtonStyle3,
                                ) { Text("Select Calendar") }
                            }

                            if (conn.writeEnabled) {
                                OutlinedButton(
                                    onClick = {
                                        // Reauthorize for write scope
                                        loading.value = true
                                        error.value = null
                                        val result = repository.beginEnableWrite(conn.id).await()
                                        when (result) {
                                            is AppResult.Success -> authUrl = result.value
                                            is AppResult.Failure -> error.value = result.error.message
                                        }
                                        loading.value = false
                                    },
                                    style = OutlinedButtonStyle.OutlinedButtonStyle3,
                                ) { Text("Enable Write") }

                                OutlinedButton(
                                    onClick = {
                                        loading.value = true
                                        error.value = null
                                        val result = repository.disconnect(conn.id).await()
                                        when (result) {
                                            is AppResult.Success -> {
                                                connection = null
                                                authUrl = null
                                            }
                                            is AppResult.Failure -> error.value = result.error.message
                                        }
                                        loading.value = false
                                    },
                                    style = OutlinedButtonStyle.OutlinedButtonStyle3,
                                ) { Text("Disconnect") }
                            }
                        }
                    }
                }

                if (authUrl != null) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Open authorization URL:",
                            style = MaterialTheme.typography.body2,
                        )
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW).setData(Uri.parse(authUrl!!))
                                context.startActivity(intent)
                            },
                            style = OutlinedButtonStyle.OutlinedButtonStyle3,
                        ) {
                            Text("Open in Browser")
                        }
                        OutlinedButton(
                            onClick = {
                                authUrl = null
                            },
                            style = OutlinedButtonStyle.OutlinedButtonStyle3,
                        ) {
                            Text("Done")
                        }
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            loading.value = true
                            error.value = null
                            val result = repository.beginConnect().await()
                            when (result) {
                                is AppResult.Success -> authUrl = result.value
                                is AppResult.Failure -> error.value = result.error.message
                            }
                            loading.value = false
                        },
                        style = OutlinedButtonStyle.OutlinedButtonStyle3,
                    ) {
                        Text("Connect Google Calendar")
                    }
                }

                if (calendars.isNotEmpty()) {
                    Text("Select a calendar:", style = MaterialTheme.typography.body2)
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(8.dp),
                        items(calendars) { calendar ->
                            CalendarOptionItem(
                                calendar = calendar,
                                isSelected = selectedCalendar?.id == calendar.id,
                                onSelect = { selectedCalendar = calendar },
                            )
                        }
                    )
                }

                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                }

                error?.let { msg ->
                    OutlinedButton(
                        onClick = { error.value = null },
                        style = OutlinedButtonStyle.OutlinedButtonStyle3,
                    ) {
                        Text("Error: $msg")
                    }
                }

                outcome?.let { msg ->
                    OutlinedButton(
                        onClick = { outcome.value = null },
                        style = OutlinedButtonStyle.OutlinedButtonStyle3,
                    ) {
                        Text("Outcome: $msg")
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onBack) {
            Text("Back")
        }
    }
}

@Composable
fun CalendarOptionItem(
    calendar: GoogleCalendarOption,
    isSelected: Boolean,
    onSelect: () -> Unit,
) {
    OutlinedButton(
        onClick = onSelect,
        style = OutlinedButtonStyle.OutlinedButtonStyle3,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.Start,
        ) {
            Text(
                text = calendar.summary ?: "Unnamed calendar",
                style = MaterialTheme.typography.body1,
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (calendar.primary) "Primary" else "",
                    style = MaterialTheme.typography.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = if (isSelected) "Selected" else "",
                    style = MaterialTheme.typography.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
