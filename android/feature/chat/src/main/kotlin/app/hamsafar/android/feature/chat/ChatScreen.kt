package app.hamsafar.android.feature.chat

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.AppChip
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.GradientButton
import app.hamsafar.android.core.designsystem.HamsafarAvatarSmall
import app.hamsafar.android.core.designsystem.HamsafarBottomNav
import app.hamsafar.android.core.designsystem.HamsafarBottomNavItem
import app.hamsafar.android.core.designsystem.HamsafarLogo
import app.hamsafar.android.core.designsystem.HamsafarWordmark
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.LocalAppColors
import app.hamsafar.android.core.network.BackendChatCompletionProvider
import app.hamsafar.android.core.network.ChatCompletionOutcome
import app.hamsafar.android.core.network.ChatDiagnostics
import app.hamsafar.android.core.network.ChatProviderMessage
import app.hamsafar.android.core.network.ChatRecoveryResult
import app.hamsafar.android.core.network.ChatRole
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import java.time.LocalDateTime
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ─── Chat lifecycle recovery policy ──────────────────────────────────────────

/** Spacing of the bounded reconciliation re-check while a run is still in progress. */
private const val RECOVERY_POLL_MS = 1_500L

/** Upper bound on reconciliation attempts per recovery pass (controlled polling). */
private const val RECOVERY_MAX_ATTEMPTS = 30

// ─── Message model ────────────────────────────────────────────────────────────

sealed interface ChatMessage {
    data class User(
        val id: String,
        val text: String,
        val timestamp: Long,
        val editedAt: Long? = null,
        val attachments: List<ChatAttachment> = emptyList(),
    ) : ChatMessage

    data class Assistant(
        val id: String,
        val text: String,
        val timestamp: Long,
        val isStreaming: Boolean = false,
        val isStopped: Boolean = false,
        val feedback: Boolean? = null,   // true=like, false=dislike, null=none
        val questionAnswers: List<StoredQuestionAnswer> = emptyList(),
    ) : ChatMessage

    data class System(val text: String, val timestamp: Long) : ChatMessage
}

data class ChatScreenState(
    val messages: List<ChatMessage> = emptyList(),
    val inputText: String = "",
    val isSending: Boolean = false,
    val errorMessage: String? = null,
    val selectedMessageId: String? = null,
    val showUserMenu: Boolean = false,
    val showAssistantMenu: Boolean = false,
    val editingMessageId: String? = null,
    val editText: String = "",
    val showFeedbackSheet: Boolean = false,
    val feedbackTargetId: String? = null,
    /** Picked attachments waiting in the composer (not sent yet). */
    val attachments: List<ChatAttachment> = emptyList(),
    /**
     * Non-null while the backend run is blocked on user action
     * (`awaiting_confirmation`, `awaiting_device`, `needs_user_input`).
     * The UI should render a confirmation card; the user can approve via
     * [BackendChatCompletionProvider.confirmInvocation] or dismiss/reject.
     * Cleared when the run resumes or is rejected.
     */
    val pendingConfirmation: PendingConfirmation? = null,
)

// ─── Main screen ─────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    onBack: () -> Unit,
    onNavigateToSettings: () -> Unit,
    chatRepository: ChatRepository? = null,
    systemPrompt: String? = null,
    conversationRepository: ConversationRepository? = null,
    attachmentRepository: AttachmentRepository? = null,
    conversationType: ConversationType = ConversationType.NORMAL,
    initialConversationId: String? = null,
    onConversationIdChanged: (String?) -> Unit = {},
    onNewChat: (() -> Unit)? = null,
    onOpenHistory: (() -> Unit)? = null,
    onOpenTasks: (() -> Unit)? = null,
    onOpenImportantMessages: (() -> Unit)? = null,
    onOpenSearch: (() -> Unit)? = null,
    workspaceMode: ChatWorkspaceMode = ChatWorkspaceMode.CHAT,
    onWorkspaceModeChange: ((ChatWorkspaceMode) -> Unit)? = null,
    importantMessagesCount: Int? = null,
    upcomingTasksCount: Int? = null,
) {
    val context         = LocalContext.current
    val clipManager     = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val colors          = LocalAppColors.current
    val scope           = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val snackbarState   = remember { SnackbarHostState() }
    var sendJob by remember { mutableStateOf<Job?>(null) }
    var lastRequestClientMessageId by remember { mutableStateOf<String?>(null) }
    var scrollSignal by remember { mutableIntStateOf(0) }
    var conversationId by remember { mutableStateOf(initialConversationId) }
    var isLoadingHistory by remember { mutableStateOf(initialConversationId != null) }
    var voiceOpen by remember { mutableStateOf(false) }
    var voiceState by remember { mutableStateOf(VoiceModeState.IDLE) }
    var voiceTranscript by remember { mutableStateOf("") }
    var voiceReply by remember { mutableStateOf("") }
    var voiceError by remember { mutableStateOf<String?>(null) }
    var voiceExpectedAssistantId by remember { mutableStateOf<String?>(null) }
    var showChatMenu by remember { mutableStateOf(false) }
    var userMenuAnchor by remember { mutableStateOf<Rect?>(null) }
    var assistantMenuAnchor by remember { mutableStateOf<Rect?>(null) }
    var chatMenuAnchor by remember { mutableStateOf<Rect?>(null) }
    var showDeleteConversationConfirm by remember { mutableStateOf(false) }
    var conversationBookmarked by remember { mutableStateOf(false) }
    var voiceTarget by remember { mutableStateOf(SttTarget.NONE) }
    var composerBaseText by remember { mutableStateOf("") }
    var ttsPersianAvailable by remember { mutableStateOf<Boolean?>(null) }
    val reduceMotion = rememberSystemReduceMotion()
    var speakingMessageId by remember { mutableStateOf<String?>(null) }

    val speechController = remember { SpeechRecognitionController(context) }
    val speechSynthesizer = remember { PersianTextToSpeech(context) }
    val attachmentStorage = remember { LocalUriAttachmentStorage(context) }
    var pendingPermissionAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingPermissionAction
        pendingPermissionAction = null
        if (granted) {
            action?.invoke()
        } else {
            if (voiceOpen) {
                voiceState = VoiceModeState.PERMISSION_REQUIRED
                voiceError = SpeechRecognitionError.PERMISSION.message
            } else {
                scope.launch { snackbarState.showSnackbar(SpeechRecognitionError.PERMISSION.message) }
            }
        }
    }

    fun ensureAudioPermission(action: () -> Unit) {
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            action()
            return
        }
        pendingPermissionAction = action
        scope.launch {
            snackbarState.showSnackbar("برای تشخیص گفتار، دسترسی به میکروفون لازم است.")
        }
        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
    // Search mode is toggled by the Search icon in the top bar. When active
    // the user stays on this screen; a system-prompt segment tells the
    // Central Agent to use its search tools. The agent autonomously decides
    // depth, providers, and whether clarification is needed.
    var searchModeActive by remember { mutableStateOf(workspaceMode == ChatWorkspaceMode.SEARCH) }

    // Keep search mode in sync when the host changes workspaceMode externally
    // (e.g. navigator.switchWorkspaceMode).
    LaunchedEffect(workspaceMode) {
        if (workspaceMode == ChatWorkspaceMode.SEARCH) searchModeActive = true
    }

    // Structured questions are a Planner-only channel: in normal chat the
    // model must never ask personal habit/lifestyle questions, so the
    // question contract is only taught to the Planner workspace.
    val effectiveSystemPrompt = if (conversationType == ConversationType.PLANNER) {
        listOfNotNull(
            systemPrompt,
            StructuredQuestionParser.SYSTEM_PROMPT_FRAGMENT,
        ).joinToString("\n\n")
    } else if (searchModeActive) {
        listOfNotNull(
            systemPrompt,
            "حالت جستجو فعال است. کاربر می‌خواهد اطلاعات را از منابع خارجی جستجو کنی. از ابزارهای جستجوی خود استفاده کن. عمق جستجو، منابع و تعداد مراحل را خودت تعیین کن. اگر به اطلاعات بیشتری نیاز داشتی، مستقیم در همین گفتگو بپرس. نتیجه را با ذکر منابع و ارجاعات ارائه بده. سؤال تعاملی (بلوک hamsafar-question) نفرست.",
        ).joinToString("\n\n")
    } else {
        listOfNotNull(
            systemPrompt,
            "در این گفتگو سؤال تعاملی (بلوک hamsafar-question) نفرست و هیچ سؤال شخصی دربارهٔ عادت‌ها، سبک زندگی یا ترجیحات کاربر نپرس؛ مستقیم و کامل به درخواست فعلی او پاسخ بده.",
        ).joinToString("\n\n")
    }

    val greeting = if (conversationType == ConversationType.PLANNER) {
        "سلام! من هم‌سفر هستم. بیا با هم برنامه‌ات را بچینیم؛ از امروز چه چیزی مهم است؟"
    } else {
        "سلام! من هم‌سفر هستم. چطور می‌توانم کمکتان کنم؟"
    }

    var state by remember {
        mutableStateOf(
            ChatScreenState(
                messages = if (initialConversationId == null) {
                    listOf(ChatMessage.System(greeting, System.currentTimeMillis()))
                } else {
                    emptyList()
                }
            )
        )
    }
    // Guards against duplicate approve/reject submissions for the same card.
    var confirmationInFlight by remember { mutableStateOf(false) }
    // Guards against overlapping recovery passes (restore + ON_RESUME).
    var recoveryRunning by remember { mutableStateOf(false) }

    // ── Process-death / reconnect recovery ─────────────────────────────────────
    // Reconciles any outstanding backend run for the active conversation with
    // the server. Never creates a run: it only reads the persisted reference.
    fun restoreRecoveredReply(cid: String, text: String) {
        if (text.isBlank()) return
        val alreadyPresent = state.messages.any {
            (it as? ChatMessage.Assistant)?.text == text
        }
        if (alreadyPresent) {
            state = state.copy(isSending = false)
            return
        }
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        state = state.copy(
            messages = state.messages + ChatMessage.Assistant(
                id = id,
                text = text,
                timestamp = now,
                isStreaming = false,
            ),
            isSending = false,
            errorMessage = null,
        )
        scrollSignal++
        conversationRepository?.let { store ->
            scope.launch { runCatching { store.recordAssistantMessage(cid, id, text, now, null) } }
        }
    }

    fun recoverOutstanding() {
        val repo = chatRepository ?: return
        val cid = conversationId ?: return
        if (recoveryRunning) return
        recoveryRunning = true
        scope.launch {
            try {
                var attempts = 0
                while (isActive && attempts < RECOVERY_MAX_ATTEMPTS) {
                    attempts++
                    val result = runCatching { repo.recoverOutstandingRun(cid) }.getOrNull()
                    when (result) {
                        null, ChatRecoveryResult.None -> return@launch
                        is ChatRecoveryResult.Completed -> {
                            restoreRecoveredReply(cid, result.text)
                            return@launch
                        }
                        is ChatRecoveryResult.WaitingForUser -> {
                            state = state.copy(
                                isSending = false,
                                pendingConfirmation = result.toPendingConfirmation(),
                            )
                            return@launch
                        }
                        is ChatRecoveryResult.InProgress -> {
                            // Bounded re-check while the server-side run settles.
                            delay(RECOVERY_POLL_MS)
                        }
                        is ChatRecoveryResult.Failed -> {
                            state = state.copy(isSending = false, errorMessage = result.error.safeMessage)
                            return@launch
                        }
                        is ChatRecoveryResult.Unreachable -> {
                            // Keep the reference; surface a non-destructive notice
                            // and let the next resume/retry reconcile it.
                            state = state.copy(isSending = false, errorMessage = result.error.safeMessage)
                            return@launch
                        }
                    }
                }
            } finally {
                recoveryRunning = false
            }
        }
    }

    fun resolvePendingConfirmation(approve: Boolean) {
        val confirmation = state.pendingConfirmation ?: return
        if (confirmationInFlight || !confirmation.canResolve) return
        val repo = chatRepository ?: return
        confirmationInFlight = true
        scope.launch {
            val ok = runCatching { repo.resolveConfirmation(confirmation, approve) }
                .getOrDefault(false)
            confirmationInFlight = false
            if (ok) {
                state = state.copy(pendingConfirmation = null)
                snackbarState.showSnackbar(if (approve) "تأیید شد" else "رد شد")
                // The run resumes server-side; reconcile the eventual reply.
                recoverOutstanding()
            } else {
                snackbarState.showSnackbar("ثبت نشد؛ دوباره تلاش کنید.")
            }
        }
    }

    // Recovery also runs every time the screen returns to the foreground so a
    // run that settled while the app was backgrounded is reconciled promptly.
    val recoveryLifecycleOwner = LocalContext.current as? LifecycleOwner
    DisposableEffect(recoveryLifecycleOwner) {
        if (recoveryLifecycleOwner == null) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            // The first ON_RESUME arrives before the initial history load; the
            // load effect performs that first reconciliation once Room is read.
            if (event == Lifecycle.Event.ON_RESUME && !isLoadingHistory) recoverOutstanding()
        }
        recoveryLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { recoveryLifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Restore an existing conversation from durable storage (restart,
    // activity recreation, or opening from History). Runs once for the
    // initial id; later `onConversationIdChanged` echoes must not reload.
    LaunchedEffect(Unit) {
        val repo = conversationRepository
        val target = initialConversationId
        if (target == null || repo == null) {
            isLoadingHistory = false
            return@LaunchedEffect
        }
        isLoadingHistory = true
        val loaded = runCatching { repo.loadMessages(target) }.getOrDefault(emptyList())
        val attachmentsByMessage = runCatching {
            attachmentRepository?.byConversation(target).orEmpty()
        }.getOrDefault(emptyMap())
        conversationId = target
        state = ChatScreenState(
            messages = if (loaded.isEmpty()) {
                listOf(ChatMessage.System(greeting, System.currentTimeMillis()))
            } else {
                attachToMessages(loaded, attachmentsByMessage)
            }
        )
        isLoadingHistory = false
        // Reconcile any outstanding run for the restored conversation.
        recoverOutstanding()
    }

    // Bookmark (نشان) flag of the active conversation, kept in sync from Room.
    LaunchedEffect(conversationId) {
        val cid = conversationId
        val repo = conversationRepository
        conversationBookmarked = if (cid == null || repo == null) {
            false
        } else {
            runCatching { repo.loadConversation(cid)?.isBookmarked == true }.getOrDefault(false)
        }
    }

    fun persistAssistant(cid: String?, assistantId: String) {
        val repo = conversationRepository ?: return
        if (cid == null) return
        val assistant = state.messages
            .firstOrNull { (it as? ChatMessage.Assistant)?.id == assistantId } as? ChatMessage.Assistant
            ?: return
        if (assistant.text.isBlank()) return
        val payload = runCatching {
            StructuredQuestionParser.encodePayload(StructuredQuestionParser.parse(assistant.text, assistant.id).questions)
        }.getOrNull()
        scope.launch {
            runCatching {
                repo.recordAssistantMessage(cid, assistant.id, assistant.text, assistant.timestamp, payload)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            sendJob?.cancel()
            speechController.release()
            speechSynthesizer.release()
        }
    }

    // ── Streaming logic ────────────────────────────────────────────────────────
    suspend fun doStream(
        history: List<ChatProviderMessage>,
        assistantId: String,
        conversationId: String?,
        clientMessageId: String? = null,
    ) {
        val repo = chatRepository
        if (repo == null) {
            ChatDiagnostics.w("doStream rejected: chatRepository is null")
            return
        }
        var failMsg: String? = null
        ChatDiagnostics.d("doStream start: messages=${history.size} conversationId=${conversationId ?: "new"}")
        val buffer = ChatStreamBuffer()
        fun flush() {
            val chunk = buffer.drain() ?: return
            state = ChatStateLogic.appendDelta(state, assistantId, chunk)
        }
        try {
            coroutineScope {
                val flushJob = launch {
                    while (isActive) {
                        delay(ChatStreamBuffer.FLUSH_INTERVAL_MS)
                        flush()
                    }
                }
                try {
                    repo.streamConversation(history, conversationId, clientMessageId).collect { event ->
                        when (event) {
                            is ChatRepository.Event.Delta -> buffer.append(event.text)
                            ChatRepository.Event.Done -> Unit
                            is ChatRepository.Event.Failed ->
                                failMsg = if (event.retryable) {
                                    "ارتباط با هم‌سفر برقرار نشد. لطفاً دوباره تلاش کنید."
                                } else {
                                    event.safeMessage
                                }
                            is ChatRepository.Event.WaitingForUser -> {
                                // Run is alive but blocked on user action.
                                // Surface the confirmation card; do not mark as failure.
                                flush()
                                var next = ChatStateLogic.succeed(state, assistantId)
                                val placeholder = next.messages.firstOrNull {
                                    (it as? ChatMessage.Assistant)?.id == assistantId
                                } as? ChatMessage.Assistant
                                if (placeholder != null && placeholder.text.isBlank()) {
                                    next = next.copy(
                                        messages = next.messages.filterNot {
                                            (it as? ChatMessage.Assistant)?.id == assistantId
                                        },
                                    )
                                }
                                state = next.copy(pendingConfirmation = event.confirmation)
                                persistAssistant(conversationId, assistantId)
                                return@collect
                            }
                        }
                    }
                } finally {
                    flushJob.cancel()
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            ChatDiagnostics.w("doStream failed with exception: ${e.javaClass.simpleName}")
            failMsg = "خطا در ارتباط با هم‌سفر. لطفاً دوباره تلاش کنید."
        }
        flush()
        state = if (failMsg == null) ChatStateLogic.succeed(state, assistantId)
        else ChatStateLogic.fail(state, assistantId, failMsg!!)
        persistAssistant(conversationId, assistantId)

        // Voice turn completion: speak only after the microphone is off.
        if (voiceExpectedAssistantId == assistantId) {
            voiceExpectedAssistantId = null
            val finished = state.messages.firstOrNull {
                (it as? ChatMessage.Assistant)?.id == assistantId
            } as? ChatMessage.Assistant
            if (failMsg != null || finished == null || finished.text.isBlank()) {
                voiceState = VoiceModeState.ERROR
                voiceError = failMsg ?: "پاسخی دریافت نشد."
            } else {
                voiceReply = finished.text
                voiceError = null
                val available = speechSynthesizer.persianAvailable == true
                if (!available) {
                    voiceState = VoiceModeState.TTS_UNAVAILABLE
                } else if (!speechSynthesizer.speak(finished.text)) {
                    voiceState = VoiceModeState.TTS_UNAVAILABLE
                } else {
                    voiceState = VoiceModeState.WAITING_FOR_AI
                }
            }
        }
    }

    fun sendUserText(
        text: String,
        includeAttachments: Boolean = false,
        onSent: ((String) -> Unit)? = null,
        presetUserId: String? = null,
        presetTimestamp: Long? = null,
    ): String? {
        if (state.isSending) return null
        if (!ChatStateLogic.canSend(state, text)) return null
        keyboardController?.hide()
        val repo = chatRepository
        val conversationStore = conversationRepository
        val outgoingAttachments = if (includeAttachments) state.attachments else emptyList()
        val uid = presetUserId ?: UUID.randomUUID().toString()
        lastRequestClientMessageId = uid
        val now = presetTimestamp ?: System.currentTimeMillis()
        val isNewConversation = conversationId == null
        val cid = conversationId ?: UUID.randomUUID().toString()
        if (isNewConversation) {
            conversationId = cid
            onConversationIdChanged(cid)
        }
        val optimistic = state.messages + ChatMessage.User(
            id = uid,
            text = text.trim(),
            timestamp = now,
            attachments = outgoingAttachments,
        )
        val history = buildList {
            add(ChatProviderMessage(ChatRole.SYSTEM, effectiveSystemPrompt))
            addAll(ChatRepository.toProviderMessages(optimistic))
        }
        state = ChatStateLogic.appendUserText(
            state,
            uid,
            now,
            text,
            attachments = outgoingAttachments,
            clearComposerAttachments = outgoingAttachments.isNotEmpty(),
        )
        scrollSignal++

        if (conversationStore != null) {
            scope.launch {
                runCatching {
                    conversationStore.recordUserMessage(cid, conversationType, uid, text, now)
                }
                if (outgoingAttachments.isNotEmpty()) {
                    runCatching {
                        attachmentRepository?.bindToMessage(
                            outgoingAttachments.map { it.id },
                            cid,
                            uid,
                        )
                    }
                }
            }
        }

        if (repo == null) {
            ChatDiagnostics.w("sendUserText rejected: chatRepository is null")
            state = state.copy(isSending = false, errorMessage = "چت هوشمند در این نسخه فعال نیست.")
            return null
        }
        val aid = UUID.randomUUID().toString()
        state = ChatStateLogic.beginAssistant(state, aid, System.currentTimeMillis())
        onSent?.invoke(aid)
        ChatDiagnostics.d("sendUserText stream start: assistantId=${aid} conversationId=${cid}")
        sendJob = scope.launch { doStream(history, aid, cid, uid) }
        return aid
    }

    fun lastStableRetryClientMessageId(): String? =
        lastRequestClientMessageId
            ?: (state.messages.lastOrNull { it is ChatMessage.User } as? ChatMessage.User)?.id

    fun startSend(isRetry: Boolean = false, clientMessageId: String? = null) {
        if (state.isSending) return
        if (!isRetry) {
            sendUserText(state.inputText, includeAttachments = true)
            return
        }
        val repo = chatRepository
        if (repo == null) {
            ChatDiagnostics.w("startSend retry rejected: chatRepository is null")
            return
        }
        val history = buildList {
            add(ChatProviderMessage(ChatRole.SYSTEM, effectiveSystemPrompt))
            addAll(ChatRepository.toProviderMessages(state.messages))
        }
        if (history.none { it.role == ChatRole.USER }) return
        keyboardController?.hide()
        val requestKey = clientMessageId ?: UUID.randomUUID().toString()
        lastRequestClientMessageId = requestKey
        val aid = UUID.randomUUID().toString()
        state = ChatStateLogic.beginAssistant(state.copy(isSending = true, errorMessage = null), aid, System.currentTimeMillis())
        scrollSignal++
        sendJob = scope.launch { doStream(history, aid, conversationId, requestKey) }
    }

    fun submitQuestionAnswer(
        assistantMessageId: String,
        question: StructuredQuestion,
        submission: QuestionAnswerSubmission,
    ) {
        if (state.isSending) return
        val assistant = state.messages.firstOrNull {
            (it as? ChatMessage.Assistant)?.id == assistantMessageId
        } as? ChatMessage.Assistant ?: return
        if (assistant.questionAnswers.any { it.questionId == question.id }) return

        val userId = UUID.randomUUID().toString()
        val answeredAt = System.currentTimeMillis()
        val stored = StoredQuestionAnswer(
            messageId = assistantMessageId,
            questionId = question.id,
            conversationId = conversationId.orEmpty(),
            selectedOptionIds = submission.selectedOptionIds,
            freeText = submission.freeText.ifBlank { null },
            answerText = submission.answerText,
            answeredAtEpochMs = answeredAt,
            userMessageId = userId,
        )
        state = state.copy(
            messages = state.messages.map { message ->
                val current = message as? ChatMessage.Assistant
                if (current != null && current.id == assistantMessageId) {
                    current.copy(questionAnswers = current.questionAnswers + stored)
                } else {
                    message
                }
            }
        )
        val cid = conversationId
        if (cid != null) {
            scope.launch {
                runCatching {
                    conversationRepository?.recordQuestionAnswer(
                        conversationId = cid,
                        messageId = assistantMessageId,
                        questionId = question.id,
                        selectedOptionIds = submission.selectedOptionIds,
                        freeText = submission.freeText.ifBlank { null },
                        answerText = submission.answerText,
                        answeredAtEpochMs = answeredAt,
                        userMessageId = userId,
                    )
                }
            }
        }
        sendUserText(
            submission.answerText,
            presetUserId = userId,
            presetTimestamp = answeredAt,
        )
    }

    fun stopStreamingAndPersist() {
        val streaming = state.messages.lastOrNull {
            (it as? ChatMessage.Assistant)?.isStreaming == true
        } as? ChatMessage.Assistant
        sendJob?.cancel()
        state = ChatStateLogic.stopStreaming(state)
        streaming?.let { persistAssistant(conversationId, it.id) }
    }

    fun beginNewChat() {
        sendJob?.cancel()
        conversationId = null
        onConversationIdChanged(null)
        state = ChatScreenState(messages = listOf(ChatMessage.System(greeting, System.currentTimeMillis())))
        scrollSignal++
    }

    /** Starts a fresh chat: host callback (remount) when wired, else local reset. */
    fun startNewChatFromMenu() {
        showChatMenu = false
        val callback = onNewChat
        if (callback != null) callback.invoke() else beginNewChat()
    }

    fun exportCurrentChatPdf() {
        showChatMenu = false
        val snapshot = state.messages
        scope.launch {
            val uri = runCatching {
                withContext(kotlinx.coroutines.Dispatchers.IO) {
                    ChatPdfExporter.export(context, snapshot)
                }
            }.getOrNull()
            if (uri == null) {
                snackbarState.showSnackbar("ساخت PDF ناموفق بود.")
                return@launch
            }
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching {
                context.startActivity(Intent.createChooser(shareIntent, "خروجی چت (PDF)"))
            }.onFailure {
                snackbarState.showSnackbar("برنامه‌ای برای اشتراک PDF پیدا نشد.")
            }
        }
    }

    fun toggleConversationBookmark() {
        showChatMenu = false
        val cid = conversationId
        val repo = conversationRepository
        if (cid == null || repo == null) {
            scope.launch { snackbarState.showSnackbar("ابتدا یک گفتگو شروع کن.") }
            return
        }
        val next = !conversationBookmarked
        conversationBookmarked = next
        scope.launch {
            runCatching { repo.setBookmarked(cid, next) }
            snackbarState.showSnackbar(if (next) "گفتگو نشان شد" else "نشان گفتگو برداشته شد")
        }
    }

    fun deleteCurrentConversation() {
        showDeleteConversationConfirm = false
        showChatMenu = false
        val cid = conversationId
        val repo = conversationRepository
        scope.launch {
            if (cid != null && repo != null) {
                runCatching { repo.deleteConversation(cid) }
            }
            snackbarState.showSnackbar("گفتگو حذف شد")
            val callback = onNewChat
            if (callback != null) callback.invoke() else beginNewChat()
        }
    }

    // ── Per-message actions (copy / share / read aloud) ───────────────────────

    fun copyMessageText(text: String) {
        if (text.isBlank()) return
        clipManager?.setPrimaryClip(ClipData.newPlainText("Hamsafar", text))
        scope.launch { snackbarState.showSnackbar("کپی شد") }
    }

    fun shareMessageText(text: String) {
        if (text.isBlank()) return
        val shared = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching {
            context.startActivity(Intent.createChooser(shared, "اشتراک‌گذاری پاسخ"))
        }.onFailure {
            scope.launch { snackbarState.showSnackbar("برنامه‌ای برای اشتراک‌گذاری پیدا نشد.") }
        }
    }

    fun toggleSpeakMessage(messageId: String) {
        val message = state.messages.firstOrNull {
            (it as? ChatMessage.Assistant)?.id == messageId
        } as? ChatMessage.Assistant ?: return
        if (speakingMessageId == messageId) {
            speechSynthesizer.stop()
            speakingMessageId = null
            return
        }
        if (speechSynthesizer.persianAvailable != true) {
            scope.launch { snackbarState.showSnackbar("موتور خواندن متن فارسی در دسترس نیست.") }
            return
        }
        if (speechSynthesizer.speak(message.text)) {
            speakingMessageId = messageId
        } else {
            scope.launch { snackbarState.showSnackbar("خواندن پاسخ ممکن نشد.") }
        }
    }

    // ── Voice Mode + attachment handlers ──────────────────────────────────────

    fun startVoiceListening() {
        voiceError = null
        if (!speechController.isAvailable) {
            voiceState = VoiceModeState.RECOGNIZER_UNAVAILABLE
            voiceError = SpeechRecognitionError.UNAVAILABLE.message
            return
        }
        ensureAudioPermission {
            if (voiceTarget != SttTarget.NONE) speechController.cancel()
            speechSynthesizer.stop()
            voiceTranscript = ""
            voiceState = VoiceModeState.LISTENING
            voiceTarget = SttTarget.VOICE
            speechController.start()
        }
    }

    fun openVoiceMode() {
        if (voiceOpen) return
        voiceOpen = true
        voiceReply = ""
        voiceTranscript = ""
        voiceError = null
        voiceExpectedAssistantId = null
        voiceState = VoiceModeState.READY_FOR_NEXT_TURN
    }

    fun openTtsSettings() {
        val ttsIntent = Intent("com.android.settings.TTS_SETTINGS")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val fallback = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(ttsIntent) }
            .onFailure { runCatching { context.startActivity(fallback) } }
    }

    fun stopVoiceListening() {
        if (voiceTarget == SttTarget.VOICE) speechController.stop()
    }

    fun endVoiceMode() {
        speechController.cancel()
        speechSynthesizer.stop()
        voiceTarget = SttTarget.NONE
        voiceExpectedAssistantId = null
        voiceOpen = false
        voiceState = VoiceModeState.STOPPED
    }

    fun voiceSendTurn(text: String) {
        voiceTarget = SttTarget.NONE
        voiceTranscript = text
        voiceReply = ""
        voiceError = null
        voiceState = VoiceTurnLogic.afterFinalTranscript(voiceState)
        if (text.isBlank()) {
            voiceState = VoiceModeState.READY_FOR_NEXT_TURN
            return
        }
        val expected = sendUserText(text, includeAttachments = false, onSent = { assistantId ->
            voiceExpectedAssistantId = assistantId
            voiceState = VoiceTurnLogic.afterSend(VoiceModeState.TRANSCRIBING)
        })
        if (expected == null) {
            voiceState = VoiceModeState.ERROR
            voiceError = state.errorMessage ?: "ارسال انجام نشد."
        }
    }

    fun stopSpeaking() {
        speechSynthesizer.stop()
        if (voiceState == VoiceModeState.SPEAKING) voiceState = VoiceModeState.READY_FOR_NEXT_TURN
    }

    fun replayReply() {
        if (voiceReply.isBlank()) return
        if (speechSynthesizer.persianAvailable != true) {
            voiceState = VoiceModeState.TTS_UNAVAILABLE
            return
        }
        voiceState = if (speechSynthesizer.speak(voiceReply)) {
            VoiceModeState.WAITING_FOR_AI
        } else {
            VoiceModeState.TTS_UNAVAILABLE
        }
    }

    fun startComposerListening() {
        if (voiceTarget == SttTarget.COMPOSER) {
            speechController.cancel()
            voiceTarget = SttTarget.NONE
            return
        }
        if (!speechController.isAvailable) {
            scope.launch { snackbarState.showSnackbar(SpeechRecognitionError.UNAVAILABLE.message) }
            return
        }
        ensureAudioPermission {
            composerBaseText = state.inputText.trim()
            voiceTarget = SttTarget.COMPOSER
            speechController.start()
        }
    }

    SideEffect {
        speechController.onEndOfSpeech = {
            if (voiceOpen && voiceTarget == SttTarget.VOICE &&
                (voiceState == VoiceModeState.LISTENING || voiceState == VoiceModeState.TRANSCRIBING)
            ) {
                voiceState = VoiceModeState.TRANSCRIBING
            }
        }
        speechController.onPartialResult = { partial ->
            when (voiceTarget) {
                SttTarget.VOICE -> if (voiceOpen) voiceTranscript = partial
                SttTarget.COMPOSER ->
                    state = state.copy(inputText = joinSpokenText(composerBaseText, partial))
                SttTarget.NONE -> Unit
            }
        }
        speechController.onFinalResult = { final ->
            when (voiceTarget) {
                SttTarget.VOICE -> {
                    voiceTarget = SttTarget.NONE
                    if (voiceOpen) voiceSendTurn(final)
                }
                SttTarget.COMPOSER -> {
                    voiceTarget = SttTarget.NONE
                    state = state.copy(inputText = joinSpokenText(composerBaseText, final))
                }
                SttTarget.NONE -> Unit
            }
        }
        speechController.onError = { error ->
            val target = voiceTarget
            voiceTarget = SttTarget.NONE
            if (target == SttTarget.VOICE && voiceOpen) {
                voiceError = error.message
                voiceState = when (error) {
                    SpeechRecognitionError.PERMISSION -> VoiceModeState.PERMISSION_REQUIRED
                    SpeechRecognitionError.UNAVAILABLE,
                    SpeechRecognitionError.LANGUAGE_NOT_SUPPORTED,
                    SpeechRecognitionError.AUDIO -> VoiceModeState.RECOGNIZER_UNAVAILABLE
                    SpeechRecognitionError.CANCELLED -> VoiceModeState.READY_FOR_NEXT_TURN
                    else -> VoiceModeState.ERROR
                }
            } else if (target == SttTarget.COMPOSER && error != SpeechRecognitionError.CANCELLED) {
                scope.launch { snackbarState.showSnackbar(error.message) }
            }
        }
        speechSynthesizer.onReady = { available -> ttsPersianAvailable = available }
        speechSynthesizer.onStarted = {
            if (voiceOpen) voiceState = VoiceModeState.SPEAKING
        }
        speechSynthesizer.onDone = {
            speakingMessageId = null
            if (voiceOpen && voiceState == VoiceModeState.SPEAKING) {
                voiceState = VoiceTurnLogic.afterSpeech(voiceState)
            }
        }
        speechSynthesizer.onError = {
            speakingMessageId = null
            if (voiceOpen && (voiceState == VoiceModeState.SPEAKING ||
                    voiceState == VoiceModeState.WAITING_FOR_AI)
            ) {
                voiceState = VoiceModeState.TTS_UNAVAILABLE
            }
        }
        val reported = speechSynthesizer.persianAvailable
        if (reported != null && reported != ttsPersianAvailable) ttsPersianAvailable = reported
    }

    fun removeAttachment(attachmentId: String) {
        state = state.copy(attachments = state.attachments.filterNot { it.id == attachmentId })
        attachmentRepository?.let { repo ->
            scope.launch { runCatching { repo.delete(attachmentId) } }
        }
    }

    val attachmentPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            var count = state.attachments.size
            for (uri in uris.distinct()) {
                val tooMany = AttachmentRules.canAdd(count)
                if (tooMany != null) {
                    snackbarState.showSnackbar(tooMany.message)
                    break
                }
                val picked = runCatching {
                    resolvePickedAttachment(context, uri, attachmentStorage)
                }.getOrNull()
                if (picked == null) {
                    snackbarState.showSnackbar("فایل انتخاب‌شده خوانده نشد.")
                    continue
                }
                val rejection = AttachmentRules.validate(picked.mimeType, picked.byteSize)
                if (rejection != null) {
                    snackbarState.showSnackbar(rejection.message)
                    continue
                }
                val stored = attachmentRepository
                    ?.let { repo -> runCatching { repo.addPending(picked) }.getOrNull() }
                    ?: ChatAttachment(
                        id = UUID.randomUUID().toString(),
                        displayName = picked.displayName,
                        mimeType = picked.mimeType,
                        byteSize = picked.byteSize ?: 0L,
                        localUri = picked.localUri,
                    )
                state = state.copy(attachments = state.attachments + stored)
                count++
            }
        }
    }

    fun openAttachmentPicker() {
        val tooMany = AttachmentRules.canAdd(state.attachments.size)
        if (tooMany != null) {
            scope.launch { snackbarState.showSnackbar(tooMany.message) }
            return
        }
        attachmentPicker.launch(AttachmentRules.pickerMimeTypes)
    }

    // ── Back handler ───────────────────────────────────────────────────────────
    fun handleBack() {
        when {
            voiceOpen -> endVoiceMode()
            showDeleteConversationConfirm -> showDeleteConversationConfirm = false
            showChatMenu -> showChatMenu = false
            state.showFeedbackSheet || state.showUserMenu || state.showAssistantMenu ->
                state = state.copy(showFeedbackSheet = false, showUserMenu = false, showAssistantMenu = false, selectedMessageId = null)
            state.editingMessageId != null ->
                state = state.copy(editingMessageId = null, editText = "")
            else -> onBack()
        }
    }

    // ── Root layout ────────────────────────────────────────────────────────────
    androidx.activity.compose.BackHandler { handleBack() }

    AnimatedBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().imePadding()
        ) {
            // Top bar: [menu] [chat | search | calendar] [+]
            ChatTopBar(
                workspaceMode = if (searchModeActive) ChatWorkspaceMode.SEARCH else workspaceMode,
                onWorkspaceModeChange = { mode ->
                    when (mode) {
                        ChatWorkspaceMode.SEARCH -> {
                            // Toggle search mode in place; never navigate away.
                            searchModeActive = !searchModeActive
                            if (searchModeActive) {
                                // Notify host so the drawer/indicator stays in sync,
                                // but fall back gracefully if no callback is wired.
                                onWorkspaceModeChange?.invoke(ChatWorkspaceMode.SEARCH)
                            } else {
                                onWorkspaceModeChange?.invoke(ChatWorkspaceMode.CHAT)
                            }
                        }
                        else -> {
                            searchModeActive = false
                            onWorkspaceModeChange?.invoke(mode)
                        }
                    }
                },
                onNewChatClick = { startNewChatFromMenu() },
                onChatMenuClick = { showChatMenu = true },
                onMenuAnchor = { chatMenuAnchor = it },
            )

            // Search-mode indicator strip — shown only when search is active.
            AnimatedVisibility(
                visible = searchModeActive,
                enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(220)) + slideInVertically(tween(220)) { -it },
                exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(180)),
            ) {
                SearchModeBar(onDismiss = {
                    searchModeActive = false
                    onWorkspaceModeChange?.invoke(ChatWorkspaceMode.CHAT)
                })
            }

            // Empty state or message list
            when {
                isLoadingHistory -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.CircularProgressIndicator(color = colors.accent1)
                }
                state.messages.all { it is ChatMessage.System } -> {
                    ChatEmptyState(
                        modifier = Modifier.weight(1f),
                        importantMessagesCount = importantMessagesCount,
                        upcomingTasksCount = upcomingTasksCount,
                        onChipClick = { text ->
                            state = state.copy(inputText = text)
                            startSend()
                        },
                        onImportantClick = { onOpenImportantMessages?.invoke() },
                        onUpcomingClick = { onOpenTasks?.invoke() },
                    )
                }
                else -> {
                    MessageList(
                        messages        = state.messages,
                        modifier        = Modifier.weight(1f),
                        forceScrollSignal = scrollSignal,
                        isSending       = state.isSending,
                        reduceMotion    = reduceMotion,
                        onUserTap       = { id, rect -> userMenuAnchor = rect; state = state.copy(selectedMessageId = id, showUserMenu = true) },
                        onUserEdit      = { id ->
                            val text = (state.messages.firstOrNull {
                                (it as? ChatMessage.User)?.id == id
                            } as? ChatMessage.User)?.text.orEmpty()
                            state = state.copy(editingMessageId = id, editText = text, showUserMenu = false)
                        },
                        onAsstTap       = { id, rect -> assistantMenuAnchor = rect; state = state.copy(selectedMessageId = id, showAssistantMenu = true) },
                        questionsAllowed = conversationType == ConversationType.PLANNER,
                        onFeedback      = { id -> state = state.copy(feedbackTargetId = id, showFeedbackSheet = true) },
                        onQuestionSubmit = { messageId, question, submission ->
                            submitQuestionAnswer(messageId, question, submission)
                        },
                        onLike     = { id ->
                            state = state.copy(messages = state.messages.map {
                                if ((it as? ChatMessage.Assistant)?.id == id) it.copy(feedback = true) else it
                            })
                        },
                        onDislike  = { id -> state = state.copy(feedbackTargetId = id, showFeedbackSheet = true) },
                        onRegenerate = { startSend(isRetry = true) },
                        onCopy     = { id ->
                            val text = (state.messages.firstOrNull {
                                (it as? ChatMessage.Assistant)?.id == id
                            } as? ChatMessage.Assistant)?.text.orEmpty()
                            copyMessageText(text)
                        },
                        onShare    = { id ->
                            val text = (state.messages.firstOrNull {
                                (it as? ChatMessage.Assistant)?.id == id
                            } as? ChatMessage.Assistant)?.text.orEmpty()
                            shareMessageText(text)
                        },
                        onSpeak    = { id -> toggleSpeakMessage(id) },
                        speakingMessageId = speakingMessageId,
                    )
                }
            }

            // Pending user action (confirmation / device / clarification)
            state.pendingConfirmation?.let { confirmation ->
                PendingActionCard(
                    confirmation = confirmation,
                    inFlight = confirmationInFlight,
                    onApprove = { resolvePendingConfirmation(true) },
                    onReject = { resolvePendingConfirmation(false) },
                )
            }

            // Error banner
            if (state.errorMessage != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    color    = MaterialTheme.colorScheme.errorContainer,
                    shape    = HamsafarShape.lg,
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(state.errorMessage.orEmpty(), Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 13.sp)
                        if (chatRepository != null) TextButton(onClick = {
                            startSend(true, clientMessageId = lastStableRetryClientMessageId())
                        }) { Text("تلاش دوباره") }
                    }
                }
            }

            // Input
            ChatInputBar(
                text       = state.inputText,
                isSending  = state.isSending,
                attachments = state.attachments,
                isComposerListening = voiceTarget == SttTarget.COMPOSER,
                reduceMotion = reduceMotion,
                onTextChange = { state = state.copy(inputText = it) },
                onSend     = { startSend() },
                onStop     = { stopStreamingAndPersist() },
                onVoiceClick = { openVoiceMode() },
                onMicClick = { startComposerListening() },
                onAttachmentClick = { openAttachmentPicker() },
                onRemoveAttachment = { removeAttachment(it) },
            )

            // Bottom navigation, reusing the shared design-system bar. The
            // chat surface is reached from the home shell; callbacks route
            // through the host navigator (no local navigation state).
            HamsafarBottomNav(
                items = listOf(
                    HamsafarBottomNavItem(Icons.Default.Home, "خانه"),
                    HamsafarBottomNavItem(Icons.Default.Assignment, "کارها"),
                    HamsafarBottomNavItem(Icons.AutoMirrored.Filled.Message, "پیام‌ها"),
                ),
                selectedIndex = 0,
                onSelect = { index ->
                    when (index) {
                        0 -> onBack()
                        1 -> onOpenTasks?.invoke()
                        else -> Unit // already on the chat surface
                    }
                },
                reduceMotion = reduceMotion,
            )
        }

        // SnackbarHost
        SnackbarHost(
            snackbarState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 72.dp)
                .navigationBarsPadding(),
        )

        // User context menu
        if (state.showUserMenu) {
            val msgId = state.selectedMessageId ?: ""
            val msgText = (state.messages.find { (it as? ChatMessage.User)?.id == msgId } as? ChatMessage.User)?.text.orEmpty()
            AnchoredPopupMenu(anchor = userMenuAnchor, alignEnd = false, onDismiss = { state = state.copy(showUserMenu = false, selectedMessageId = null) }) {
                UserMessageMenu(
                    onEdit   = { state = state.copy(editingMessageId = msgId, editText = msgText, showUserMenu = false) },
                    onCopy   = {
                        clipManager?.setPrimaryClip(ClipData.newPlainText("Hamsafar", msgText))
                        scope.launch { snackbarState.showSnackbar("کپی شد") }
                        state = state.copy(showUserMenu = false, selectedMessageId = null)
                    },
                    onDelete = {
                        state = state.copy(
                            messages = state.messages.filter { (it as? ChatMessage.User)?.id != msgId },
                            showUserMenu = false, selectedMessageId = null,
                        )
                        val cid = conversationId
                        if (cid != null) {
                            conversationRepository?.let { repo ->
                                scope.launch { runCatching { repo.deleteMessage(cid, msgId) } }
                            }
                        }
                    },
                    onDismiss = { state = state.copy(showUserMenu = false, selectedMessageId = null) },
                )
            }
        }

        // Assistant context menu
        if (state.showAssistantMenu) {
            val msgId = state.selectedMessageId ?: ""
            val msgText = (state.messages.find { (it as? ChatMessage.Assistant)?.id == msgId } as? ChatMessage.Assistant)?.text.orEmpty()
            AnchoredPopupMenu(anchor = assistantMenuAnchor, alignEnd = true, onDismiss = { state = state.copy(showAssistantMenu = false, selectedMessageId = null) }) {
                AssistantMessageMenu(
                    onCopy     = {
                        clipManager?.setPrimaryClip(ClipData.newPlainText("Hamsafar", msgText))
                        scope.launch { snackbarState.showSnackbar("کپی شد") }
                        state = state.copy(showAssistantMenu = false, selectedMessageId = null)
                    },
                    onRegenerate = {
                        state = state.copy(showAssistantMenu = false, selectedMessageId = null)
                        startSend(isRetry = true)
                    },
                    onDislike  = {
                        state = state.copy(feedbackTargetId = msgId, showFeedbackSheet = true, showAssistantMenu = false)
                    },
                    onDismiss  = { state = state.copy(showAssistantMenu = false, selectedMessageId = null) },
                )
            }
        }

        // Chat options menu (three-dot, anchored to the top-bar icon)
        if (showChatMenu) {
            AnchoredPopupMenu(anchor = chatMenuAnchor, alignEnd = true, below = true, onDismiss = { showChatMenu = false }) {
                GlassCard(modifier = Modifier.width(252.dp), surfaceColorOverride = colors.card) {
                    Column(Modifier.padding(8.dp)) {
                        MenuRow(Icons.Default.PictureAsPdf, "خروجی چت به صورت PDF", colors.muted, { exportCurrentChatPdf() })
                        MenuRow(Icons.Default.Add, "چت جدید", colors.accent1, { startNewChatFromMenu() })
                        onOpenHistory?.let { openHistory ->
                            MenuRow(Icons.Default.History, "تاریخچه گفتگوها", colors.accent1) {
                                showChatMenu = false
                                openHistory()
                            }
                        }
                        MenuRow(
                            if (conversationBookmarked) Icons.Default.Star else Icons.Default.StarBorder,
                            if (conversationBookmarked) "برداشتن نشان از چت" else "نشان کردن چت",
                            colors.gold,
                            { toggleConversationBookmark() },
                        )
                        androidx.compose.material3.HorizontalDivider(color = colors.line, modifier = Modifier.padding(vertical = 4.dp))
                        MenuRow(Icons.Default.Delete, "حذف گفتگو", MaterialTheme.colorScheme.error) {
                            showChatMenu = false
                            showDeleteConversationConfirm = true
                        }
                    }
                }
            }
        }

        // Delete conversation confirmation
        if (showDeleteConversationConfirm) {
            DeleteConversationConfirmOverlay(
                onDismiss = { showDeleteConversationConfirm = false },
                onConfirm = { deleteCurrentConversation() },
            )
        }

        // Edit message overlay
        if (state.editingMessageId != null) {
            EditMessageOverlay(
                text      = state.editText,
                onTextChange = { state = state.copy(editText = it) },
                onSave    = {
                    val eid = state.editingMessageId ?: return@EditMessageOverlay
                    val editedText = state.editText.trim()
                    if (editedText.isEmpty() || state.isSending) return@EditMessageOverlay
                    val editedAt = System.currentTimeMillis()
                    val editedIndex = state.messages.indexOfFirst {
                        (it as? ChatMessage.User)?.id == eid
                    }
                    if (editedIndex < 0) {
                        state = state.copy(editingMessageId = null, editText = "")
                        return@EditMessageOverlay
                    }
                    // Drop every message after the edited turn (both in memory
                    // and in Room) so the regenerated reply is appended cleanly.
                    state = state.copy(
                        messages = state.messages.take(editedIndex + 1).map {
                            if ((it as? ChatMessage.User)?.id == eid) {
                                it.copy(text = editedText, editedAt = editedAt)
                            } else {
                                it
                            }
                        },
                        editingMessageId = null,
                        editText = "",
                        errorMessage = null,
                    )
                    val cid = conversationId
                    scope.launch {
                        if (cid != null) {
                            conversationRepository?.let { repo ->
                                runCatching {
                                    repo.editUserMessageAndTruncate(cid, eid, editedText, editedAt)
                                }
                            }
                        }
                        // Resend the edited turn through the existing pipeline
                        // (new assistant placeholder + run reconciliation).
                        startSend(isRetry = true)
                    }
                },
                onDismiss = { state = state.copy(editingMessageId = null, editText = "") },
            )
        }

        // Feedback bottom sheet
        if (state.showFeedbackSheet) {
            FeedbackSheet(
                onConfirm = { reasons, comment ->
                    val fid = state.feedbackTargetId ?: ""
                    state = state.copy(
                        messages = state.messages.map {
                            if ((it as? ChatMessage.Assistant)?.id == fid) it.copy(feedback = false) else it
                        },
                        showFeedbackSheet = false, feedbackTargetId = null,
                    )
                    // TODO: persist reasons + comment to Room feedback table
                },
                onDismiss = { state = state.copy(showFeedbackSheet = false, feedbackTargetId = null) },
            )
        }

        // Turn-based voice conversation overlay
        if (voiceOpen) {
            VoiceModeOverlay(
                state = voiceState,
                transcript = voiceTranscript,
                reply = voiceReply,
                errorMessage = voiceError,
                ttsAvailable = ttsPersianAvailable,
                onStartListening = { startVoiceListening() },
                onStopListening = { stopVoiceListening() },
                onStopSpeaking = { stopSpeaking() },
                onReplay = { replayReply() },
                onOpenTtsSettings = { openTtsSettings() },
                onEnd = { endVoiceMode() },
            )
        }
    }
}

// ─── Search mode indicator bar ───────────────────────────────────────────────

/**
 * Compact strip shown below the top bar when search mode is active.
 * Tells the user their next message will trigger the Central Agent's search
 * tools. The ✕ button deactivates search mode without leaving the screen.
 */
@Composable
private fun SearchModeBar(onDismiss: () -> Unit) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(HamsafarShape.lg)
            .background(colors.accent1.copy(alpha = 0.12f))
            .border(1.dp, colors.accent1.copy(alpha = 0.30f), HamsafarShape.lg)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                tint = colors.accent1,
                modifier = Modifier.size(16.dp),
            )
            Text(
                "جست‌وجو فعال است",
                color = colors.accent1,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
            Icon(
                Icons.Default.Close,
                contentDescription = "غیرفعال کردن جستجو",
                tint = colors.muted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

// ─── Pending user action card ────────────────────────────────────────────────

/**
 * Inline card shown while the backend run is blocked on the user. It renders
 * only the details the backend actually supplied: the approve/reject actions
 * appear only when every field the confirm/reject endpoint needs is present;
 * otherwise it shows a truthful waiting state (never a disabled fake action).
 */
@Composable
private fun PendingActionCard(
    confirmation: PendingConfirmation,
    inFlight: Boolean,
    onApprove: () -> Unit,
    onReject: () -> Unit,
) {
    val colors = LocalAppColors.current
    val title: String
    val fallbackBody: String
    when (confirmation.kind) {
        PendingActionKind.CONFIRMATION -> {
            title = "نیاز به تأیید شما"
            fallbackBody = "هم‌سفر می‌خواهد یک اقدام انجام دهد و منتظر تأیید شماست."
        }
        PendingActionKind.DEVICE_ACTION -> {
            title = "اقدام روی دستگاه"
            fallbackBody = "این درخواست برای ادامه به اجرای یک عملیات روی دستگاه نیاز دارد."
        }
        PendingActionKind.USER_INPUT -> {
            title = "نیاز به اطلاعات بیشتر"
            fallbackBody = "هم‌سفر برای ادامه به اطلاعات بیشتری از شما نیاز دارد."
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        GlassCard(modifier = Modifier.fillMaxWidth(), glowColor = colors.accent1) {
            Column(Modifier.padding(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = colors.accent1,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(title, color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    confirmation.summary?.takeIf { it.isNotBlank() } ?: fallbackBody,
                    color = colors.muted,
                    fontSize = 13.sp,
                    lineHeight = 21.sp,
                )
                if (confirmation.kind == PendingActionKind.USER_INPUT) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "پاسخ خود را در کادر پیام بنویسید.",
                        color = colors.muted,
                        fontSize = 12.sp,
                    )
                }
                if (confirmation.canResolve) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(onClick = onReject, enabled = !inFlight, modifier = Modifier.weight(1f)) {
                            Text("رد")
                        }
                        GradientButton(
                            onClick = onApprove,
                            enabled = !inFlight,
                            modifier = Modifier.weight(1f),
                            height = 44.dp,
                        ) {
                            Text(
                                if (inFlight) "در حال ارسال…" else "تأیید",
                                color = colors.buttonText,
                                fontSize = 14.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ─── Top bar ─────────────────────────────────────────────────────────────────

@Composable
private fun ChatTopBar(
    workspaceMode: ChatWorkspaceMode,
    onWorkspaceModeChange: (ChatWorkspaceMode) -> Unit,
    onNewChatClick: () -> Unit,
    onChatMenuClick: () -> Unit,
    onMenuAnchor: (Rect) -> Unit = {},
) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Start side (RTL: right): chat options menu. History lives inside
        // that menu so the top bar keeps the compact design.
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            CircleButton(
                onClick = onChatMenuClick,
                modifier = Modifier.onGloballyPositioned { onMenuAnchor(it.boundsInWindow()) },
            ) {
                Icon(Icons.Default.Menu, "گزینه‌های گفتگو", tint = colors.ink, modifier = Modifier.size(20.dp))
            }
        }
        // Mode selector, exactly centered: chat | search | calendar.
        WorkspaceModeSelector(
            mode = workspaceMode,
            onModeChange = onWorkspaceModeChange,
        )
        // End side (RTL: left): new chat.
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            CircleButton(onClick = onNewChatClick) {
                Icon(Icons.Default.Add, "گفتگوی جدید", tint = colors.ink, modifier = Modifier.size(22.dp))
            }
        }
    }
}

/**
 * Compact three-icon mode selector shared by every conversation context:
 * Planner, Search, and General Chat. Exactly one mode is active at a time.
 * Tapping Search toggles in-chat search mode without navigating away.
 */
@Composable
private fun WorkspaceModeSelector(
    mode: ChatWorkspaceMode,
    onModeChange: (ChatWorkspaceMode) -> Unit,
) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier
            .clip(HamsafarShape.full)
            .background(colors.card.copy(alpha = 0.85f))
            .border(1.dp, colors.line.copy(alpha = 0.6f), HamsafarShape.full)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WorkspaceModeButton(
            icon = Icons.Default.CalendarMonth,
            entry = ChatWorkspaceMode.PLANNER,
            selected = mode == ChatWorkspaceMode.PLANNER,
            onModeChange = onModeChange,
        )
        WorkspaceModeButton(
            icon = Icons.Default.Search,
            entry = ChatWorkspaceMode.SEARCH,
            selected = mode == ChatWorkspaceMode.SEARCH,
            onModeChange = onModeChange,
        )
        WorkspaceModeButton(
            icon = Icons.Default.ChatBubble,
            entry = ChatWorkspaceMode.CHAT,
            selected = mode == ChatWorkspaceMode.CHAT,
            onModeChange = onModeChange,
        )
    }
}

@Composable
private fun WorkspaceModeButton(
    icon: ImageVector,
    entry: ChatWorkspaceMode,
    selected: Boolean,
    onModeChange: (ChatWorkspaceMode) -> Unit,
    dimmed: Boolean = false,
) {
    val colors = LocalAppColors.current
    val tint = when {
        selected -> colors.buttonText
        dimmed -> colors.muted.copy(alpha = 0.55f)
        else -> colors.ink
    }
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(HamsafarShape.full)
            .then(
                if (selected) {
                    Modifier.background(Brush.linearGradient(listOf(colors.accent1, colors.accent2)))
                } else {
                    Modifier
                }
            )
            .clickable { onModeChange(entry) },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, entry.contentDescription, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun CircleButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = LocalAppColors.current
    Box(
        modifier = modifier.size(46.dp).clip(HamsafarShape.full)
            .background(colors.card.copy(alpha = 0.5f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

// ─── Empty state ─────────────────────────────────────────────────────────────

@Composable
private fun ChatEmptyState(
    modifier: Modifier = Modifier,
    importantMessagesCount: Int? = null,
    upcomingTasksCount: Int? = null,
    onChipClick: (String) -> Unit,
    onImportantClick: () -> Unit = {},
    onUpcomingClick: () -> Unit = {},
) {
    val colors = LocalAppColors.current
    val greeting = remember { ChatStateLogic.greetingForHour(LocalDateTime.now().hour) }
    val headline = "امروز چه کاری از من برمی‌آید؟"
    var typedHeadline by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        for (index in 1..headline.length) {
            typedHeadline = headline.substring(0, index)
            kotlinx.coroutines.delay(70)
        }
    }
    Box(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            HamsafarLogo(size = 116.dp)
            Spacer(Modifier.height(16.dp))
            HamsafarWordmark("HAMSAFAR")
            Spacer(Modifier.height(8.dp))
            Text(greeting, color = colors.muted, fontSize = 14.sp)
            Spacer(Modifier.height(4.dp))
            Text(typedHeadline.ifEmpty { " " }, color = colors.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(24.dp))

            // Stats cards
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatsCard(
                    importantMessagesCount?.let { ConversationDates.toPersianDigits(it.toString()) } ?: "—",
                    "پیام مهم",
                    colors.accent1,
                    Modifier.weight(1f),
                    onClick = onImportantClick,
                )
                StatsCard(
                    upcomingTasksCount?.let { ConversationDates.toPersianDigits(it.toString()) } ?: "—",
                    "کار پیش رو",
                    colors.accent2,
                    Modifier.weight(1f),
                    onClick = onUpcomingClick,
                )
            }

            Spacer(Modifier.height(24.dp))

            // Quick suggestions
            Text("پیشنهاد سریع", color = colors.muted, fontSize = 12.sp, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppChip("خلاصه پیام‌های امروز", onClick = { onChipClick("خلاصه پیام‌های امروز") })
                AppChip("کارهای عقب‌افتاده", onClick = { onChipClick("کارهای عقب‌افتاده") })
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppChip("پیدا کردن قرارداد", onClick = { onChipClick("پیدا کردن قرارداد") })
                AppChip("برنامه فردا", onClick = { onChipClick("برنامه فردا") })
            }
        }
    }
}

@Composable
private fun StatsCard(value: String, label: String, color: Color, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val colors = LocalAppColors.current
    GlassCard(
        modifier = modifier.heightIn(min = 76.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        glowColor = color,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 28.sp)
            Text(label, color = colors.muted, fontSize = 12.sp)
        }
    }
}

// ─── Message list ─────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageList(
    messages: List<ChatMessage>,
    modifier: Modifier,
    forceScrollSignal: Int,
    isSending: Boolean,
    onUserTap: (String, Rect?) -> Unit,
    onAsstTap: (String, Rect?) -> Unit,
    questionsAllowed: Boolean = true,
    onFeedback: (String) -> Unit,
    onQuestionSubmit: (String, StructuredQuestion, QuestionAnswerSubmission) -> Unit,
    onLike: (String) -> Unit,
    onDislike: (String) -> Unit,
    onRegenerate: () -> Unit,
    onUserEdit: (String) -> Unit = {},
    onCopy: (String) -> Unit = {},
    onShare: (String) -> Unit = {},
    onSpeak: (String) -> Unit = {},
    speakingMessageId: String? = null,
    reduceMotion: Boolean = false,
) {
    val colors = LocalAppColors.current
    val listState = rememberLazyListState()
    val bubbleBounds = remember { androidx.compose.runtime.mutableStateMapOf<String, Rect>() }
    val scope = rememberCoroutineScope()
    var follow by remember { mutableStateOf(true) }
    val scrollGate = remember { ScrollGate() }
    var previousSize by remember { mutableIntStateOf(0) }

    val isAtBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            if (visible.isEmpty()) {
                true
            } else {
                val last = visible.last()
                ChatAutoScrollLogic.isAtBottom(
                    lastVisibleIndex = last.index,
                    lastItemEndPx = last.offset + last.size,
                    viewportEndPx = info.viewportEndOffset,
                    totalItemCount = info.totalItemsCount,
                )
            }
        }
    }

    // Follow mode: user scroll pauses following; returning to bottom resumes.
    // Programmatic scrolls are ignored so they never cancel following.
    LaunchedEffect(listState) {
        snapshotFlow { isAtBottom }.collect { atBottom ->
            if (scrollGate.depth == 0) {
                if (atBottom) follow = true
                else if (listState.isScrollInProgress) follow = false
            }
        }
    }

    // Bring the newest message fully into view. scrollToItem(lastIndex, 0)
    // alone leaves a tall bubble showing its top, and Int.MAX_VALUE overflows
    // the lazy list offsets, so the remaining overflow is consumed explicitly.
    suspend fun scrollToBottom(animated: Boolean) {
        if (messages.isEmpty()) return
        val lastIndex = messages.lastIndex
        scrollGate.depth++
        try {
            if (animated) {
                listState.animateScrollToItem(lastIndex, 0)
            } else {
                listState.scrollToItem(lastIndex, 0)
            }
            withFrameNanos { }
            val info = listState.layoutInfo
            val lastItem = info.visibleItemsInfo.lastOrNull { it.index == lastIndex } ?: return
            val viewportEnd = info.viewportEndOffset - info.afterContentPadding
            val overflow = lastItem.offset + lastItem.size - viewportEnd
            if (overflow != 0) {
                if (animated) listState.animateScrollBy(overflow.toFloat())
                else listState.scrollBy(overflow.toFloat())
            }
        } finally {
            scrollGate.depth--
        }
    }

    // Send / question submit / retry: resume follow and go to latest.
    LaunchedEffect(forceScrollSignal) {
        if (forceScrollSignal == 0) return@LaunchedEffect
        follow = true
        scrollToBottom(animated = true)
    }

    // Keyboard open/close: re-pin to the latest message when following.
    val imeVisible = WindowInsets.isImeVisible
    LaunchedEffect(imeVisible) {
        if (messages.isEmpty()) return@LaunchedEffect
        withFrameNanos { }
        if (follow) scrollToBottom(animated = false)
    }

    // New messages animate into view; later streaming growth is handled by
    // the overflow follower below.
    LaunchedEffect(messages.size) {
        val isNewMessage = messages.size != previousSize
        val firstLayout = previousSize == 0
        previousSize = messages.size
        if (!isNewMessage) return@LaunchedEffect
        if (firstLayout) scrollToBottom(animated = false)
        else if (follow) scrollToBottom(animated = true)
    }

    // While following, consume exactly the pixels added by new content each
    // frame so the bottom edge stays pinned without re-anchoring jumps.
    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()
            if (lastVisible == null || lastVisible.index < info.totalItemsCount - 1) {
                0
            } else {
                val viewportEnd = info.viewportEndOffset - info.afterContentPadding
                (lastVisible.offset + lastVisible.size - viewportEnd).coerceAtLeast(0)
            }
        }.collect { overflow ->
            if (follow && overflow > 0 && scrollGate.depth == 0) {
                scrollGate.depth++
                try {
                    listState.scrollBy(overflow.toFloat())
                } finally {
                    scrollGate.depth--
                }
            }
        }
    }

    val lastAssistantIndex = messages.indexOfLast { it is ChatMessage.Assistant }

    Box(modifier.fillMaxWidth()) {
        LazyColumn(
            state    = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(messages, key = { _, m ->
                when (m) {
                    is ChatMessage.User      -> m.id
                    is ChatMessage.Assistant -> m.id
                    is ChatMessage.System    -> m.timestamp.toString()
                }
            }) { index, msg ->
                AnimatedVisibility(
                    visible = true,
                    enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(300)) + slideInVertically { it / 2 },
                ) {
                    when (msg) {
                        is ChatMessage.User      -> UserBubble(
                            msg,
                            onTap = { onUserTap(msg.id, bubbleBounds[msg.id]) },
                            onBounds = { bubbleBounds[msg.id] = it },
                            onEdit = { onUserEdit(msg.id) },
                        )
                        is ChatMessage.Assistant -> AssistantBubble(
                            msg,
                            questionsEnabled = questionsAllowed && index == lastAssistantIndex && !isSending,
                            showQuestions = questionsAllowed,
                            onQuestionSubmit = onQuestionSubmit,
                            onTap = { onAsstTap(msg.id, bubbleBounds[msg.id]) },
                            onBounds = { bubbleBounds[msg.id] = it },
                            onLike = { onLike(msg.id) },
                            onDislike = { onDislike(msg.id) },
                            onRegenerate = onRegenerate,
                            onCopy = { onCopy(msg.id) },
                            onShare = { onShare(msg.id) },
                            onSpeak = { onSpeak(msg.id) },
                            isSpeaking = speakingMessageId == msg.id,
                            reduceMotion = reduceMotion,
                        )
                        is ChatMessage.System    -> SystemBubble(msg)
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = !follow && messages.isNotEmpty(),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(200)) + slideInVertically { it },
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(150)),
        ) {
            Row(
                modifier = Modifier.clip(HamsafarShape.full)
                    .background(Brush.linearGradient(listOf(colors.accent1, colors.accent2)))
                    .clickable {
                        follow = true
                        scope.launch { scrollToBottom(animated = true) }
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Default.KeyboardArrowDown, "جدیدترین پیام‌ها", tint = colors.buttonText, modifier = Modifier.size(18.dp))
                Text("جدیدترین پیام‌ها", color = colors.buttonText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

// ─── Bubble components ────────────────────────────────────────────────────────

@Composable
private fun UserBubble(
    msg: ChatMessage.User,
    onTap: () -> Unit,
    onBounds: (Rect) -> Unit = {},
    onEdit: () -> Unit = {},
) {
    val colors = LocalAppColors.current
    // Violet→indigo gradient from the chat design.
    val grad   = Brush.linearGradient(listOf(Color(0xFF7C5CFC), Color(0xFF6366F1)))
    val isQuestionAnswer = msg.text.startsWith("پاسخ به سؤال:")
    val windowWidth = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.width.toDp()
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Column(
            modifier = Modifier.widthIn(
                max = if (isQuestionAnswer) windowWidth * 0.94f else 320.dp
            ).padding(start = if (isQuestionAnswer) 24.dp else 48.dp)
                .onGloballyPositioned { onBounds(it.boundsInWindow()) }
                .pointerInput(Unit) { detectTapGestures(onTap = { onTap() }, onLongPress = { onTap() }) },
            horizontalAlignment = Alignment.End,
        ) {
            Column(
                modifier = Modifier.clip(
                    RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 22.dp, bottomEnd = 6.dp)
                ).background(grad).padding(14.dp)
            ) {
                ChatMarkdown(text = msg.text, textColor = Color.White, isUser = true)
                if (msg.attachments.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        msg.attachments.forEach { attachment ->
                            Row(
                                modifier = Modifier.widthIn(max = 280.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = 0.14f))
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Default.AttachFile,
                                    null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Column {
                                    Text(
                                        attachment.displayName,
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 200.dp),
                                    )
                                    Text(
                                        AttachmentRules.formatSize(attachment.byteSize),
                                        color = Color.White.copy(alpha = 0.7f),
                                        fontSize = 10.sp,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "فایل ضمیمه شد؛ مدل فعلی محتوای فایل را تحلیل نمی‌کند.",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 10.sp,
                    )
                }
                if (msg.editedAt != null) {
                    Text("ویرایش‌شده", color = Color.White.copy(0.6f), fontSize = 10.sp, modifier = Modifier.padding(top = 2.dp))
                }
            }
            // Small edit affordance under the sent bubble.
            Box(
                modifier = Modifier
                    .padding(top = 2.dp, end = 2.dp)
                    .size(28.dp)
                    .clip(HamsafarShape.full)
                    .clickable(onClick = onEdit),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.Edit,
                    contentDescription = "ویرایش پیام",
                    tint = colors.muted,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun AssistantBubble(
    msg: ChatMessage.Assistant,
    questionsEnabled: Boolean,
    onQuestionSubmit: (String, StructuredQuestion, QuestionAnswerSubmission) -> Unit,
    onTap: () -> Unit,
    onLike: () -> Unit,
    onDislike: () -> Unit,
    onRegenerate: () -> Unit,
    onCopy: () -> Unit = {},
    onShare: () -> Unit = {},
    onSpeak: () -> Unit = {},
    isSpeaking: Boolean = false,
    showQuestions: Boolean = true,
    reduceMotion: Boolean = false,
    onBounds: (Rect) -> Unit = {},
) {
    val colors = LocalAppColors.current

    // Calm typewriter reveal: the text advances continuously at a gentle
    // character rate and is only committed on word boundaries, so Persian
    // glyph shaping stays intact and layout updates once per word instead of
    // reshaping on every character. Completed history messages start full.
    // With reduced motion the reveal is skipped and the text appears at once.
    val currentText by rememberUpdatedState(msg.text)
    val currentStreaming by rememberUpdatedState(msg.isStreaming)
    var revealedChars by remember(msg.id) {
        mutableIntStateOf(if (msg.isStreaming && !reduceMotion) 0 else msg.text.length)
    }
    LaunchedEffect(msg.id, reduceMotion) {
        if (reduceMotion) {
            revealedChars = currentText.length
            return@LaunchedEffect
        }
        var progress = revealedChars.toFloat()
        var lastFrameMs = -1L
        while (revealedChars < currentText.length || currentStreaming) {
            withFrameMillis { frameMs ->
                if (lastFrameMs >= 0L) {
                    val dtMs = (frameMs - lastFrameMs).toFloat()
                    val textLength = currentText.length
                    val backlog = (textLength - progress).coerceAtLeast(0f).toInt()
                    val charsPerMs = ChatRevealLogic.speedCharsPerSecond(backlog) / 1000f
                    progress = (progress + dtMs * charsPerMs).coerceAtMost(textLength.toFloat())
                }
                lastFrameMs = frameMs
            }
            val nextReveal = ChatRevealLogic.revealedLength(currentText, progress.toInt())
            if (nextReveal != revealedChars) revealedChars = nextReveal
        }
    }
    // When reduced motion is on and the text grows, show it immediately.
    LaunchedEffect(currentText, reduceMotion) {
        if (reduceMotion) revealedChars = currentText.length
    }
    val revealedSafe = revealedChars.coerceIn(0, msg.text.length)
    val shownText = msg.text.substring(0, revealedSafe)
    val fullyRevealed = revealedSafe >= msg.text.length
    val printing = !reduceMotion && (msg.isStreaming || !fullyRevealed)

    val parsed = remember(msg.id, msg.text, msg.isStreaming) {
        if (msg.isStreaming) {
            ParsedAssistantContent(displayText = msg.text, questions = emptyList())
        } else {
            StructuredQuestionParser.parse(msg.text, msg.id)
        }
    }
    val displayText = if (fullyRevealed || reduceMotion) parsed.displayText else shownText
    val visibleQuestions = if (showQuestions && (fullyRevealed || reduceMotion)) parsed.questions else emptyList()
    val hasQuestions = visibleQuestions.isNotEmpty()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = (if (hasQuestions) Modifier.weight(1f) else Modifier.fillMaxWidth())
                .onGloballyPositioned { onBounds(it.boundsInWindow()) }
                .pointerInput(Unit) { detectTapGestures(onTap = { onTap() }, onLongPress = { onTap() }) }
        ) {
            GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 22.dp, glowColor = colors.accent1) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    if (msg.isStreaming || msg.isStopped) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (msg.isStreaming) StreamingIndicator(reduceMotion)
                            if (msg.isStopped) {
                                if (msg.isStreaming) Spacer(Modifier.width(6.dp))
                                Text("متوقف شد", color = colors.muted, fontSize = 10.sp)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                    if (displayText.isNotBlank()) {
                        val renderedText = if (printing && !msg.isStreaming) "$displayText ▎" else displayText
                        ChatMarkdown(text = renderedText, textColor = colors.ink)
                    } else if (msg.isStreaming) {
                        AnalyzingPlaceholder(reduceMotion = reduceMotion)
                    } else {
                        Text("…", color = colors.ink, fontSize = 15.sp, lineHeight = 29.sp)
                    }
                    visibleQuestions.forEach { question ->
                        Spacer(Modifier.height(10.dp))
                        StructuredQuestionCard(
                            question = question,
                            assistantMessageId = msg.id,
                            enabled = questionsEnabled && !printing,
                            existingAnswer = msg.questionAnswers.firstOrNull { it.questionId == question.id },
                            onSubmit = { submission -> onQuestionSubmit(msg.id, question, submission) },
                        )
                    }
                    // Action row inside the answer card, shown once the answer
                    // has finished streaming and printing.
                    if (!printing) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val likeColor = if (msg.feedback == true) colors.accent1 else colors.muted
                            val dislikeColor = if (msg.feedback == false) MaterialTheme.colorScheme.error else colors.muted
                            // RTL order (visual right→left): copy, like, dislike,
                            // regenerate, read aloud, share.
                            AssistantActionIcon(Icons.Default.ContentCopy, "کپی پاسخ", colors.muted, onCopy)
                            AssistantActionIcon(Icons.Default.ThumbUp, "پسندیدم", likeColor, onLike)
                            AssistantActionIcon(Icons.Default.ThumbDown, "نپسندیدم", dislikeColor, onDislike)
                            AssistantActionIcon(Icons.Default.Refresh, "تولید مجدد پاسخ", colors.muted, onRegenerate)
                            AssistantActionIcon(
                                Icons.Default.VolumeUp,
                                if (isSpeaking) "توقف خواندن" else "خواندن پاسخ",
                                if (isSpeaking) colors.accent1 else colors.muted,
                                onSpeak,
                            )
                            AssistantActionIcon(Icons.Default.Share, "اشتراک‌گذاری پاسخ", colors.muted, onShare)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantActionIcon(
    icon: ImageVector,
    description: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(HamsafarShape.full)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun StreamingIndicator(reduceMotion: Boolean = false) {
    if (reduceMotion) {
        Text("●", color = LocalAppColors.current.accent1, fontSize = 10.sp)
        return
    }
    val transition = rememberInfiniteTransition(label = "spin")
    val alpha by transition.animateFloat(0.3f, 1f, infiniteRepeatable(tween(1000), RepeatMode.Reverse), label = "a")
    Text("●", color = LocalAppColors.current.accent1.copy(alpha), fontSize = 10.sp)
}

/** Shimmering "analyzing" text shown while the answer has not produced text yet. */
@Composable
private fun AnalyzingPlaceholder(reduceMotion: Boolean = false) {
    val colors = LocalAppColors.current
    if (reduceMotion) {
        Text(
            text = "در حال تحلیل پیام‌ها…",
            color = colors.muted,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
        )
        return
    }
    val transition = rememberInfiniteTransition(label = "analyzing")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep",
    )
    val brush = remember(sweep) {
        Brush.linearGradient(
            colors = listOf(colors.muted.copy(alpha = 0.55f), colors.ink, colors.muted.copy(alpha = 0.55f)),
            start = Offset(sweep * 720f - 360f, 0f),
            end = Offset(sweep * 720f, 0f),
        )
    }
    Text(
        text = "در حال تحلیل پیام‌ها…",
        style = TextStyle(
            brush = brush,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
        ),
    )
}

@Composable
private fun SystemBubble(msg: ChatMessage.System) {
    val colors = LocalAppColors.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        Text(
            text     = msg.text,
            color    = colors.muted,
            fontSize = 12.sp,
            modifier = Modifier.padding(vertical = 4.dp)
                .clip(HamsafarShape.full)
                .background(colors.card.copy(0.5f))
                .padding(horizontal = 16.dp, vertical = 6.dp),
        )
    }
}

// ─── Input bar ───────────────────────────────────────────────────────────────

@Composable
private fun ChatInputBar(
    text: String,
    isSending: Boolean,
    attachments: List<ChatAttachment>,
    isComposerListening: Boolean,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onVoiceClick: () -> Unit,
    onMicClick: () -> Unit,
    onAttachmentClick: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    reduceMotion: Boolean = false,
) {
    val colors = LocalAppColors.current
    val action = ChatStateLogic.composerAction(isSending = isSending, text = text)
    val stopAlpha: Float = if (reduceMotion) 1f else {
        val transition = rememberInfiniteTransition(label = "p")
        val animated by transition.animateFloat(
            0.6f, 1f,
            infiniteRepeatable(tween(1400), RepeatMode.Reverse),
            label = "pa",
        )
        animated
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        // Selected attachments (metadata only; bytes stay in content URIs).
        if (attachments.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                attachments.forEach { attachment ->
                    ComposerAttachmentChip(
                        attachment = attachment,
                        onRemove = { onRemoveAttachment(attachment.id) },
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
        ) {
            // The input capsule
            Box(
                modifier = Modifier.weight(1f).height(56.dp)
                    .drawBehind {
                        // Rotating border
                        val radius = size.height / 2
                        drawRoundRect(
                            brush = Brush.sweepGradient(
                                listOf(colors.accent1, colors.accent2, colors.gold, colors.accent1),
                                center = Offset(size.width / 2, size.height / 2),
                            ),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()),
                        )
                    }
                    .padding(2.dp)
                    .clip(HamsafarShape.full)
                    .background(colors.card),
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Default.Add,
                        "افزودن پیوست",
                        tint = colors.muted,
                        modifier = Modifier.size(20.dp).clickable(onClick = onAttachmentClick),
                    )
                    Spacer(Modifier.width(8.dp))
                    BasicTextField(
                        value       = text,
                        onValueChange = onTextChange,
                        enabled     = !isSending,
                        textStyle   = MaterialTheme.typography.bodyMedium.copy(color = colors.ink),
                        modifier    = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (text.isEmpty()) Text(
                                when {
                                    isSending -> "هم‌سفر در حال پاسخ است…"
                                    isComposerListening -> "در حال شنیدن…"
                                    else -> "هرچه می‌خواهی بپرس"
                                },
                                color = colors.muted, fontSize = 14.sp,
                            )
                            inner()
                        },
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        Icons.Default.Mic,
                        "تبدیل گفتار به متن",
                        tint = if (isComposerListening) colors.accent1 else colors.muted,
                        modifier = Modifier.size(20.dp).clickable(onClick = onMicClick),
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            // Send / Voice / Stop action (stable 52dp slot in every state)
            Box(
                modifier = Modifier.size(52.dp).clip(HamsafarShape.full).clickable {
                    when (action) {
                        ChatComposerAction.STOP -> onStop()
                        ChatComposerAction.SEND -> onSend()
                        ChatComposerAction.VOICE -> onVoiceClick()
                    }
                },
                contentAlignment = Alignment.Center,
            ) {
                when (action) {
                    ChatComposerAction.STOP -> {
                        // Stop button (pulsing unless reduced motion is on)
                        Box(
                            modifier = Modifier.fillMaxSize().background(
                                Brush.radialGradient(listOf(colors.accent1.copy(stopAlpha), colors.accent2.copy(stopAlpha)))
                            ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Default.Stop, "توقف", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                    }
                    ChatComposerAction.SEND -> {
                        Box(
                            modifier = Modifier.fillMaxSize().background(
                                Brush.linearGradient(listOf(colors.accent1, colors.accent2))
                            ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Default.Send, "ارسال", tint = colors.buttonText, modifier = Modifier.size(22.dp))
                        }
                    }
                    ChatComposerAction.VOICE -> {
                        Box(
                            modifier = Modifier.fillMaxSize().background(
                                Brush.linearGradient(listOf(colors.accent1, colors.accent2))
                            ),
                            contentAlignment = Alignment.Center,
                        ) {
                            VoiceWaveActionIcon(tint = colors.buttonText)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComposerAttachmentChip(attachment: ChatAttachment, onRemove: () -> Unit) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier.clip(HamsafarShape.full).background(colors.card)
            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.AttachFile, null, tint = colors.accent1, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Column {
            Text(
                attachment.displayName,
                color = colors.ink,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp),
            )
            Text(
                AttachmentRules.formatSize(attachment.byteSize),
                color = colors.muted,
                fontSize = 10.sp,
            )
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.Default.Close,
            "حذف پیوست",
            tint = colors.muted,
            modifier = Modifier.size(16.dp).clickable(onClick = onRemove),
        )
        Spacer(Modifier.width(4.dp))
    }
}

/** Restrained voice-wave glyph for the empty-composer action. */
@Composable
private fun VoiceWaveActionIcon(tint: Color) {
    Canvas(Modifier.size(24.dp)) {
        val heights = floatArrayOf(0.35f, 0.65f, 1f, 0.65f, 0.35f)
        val slot = size.width / heights.size
        heights.forEachIndexed { index, fraction ->
            val barWidth = slot * 0.34f
            val barHeight = (size.height * fraction).coerceAtLeast(2f)
            drawRoundRect(
                color = tint,
                topLeft = Offset(index * slot + (slot - barWidth) / 2f, (size.height - barHeight) / 2f),
                size = androidx.compose.ui.geometry.Size(barWidth, barHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

// ─── Context menus ────────────────────────────────────────────────────────────

// ─── Anchored popup menus ─────────────────────────────────────────────────────

/** Positions a popup next to its anchor rect, clamped inside the window. */
private class AnchoredPositionProvider(
    private val anchor: Rect,
    private val alignEnd: Boolean,
    private val below: Boolean,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: androidx.compose.ui.unit.IntRect,
        windowSize: androidx.compose.ui.unit.IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: androidx.compose.ui.unit.IntSize,
    ): androidx.compose.ui.unit.IntOffset {
        val margin = 24
        val maxX = (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin)
        var x = if (alignEnd) anchor.right.toInt() - popupContentSize.width else anchor.left.toInt()
        x = x.coerceIn(margin, maxX)
        val gap = 20
        val belowY = anchor.bottom.toInt() + gap
        val aboveY = anchor.top.toInt() - popupContentSize.height - gap
        var y = if (below) belowY else aboveY
        if (y < margin) y = belowY
        if (y + popupContentSize.height > windowSize.height - margin) y = aboveY
        val maxY = (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin)
        y = y.coerceIn(margin, maxY)
        return androidx.compose.ui.unit.IntOffset(x, y)
    }
}

/**
 * Small menu popup anchored to the tapped bubble/icon instead of a
 * full-screen centered overlay. Dismisses on outside tap or back.
 */
@Composable
private fun AnchoredPopupMenu(
    anchor: Rect?,
    alignEnd: Boolean = true,
    below: Boolean = false,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val rect = anchor ?: return
    val provider = remember(rect, alignEnd, below) { AnchoredPositionProvider(rect, alignEnd, below) }
    // Brief scale/fade entrance so the popup feels attached to its anchor.
    var shown by remember(rect) { mutableStateOf(false) }
    LaunchedEffect(rect) { shown = true }
    Popup(
        popupPositionProvider = provider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true),
    ) {
        androidx.compose.animation.AnimatedVisibility(
            visible = shown,
            enter = androidx.compose.animation.fadeIn(tween(180)) +
                androidx.compose.animation.scaleIn(initialScale = 0.92f, animationSpec = tween(220, easing = FastOutSlowInEasing)),
            exit = androidx.compose.animation.fadeOut(tween(120)),
        ) {
            content()
        }
    }
}

@Composable
private fun BoxScope.MessageContextOverlay(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxSize()
            .background(Color.Black.copy(0.55f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun UserMessageMenu(
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    GlassCard(modifier = Modifier.width(236.dp), surfaceColorOverride = LocalAppColors.current.card) {
        Column(Modifier.padding(8.dp)) {
            MenuRow(Icons.Default.Edit,        "ویرایش", LocalAppColors.current.accent1,  onEdit)
            MenuRow(Icons.Default.ContentCopy, "کپی",    LocalAppColors.current.muted,    onCopy)
            androidx.compose.material3.HorizontalDivider(color = LocalAppColors.current.line, modifier = Modifier.padding(vertical = 4.dp))
            MenuRow(Icons.Default.Delete,      "حذف",    MaterialTheme.colorScheme.error, onDelete)
        }
    }
}

@Composable
private fun AssistantMessageMenu(
    onCopy: () -> Unit,
    onRegenerate: () -> Unit,
    onDislike: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    GlassCard(modifier = Modifier.width(236.dp), surfaceColorOverride = colors.card) {
        Column(Modifier.padding(8.dp)) {
            MenuRow(Icons.Default.ContentCopy, "کپی متن",        colors.muted,   onCopy)
            MenuRow(Icons.Default.Refresh,     "از سرگیری پاسخ", colors.accent1, onRegenerate)
            androidx.compose.material3.HorizontalDivider(color = colors.line, modifier = Modifier.padding(vertical = 4.dp))
            MenuRow(Icons.Default.FavoriteBorder, "بازخورد",     colors.accent2, onDislike)
        }
    }
}

/** Centered confirmation before deleting the active conversation. */
@Composable
private fun BoxScope.DeleteConversationConfirmOverlay(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = LocalAppColors.current
    MessageContextOverlay(onDismiss = onDismiss) {
        GlassCard(modifier = Modifier.fillMaxWidth().padding(32.dp)) {
            Column(Modifier.padding(20.dp)) {
                Text("حذف گفتگو", color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    "این گفتگو و همهٔ پیام‌هایش برای همیشه حذف می‌شود. کارها و برنامه‌های ثبت‌شده دست نمی‌خورند.",
                    color = colors.muted,
                    fontSize = 13.sp,
                    lineHeight = 21.sp,
                )
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("انصراف") }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = onConfirm) {
                        Text("حذف", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(HamsafarShape.sm).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, label, tint = color, modifier = Modifier.size(18.dp))
        Text(label, color = LocalAppColors.current.ink, fontSize = 14.sp)
    }
}

// ─── Edit overlay ─────────────────────────────────────────────────────────────

@Composable
private fun BoxScope.EditMessageOverlay(
    text: String,
    onTextChange: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black.copy(0.55f)).clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth().padding(32.dp)) {
            Column(Modifier.padding(20.dp)) {
                Text("ویرایش پیام", color = LocalAppColors.current.ink, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text("پاسخ‌های بعد از این پیام دوباره تولید می‌شوند", color = LocalAppColors.current.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier.fillMaxWidth().clip(HamsafarShape.md)
                        .background(LocalAppColors.current.chip).padding(12.dp)
                ) {
                    BasicTextField(
                        value = text,
                        onValueChange = onTextChange,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = LocalAppColors.current.ink),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("انصراف") }
                    Spacer(Modifier.width(8.dp))
                    GradientButton(onClick = onSave, modifier = Modifier.width(160.dp), height = 44.dp) {
                        Text("ذخیره و ارسال مجدد", color = LocalAppColors.current.buttonText, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

// ─── Feedback sheet ───────────────────────────────────────────────────────────

@Composable
private fun BoxScope.FeedbackSheet(
    onConfirm: (List<String>, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors   = LocalAppColors.current
    val reasons  = listOf("نادرست بود", "ناقص بود", "بی‌ربط بود", "طولانی بود", "لحن مناسب نبود")
    val selected = remember { mutableStateOf(setOf<String>()) }
    var comment  by remember { mutableStateOf("") }

    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black.copy(0.5f)).clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        GlassCard(cornerRadius = 30.dp, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp)) {
                Text("چه چیزی خوب نبود؟", color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    reasons.take(3).forEach { r ->
                        AppChip(r, selected = r in selected.value, onClick = {
                            selected.value = if (r in selected.value) selected.value - r else selected.value + r
                        }, modifier = Modifier.weight(1f))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    reasons.drop(3).forEach { r ->
                        AppChip(r, selected = r in selected.value, onClick = {
                            selected.value = if (r in selected.value) selected.value - r else selected.value + r
                        })
                    }
                }
                BasicTextField(
                    value = comment, onValueChange = { comment = it },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.ink),
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp).clip(HamsafarShape.md)
                        .background(colors.chip).padding(12.dp),
                    decorationBox = { inner ->
                        if (comment.isEmpty()) Text("توضیح بیشتر (اختیاری)", color = colors.muted, fontSize = 13.sp)
                        inner()
                    },
                )
                // No backend feedback endpoint exists yet and there is no
                // durable feedback table, so we only keep this in the current
                // session and say so instead of claiming it was saved.
                Text(
                    "بازخورد فعلاً فقط در همین نشست نگه داشته می‌شود.",
                    color = colors.muted, fontSize = 11.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("انصراف") }
                    GradientButton(onClick = { onConfirm(selected.value.toList(), comment) }, modifier = Modifier.weight(1f), height = 48.dp) {
                        Text("ثبت بازخورد", color = colors.buttonText)
                    }
                }
            }
        }
    }
}

private class ScrollGate {
    var depth: Int = 0
}

/**
 * System reduced-motion proxy: an animator duration scale of 0 (accessibility
 * tooling / developer options) disables the decorative chat animations while
 * keeping every action usable.
 */
@Composable
private fun rememberSystemReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
}

private fun ChatRecoveryResult.WaitingForUser.toPendingConfirmation() = PendingConfirmation(
    runId = runId,
    conversationId = conversationId,
    invocationId = invocationId,
    status = status,
    confirmationId = confirmationId,
    boundInputHash = boundInputHash,
    token = token,
    summary = summary,
)
