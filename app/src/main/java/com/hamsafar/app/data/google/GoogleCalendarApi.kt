package com.hamsafar.app.data.google

import com.hamsafar.app.domain.model.Task
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

 data class GoogleCalendarEvent(
    val id: String,
    val title: String,
    val startAtMillis: Long,
    val endAtMillis: Long? = null,
    val allDay: Boolean = false,
    /** Local task ID written to Google's private extended properties. */
    val hamsafarTaskId: Long? = null
)

class GoogleCalendarApi {
    /** Reads every page in the requested interval; Google caps each page at 250 items here. */
    suspend fun listEvents(token: String, from: Instant, until: Instant): List<GoogleCalendarEvent> =
        withContext(Dispatchers.IO) {
            val result = mutableListOf<GoogleCalendarEvent>()
            var pageToken: String? = null
            do {
                val query = buildString {
                    append("timeMin=").append(encode(from.toString()))
                    append("&timeMax=").append(encode(until.toString()))
                    append("&singleEvents=true&orderBy=startTime&maxResults=250")
                    pageToken?.let { append("&pageToken=").append(encode(it)) }
                }
                val json = request(
                    method = "GET",
                    url = "https://www.googleapis.com/calendar/v3/calendars/primary/events?$query",
                    token = token
                )
                val items = json.optJSONArray("items")
                if (items != null) {
                    for (i in 0 until items.length()) {
                        val item = items.optJSONObject(i) ?: continue
                        if (item.optString("status") == "cancelled") continue
                        val start = item.optJSONObject("start") ?: continue
                        val dateTime = start.optString("dateTime", "")
                        val date = start.optString("date", "")
                        val allDay = dateTime.isBlank() && date.isNotBlank()
                        val startMillis = if (allDay) {
                            runCatching { LocalDate.parse(date).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
                        } else parseDateTime(dateTime)
                        if (startMillis == null) continue

                        val end = item.optJSONObject("end")
                        val endDateTime = end?.optString("dateTime", "").orEmpty()
                        val endDate = end?.optString("date", "").orEmpty()
                        val endMillis = when {
                            endDateTime.isNotBlank() -> parseDateTime(endDateTime)
                            endDate.isNotBlank() -> runCatching {
                                LocalDate.parse(endDate).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                            }.getOrNull()
                            else -> null
                        }
                        val privateProperties = item.optJSONObject("extendedProperties")?.optJSONObject("private")
                        val taskId = privateProperties?.optString("hamsafarTaskId")?.toLongOrNull()
                        val eventId = item.optString("id")
                        if (eventId.isBlank()) continue
                        result += GoogleCalendarEvent(
                            id = eventId,
                            title = item.optString("summary").ifBlank { "بدون عنوان" },
                            startAtMillis = startMillis,
                            endAtMillis = endMillis,
                            allDay = allDay,
                            hamsafarTaskId = taskId
                        )
                    }
                }
                pageToken = json.optString("nextPageToken").takeIf { it.isNotBlank() }
            } while (pageToken != null)
            result
        }

    suspend fun createTaskEvent(token: String, task: Task): String = withContext(Dispatchers.IO) {
        require(task.id > 0) { "Task must be saved locally before syncing" }
        val response = request(
            method = "POST",
            url = "https://www.googleapis.com/calendar/v3/calendars/primary/events",
            token = token,
            body = taskEventBody(task)
        )
        response.optString("id").also {
            if (it.isBlank()) throw IOException("Google Calendar did not return an event ID")
        }
    }

    /** Updates an already linked Google event. If the event was deleted remotely, recreates it. */
    suspend fun updateTaskEvent(token: String, task: Task, eventId: String): String =
        withContext(Dispatchers.IO) {
            require(task.id > 0) { "Task must be saved locally before syncing" }
            val eventUrl = "https://www.googleapis.com/calendar/v3/calendars/primary/events/${encode(eventId)}"
            try {
                // Fetch the full event first so fields owned by the user or another app
                // (attendees, reminders, visibility, etc.) survive the PUT update.
                val existing = request(method = "GET", url = eventUrl, token = token)
                val desired = taskEventBody(task)
                listOf("summary", "description", "start", "end").forEach { key ->
                    existing.put(key, desired.get(key))
                }
                val extended = existing.optJSONObject("extendedProperties") ?: JSONObject()
                val privateProperties = extended.optJSONObject("private") ?: JSONObject()
                val desiredPrivate = desired.getJSONObject("extendedProperties").getJSONObject("private")
                privateProperties.put("hamsafarTaskId", desiredPrivate.getString("hamsafarTaskId"))
                privateProperties.put("hamsafarSource", desiredPrivate.getString("hamsafarSource"))
                extended.put("private", privateProperties)
                existing.put("extendedProperties", extended)
                request(method = "PUT", url = eventUrl, token = token, body = existing)
                eventId
            } catch (error: GoogleCalendarApiException) {
                if (error.statusCode == 404) {
                    createTaskEvent(token, task)
                } else {
                    throw error
                }
            }
        }

    private fun taskEventBody(task: Task): JSONObject {
        val due = task.dueAtMillis ?: throw IllegalArgumentException("Task has no due date")
        val start = Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        val end = Instant.ofEpochMilli(due + 30 * 60 * 1000L).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        return JSONObject().apply {
            put("summary", task.title)
            put("description", "ایجادشده و مدیریت‌شده توسط هم‌سفر")
            put("start", JSONObject().put("dateTime", start).put("timeZone", ZoneId.systemDefault().id))
            put("end", JSONObject().put("dateTime", end).put("timeZone", ZoneId.systemDefault().id))
            put(
                "extendedProperties",
                JSONObject().put(
                    "private",
                    JSONObject()
                        .put("hamsafarTaskId", task.id.toString())
                        .put("hamsafarSource", "hamsafar-android")
                )
            )
        }
    }

    private fun request(method: String, url: String, token: String, body: JSONObject? = null): JSONObject {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) {
                connection.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(body.toString()) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val message = runCatching {
                    val error = JSONObject(response).optJSONObject("error")
                    error?.optString("message")?.takeIf { it.isNotBlank() } ?: response
                }.getOrDefault(response)
                throw GoogleCalendarApiException(code, message.ifBlank { "Unknown Google Calendar error" })
            }
            return if (response.isBlank()) JSONObject() else JSONObject(response)
        } finally {
            connection.disconnect()
        }
    }

    private fun parseDateTime(value: String): Long? = runCatching { Instant.parse(value).toEpochMilli() }
        .recoverCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }
        .getOrNull()

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())
}

class GoogleCalendarApiException(
    val statusCode: Int,
    message: String
) : IOException("Google Calendar ($statusCode): $message")
