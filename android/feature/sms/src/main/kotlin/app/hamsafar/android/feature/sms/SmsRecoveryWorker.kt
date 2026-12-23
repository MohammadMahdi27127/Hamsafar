package app.hamsafar.android.feature.sms

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * Background worker that triggers the [SmsRecoveryCoordinator] to find and
 * re-enqueue stalled SMS processing records.
 */
class SmsRecoveryWorker(
    appContext: Context,
    params: WorkerParameters,
    private val dependencies: SmsDependencies,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val coordinator = SmsRecoveryCoordinator(dependencies, applicationContext)
            coordinator.recover()
            Result.success()
        } catch (e: Exception) {
            Log.e("SmsRecoveryWorker", "SMS recovery failed", e)
            Result.retry()
        }
    }
}
