package app.hamsafar.android.feature.sms

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import app.hamsafar.android.core.database.HamsafarDatabase
import app.hamsafar.android.core.network.HamsafarApiTransport
import java.util.concurrent.TimeUnit

/**
 * Dependencies the SMS feature needs from the composition root (:app).
 *
 * The owner key is resolved lazily from the authenticated local session
 * (falling back to an explicitly isolated pre-auth profile). Nothing here has
 * any remote endpoint and raw SMS bodies never leave the device.
 */
class SmsDependencies(
    val database: HamsafarDatabase,
    private val ownerKeyProvider: () -> String,
    val clockMs: () -> Long = { System.currentTimeMillis() },
    val remoteTransport: HamsafarApiTransport? = null,
) {
    /** Convenience constructor for tests/local wiring with a fixed owner. */
    constructor(
        database: HamsafarDatabase,
        ownerKey: String,
        clockMs: () -> Long = { System.currentTimeMillis() },
    ) : this(database, { ownerKey }, clockMs)

    val ownerKey: String get() = currentOwnerKey()

    /** Effective isolation key for the current app/session state. */
    fun currentOwnerKey(): String = ownerKeyProvider().trim().ifBlank { PREAUTH_OWNER_KEY }

    /** A store bound to the current owner key at call time. */
    fun store(): SmsLocalStore = storeFor(currentOwnerKey())

    /** A store bound to a specific owner key (captured by durable work). */
    fun storeFor(ownerKey: String): SmsLocalStore = SmsRoomStore(database, ownerKey)

    /** A notifier for match notifications. */
    fun notifier(context: Context): SmsNotifier = SmsNotifier(context.applicationContext)

    companion object {
        /**
         * Explicit local-only profile used before authentication or after
         * logout. Reuses the legacy local owner key so existing pre-auth SMS
         * data remains visible after upgrade, while still being reconciled
         * away from the isolated profile on first authentication.
         */
        const val PREAUTH_OWNER_KEY = "local-account"
    }
}

/**
 * Runtime access point for the SMS dependencies, used by components Android
 * instantiates itself (the [SmsIngestReceiver] broadcast receiver). :app sets
 * this once in `HamsafarApplication.onCreate` before any broadcast can arrive.
 */
object SmsRuntime {
    @Volatile
    var dependencies: SmsDependencies? = null
}

/** WorkManager factory for the SMS workers (registered in :app). */
class SmsWorkerFactory(
    private val dependencies: SmsDependencies,
) : WorkerFactory() {
    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): ListenableWorker? = when (workerClassName) {
        SmsProcessingWorker::class.java.name ->
            SmsProcessingWorker(appContext, workerParameters, dependencies)
        SmsRecoveryWorker::class.java.name ->
            SmsRecoveryWorker(appContext, workerParameters, dependencies)
        SmsNotificationDeliveryWorker::class.java.name ->
            SmsNotificationDeliveryWorker(appContext, workerParameters, dependencies)
        else -> null
    }
}

/** Enqueues durable, process-death-safe SMS jobs fenced to one owner key. */
object SmsScheduler {
    const val KEY_RECORD_ID = "smsRecordId"
    const val KEY_MATCH_ID = "smsMatchId"
    const val KEY_OWNER_KEY = "smsOwnerKey"

    private const val TAG_PROCESSING = "sms-processing"
    private const val TAG_NOTIFICATIONS = "sms-notifications"
    private const val TAG_RECOVERY = "sms-recovery"

    fun enqueueProcessing(context: Context, recordId: String, ownerKey: String) {
        val input = Data.Builder()
            .putString(KEY_RECORD_ID, recordId)
            .putString(KEY_OWNER_KEY, ownerKey)
            .build()
        val request = OneTimeWorkRequestBuilder<SmsProcessingWorker>()
            .setInputData(input)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG_PROCESSING)
            .addTag(SmsIdentity.ownerTag(ownerKey))
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                "sms-processing-${SmsIdentity.ownerTag(ownerKey)}-$recordId",
                ExistingWorkPolicy.KEEP,
                request,
            )
    }

    /**
     * Schedules deferred/retried notification delivery for one match. The
     * durable delivery row, not WorkManager, is the dedup source of truth.
     */
    fun enqueueNotificationDelivery(
        context: Context,
        matchId: String,
        ownerKey: String,
        initialDelayMs: Long = 0L,
        replaceExisting: Boolean = true,
    ) {
        val input = Data.Builder()
            .putString(KEY_MATCH_ID, matchId)
            .putString(KEY_OWNER_KEY, ownerKey)
            .build()
        val request = OneTimeWorkRequestBuilder<SmsNotificationDeliveryWorker>()
            .setInputData(input)
            .setInitialDelay(initialDelayMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG_NOTIFICATIONS)
            .addTag(SmsIdentity.ownerTag(ownerKey))
            .build()
        val policy = if (replaceExisting) {
            ExistingWorkPolicy.REPLACE
        } else {
            ExistingWorkPolicy.APPEND_OR_REPLACE
        }
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                "sms-notification-${SmsIdentity.ownerTag(ownerKey)}-$matchId",
                policy,
                request,
            )
    }

    /** Periodic local maintenance: recovery plus raw-body retention purge. */
    fun enqueuePeriodicRecovery(context: Context, ownerKey: String) {
        val input = Data.Builder().putString(KEY_OWNER_KEY, ownerKey).build()
        val request = PeriodicWorkRequestBuilder<SmsRecoveryWorker>(7, TimeUnit.DAYS)
            .setInputData(input).addTag(TAG_RECOVERY).addTag(SmsIdentity.ownerTag(ownerKey)).build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            "sms-periodic-recovery-${SmsIdentity.ownerTag(ownerKey)}", ExistingPeriodicWorkPolicy.KEEP, request,
        )
    }

    /** Enqueues the recovery coordinator to run once for [ownerKey]. */
    fun enqueueRecovery(context: Context, ownerKey: String) {
        val input = Data.Builder()
            .putString(KEY_OWNER_KEY, ownerKey)
            .build()
        val request = OneTimeWorkRequestBuilder<SmsRecoveryWorker>()
            .setInputData(input)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .addTag(TAG_RECOVERY)
            .addTag(SmsIdentity.ownerTag(ownerKey))
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                "sms-recovery-${SmsIdentity.ownerTag(ownerKey)}",
                ExistingWorkPolicy.KEEP,
                request,
            )
    }

    /** Cancel only the queued/in-flight SMS work bound to [ownerKey]. */
    fun cancelOwnerWork(context: Context, ownerKey: String) {
        WorkManager.getInstance(context.applicationContext)
            .cancelAllWorkByTag(SmsIdentity.ownerTag(ownerKey))
    }
}


/** Explicit opt-in state, scoped by the same owner key used by Room/work. */
object SmsMonitoringPreferences {
    private const val PREFS = "sms_monitoring"
    fun isEnabled(context: Context, ownerKey: String): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("enabled:$ownerKey", false)
    fun setEnabled(context: Context, ownerKey: String, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("enabled:$ownerKey", enabled).apply()
    }
}
