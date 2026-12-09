package com.hamsafar.app.domain.usecase

import com.hamsafar.app.domain.engine.AssistantEngine
import com.hamsafar.app.domain.engine.GenerationEvent
import com.hamsafar.app.domain.model.AssistantAppSnapshot
import com.hamsafar.app.domain.model.AssistantBaleInsight
import com.hamsafar.app.domain.model.AssistantInput
import com.hamsafar.app.domain.model.AssistantMode
import com.hamsafar.app.domain.model.AssistantResult
import com.hamsafar.app.domain.model.AssistantTaskSnapshot
import com.hamsafar.app.domain.model.ConversationContextMessage
import com.hamsafar.app.domain.plugins.BaleSyncRepository
import com.hamsafar.app.domain.plugins.BaleChatQueryMatcher
import com.hamsafar.app.domain.plugins.PluginConnectionRepository
import com.hamsafar.app.domain.plugins.PluginConnectionStatus
import com.hamsafar.app.domain.plugins.PluginSessionPolicy
import com.hamsafar.app.domain.repository.CalendarSession
import com.hamsafar.app.domain.repository.ConversationRepository
import com.hamsafar.app.domain.repository.ConversationSummaryRepository
import com.hamsafar.app.domain.repository.TaskRepository
import com.hamsafar.app.domain.repository.UserMemoryRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow

/**
 * Builds bounded, app-aware context before invoking the configured assistant engine.
 * Raw Bale message bodies are never copied into the main chat prompt; only compact insights
 * from explicitly selected chats are included for message-related requests.
 */
class ProcessAssistantMessage(
    private val engine: AssistantEngine,
    private val conversations: ConversationRepository,
    private val userMemory: UserMemoryRepository,
    private val conversationSummaries: ConversationSummaryRepository? = null,
    private val baleSyncRepository: BaleSyncRepository? = null,
    private val pluginConnectionRepository: PluginConnectionRepository? = null,
    private val taskRepository: TaskRepository? = null,
    private val calendarSession: CalendarSession? = null,
    private val aiProviderConfigured: Boolean = false,
    private val baleCloudAnalysisEnabled: Boolean = false
) {
    suspend operator fun invoke(input: AssistantInput): AssistantResult = process(input, null)

    /** Prepares the same bounded app context, then forwards actual provider tokens when available. */
    fun generate(input: AssistantInput): Flow<GenerationEvent> = flow {
        var receivedToken = false
        val result = process(input) { token ->
            receivedToken = true
            emit(GenerationEvent.Token(token))
        }
        // Early policy replies (for example, an unselected Bale chat) do not call the engine.
        if (!receivedToken) result.responseText.chunked(5).forEach { emit(GenerationEvent.Token(it)) }
        emit(GenerationEvent.Done(result))
    }

    private suspend fun process(
        input: AssistantInput,
        onToken: (suspend (String) -> Unit)?
    ): AssistantResult {
        val recentContext = input.conversationId
            ?.takeIf { it.isNotBlank() }
            ?.let { id ->
                val stored = conversations.observeRecentMessages(id, MAX_CONTEXT_MESSAGES + 1).first()
                val activeMessages = stored.filterNot { it.isDeleted }
                val currentMessageIndex = activeMessages.indexOfLast { message ->
                    message.role.name == "USER" && message.text == input.text
                }
                val priorMessages = if (currentMessageIndex >= 0) {
                    activeMessages.filterIndexed { index, _ -> index != currentMessageIndex }
                } else activeMessages
                priorMessages.takeLast(MAX_CONTEXT_MESSAGES).map { message ->
                    ConversationContextMessage(
                        role = message.role,
                        text = message.text.take(MAX_CONTEXT_MESSAGE_CHARS)
                    )
                }
            }
            .orEmpty()

        val attachedSummaries = input.conversationId
            ?.takeIf { it.isNotBlank() }
            ?.let { conversationId ->
                conversationSummaries?.getAttachedSummaries(conversationId)
                    .orEmpty()
                    .takeLast(MAX_ATTACHED_SUMMARIES)
                    .map { summary ->
                        summary.copy(summaryText = summary.summaryText.take(MAX_ATTACHED_SUMMARY_CHARS))
                    }
            }
            .orEmpty()

        val enabledPreferences = userMemory.observePreferences().first()
            .asSequence()
            .filter { it.isEnabled }
            .take(MAX_USER_PREFERENCES)
            .toList()

        val enabledFacts = userMemory.observeFacts().first()
            .asSequence()
            .filter { it.isEnabled }
            .take(MAX_USER_MEMORY_FACTS)
            .toList()

        val selectedBaleChatCount = runCatching {
            baleSyncRepository?.observeSelectedChatCount()?.first() ?: 0
        }.getOrDefault(0)
        val liveSyncRequested = isBaleLiveSyncRequest(input.text, selectedBaleChatCount)
        val baleInformationRequested = isBaleInformationRequest(input.text) || input.baleSyncReport != null
        // Chat titles are decrypted only for explicit Bale/message operations. A title is used
        // only to resolve a one-time user mention; the persistent route always uses the hashed ID.
        val discoveredBaleChats = if (baleInformationRequested || liveSyncRequested) {
            runCatching { baleSyncRepository?.observeChats()?.first().orEmpty() }.getOrDefault(emptyList())
        } else emptyList()

        if (input.baleSyncReport == null && BaleChatQueryMatcher.isTargetedMessageQuestion(input.text)) {
            val mentionedChat = BaleChatQueryMatcher.findMentionedChat(input.text, discoveredBaleChats)
            if (mentionedChat == null) {
                return AssistantResult(
                    responseText = "گفتگوی موردنظر را در فهرست گفتگوهای شناسایی‌شده هم‌سفر پیدا نکردم. وارد افزونه بله شو، به فهرست همه گفتگوها برو و تیک همان گفتگو را خودت فعال کن؛ بازکردن گفتگو به‌تنهایی مجوز نمی‌دهد."
                )
            }
            if (!mentionedChat.isSelected) {
                return AssistantResult(
                    responseText = "گفتگوی «${mentionedChat.title.take(100)}» شناسایی شده، اما هنوز اجازه بررسی آن را نداده‌ای. ابتدا آن را در فهرست گفتگوهای بله به‌صورت دستی انتخاب کن."
                )
            }
            if (!mentionedChat.hasStoredRoute) {
                return AssistantResult(
                    responseText = "مجوز گفتگوی «${mentionedChat.title.take(100)}» ثبت شده، اما مسیر امن آن از WebView ذخیره نشده است. در افزونه بله همان گفتگو را یک‌بار باز کن تا مسیر معتبرش ثبت شود؛ سپس دوباره درخواست بده."
                )
            }
            return AssistantResult(
                responseText = "درخواست بررسی مستقیم «${mentionedChat.title.take(100)}» دریافت شد. فقط همین گفتگوی مجاز را تازه‌سازی می‌کنم، پیام‌های موقت آن را از Room می‌خوانم و سپس بر اساس همان پیام‌ها پاسخ می‌دهم.",
                requestedBaleSync = true,
                requestedBaleChatId = mentionedChat.id,
                requestedBaleChatTitle = mentionedChat.title
            )
        }

        if (input.baleSyncReport == null && liveSyncRequested) {
            return AssistantResult(
                responseText = "درخواست بررسی تازه بله دریافت شد. WebView رسمی بله را در پیش‌زمینه باز می‌کنم و فقط گفتگوهای مجاز را تازه‌سازی می‌کنم. سپس پیام‌های ذخیره‌شده در صف محلی تحلیل می‌شوند.",
                requestedBaleSync = true
            )
        }

        val baleContextRequested = baleInformationRequested
        val selectedBaleChats = if (baleContextRequested) {
            discoveredBaleChats.asSequence()
                .filter { it.isSelected }
                .filter { input.baleTargetChatId == null || it.id == input.baleTargetChatId }
                .take(MAX_SELECTED_BALE_CHATS)
                .toList()
        } else emptyList()

        val baleInsights = if (baleContextRequested && selectedBaleChats.isNotEmpty()) {
            runCatching { baleSyncRepository?.purgeExpiredInsights() }
            runCatching {
                baleSyncRepository?.searchSelectedInsights(
                    query = if (input.baleSyncReport != null) "" else input.text,
                    targetChatId = input.baleTargetChatId,
                    limit = MAX_BALE_INSIGHTS_TOTAL
                ).orEmpty().map { insight ->
                    AssistantBaleInsight(
                        chatTitle = insight.chatTitle.take(100),
                        type = insight.type.name,
                        payloadJson = insight.payloadJson.take(MAX_BALE_INSIGHT_CHARS),
                        createdAtMillis = insight.createdAtMillis
                    )
                }
            }.getOrDefault(emptyList())
        } else emptyList()

        val selectedInsightCount = runCatching {
            baleSyncRepository?.observeSelectedActionableInsightCount()?.first() ?: 0
        }.getOrDefault(baleInsights.size)

        val now = input.currentTimeMillis
        val baleConnectionRecord = runCatching {
            pluginConnectionRepository?.get(BALE_PLUGIN_ID)
        }.getOrNull()
        val baleConnectionState = when {
            baleConnectionRecord == null -> "قطع؛ وضعیت اتصال محلی ثبت نشده است"
            PluginSessionPolicy.isExpired(baleConnectionRecord.lastActivityAtMillis, now) ->
                "منقضی؛ نشست محلی بیش از مهلت مجاز بدون استفاده مانده است"
            baleConnectionRecord.status == PluginConnectionStatus.USER_ACKNOWLEDGED ->
                "رابط کاربری واردشده بله در WebView مشاهده شده؛ این بررسی به‌تنهایی اثبات احراز هویت سمت سرور نیست"
            baleConnectionRecord.status == PluginConnectionStatus.LOGIN_PENDING ->
                "ورود در انتظار تأیید کاربر"
            else -> "قطع"
        }

        val taskContextRequested = input.assistantMode == AssistantMode.PLANNER || isTaskInformationRequest(input.text)
        val pendingTaskCount = runCatching {
            taskRepository?.observePendingTaskCount()?.first() ?: 0
        }.getOrDefault(0)
        val taskItems = if (taskContextRequested) {
            runCatching {
                taskRepository?.observeTasks()?.first()
                    ?.sortedWith(compareBy<com.hamsafar.app.domain.model.Task> { it.isDone }
                        .thenBy { it.dueAtMillis ?: Long.MAX_VALUE })
                    ?.take(MAX_TASK_CONTEXT_ITEMS)
                    .orEmpty()
                    .map { task ->
                        AssistantTaskSnapshot(
                            title = task.title.take(180),
                            dueAtMillis = task.dueAtMillis,
                            reminderAtMillis = task.reminderAtMillis,
                            isDone = task.isDone
                        )
                    }
            }.getOrDefault(emptyList())
        } else emptyList()

        val appSnapshot = AssistantAppSnapshot(
            aiMode = if (aiProviderConfigured) {
                "مدل زبانی ابری آروان در این ساخت آزمایشی پیکربندی شده است"
            } else {
                "مدل زبانی ابری پیکربندی نشده؛ پاسخ‌گوی محلی ساده فعال است"
            },
            baleConnectionState = baleConnectionState,
            selectedBaleChatCount = selectedBaleChatCount,
            analyzedBaleInsightCount = selectedInsightCount.coerceAtLeast(0),
            baleCloudAnalysisEnabled = baleCloudAnalysisEnabled,
            pendingTaskCount = pendingTaskCount.coerceAtLeast(0),
            taskItems = taskItems,
            googleCalendarConnected = calendarSession?.accessToken?.value != null
        )

        val preparedInput = input.copy(
            context = (input.context + recentContext).takeLast(MAX_CONTEXT_MESSAGES),
            userPreferences = enabledPreferences,
            userMemoryFacts = enabledFacts,
            attachedConversationSummaries = attachedSummaries,
            baleContextRequested = baleContextRequested,
            selectedBaleChatCount = selectedBaleChatCount,
            baleInsights = baleInsights,
            baleTargetChatId = input.baleTargetChatId,
            appSnapshot = appSnapshot
        )
        if (onToken == null) return engine.process(preparedInput)

        var finalResult: AssistantResult? = null
        engine.stream(preparedInput).collect { event ->
            when (event) {
                is GenerationEvent.Token -> onToken(event.value)
                is GenerationEvent.Done -> finalResult = event.result
                is GenerationEvent.Error -> throw event.cause
            }
        }
        return finalResult ?: AssistantResult("")
    }

    private fun normalize(text: String): String = text.lowercase()
        .replace('ي', 'ی')
        .replace('ك', 'ک')
        .replace('‌', ' ')

    private fun isBaleInformationRequest(text: String): Boolean {
        val normalized = normalize(text)
        val hasMessengerReference = listOf(
            "بله", "پیام", "پیام رسان", "پیام‌رسان", "چت", "گفتگو", "مکالمه", "کانال", "گروه", "تعهد", "درخواست", "یادآوری"
        ).any(normalized::contains)
        val hasReadOrAnalyzeIntent = listOf(
            "خلاصه", "بررسی", "ببین", "بخوان", "چک", "تحلیل", "استخراج", "جدید", "امروز",
            "تعهد", "درخواست", "چه خبر", "چی دارم", "چی هست", "کدوم", "کدام",
            "نشون بده", "نشان بده", "نمایش بده", "لیست کن", "فهرست کن", "بگو",
            "چه پیام", "چه نوشته", "چی نوشته", "چی گفته", "چه گفته", "پیام آمده", "پیام جدید",
            "آخرین پیام", "چی اومده", "چه اومده", "پیام اومده", "جستجو", "جست وجو", "بگرد", "پیدا کن"
        ).any(normalized::contains)
        return hasMessengerReference && hasReadOrAnalyzeIntent
    }

    /** Explicit live-refresh intent. Ordinary questions about already analyzed insights do not open WebView. */
    private fun isBaleLiveSyncRequest(text: String, selectedChatCount: Int): Boolean {
        val normalized = normalize(text)
        val explicitRefreshIntent = listOf(
            "چک کن", "بررسی کن", "برو ببین", "برو و ببین", "برو تو", "برو داخل", "برو بله", "برو سراغ بله",
            "به روز کن", "به‌روز کن", "همگام سازی", "همگام‌سازی", "همگام کن", "تازه سازی", "تازه‌سازی",
            "الان بررسی", "الان چک", "بازبینی کن", "جستجو کن", "جست وجو کن", "بگرد", "پیدا کن"
        ).any(normalized::contains)
        val namesBale = normalized.contains("بله") || normalized.contains("پیام رسان بله") || normalized.contains("پیام‌رسان بله")
        val namesMessagesWithSelectedBale = selectedChatCount > 0 &&
            listOf("پیام", "گفتگو", "چت", "مکالمه").any(normalized::contains)
        return explicitRefreshIntent && (namesBale || namesMessagesWithSelectedBale)
    }

    private fun isTaskInformationRequest(text: String): Boolean {
        val normalized = normalize(text)
        return listOf(
            "برنامه‌های من", "برنامه های من", "برنامه من", "برنامه‌هام", "کارهای من", "وظایف من", "تسک های من", "تسک‌های من", "لیست کار", "فهرست کار",
            "چه کارهایی دارم", "کارهای امروز", "کارهای عقب افتاده", "یادآوری های من", "یادآوری‌های من",
            "برنامه امروز", "برنامه فردا", "برنامه روز", "کار پیش رو", "وظیفه", "تسک", "یادآوری", "موعد"
        ).any(normalized::contains)
    }

    private companion object {
        const val BALE_PLUGIN_ID = "bale"
        const val MAX_CONTEXT_MESSAGES = 12
        const val MAX_CONTEXT_MESSAGE_CHARS = 1_200
        const val MAX_USER_PREFERENCES = 12
        const val MAX_USER_MEMORY_FACTS = 12
        const val MAX_ATTACHED_SUMMARIES = 3
        const val MAX_ATTACHED_SUMMARY_CHARS = 2_500
        const val MAX_SELECTED_BALE_CHATS = 50
        const val MAX_BALE_INSIGHTS_TOTAL = 30
        const val MAX_BALE_INSIGHT_CHARS = 900
        const val MAX_TASK_CONTEXT_ITEMS = 20
    }
}
