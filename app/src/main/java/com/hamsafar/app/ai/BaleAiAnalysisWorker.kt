package com.hamsafar.app.ai

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.hamsafar.app.HamsafarApplication
import com.hamsafar.app.data.ai.AiProviderConfig
import com.hamsafar.app.data.ai.AiProviderException
import com.hamsafar.app.engine.ai.BaleAnalysisFormatException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import java.util.UUID

class BaleAiAnalysisWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val config = AiProviderConfig.current
        if (!config.canAnalyzeBaleMessages) return Result.success()
        val container = (applicationContext as HamsafarApplication).container
        var processedMessages = 0
        var storedInsights = 0
        return processMutex.withLock {
            try {
                container.baleSyncRepository.purgeExpiredInsights()
                val allSelectedChats = container.baleSyncRepository.observeChats().first()
                    .filter { it.isSelected }
                val requestedChatId = inputData.getString(KEY_TARGET_CHAT_ID)
                val activeTargetChatId = container.baleSyncCoordinator.activeRequest.value?.targetChatId
                val selectedChats = if (!requestedChatId.isNullOrBlank()) {
                    // A direct user question takes priority over the general background queue.
                    allSelectedChats.filter { it.id == requestedChatId }.take(1)
                } else {
                    // Never purge a targeted chat while the foreground query still needs its raw rows.
                    // Skip empty queues, then rotate chats with pending work by their successful
                    // analysis cursor so quiet chats cannot starve active ones.
                    allSelectedChats
                        .filterNot { it.id == activeTargetChatId }
                        .map { chat -> chat to container.baleSyncRepository.countUnanalyzedMessages(chat.id) }
                        .filter { (_, pendingCount) -> pendingCount > 0 }
                        .sortedWith(compareByDescending<Pair<com.hamsafar.app.domain.plugins.BaleChatSummary, Int>> { it.second }
                            .thenBy { it.first.lastAnalyzedAtMillis ?: 0L }
                            .thenBy { it.first.lastSuccessfulSyncAtMillis ?: 0L })
                        .take(MAX_CHATS_PER_RUN)
                        .map { it.first }
                }
                for (chat in selectedChats) {
                    if (isStopped) return@withLock Result.retry()
                    val messages = container.baleSyncRepository.loadUnanalyzedMessages(chat.id, BATCH_SIZE)
                    if (messages.isEmpty()) continue
                    val batch = container.baleMessageAnalyzer.analyze(messages)
                    require(batch.chatId == chat.id) { "تحلیلگر شناسه گفتگوی دیگری برگرداند." }
                    // A targeted foreground query may have started while this API request was in
                    // flight. Leave its source rows untouched so the direct answer can read Room.
                    if (requestedChatId.isNullOrBlank() &&
                        container.baleSyncCoordinator.activeRequest.value?.targetChatId == chat.id
                    ) continue
                    processedMessages += container.baleSyncRepository.applyAnalysisBatch(batch)
                    storedInsights += batch.insights.size
                }
                val pendingScope = if (!requestedChatId.isNullOrBlank()) {
                    allSelectedChats.filter { it.id == requestedChatId }
                } else allSelectedChats
                val pendingMessages = pendingScope.sumOf { chat ->
                    container.baleSyncRepository.countUnanalyzedMessages(chat.id)
                }
                container.telemetryTracker.diagnostic(
                    "bale", "analysis", "BALE_ANALYSIS_BATCH_SUCCEEDED", "info", processedMessages.toLong()
                )
                Result.success(
                    androidx.work.workDataOf(
                        "processed_messages" to processedMessages,
                        "stored_insights" to storedInsights,
                        "pending_messages" to pendingMessages
                    )
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: AiProviderException) {
                container.telemetryTracker.diagnostic(
                    "bale", "analysis", "BALE_ANALYSIS_PROVIDER_FAILURE", if (error.retryable) "warning" else "error"
                )
                if (error.retryable) Result.retry() else Result.failure()
            } catch (_: BaleAnalysisFormatException) {
                // Do not repeatedly spend tokens on a malformed model response. Raw messages remain queued.
                container.telemetryTracker.diagnostic("bale", "analysis", "BALE_ANALYSIS_INVALID_OUTPUT", "error")
                Result.failure()
            } catch (_: Exception) {
                // A failed analysis never reaches applyAnalysisBatch; raw messages remain.
                container.telemetryTracker.diagnostic("bale", "analysis", "BALE_ANALYSIS_RUNTIME_FAILURE", "warning")
                Result.retry()
            }
        }
    }

    companion object {
        private val processMutex = Mutex()
        const val UNIQUE_PERIODIC_NAME = "hamsafar_bale_ai_analysis_30m"
        const val UNIQUE_NOW_NAME = "hamsafar_bale_ai_analysis_now"
        const val KEY_TARGET_CHAT_ID = "target_bale_chat_id"
        private const val BATCH_SIZE = 40
        private const val MAX_CHATS_PER_RUN = 15
    }
}

object BaleAiAnalysisScheduler {
    fun schedule(context: Context) {
        if (!AiProviderConfig.current.canAnalyzeBaleMessages) return
        val manager = WorkManager.getInstance(context.applicationContext)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val periodic = PeriodicWorkRequestBuilder<BaleAiAnalysisWorker>(30, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        manager.enqueueUniquePeriodicWork(
            BaleAiAnalysisWorker.UNIQUE_PERIODIC_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            periodic
        )
        val initial = OneTimeWorkRequestBuilder<BaleAiAnalysisWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        manager.enqueueUniqueWork(
            BaleAiAnalysisWorker.UNIQUE_NOW_NAME,
            ExistingWorkPolicy.KEEP,
            initial
        )
    }

    fun scheduleNow(context: Context, targetChatId: String? = null): UUID? {
        if (!AiProviderConfig.current.canAnalyzeBaleMessages) return null
        val request = OneTimeWorkRequestBuilder<BaleAiAnalysisWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(
                if (targetChatId.isNullOrBlank()) androidx.work.workDataOf()
                else androidx.work.workDataOf(BaleAiAnalysisWorker.KEY_TARGET_CHAT_ID to targetChatId)
            )
            .build()
        // Queue a follow-up instead of cancelling an in-flight batch when another chat syncs.
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            BaleAiAnalysisWorker.UNIQUE_NOW_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
        return request.id
    }
}
