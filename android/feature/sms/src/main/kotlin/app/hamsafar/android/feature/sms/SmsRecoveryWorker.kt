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
        val inputOwner = inputData.getString(SmsScheduler.KEY_OWNER_KEY)
        val currentOwner = dependencies.currentOwnerKey()
        if (inputOwner != null && inputOwner != currentOwner) return Result.success()
        val ownerKey = inputOwner ?: currentOwner
        return try {
            if (dependencies.currentOwnerKey() != ownerKey) return Result.success()
            SmsRuleSync(dependencies, applicationContext).pullAndApply()
            val coordinator = SmsRecoveryCoordinator(dependencies, applicationContext, ownerKey)
            coordinator.recover()
            Result.success()
        } catch (e: Exception) {
            Log.e("SmsRecoveryWorker", "SMS recovery failed", e)
            if (dependencies.currentOwnerKey() == ownerKey) Result.retry() else Result.success()
        }
    }
}
