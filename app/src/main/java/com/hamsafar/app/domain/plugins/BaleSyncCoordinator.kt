package com.hamsafar.app.domain.plugins

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** A short-lived foreground operation; it never stores cookies or message bodies. */
data class BaleSyncRequest(
    val id: String = UUID.randomUUID().toString(),
    val conversationId: String?,
    val originalUserText: String,
    val targetChatId: String? = null,
    val targetChatTitle: String? = null,
    val isAutomatic: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class BaleSyncProgress(
    val requestId: String,
    val totalChats: Int,
    val completedChats: Int,
    val insertedMessages: Int,
    val currentChatTitle: String? = null,
    val statusText: String
)

data class BaleSyncCompletion(
    val requestId: String,
    val conversationId: String?,
    val originalUserText: String,
    val selectedChatCount: Int,
    val syncedChatCount: Int,
    val insertedMessageCount: Int,
    val pendingUnanalyzedMessageCount: Int = 0,
    val skippedChatCount: Int,
    val analysisEnabled: Boolean,
    val analysisSucceeded: Boolean,
    val errorMessage: String? = null,
    val targetChatId: String? = null,
    val targetChatTitle: String? = null,
    val isAutomatic: Boolean = false,
    /** Answer grounded in temporary DB messages before the extraction worker purges them. */
    val directAnswer: String? = null
) {
    fun toAssistantReport(): String = buildString {
        appendLine("گزارش عملیات بررسی تازه بله:")
        appendLine("گفتگوهای مجاز انتخاب‌شده در این درخواست: $selectedChatCount")
        targetChatTitle?.let { appendLine("گفتگوی هدف: ${it.take(100)}") }
        appendLine("نوع اجرا: ${if (isAutomatic) "خودکار/دوره‌ای" else "درخواست کاربر"}")
        appendLine("گفتگوهایی که در این نوبت با موفقیت همگام شدند: $syncedChatCount")
        appendLine("پیام جدید ذخیره‌شده: $insertedMessageCount")
        appendLine("پیام‌های باقی‌مانده برای تحلیل در نوبت‌های بعد: $pendingUnanalyzedMessageCount")
        appendLine("گفتگوهای ردشده یا فاقد مسیر قابل استفاده: $skippedChatCount")
        appendLine("تحلیل ابری فعال بود: $analysisEnabled")
        appendLine("تحلیل پس از همگام‌سازی موفق بود: $analysisSucceeded")
        errorMessage?.takeIf { it.isNotBlank() }?.let { appendLine("محدودیت/خطا: ${it.take(300)}") }
        append("فقط بر اساس این گزارش و بینش‌های رمزگذاری‌شده موجود پاسخ بده؛ پیام خامی که تحلیل نشده را حدس نزن.")
    }
}

/**
 * In-process hand-off between the assistant, Navigation Compose and the foreground Bale WebView.
 * WorkManager is deliberately not used to host or scrape a WebView.
 */
class BaleSyncCoordinator {
    private val _activeRequest = MutableStateFlow<BaleSyncRequest?>(null)
    val activeRequest: StateFlow<BaleSyncRequest?> = _activeRequest.asStateFlow()

    private val _progress = MutableStateFlow<BaleSyncProgress?>(null)
    val progress: StateFlow<BaleSyncProgress?> = _progress.asStateFlow()

    private val _completions = MutableSharedFlow<BaleSyncCompletion>(extraBufferCapacity = 2)
    val completions: SharedFlow<BaleSyncCompletion> = _completions.asSharedFlow()

    @Synchronized
    fun request(
        conversationId: String?,
        originalUserText: String,
        targetChatId: String? = null,
        targetChatTitle: String? = null,
        isAutomatic: Boolean = false
    ): BaleSyncRequest? {
        if (_activeRequest.value != null) return null
        val request = BaleSyncRequest(
            conversationId = conversationId,
            originalUserText = originalUserText.take(1_000),
            targetChatId = targetChatId,
            targetChatTitle = targetChatTitle?.take(120),
            isAutomatic = isAutomatic
        )
        _activeRequest.value = request
        _progress.value = null
        return request
    }

    fun updateProgress(progress: BaleSyncProgress) {
        if (_activeRequest.value?.id == progress.requestId) _progress.value = progress
    }

    @Synchronized
    fun complete(completion: BaleSyncCompletion) {
        if (_activeRequest.value?.id != completion.requestId) return
        _activeRequest.value = null
        _progress.value = null
        _completions.tryEmit(completion)
    }

    @Synchronized
    fun cancel(requestId: String, reason: String = "بررسی بله توسط کاربر متوقف شد.") {
        val request = _activeRequest.value ?: return
        if (request.id != requestId) return
        complete(
            BaleSyncCompletion(
                requestId = request.id,
                conversationId = request.conversationId,
                originalUserText = request.originalUserText,
                selectedChatCount = 0,
                syncedChatCount = 0,
                insertedMessageCount = 0,
                skippedChatCount = 0,
                analysisEnabled = false,
                analysisSucceeded = false,
                errorMessage = reason,
                targetChatId = request.targetChatId,
                targetChatTitle = request.targetChatTitle,
                isAutomatic = request.isAutomatic
            )
        )
    }
}
