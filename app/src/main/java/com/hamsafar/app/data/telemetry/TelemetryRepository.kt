package com.hamsafar.app.data.telemetry

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.hamsafar.app.BuildConfig
import com.hamsafar.app.data.local.TelemetryDao
import com.hamsafar.app.data.local.TelemetryEventEntity
import com.hamsafar.app.data.security.CipherPayload
import com.hamsafar.app.data.security.LocalDataCipher
import com.hamsafar.app.telemetry.TelemetryUploadWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit

data class TelemetryCredentials(val installationId: String, val installationToken: String)

/** Opt-in, metadata-only usage and diagnostics queue. No message or account data is accepted. */
class TelemetryRepository(
    private val context: Context,
    private val dao: TelemetryDao,
    private val dataStore: DataStore<Preferences>,
    private val cipher: LocalDataCipher
) {
    fun observeEnabled(): Flow<Boolean> = dataStore.data.map { it[ENABLED_KEY] ?: false }

    suspend fun isEnabled(): Boolean = withContext(Dispatchers.IO) {
        dataStore.data.first()[ENABLED_KEY] ?: false
    }

    suspend fun setEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        dataStore.edit { preferences ->
            preferences[ENABLED_KEY] = enabled
            if (!enabled) {
                preferences.remove(INSTALLATION_ID_KEY)
                preferences.remove(TOKEN_CIPHERTEXT_KEY)
                preferences.remove(TOKEN_IV_KEY)
            }
        }
        if (!enabled) {
            dao.clear()
            WorkManager.getInstance(context).cancelUniqueWork("hamsafar-telemetry-periodic")
            WorkManager.getInstance(context).cancelUniqueWork("hamsafar-telemetry-upload")
        } else {
            enqueuePeriodicUpload()
        }
        Unit
    }

    suspend fun trackUsage(sessionId: String, hub: String, action: String) {
        if (!isEnabled()) return
        insert(
            sessionId = sessionId,
            kind = "usage",
            hub = safeKey(hub),
            action = safeKey(action),
            source = "android"
        )
    }

    suspend fun trackDiagnostic(
        sessionId: String,
        hub: String,
        source: String,
        code: String,
        severity: String = "error",
        metricValue: Long? = null
    ) {
        if (!isEnabled()) return
        insert(
            sessionId = sessionId,
            kind = if (metricValue == null) "diagnostic" else "performance",
            hub = safeKey(hub),
            action = "event",
            source = safeKey(source),
            code = safeKey(code),
            severity = severity.takeIf { it in setOf("info", "warning", "error", "critical") },
            metricValue = metricValue
        )
    }

    suspend fun pending(limit: Int = 100): List<TelemetryEventEntity> = dao.pending(limit.coerceIn(1, 100))
    suspend fun deleteSent(ids: List<String>) { if (ids.isNotEmpty()) dao.deleteByIds(ids) }
    suspend fun pendingCount(): Int = dao.count()

    suspend fun getOrCreateCredentials(): TelemetryCredentials = withContext(Dispatchers.IO) {
        val current = dataStore.data.first()
        val installationId = current[INSTALLATION_ID_KEY] ?: UUID.randomUUID().toString().also { id ->
            dataStore.edit { it[INSTALLATION_ID_KEY] = id }
        }
        val refreshed = dataStore.data.first()
        val encryptedToken = refreshed[TOKEN_CIPHERTEXT_KEY]
        val encryptedIv = refreshed[TOKEN_IV_KEY]
        val token = if (!encryptedToken.isNullOrBlank() && !encryptedIv.isNullOrBlank()) {
            runCatching { cipher.decrypt(CipherPayload(encryptedToken, encryptedIv), TOKEN_AAD) }.getOrNull()
        } else null
        if (!token.isNullOrBlank()) {
            TelemetryCredentials(installationId, token)
        } else {
            val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val newToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
            val encrypted = cipher.encrypt(newToken, TOKEN_AAD)
            dataStore.edit {
                it[TOKEN_CIPHERTEXT_KEY] = encrypted.ciphertext
                it[TOKEN_IV_KEY] = encrypted.iv
            }
            TelemetryCredentials(installationId, newToken)
        }
    }

    private suspend fun insert(
        sessionId: String,
        kind: String,
        hub: String,
        action: String,
        source: String,
        code: String? = null,
        severity: String? = null,
        metricValue: Long? = null
    ) = withContext(Dispatchers.IO) {
        val credentials = getOrCreateCredentials()
        // Do not query WebView from generic app telemetry: on some Android builds this initializes
        // the Chromium provider at app launch, even when the user has not opened the Bale connector.
        // WebView version is optional diagnostic metadata and remains unset here.
        dao.insert(
            TelemetryEventEntity(
                id = UUID.randomUUID().toString(),
                installationId = credentials.installationId,
                sessionId = sessionId,
                kind = kind,
                hub = hub,
                action = action,
                source = source,
                code = code,
                severity = severity,
                metricValue = metricValue,
                appVersion = BuildConfig.VERSION_NAME,
                webViewVersion = null,
                androidApiLevel = Build.VERSION.SDK_INT,
                networkType = currentNetworkType(),
                createdAtMillis = System.currentTimeMillis()
            )
        )
        dao.trimToLatest(5_000)
        enqueueUpload()
    }

    private fun enqueuePeriodicUpload() {
        val baseUrl = BuildConfig.DIAGNOSTICS_BASE_URL.trim()
        if (!baseUrl.startsWith("https://", ignoreCase = true)) return
        val request = PeriodicWorkRequestBuilder<TelemetryUploadWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "hamsafar-telemetry-periodic",
            androidx.work.ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    private fun enqueueUpload() {
        val baseUrl = BuildConfig.DIAGNOSTICS_BASE_URL.trim()
        if (!baseUrl.startsWith("https://", ignoreCase = true)) return
        enqueuePeriodicUpload()
        val request = OneTimeWorkRequestBuilder<TelemetryUploadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "hamsafar-telemetry-upload",
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    private fun currentNetworkType(): String = runCatching {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching "unknown"
        val network = manager.activeNetwork ?: return@runCatching "offline"
        val capabilities = manager.getNetworkCapabilities(network) ?: return@runCatching "unknown"
        when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "other"
        }
    }.getOrDefault("unknown")

    private fun safeKey(value: String): String = value
        .lowercase()
        .filter { it.isLetterOrDigit() || it == '_' || it == '-' }
        .take(64)
        .ifBlank { "unknown" }

    companion object {
        private val ENABLED_KEY = booleanPreferencesKey("telemetry_opt_in")
        private val INSTALLATION_ID_KEY = stringPreferencesKey("telemetry_installation_id")
        private val TOKEN_CIPHERTEXT_KEY = stringPreferencesKey("telemetry_token_ciphertext")
        private val TOKEN_IV_KEY = stringPreferencesKey("telemetry_token_iv")
        private const val TOKEN_AAD = "hamsafar:telemetry:installation-token:v1"
    }
}

/** One foreground session ID is shared by the app-open event and subsequent hub visits. */
class TelemetryTracker(private val repository: TelemetryRepository) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var sessionId: String = UUID.randomUUID().toString()

    fun beginSession() {
        sessionId = UUID.randomUUID().toString()
        val current = sessionId
        scope.launchSafely { repository.trackUsage(current, "app", "app_open") }
    }

    fun trackHub(hub: String) {
        val current = sessionId
        scope.launchSafely { repository.trackUsage(current, hub, "screen_view") }
    }

    fun trackAction(hub: String, action: String) {
        val current = sessionId
        scope.launchSafely { repository.trackUsage(current, hub, action) }
    }

    fun diagnostic(hub: String, source: String, code: String, severity: String = "error", metricValue: Long? = null) {
        val current = sessionId
        scope.launchSafely {
            repository.trackDiagnostic(current, hub, source, code, severity, metricValue)
        }
    }
}

private fun kotlinx.coroutines.CoroutineScope.launchSafely(block: suspend () -> Unit) {
    launch { runCatching { block() } }
}
