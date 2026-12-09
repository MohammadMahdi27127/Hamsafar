package com.hamsafar.app.telemetry

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.hamsafar.app.BuildConfig
import com.hamsafar.app.HamsafarApplication
import com.hamsafar.app.data.local.TelemetryEventEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Uploads only opt-in, metadata-only telemetry. HTTPS is required in every build. */
class TelemetryUploadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val baseUrl = BuildConfig.DIAGNOSTICS_BASE_URL.trim().trimEnd('/')
        if (!baseUrl.startsWith("https://", ignoreCase = true)) return@withContext Result.success()

        val container = (applicationContext as? HamsafarApplication)?.container
            ?: return@withContext Result.failure()
        val telemetry = container.telemetryRepository
        if (!telemetry.isEnabled()) return@withContext Result.success()

        try {
            val events = telemetry.pending(100)
            if (events.isEmpty()) return@withContext Result.success()
            val credentials = telemetry.getOrCreateCredentials()
            val appVersion = BuildConfig.VERSION_NAME

            val registration = JSONObject()
                .put("installation_id", credentials.installationId)
                .put("installation_token", credentials.installationToken)
                .put("app_version", appVersion)
                .put("platform", "android")
            if (!postJson("$baseUrl/api/v1/installations/register", registration, null)) {
                return@withContext Result.retry()
            }

            val payload = JSONObject()
                .put("events", JSONArray().apply { events.forEach { put(it.toJson()) } })
            val uploaded = postJson(
                "$baseUrl/api/v1/telemetry/events",
                payload,
                credentials.installationToken
            )
            if (uploaded) {
                telemetry.deleteSent(events.map(TelemetryEventEntity::id))
                Result.success()
            } else {
                Result.retry()
            }
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun postJson(url: String, body: JSONObject, bearer: String?): Boolean {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            connectTimeout = 10_000
            readTimeout = 10_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            if (!bearer.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $bearer")
        }
        return try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            connection.responseCode in 200..299
        } finally {
            connection.disconnect()
        }
    }

    private fun TelemetryEventEntity.toJson(): JSONObject = JSONObject()
        .put("event_id", id)
        .put("session_id", sessionId)
        .put("kind", kind)
        .put("hub", hub)
        .put("action", action)
        .put("source", source)
        .put("code", code)
        .put("severity", severity)
        .put("metric_value", metricValue)
        .put("app_version", appVersion)
        .put("webview_version", webViewVersion)
        .put("android_api_level", androidApiLevel)
        .put("network_type", networkType)
        .put("occurred_at_ms", createdAtMillis)
}
