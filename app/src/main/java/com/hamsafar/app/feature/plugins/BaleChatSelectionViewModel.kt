package com.hamsafar.app.feature.plugins

import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hamsafar.app.data.telemetry.TelemetryTracker
import com.hamsafar.app.domain.plugins.BaleChatCandidate
import com.hamsafar.app.domain.plugins.BaleChatSummary
import com.hamsafar.app.domain.plugins.BaleChatTarget
import com.hamsafar.app.domain.plugins.BaleStoredMessage
import com.hamsafar.app.domain.plugins.BaleSyncRepository
import com.hamsafar.app.domain.plugins.BaleSyncIdentity
import com.hamsafar.app.domain.plugins.BaleSyncResult
import com.hamsafar.app.domain.plugins.BaleVisibleMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class BaleChatSelectionUiState(
    val chats: List<BaleChatSummary> = emptyList(),
    val storedMessages: List<BaleStoredMessage> = emptyList(),
    val loadedMessagesChatId: String? = null,
    val isLoadingMessages: Boolean = false,
    val isSyncing: Boolean = false,
    val message: String? = null
) {
    val selectedChats: List<BaleChatSummary> get() = chats.filter { it.isSelected }
}

class BaleChatSelectionViewModel(
    private val repository: BaleSyncRepository,
    private val telemetryTracker: TelemetryTracker,
    private val onNewMessagesSaved: () -> Unit = {}
) : ViewModel() {
    private val _uiState = MutableStateFlow(BaleChatSelectionUiState())
    val uiState: StateFlow<BaleChatSelectionUiState> = _uiState.asStateFlow()

    suspend fun loadSelectedChatTargets(): List<BaleChatTarget> = withContext(Dispatchers.IO) {
        repository.loadSelectedChatTargets()
    }

    init {
        viewModelScope.launch { runCatching { repository.purgeExpiredInsights() } }
        viewModelScope.launch {
            repository.observeChats()
                .catch {
                    telemetryTracker.diagnostic("bale", "database", "CHAT_LIST_OBSERVE_FAILED", "error")
                    _uiState.update { it.copy(message = "خواندن فهرست گفتگوهای مجاز ممکن نشد.") }
                }
                .collect { chats -> _uiState.update { it.copy(chats = chats) } }
        }
    }

    /** Decode and parse the WebView result off the main thread; no message text is logged. */
    fun saveDiscoveredChatsFromWebView(rawEvaluationResult: String?) {
        viewModelScope.launch {
            try {
                val candidates = withContext(Dispatchers.Default) {
                    val json = BaleDomReader.decodeEvaluationResult(rawEvaluationResult)
                        ?: error("پاسخ DOM خالی بود.")
                    BaleDomReader.parseCandidates(json)
                }
                repository.saveDiscoveredChats(candidates)
                _uiState.update { it.copy(message = "${candidates.size} مورد قابل شناسایی بررسی شد؛ موارد را در فهرست مجاز انتخاب کن.") }
                telemetryTracker.diagnostic("bale", "dom", "DOM_CHAT_DISCOVERY_COUNT", "info", candidates.size.toLong())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                telemetryTracker.diagnostic("bale", "dom", "CHAT_DISCOVERY_PARSE_FAILED", "warning")
                _uiState.update { it.copy(message = "فهرست قابل مشاهده گفتگوها قابل تشخیص نبود.") }
            }
        }
    }

    fun saveDiscoveredChats(candidates: List<BaleChatCandidate>) {
        viewModelScope.launch {
            try {
                repository.saveDiscoveredChats(candidates)
                _uiState.update { it.copy(message = "${candidates.size} مورد قابل شناسایی بررسی شد؛ موارد را در فهرست مجاز انتخاب کن.") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                telemetryTracker.diagnostic("bale", "database", "CHAT_DISCOVERY_SAVE_FAILED", "error")
                _uiState.update { it.copy(message = "ذخیره فهرست گفتگوهای قابل مشاهده انجام نشد.") }
            }
        }
    }

    /** Route observation discovers a chat but never grants permission; selection is always explicit. */
    fun discoverFromWebView(candidate: BaleChatCandidate, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            try {
                repository.saveDiscoveredChats(listOf(candidate))
                onResult(BaleSyncIdentity.chatId(candidate.sourceKey))
                _uiState.update { it.copy(message = "«${candidate.title.take(48)}» شناسایی شد؛ برای فعال‌سازی، تیک آن را در فهرست گفتگوها بزن.") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                telemetryTracker.diagnostic("bale", "database", "CHAT_DISCOVERY_SAVE_FAILED", "error")
                _uiState.update { it.copy(message = "ذخیره مشخصات این گفتگو انجام نشد.") }
                onResult(null)
            }
        }
    }

    fun setSelected(chatId: String, selected: Boolean) {
        viewModelScope.launch {
            try {
                repository.setChatSelected(chatId, selected)
                if (!selected && _uiState.value.loadedMessagesChatId == chatId) clearStoredMessages()
                _uiState.update { it.copy(message = if (selected) "مجوز گفتگو فعال شد." else "مجوز گفتگو لغو شد.") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                telemetryTracker.diagnostic("bale", "database", "CHAT_PERMISSION_UPDATE_FAILED", "error")
                _uiState.update { it.copy(message = "تغییر مجوز گفتگو انجام نشد.") }
            }
        }
    }

    fun deleteChat(chatId: String) {
        viewModelScope.launch {
            try {
                repository.deleteChat(chatId)
                if (_uiState.value.loadedMessagesChatId == chatId) clearStoredMessages()
                _uiState.update { it.copy(message = "گفتگو و پیام‌های ذخیره‌شده آن حذف شدند.") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                telemetryTracker.diagnostic("bale", "database", "CHAT_LOCAL_DELETE_FAILED", "error")
                _uiState.update { it.copy(message = "حذف اطلاعات محلی گفتگو انجام نشد.") }
            }
        }
    }

    fun syncVisibleMessages(chatId: String, messages: List<BaleVisibleMessage>, onComplete: (BaleSyncResult?) -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true, message = null) }
            try {
                val result = repository.syncVisibleMessages(chatId, messages)
                _uiState.update {
                    it.copy(
                        isSyncing = false,
                        message = "${result.insertedCount} پیام جدید ذخیره شد؛ ${result.ignoredCount} مورد تکراری یا خارج از بازه نادیده گرفته شد."
                    )
                }
                if (_uiState.value.loadedMessagesChatId == chatId) loadStoredMessages(chatId)
                if (result.insertedCount > 0) runCatching { onNewMessagesSaved() }
                telemetryTracker.diagnostic("bale", "sync", "VISIBLE_MESSAGES_INSERTED", "info", result.insertedCount.toLong())
                onComplete(result)
            } catch (cancelled: CancellationException) {
                _uiState.update { it.copy(isSyncing = false) }
                throw cancelled
            } catch (error: Exception) {
                _uiState.update { it.copy(isSyncing = false, message = "ذخیره پیام‌های قابل مشاهده انجام نشد.") }
                val domError = error as? BaleDomReadException
                val code = domError?.diagnosticCode ?: if (error.message?.contains("گفتگوی باز هنگام استخراج تغییر کرد") == true) {
                    "BALE_ROUTE_CHANGED_DURING_SYNC"
                } else {
                    "VISIBLE_MESSAGE_SYNC_FAILED"
                }
                telemetryTracker.diagnostic(
                    "bale",
                    if (domError != null || code == "BALE_ROUTE_CHANGED_DURING_SYNC") "dom" else "database",
                    code,
                    if (domError != null || code == "BALE_ROUTE_CHANGED_DURING_SYNC") "warning" else "error"
                )
                Log.w("HamsafarBale", "DOM_SYNC_FAILED code=$code")
                onComplete(null)
            }
        }
    }

    /** Parse the large evaluateJavascript result on Dispatchers.Default, then persist on IO. */
    fun syncVisibleMessagesFromWebView(
        chatId: String,
        rawEvaluationResult: String?,
        onComplete: (BaleSyncResult?) -> Unit = {}
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true, message = null) }
            try {
                val parseStartedAt = SystemClock.elapsedRealtime()
                val snapshot = withContext(Dispatchers.Default) {
                    val json = BaleDomReader.decodeEvaluationResult(rawEvaluationResult)
                        ?: error("پاسخ DOM خالی بود.")
                    BaleDomReader.parseVisibleMessageSnapshot(json)
                }
                require(BaleSyncIdentity.chatId(snapshot.sourceKey) == chatId) {
                    "گفتگوی باز هنگام استخراج تغییر کرد؛ همگام‌سازی دوباره انجام می‌شود."
                }
                val messages = snapshot.messages
                telemetryTracker.diagnostic(
                    "bale", "performance", "DOM_MESSAGE_PARSE_MS", "info",
                    (SystemClock.elapsedRealtime() - parseStartedAt).coerceAtLeast(0L)
                )
                telemetryTracker.diagnostic("bale", "dom", "DOM_VISIBLE_MESSAGE_COUNT", "info", messages.size.toLong())
                telemetryTracker.diagnostic("bale", "dom", "DOM_MESSAGE_CANDIDATE_COUNT", "info", snapshot.stats.candidateCount.toLong())
                telemetryTracker.diagnostic("bale", "dom", "DOM_MESSAGE_VISIBLE_NODE_COUNT", "info", snapshot.stats.visibleCandidateCount.toLong())
                telemetryTracker.diagnostic("bale", "dom", "DOM_MESSAGE_TEXT_NODE_COUNT", "info", snapshot.stats.textCount.toLong())
                telemetryTracker.diagnostic("bale", "dom", "DOM_MESSAGE_TIMESTAMP_COUNT", "info", snapshot.stats.timestampedCount.toLong())
                telemetryTracker.diagnostic("bale", "dom", "DOM_TIME_CANDIDATE_COUNT", "info", snapshot.stats.timeCandidateCount.toLong())
                telemetryTracker.diagnostic("bale", "dom", "DOM_DATE_CONTEXT_COUNT", "info", snapshot.stats.dateContextCount.toLong())
                Log.i(
                    "HamsafarBale",
                    "DOM_STATS root=${snapshot.stats.rootType} candidates=${snapshot.stats.candidateCount} " +
                        "visible=${snapshot.stats.visibleCandidateCount} text=${snapshot.stats.textCount} " +
                        "timestamped=${snapshot.stats.timestampedCount} timeCandidates=${snapshot.stats.timeCandidateCount} " +
                        "dateContexts=${snapshot.stats.dateContextCount} extracted=${snapshot.stats.messageCount} " +
                        "reason=${snapshot.stats.reason ?: "none"}"
                )
                if (messages.isEmpty()) {
                    val (code, message) = when (snapshot.stats.reason) {
                        "route_missing" -> "BALE_CHAT_ROUTE_MISSING" to "شناسه گفتگوی باز در نشانی بله پیدا نشد؛ دوباره وارد گفتگو شو."
                        "wrong_origin" -> "BALE_WRONG_ORIGIN" to "صفحه فعلی متعلق به دامنه رسمی بله نیست؛ استخراج متوقف شد."
                        "message_nodes_not_found" -> "BALE_MESSAGE_NODES_NOT_FOUND" to "پیام‌ها هنوز در صفحه بارگذاری نشده‌اند یا نشانه قابل‌خواندنی ندارند؛ دوباره تلاش کن. این نتیجه به‌تنهایی به معنی تغییر رابط بله نیست."
                        "message_nodes_not_visible" -> "BALE_MESSAGE_NODES_NOT_VISIBLE" to "ساختار پیام پیدا شد، اما فعلاً ردیف قابل‌نمایشی وجود ندارد؛ کمی در گفتگو اسکرول کن و دوباره تلاش کن."
                        "message_text_not_found" -> "BALE_MESSAGE_TEXT_NOT_FOUND" to "کادر پیام شناسایی شد، اما متن قابل خواندن پیدا نشد؛ ممکن است پیام‌ها فقط رسانه یا پیوست باشند."
                        "message_timestamp_not_found" -> "BALE_MESSAGE_TIMESTAMP_NOT_FOUND" to "متن پیام‌ها پیدا شد، اما زمان پیام‌ها قابل تشخیص نیست؛ برای جلوگیری از ثبت تاریخ اشتباه، ذخیره انجام نشد."
                        else -> "BALE_NO_VALID_VISIBLE_MESSAGES" to "در بخش قابل مشاهده گفتگو، پیام متنیِ دارای زمان معتبر پیدا نشد."
                    }
                    throw BaleDomReadException(code, message)
                }
                val result = repository.syncVisibleMessages(chatId, messages)
                _uiState.update {
                    it.copy(
                        isSyncing = false,
                        message = "${result.insertedCount} پیام جدید ذخیره شد؛ ${result.ignoredCount} مورد تکراری یا خارج از بازه نادیده گرفته شد."
                    )
                }
                if (_uiState.value.loadedMessagesChatId == chatId) loadStoredMessages(chatId)
                if (result.insertedCount > 0) runCatching { onNewMessagesSaved() }
                telemetryTracker.diagnostic("bale", "sync", "VISIBLE_MESSAGES_INSERTED", "info", result.insertedCount.toLong())
                onComplete(result)
            } catch (cancelled: CancellationException) {
                _uiState.update { it.copy(isSyncing = false) }
                throw cancelled
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(isSyncing = false, message = error.message?.take(140) ?: "استخراج و ذخیره پیام‌ها انجام نشد.")
                }
                val domError = error as? BaleDomReadException
                val code = domError?.diagnosticCode ?: if (error.message?.contains("گفتگوی باز هنگام استخراج تغییر کرد") == true) {
                    "BALE_ROUTE_CHANGED_DURING_SYNC"
                } else {
                    "VISIBLE_MESSAGE_SYNC_FAILED"
                }
                telemetryTracker.diagnostic(
                    "bale",
                    if (domError != null || code == "BALE_ROUTE_CHANGED_DURING_SYNC") "dom" else "database",
                    code,
                    if (domError != null || code == "BALE_ROUTE_CHANGED_DURING_SYNC") "warning" else "error"
                )
                Log.w("HamsafarBale", "DOM_SYNC_FAILED code=$code")
                onComplete(null)
            }
        }
    }

    fun loadStoredMessages(chatId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMessages = true, loadedMessagesChatId = chatId, storedMessages = emptyList(), message = null) }
            try {
                val messages = repository.loadStoredMessages(chatId, limit = 100)
                _uiState.update { it.copy(isLoadingMessages = false, loadedMessagesChatId = chatId, storedMessages = messages) }
            } catch (cancelled: CancellationException) {
                _uiState.update { it.copy(isLoadingMessages = false) }
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(isLoadingMessages = false, storedMessages = emptyList(), message = "بازیابی پیام‌های ذخیره‌شده انجام نشد؛ وضعیت کلید رمزنگاری را بررسی کن.") }
                telemetryTracker.diagnostic("bale", "database", "STORED_MESSAGE_READ_FAILED", "error")
            }
        }
    }

    fun clearStoredMessages() {
        _uiState.update { it.copy(storedMessages = emptyList(), loadedMessagesChatId = null, isLoadingMessages = false) }
    }
}
