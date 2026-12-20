package app.hamsafar.android.feature.calendar

import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.hamsafar.android.feature.calendar.CalendarRepository
import app.hamsafar.android.feature.calendar.CalendarConnection
import app.hamsafar.android.feature.calendar.CalendarConnectionStatus
import app.hamsafar.android.feature.calendar.GoogleCalendarOption
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.common.AppError
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.activityResult
import androidx.activity.ui.setContent
import androidx.compose.ui.unit.dp

@Composable
fun GoogleCalendarScreen(
    onBack: () -> Unit = {},
) {
    val context = LocalContext.current
    val repo = remember { CalendarRepository(transport = null) } // transport injected in real app

    var connectionId by remember { mutableStateOf<String?>(null) }
    var selectedCalendar by remember { mutableStateOf<GoogleCalendarOption?>(null) }
    var connectionStatus by remember { mutableStateOf<CalendarConnectionStatus?>(null) }
    var authUrl by remember { mutableStateOf<String?>(null) }
    var codeBy remember { mutableStateOf<String?>(null) }
    var stateBy remember { mutableStateOf<String?>(null) }
    var outcomeBy remember { mutableStateOf<String?>(null) }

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

                when (connectionStatus) {
                    null -> Text("No connection status")
                    is CalendarConnectionStatus.CONNECTED -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Connected to: ${connectionId ?: "unknown"}")

                            // List calendars button
                            OutlinedButton(
                                onClick = {
                                    val result = repo.listCalendars(connectionId!!).await()
                                    when (result) {
                                        is AppResult.Success -> {
                                            val calendars = result.value
                                            // Simple scrollable list placeholder
                                            LazyColumn(
                                                modifier = Modifier.fillMaxSize(),
                                                contentPadding = PaddingValues(8.dp),
                                                items(calendars) { calendar ->
                                                    CalendarOptionItem(
                                                        calendar = calendar,
                                                        onSelect = {
                                                            selectedCalendar = calendar
                                                        }
                                                    )
                                                }
                                            )
                                        }
                                        is AppResult.Failure -> Text("Failed: ${result.error.message}")
                                    }
                                },
                                style = OutlinedButtonStyle.OutlinedButtonStyle3,
                            ) {
                                Text("Select Calendar")
                            }
                        }
                    }
                    is CalendarConnectionStatus.ERROR -> {
                        Text("Error connecting to Google Calendar")
                    }
                    else -> Text("Status: ${connectionStatus?.wire}")
                }

                if (authUrl != null) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Open authorization URL:", style = MaterialTheme.typography.body2)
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
                                // Post code+state back to backend; assume we have code/state from system browser callback
                                // For demo we just clear UI
                                authUrl = null
                                codeBy.value = null
                                stateBy.value = null
                            },
                            style = OutlinedButtonStyle.OutlinedButtonStyle3,
                        ) {
                            Text("I've Authorized")
                        }
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            repo.beginConnect().await() let { result ->
                                when (result) {
                                    is AppResult.Success -> {
                                        authUrl = result.value
                                    }
                                    is AppResult.Failure -> {
                                        // Show error
                                    }
                                }
                            }
                        },
                        style = OutlinedButtonStyle.OutlinedButtonStyle3,
                    ) {
                        Text("Connect Google Calendar")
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
                    text = if (calendar.selected) "Selected" else "",
                    style = MaterialTheme.typography.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
