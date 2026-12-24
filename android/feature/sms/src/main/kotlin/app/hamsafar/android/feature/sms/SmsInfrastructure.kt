package app.hamsafar.android.feature.sms

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import app.hamsafar.android.core.database.HamsafarDatabase
import java.util.concurrent.TimeUnit

/**
 * Dependencies the SMS feature needs from the composition root (:app), injected
 * explicitly — the feature never constructs its own database, transport or
 * notification stack.
 *
 * [ownerKey] is the same local-account isolation key the rest of the app uses;
 * all SMS records are scoped to it. Nothing here has any remote endpoint.
 */
class SmsDependencies(
    val database: HamsafarDatabase,
    val ownerKey: String,
    val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    /** A store bound to this feature's owner key. */
    fun store(): SmsLocalStore = SmsRoomStore(database, ownerKey)

    /** A notifier for match notifications. */
    fun notifier(context: Context): SmsNotifier = SmsNotifier(context.applicationContext)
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

/** WorkManager factory for the SMS processing worker (registered in :app). */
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

/** Enqueues the durable, process-death-safe SMS processing job. */
object SmsScheduler {
    const val KEY_RECORD_ID = "smsRecordId"
    const val KEY_MATCH_ID = "smsMatchId"

    fun enqueueProcessing(context: Context, recordId: String) {
        val input = Data.Builder().putString(KEY_RECORD_ID, recordId).build()
        val request = OneTimeWorkRequestBuilder<SmsProcessingWorker>()
            .setInputData(input)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag("sms-processing")
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork("sms-processing-$recordId", ExistingWorkPolicy.KEEP, request)
    }

    /**
     * Schedules deferred/retried notification delivery for one match. Unique
     * work prevents duplicate notifications across retries and process death.
     */
    fun enqueueNotificationDelivery(
        context: Context,
        matchId: String,
        initialDelayMs: Long = 0L,
        replaceExisting: Boolean = true,
    ) {
        val input = Data.Builder().putString(KEY_MATCH_ID, matchId).build()
        val request = OneTimeWorkRequestBuilder<SmsNotificationDeliveryWorker>()
            .setInputData(input)
            .setInitialDelay(initialDelayMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag("sms-notifications")
            .build()
        val policy = if (replaceExisting) {
            ExistingWorkPolicy.REPLACE
        } else {
            ExistingWorkPolicy.APPEND_OR_REPLACE
        }
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork("sms-notification-$matchId", policy, request)
    }

    /**
     * Enqueues the recovery coordinator to run once.
     */
    fun enqueueRecovery(context: Context) {
        val request = OneTimeWorkRequestBuilder<SmsRecoveryWorker>()
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .addTag("sms-recovery")
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork("sms-recovery-coordinator", ExistingWorkPolicy.KEEP, request)
    }
}
