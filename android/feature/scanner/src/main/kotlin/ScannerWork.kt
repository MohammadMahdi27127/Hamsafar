package app.hamsafar.android.feature.scanner

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import app.hamsafar.android.core.common.HamsafarClock
import app.hamsafar.android.core.network.HamsafarApiTransport
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

/**
 * WorkManager integration for Scanner (Phase 7 completion, B.7/B.8).
 *
 * - One unique scan job per session ([ScannerScheduler.enqueueScan]);
 *   retries/resumes reuse the same persisted session id, and the
 *   repository's deterministic ids + replace-for-session store make
 *   re-execution idempotent (no duplicate findings or uploads).
 * - A separate unique sync-flush job drains the durable outbox.
 * - Cancellation is cooperative: the worker's `isStopped` feeds the
 *   repository's `isCancelled` predicate, checked between job steps.
 * - Retry uses exponential backoff; no exact execution time is ever
 *   promised. All heavy work runs in the worker (background), never
 *   on the main thread.
 *
 * The composition root (deferred DI scaffolding, B-08) registers
 * [ScannerWorkerFactory] via `Configuration.Provider`; workers never
 * construct their own dependencies.
 */
class ScannerDependencies(
    val collectorsFactory: (Context) -> ScannerCollectors,
    val storeFactory: (ownerKey: String) -> ScannerLocalStore,
    val transport: HamsafarApiTransport?,
    val deviceIdProvider: () -> String?,
    val clockIso: () -> String,
    val clock: HamsafarClock,
) {
    fun repository(store: ScannerLocalStore, collectors: ScannerCollectors): ScannerRepository =
        ScannerRepository(
            store = store,
            collectors = collectors,
            deviceIdProvider = deviceIdProvider,
            transport = transport,
            clockIso = clockIso,
            clockEpochMs = { clock.nowEpochMs() },
        )
}

class ScannerWorkerFactory(
    private val dependencies: ScannerDependencies,
) : WorkerFactory() {
    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): androidx.work.ListenableWorker? = when (workerClassName) {
        ScannerScanWorker::class.java.name ->
            ScannerScanWorker(appContext, workerParameters, dependencies)
        ScannerSyncWorker::class.java.name ->
            ScannerSyncWorker(appContext, workerParameters, dependencies)
        else -> null
    }
}

class ScannerScanWorker(
    appContext: Context,
    params: WorkerParameters,
    private val dependencies: ScannerDependencies,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ownerKey = inputData.getString(ScannerScheduler.KEY_OWNER_KEY) ?: return Result.failure()
        val sessionId = inputData.getString(ScannerScheduler.KEY_SESSION_ID) ?: return Result.failure()
        val reportType = ScanReportType.entries.firstOrNull {
            it.wire == inputData.getString(ScannerScheduler.KEY_REPORT_TYPE)
        } ?: return Result.failure()

        val store = dependencies.storeFactory(ownerKey)
        val collectors = dependencies.collectorsFactory(applicationContext)
        val repository = dependencies.repository(store, collectors)
        val session = try {
            repository.runScan(
                reportType = reportType,
                sessionId = sessionId,
                onProgress = { progress ->
                    setProgressAsync(
                        Data.Builder().putInt(ScannerScheduler.KEY_PROGRESS_PERCENT, progress).build()
                    )
                },
                isCancelled = { isStopped },
            )
        } catch (e: CancellationException) {
            // Stopped mid-step: the persisted RUNNING session is left
            // for recovery (interruptedSessions -> re-enqueue). Never
            // swallow coroutine cancellation.
            throw e
        } catch (e: Exception) {
            // Unexpected failure outside per-step collector handling:
            // retry bounded by backoff policy, never crash the worker
            // silently into an inconsistent state.
            return if (runAttemptCount < MAX_SCAN_ATTEMPTS) Result.retry() else Result.failure()
        }
        return when {
            session.status == ScanStatus.FAILED && runAttemptCount < MAX_SCAN_ATTEMPTS ->
                Result.retry()
            else -> {
                ScannerScheduler.enqueueSyncFlush(applicationContext, ownerKey)
                Result.success()
            }
        }
    }
}

class ScannerSyncWorker(
    appContext: Context,
    params: WorkerParameters,
    private val dependencies: ScannerDependencies,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (dependencies.transport == null) return Result.success()
        val ownerKey = inputData.getString(ScannerScheduler.KEY_OWNER_KEY) ?: return Result.failure()
        val store = dependencies.storeFactory(ownerKey)
        val collectors = dependencies.collectorsFactory(applicationContext)
        val repository = dependencies.repository(store, collectors)
        try {
            repository.flushSync()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Outbox entries remain persisted; retry within the bound.
            return if (runAttemptCount >= MAX_SYNC_ATTEMPTS) Result.success() else Result.retry()
        }
        val remaining = store.pendingSyncs()
        return if (remaining.isEmpty() || runAttemptCount >= MAX_SYNC_ATTEMPTS) {
            Result.success()
        } else {
            Result.retry()
        }
    }
}

object ScannerScheduler {
    const val KEY_OWNER_KEY = "ownerKey"
    const val KEY_SESSION_ID = "sessionId"
    const val KEY_REPORT_TYPE = "reportType"
    const val KEY_PROGRESS_PERCENT = "progressPercent"

    fun enqueueScan(
        context: Context,
        ownerKey: String,
        sessionId: String,
        reportType: ScanReportType,
    ) {
        val input = Data.Builder()
            .putString(KEY_OWNER_KEY, ownerKey)
            .putString(KEY_SESSION_ID, sessionId)
            .putString(KEY_REPORT_TYPE, reportType.wire)
            .build()
        val request = OneTimeWorkRequestBuilder<ScannerScanWorker>()
            .setInputData(input)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork("scanner-scan-$sessionId", ExistingWorkPolicy.KEEP, request)
    }

    fun enqueueSyncFlush(context: Context, ownerKey: String) {
        val input = Data.Builder().putString(KEY_OWNER_KEY, ownerKey).build()
        val request = OneTimeWorkRequestBuilder<ScannerSyncWorker>()
            .setInputData(input)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork("scanner-sync-flush", ExistingWorkPolicy.KEEP, request)
    }
}

private const val MAX_SCAN_ATTEMPTS = 3
private const val MAX_SYNC_ATTEMPTS = 5
