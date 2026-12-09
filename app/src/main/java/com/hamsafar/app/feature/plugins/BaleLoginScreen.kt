package com.hamsafar.app.feature.plugins

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.SystemClock
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.hamsafar.app.HamsafarApplication
import com.hamsafar.app.ai.BaleAiAnalysisScheduler
import com.hamsafar.app.ai.BaleAiAnalysisWorker
import com.hamsafar.app.data.ai.AiProviderConfig
import com.hamsafar.app.core.ui.GradientButton
import com.hamsafar.app.core.ui.HamsafarLogo
import com.hamsafar.app.core.ui.GlassCard
import com.hamsafar.app.domain.plugins.BaleChatSummary
import com.hamsafar.app.domain.plugins.BaleSyncCompletion
import com.hamsafar.app.domain.plugins.BaleSyncCoordinator
import com.hamsafar.app.domain.plugins.BaleSyncIdentity
import com.hamsafar.app.domain.plugins.BaleSyncProgress
import com.hamsafar.app.domain.plugins.BaleSyncResult
import com.hamsafar.app.theme.LocalAppColors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.coroutines.resume
import java.text.DateFormat
import java.util.Date

private const val MAX_CHATS_PER_SYNC_RUN = 15

/**
 * Full-screen official Bale WebView. The same WebView is retained for login, chat permission,
 * visible-DOM extraction and manual incremental sync; no second WebView/profile is created.
 */
@Composable
fun BaleLoginScreen(
    viewModel: BaleConnectionViewModel,
    selectionViewModel: BaleChatSelectionViewModel,
    syncCoordinator: BaleSyncCoordinator,
    onBack: () -> Unit,
    onSyncFinished: () -> Unit
) {
    val colors = LocalAppColors.current
    val connectionState by viewModel.uiState.collectAsState()
    val selectionState by selectionViewModel.uiState.collectAsState()
    val syncRequest by syncCoordinator.activeRequest.collectAsState()
    val syncProgress by syncCoordinator.progress.collectAsState()
    val context = LocalContext.current
    val application = context.applicationContext as HamsafarApplication

    var webView by remember { mutableStateOf<WebView?>(null) }
    var pageLoaded by remember { mutableStateOf(false) }
    var pageError by remember { mutableStateOf<String?>(null) }
    var pageProgress by remember { mutableStateOf(0) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var listenerAvailable by remember { mutableStateOf(false) }
    var pageStartedAt by remember { mutableStateOf(0L) }
    var activeChatId by remember { mutableStateOf<String?>(null) }
    var activeSourceKey by remember { mutableStateOf<String?>(null) }
    var latestRouteSourceKey by remember { mutableStateOf<String?>(null) }
    var pendingSourceKey by remember { mutableStateOf<String?>(null) }
    var pendingAutoSyncChatId by remember { mutableStateOf<String?>(null) }
    var lastAutoSyncAt by remember { mutableStateOf(0L) }
    var isExtractingMessages by remember { mutableStateOf(false) }
    var isDiscoveringChats by remember { mutableStateOf(false) }
    var showChatManager by remember { mutableStateOf(false) }
    var discoverAfterLanding by remember { mutableStateOf(false) }
    var activeBatchRequestId by remember { mutableStateOf<String?>(null) }
    var handledBatchRequestId by remember { mutableStateOf<String?>(null) }
    val lastConsoleDiagnosticAt = remember { mutableMapOf<String, Long>() }

    LaunchedEffect(Unit) { viewModel.prepareForConnect() }

    // Immersive mode gives the provider WebView the complete usable screen. System bars return on exit.
    val activity = context.findActivity()
    val selectedChatCount = selectionState.chats.count { it.isSelected }

    DisposableEffect(activity) {
        val window = activity?.window
        val previousDecorFits = true
        val controller = window?.let { WindowInsetsControllerCompat(it, it.decorView) }
        val barsWereVisible = window?.let {
            androidx.core.view.ViewCompat.getRootWindowInsets(it.decorView)
                ?.isVisible(WindowInsetsCompat.Type.systemBars())
        } ?: true
        if (window != null && controller != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (window != null && controller != null) {
                WindowCompat.setDecorFitsSystemWindows(window, previousDecorFits)
                if (barsWereVisible) controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Opening the connector never starts a batch or jumps to a selected chat. Sync is user-triggered.

    // Login and chat content are private; preserve screenshot/recents protection.
    DisposableEffect(activity) {
        val hadSecureFlag = activity?.window?.attributes?.flags
            ?.let { flags -> flags and WindowManager.LayoutParams.FLAG_SECURE != 0 } ?: false
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            if (!hadSecureFlag) activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    val latestWebView = rememberUpdatedState(webView)
    DisposableEffect(Unit) {
        onDispose {
            latestWebView.value?.let { browser ->
                browser.onPause()
                browser.stopLoading()
                browser.webChromeClient = null
                browser.removeJavascriptInterface("HamsafarBaleBridge")
                browser.removeAllViews()
                browser.destroy()
            }
            webView = null
        }
    }

    fun handleWebViewBack() {
        (activeBatchRequestId ?: syncRequest?.id)?.let { requestId ->
            syncCoordinator.cancel(requestId, "بررسی تازه بله با بازگشت کاربر متوقف شد.")
            activeBatchRequestId = null
            onBack()
            return
        }
        val browser = webView
        if (browser?.canGoBack() == true) browser.goBack() else onBack()
    }
    BackHandler(enabled = showChatManager) { showChatManager = false }
    BackHandler(enabled = !showChatManager) { handleWebViewBack() }

    fun discoverVisibleChats() {
        val browser = webView
        if (!pageLoaded || browser == null || isDiscoveringChats) return
        isDiscoveringChats = true
        val discoveryStartedAt = SystemClock.elapsedRealtime()
        browser.evaluateJavascript(BaleDomReader.DISCOVER_CHATS_SCRIPT) { raw ->
            isDiscoveringChats = false
            application.container.telemetryTracker.diagnostic(
                "bale", "performance", "DOM_CHAT_DISCOVERY_MS", "info",
                (SystemClock.elapsedRealtime() - discoveryStartedAt).coerceAtLeast(0L)
            )
            selectionViewModel.saveDiscoveredChatsFromWebView(raw)
            statusMessage = "گفتگوهای قابل مشاهده شناسایی شدند؛ برای هر گفتگو مجوز را جداگانه فعال کن."
        }
    }

    fun openAllChatList() {
        val browser = webView ?: return
        discoverAfterLanding = true
        statusMessage = "در حال بازگشت به فهرست اصلی گفتگوهای بله…"
        browser.loadUrl(BaleWebProfileManager.BASE_URL)
    }

    LaunchedEffect(pageLoaded, discoverAfterLanding) {
        if (pageLoaded && discoverAfterLanding) {
            delay(700L)
            discoverVisibleChats()
            discoverAfterLanding = false
        }
    }

    fun startSync(
        chatId: String,
        automatic: Boolean,
        retry: Int = 0,
        onComplete: ((BaleSyncResult?) -> Unit)? = null
    ) {
        val browser = webView
        if (!pageLoaded || browser == null || activeChatId != chatId) {
            onComplete?.invoke(null)
            return
        }
        if (isExtractingMessages || selectionState.isSyncing) {
            if (automatic) pendingAutoSyncChatId = chatId
            onComplete?.invoke(null)
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (automatic && retry == 0 && now - lastAutoSyncAt < 3_000L) {
            // Defer a fresh mutation notice instead of leaving a pending ID with no active sync
            // to drain it. Retry attempts bypass this throttle below.
            val delay = (3_050L - (now - lastAutoSyncAt)).coerceAtLeast(250L)
            browser.postDelayed({
                if (activeChatId == chatId) startSync(chatId, automatic = true, retry = 0, onComplete = onComplete)
                else onComplete?.invoke(null)
            }, delay)
            return
        }
        if (automatic) lastAutoSyncAt = now
        isExtractingMessages = true
        val extractionStartedAt = SystemClock.elapsedRealtime()
        statusMessage = if (automatic) "گفتگوی باز شناسایی شد؛ پیام‌های قابل مشاهده در حال به‌روزرسانی هستند…"
            else "در حال خواندن پیام‌های قابل مشاهده…"
        browser.evaluateJavascript(BaleDomReader.READ_VISIBLE_MESSAGES_SCRIPT) { raw ->
            val extractionElapsed = (SystemClock.elapsedRealtime() - extractionStartedAt).coerceAtLeast(0L)
            android.util.Log.i("HamsafarBale", "DOM_MESSAGE_EXTRACTION_MS=$extractionElapsed")
            application.container.telemetryTracker.diagnostic(
                "bale", "performance", "DOM_MESSAGE_EXTRACTION_MS", "info", extractionElapsed
            )
            if (activeChatId != chatId) {
                isExtractingMessages = false
                application.container.telemetryTracker.diagnostic(
                    "bale", "dom", "DOM_SYNC_STALE_ROUTE_DROPPED", "info"
                )
                onComplete?.invoke(null)
                return@evaluateJavascript
            }
            selectionViewModel.syncVisibleMessagesFromWebView(chatId, raw) { result ->
                isExtractingMessages = false
                statusMessage = if (result != null) {
                    "${result.insertedCount} پیام جدید ذخیره شد؛ ${result.ignoredCount} مورد تکراری یا خارج از بازه نادیده گرفته شد."
                } else {
                    selectionViewModel.uiState.value.message
                        ?: "استخراج این لحظه کامل نشد؛ پس از آماده‌شدن پیام‌ها دوباره تلاش می‌کنیم."
                }
                if (result == null && retry < 5 && activeChatId == chatId) {
                    val retryDelay = when (retry) {
                        0 -> 1_200L
                        1 -> 2_400L
                        2 -> 4_500L
                        3 -> 7_000L
                        else -> 10_000L
                    }
                    statusMessage = "در انتظار بارگذاری پیام‌های بله؛ تلاش دوباره ${retry + 1} از ۵…"
                    browser.postDelayed({
                        if (activeChatId == chatId) startSync(chatId, automatic = automatic, retry = retry + 1, onComplete = onComplete)
                        else onComplete?.invoke(null)
                    }, retryDelay)
                } else {
                    val pendingChatId = pendingAutoSyncChatId
                    if (pendingChatId != null && activeChatId == pendingChatId) {
                        pendingAutoSyncChatId = null
                        browser.postDelayed({ startSync(pendingChatId, true) }, 3_100L)
                    }
                    onComplete?.invoke(result)
                }
            }
        }
    }

    fun syncCurrentChat(chat: BaleChatSummary) {
        if (activeChatId != chat.id) {
            statusMessage = "برای همگام‌سازی، همین گفتگو را در پنجره بله باز کن. شناسایی گفتگو به‌صورت خودکار انجام می‌شود."
            return
        }
        startSync(chat.id, automatic = false)
    }

    fun handleBridgeEvent(event: BaleBridgeEvent) {
        val candidate = event.candidate
        when (event.type) {
            "active_chat" -> {
                latestRouteSourceKey = candidate.sourceKey
                if (candidate.sourceKey == activeSourceKey) {
                    val existingChatId = BaleSyncIdentity.chatId(candidate.sourceKey)
                    activeChatId = existingChatId
                    val alreadySelected = selectionViewModel.uiState.value.chats.firstOrNull { it.id == existingChatId }?.isSelected == true
                    if (alreadySelected && activeBatchRequestId == null) {
                        webView?.postDelayed({ startSync(existingChatId, automatic = true) }, 700L)
                    }
                    return
                }
                if (candidate.sourceKey == pendingSourceKey) return
                pendingSourceKey = candidate.sourceKey
                selectionViewModel.discoverFromWebView(candidate) { chatId ->
                    if (pendingSourceKey == candidate.sourceKey) pendingSourceKey = null
                    if (chatId != null) {
                        if (latestRouteSourceKey == candidate.sourceKey) {
                            pendingAutoSyncChatId = null
                            activeSourceKey = candidate.sourceKey
                            activeChatId = chatId
                            val isSelected = selectionViewModel.uiState.value.chats.firstOrNull { it.id == chatId }?.isSelected == true
                            statusMessage = if (isSelected) {
                                "«${candidate.title.take(32)}» شناسایی شد؛ چون قبلاً مجاز کرده‌ای، پیام‌های قابل مشاهده همگام می‌شوند."
                            } else {
                                "«${candidate.title.take(32)}» شناسایی شد؛ هنوز مجاز نیست. برای اجازه، آن را در فهرست گفتگوها انتخاب کن."
                            }
                            if (isSelected && activeBatchRequestId == null) {
                                webView?.postDelayed({ startSync(chatId, automatic = true) }, 900L)
                            }
                        } else {
                            statusMessage = "«${candidate.title.take(32)}» شناسایی شد؛ گفتگوی فعلی تغییر کرده است."
                        }
                        application.container.telemetryTracker.trackAction("bale", "chat_discovered")
                        android.util.Log.i("HamsafarBale", "ACTIVE_CHAT_ROUTE_DETECTED")
                        application.container.telemetryTracker.diagnostic(
                            "bale", "dom", "ACTIVE_CHAT_ROUTE_DETECTED", "info"
                        )
                    } else {
                        statusMessage = "شناسه پایدار گفتگوی باز ذخیره نشد؛ هیچ مجوزی ثبت نشد."
                    }
                }
            }
            "messages_updated" -> {
                val selectedActive = activeChatId?.let { id -> selectionViewModel.uiState.value.chats.firstOrNull { it.id == id }?.isSelected } == true
                if (activeBatchRequestId == null && selectedActive && candidate.sourceKey == activeSourceKey) {
                    activeChatId?.let { startSync(it, automatic = true) }
                }
            }
            "chat_closed" -> {
                if (candidate.sourceKey == activeSourceKey &&
                    (latestRouteSourceKey == null || latestRouteSourceKey == candidate.sourceKey)
                ) {
                    activeChatId = null
                    activeSourceKey = null
                    latestRouteSourceKey = null
                    pendingAutoSyncChatId = null
                    statusMessage = "از گفتگوی قبلی خارج شدی؛ هم‌سفر منتظر گفتگوی بعدی است."
                }
            }
        }
    }

    // A user command from the assistant opens this foreground WebView and refreshes only
    // previously selected/authorized chats. WorkManager is used for AI analysis, never WebView scraping.
    LaunchedEffect(syncRequest?.id) {
        val request = syncRequest ?: return@LaunchedEffect
        if (handledBatchRequestId == request.id) return@LaunchedEffect
        val readyState = withTimeoutOrNull(60_000L) {
            snapshotFlow {
                when {
                    connectionState.profilesChecked && !connectionState.profilesSupported -> -1
                    pageError != null -> -1
                    pageLoaded && !listenerAvailable -> -1
                    pageLoaded && connectionState.webSessionState == "login_required" -> -1
                    pageLoaded && listenerAvailable && connectionState.webSessionAuthenticated && !connectionState.isPreparing -> 1
                    else -> 0
                }
            }.first { it != 0 }
        } ?: 0
        if (readyState != 1) {
            val reason = when {
                readyState == -1 -> pageError ?: connectionState.message
                    ?: "امکان امن اجرای WebView در این دستگاه آماده نیست؛ Android System WebView را بررسی کن."
                else -> "بارگذاری WebView بله در زمان مجاز کامل نشد؛ اتصال اینترنت را بررسی کن."
            }
            statusMessage = reason
            syncCoordinator.complete(
                BaleSyncCompletion(
                    requestId = request.id,
                    conversationId = request.conversationId,
                    originalUserText = request.originalUserText,
                    selectedChatCount = 0,
                    syncedChatCount = 0,
                    insertedMessageCount = 0,
                    skippedChatCount = 0,
                    analysisEnabled = AiProviderConfig.current.canAnalyzeBaleMessages,
                    analysisSucceeded = false,
                    errorMessage = reason,
                    targetChatId = request.targetChatId,
                    targetChatTitle = request.targetChatTitle,
                    isAutomatic = request.isAutomatic
                )
            )
            if (!request.isAutomatic) onSyncFinished()
            return@LaunchedEffect
        }
        val browser = webView
        if (browser == null) {
            val reason = "پنجره امن بله آماده نیست؛ دوباره وارد اتصال بله شو."
            syncCoordinator.complete(
                BaleSyncCompletion(
                    requestId = request.id,
                    conversationId = request.conversationId,
                    originalUserText = request.originalUserText,
                    selectedChatCount = 0,
                    syncedChatCount = 0,
                    insertedMessageCount = 0,
                    skippedChatCount = 0,
                    analysisEnabled = AiProviderConfig.current.canAnalyzeBaleMessages,
                    analysisSucceeded = false,
                    errorMessage = reason,
                    targetChatId = request.targetChatId,
                    targetChatTitle = request.targetChatTitle,
                    isAutomatic = request.isAutomatic
                )
            )
            if (!request.isAutomatic) onSyncFinished()
            return@LaunchedEffect
        }
        handledBatchRequestId = request.id
        activeBatchRequestId = request.id
        pendingAutoSyncChatId = null

        val allTargets = runCatching { selectionViewModel.loadSelectedChatTargets() }.getOrElse {
            emptyList()
        }
        val targets = request.targetChatId?.let { targetId -> allTargets.filter { it.id == targetId } } ?: allTargets
        val selectedCount = targets.size
        if (targets.isEmpty()) {
            statusMessage = if (request.targetChatId != null) {
                "گفتگوی «${request.targetChatTitle.orEmpty().take(80)}» دیگر در فهرست گفتگوهای مجاز نیست یا مسیر امن آن ثبت نشده است. ابتدا آن را در بله باز و دوباره مجاز کن."
            } else {
                "هنوز گفتگوی مجازی برای بررسی ثبت نشده است. به فهرست اصلی بله برو، گفتگوهای قابل مشاهده را شناسایی کن و مجوز هرکدام را جداگانه انتخاب کن."
            }
            syncCoordinator.complete(
                BaleSyncCompletion(
                    requestId = request.id,
                    conversationId = request.conversationId,
                    originalUserText = request.originalUserText,
                    selectedChatCount = 0,
                    syncedChatCount = 0,
                    insertedMessageCount = 0,
                    skippedChatCount = 0,
                    analysisEnabled = AiProviderConfig.current.canAnalyzeBaleMessages,
                    analysisSucceeded = false,
                    errorMessage = statusMessage,
                    targetChatId = request.targetChatId,
                    targetChatTitle = request.targetChatTitle,
                    isAutomatic = request.isAutomatic
                )
            )
            activeBatchRequestId = null
            if (!request.isAutomatic) onSyncFinished()
            return@LaunchedEffect
        }

        var syncedChats = 0
        var insertedMessages = 0
        var skippedChats = 0
        var operationError: String? = null
        val boundedTargets = targets.take(MAX_CHATS_PER_SYNC_RUN)

        for ((index, target) in boundedTargets.withIndex()) {
            if (syncCoordinator.activeRequest.value?.id != request.id) break
            val targetUrl = target.sourceKey?.let(BaleSyncIdentity::webUrl)
            if (targetUrl == null) {
                skippedChats++
                operationError = "مسیر امن بعضی گفتگوهای قدیمی ذخیره نشده است؛ آن گفتگوها را یک‌بار در بله باز کن تا مسیرشان به‌روزرسانی شود."
                syncCoordinator.updateProgress(
                    BaleSyncProgress(
                        requestId = request.id,
                        totalChats = selectedCount,
                        completedChats = index + 1,
                        insertedMessages = insertedMessages,
                        currentChatTitle = target.title,
                        statusText = "مسیر «${target.title.take(32)}» نیاز به شناسایی دوباره دارد."
                    )
                )
                continue
            }

            syncCoordinator.updateProgress(
                BaleSyncProgress(
                    requestId = request.id,
                    totalChats = selectedCount,
                    completedChats = index,
                    insertedMessages = insertedMessages,
                    currentChatTitle = target.title,
                    statusText = "در حال بازکردن گفتگوی ${index + 1} از $selectedCount: ${target.title.take(32)}"
                )
            )

            if (activeChatId != target.id) {
                browser.loadUrl(targetUrl)
                val reachedTarget = withTimeoutOrNull(22_000L) {
                    snapshotFlow { activeChatId }.first { it == target.id }
                    true
                } ?: false
                if (!reachedTarget) {
                    skippedChats++
                    operationError = "نشست بله فعال نیست یا یکی از گفتگوهای مجاز باز نشد. ورود به بله را در همین صفحه کامل کن و دوباره بررسی را اجرا کن."
                    break
                }
            }

            syncCoordinator.updateProgress(
                BaleSyncProgress(
                    requestId = request.id,
                    totalChats = selectedCount,
                    completedChats = index,
                    insertedMessages = insertedMessages,
                    currentChatTitle = target.title,
                    statusText = "در حال خواندن پیام‌های قابل مشاهده ${target.title.take(32)}…"
                )
            )

            val syncResult = withTimeoutOrNull(40_000L) {
                suspendCancellableCoroutine<BaleSyncResult?> { continuation ->
                    startSync(target.id, automatic = false) { result ->
                        if (continuation.isActive) continuation.resume(result)
                    }
                }
            }
            if (syncResult != null) {
                syncedChats++
                insertedMessages += syncResult.insertedCount
            } else {
                skippedChats++
                operationError = "خواندن یا ذخیره پیام‌های قابل مشاهده یکی از گفتگوهای مجاز کامل نشد."
            }
            syncCoordinator.updateProgress(
                BaleSyncProgress(
                    requestId = request.id,
                    totalChats = selectedCount,
                    completedChats = index + 1,
                    insertedMessages = insertedMessages,
                    currentChatTitle = target.title,
                    statusText = "${index + 1} از $selectedCount گفتگو بررسی شد؛ $insertedMessages پیام جدید ذخیره شد."
                )
            )
        }

        if (targets.size > boundedTargets.size) {
            skippedChats += targets.size - boundedTargets.size
            operationError = "در هر نوبت حداکثر $MAX_CHATS_PER_SYNC_RUN گفتگوی مجاز بررسی می‌شود؛ بقیه برای نوبت بعد باقی می‌مانند."
        }

        val analysisEnabled = AiProviderConfig.current.canAnalyzeBaleMessages
        var directAnswer: String? = null
        if (request.targetChatId != null && analysisEnabled && syncedChats > 0) {
            val target = boundedTargets.firstOrNull()
            if (target != null) {
                val temporaryMessages = runCatching {
                    application.container.baleSyncRepository.loadStoredMessages(target.id, limit = 40)
                }.getOrDefault(emptyList())
                if (temporaryMessages.isNotEmpty()) {
                    directAnswer = runCatching {
                        application.container.baleChatQueryAnalyzer.answerQuestion(
                            question = request.originalUserText,
                            chatTitle = target.title,
                            messages = temporaryMessages
                        ).also {
                            application.container.telemetryTracker.diagnostic(
                                "bale", "ai", "TARGETED_CHAT_QUERY_SUCCEEDED", "info", temporaryMessages.size.toLong()
                            )
                        }
                    }.getOrElse { error ->
                        operationError = "پیام‌ها از دیتابیس موقت خوانده شدند، اما پاسخ مستقیم مدل آماده نشد؛ صف پیام‌ها برای تحلیل مجدد حفظ می‌شود."
                        application.container.telemetryTracker.diagnostic(
                            "bale", "ai", "TARGETED_CHAT_QUERY_FAILED", "warning"
                        )
                        null
                    }
                }
            }
        }

        var analysisSucceeded = false
        val queueChats = runCatching {
            application.container.baleSyncRepository.observeChats().first()
                .filter { it.isSelected && (request.targetChatId == null || it.id == request.targetChatId) }
        }.getOrDefault(emptyList())
        var pendingUnanalyzedMessages = queueChats.sumOf { chat ->
            runCatching { application.container.baleSyncRepository.countUnanalyzedMessages(chat.id) }.getOrDefault(0)
        }
        if (analysisEnabled) {
            val analysisWorkId = BaleAiAnalysisScheduler.scheduleNow(context, request.targetChatId)
            if (analysisWorkId != null) {
                val finishedInfo = withTimeoutOrNull(120_000L) {
                    WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(BaleAiAnalysisWorker.UNIQUE_NOW_NAME)
                        .first { infos -> infos.any { it.id == analysisWorkId && it.state.isFinished } }
                        .firstOrNull { it.id == analysisWorkId }
                }
                analysisSucceeded = finishedInfo?.state == WorkInfo.State.SUCCEEDED
                if (analysisSucceeded) {
                    pendingUnanalyzedMessages = finishedInfo?.outputData?.getInt("pending_messages", 0) ?: 0
                    if (pendingUnanalyzedMessages > 0) {
                        operationError = "تحلیل این نوبت انجام شد، اما ${pendingUnanalyzedMessages} پیام برای نوبت‌های بعد باقی مانده است."
                    }
                }
                if (!analysisSucceeded) {
                    operationError = when (finishedInfo?.state) {
                        WorkInfo.State.FAILED -> "همگام‌سازی انجام شد، اما تحلیل ابری پیام‌ها ناموفق بود. تنظیمات API و گزارش خطا را بررسی کن."
                        WorkInfo.State.CANCELLED -> "تحلیل پیام‌ها لغو شد؛ پیام‌های ذخیره‌شده برای نوبت بعد باقی می‌مانند."
                        else -> "تحلیل ابری هنوز در زمان انتظار تمام نشد؛ نتیجه ممکن است بعداً در پیام‌های مهم ظاهر شود."
                    }
                }
            } else {
                operationError = "تحلیل ابری بله در تنظیمات این نسخه فعال نیست. پیام‌ها همگام شدند، اما هنوز تحلیل نشدند."
            }
        } else {
            operationError = operationError ?: "تحلیل ابری بله غیرفعال است؛ پیام‌های تازه ذخیره شدند اما تحلیل نشدند."
        }

        val completion = BaleSyncCompletion(
            requestId = request.id,
            conversationId = request.conversationId,
            originalUserText = request.originalUserText,
            selectedChatCount = selectedCount,
            syncedChatCount = syncedChats,
            insertedMessageCount = insertedMessages,
            pendingUnanalyzedMessageCount = pendingUnanalyzedMessages,
            skippedChatCount = skippedChats,
            analysisEnabled = analysisEnabled,
            analysisSucceeded = analysisSucceeded,
            errorMessage = operationError,
            targetChatId = request.targetChatId,
            targetChatTitle = request.targetChatTitle ?: boundedTargets.firstOrNull()?.title,
            isAutomatic = request.isAutomatic,
            directAnswer = directAnswer
        )
        statusMessage = when {
            syncedChats == 0 -> operationError ?: "هیچ گفتگویی در این نوبت همگام نشد."
            analysisSucceeded -> "$syncedChats گفتگو بررسی شد؛ $insertedMessages پیام جدید ذخیره و تحلیل شد. ${operationError.orEmpty()}"
            else -> "$syncedChats گفتگو همگام شد؛ $insertedMessages پیام جدید ذخیره شد. ${operationError.orEmpty()}"
        }
        application.container.telemetryTracker.diagnostic(
            "bale", "sync", if (syncedChats > 0) "BALE_SYNC_BATCH_COMPLETED" else "BALE_SYNC_BATCH_EMPTY",
            if (syncedChats > 0) "info" else "warning",
            insertedMessages.toLong()
        )
        syncCoordinator.complete(completion)
        activeBatchRequestId = null
        if (!request.isAutomatic) onSyncFinished()
    }

    Box(Modifier.fillMaxSize().background(colors.bg)) {
        if (connectionState.isPreparing) {
            HamsafarLogo(
                modifier = Modifier.align(Alignment.Center),
                markSize = 76.dp,
                showWordmark = true
            )
        } else if (connectionState.profilesSupported) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { webContext ->
                    WebView.setWebContentsDebuggingEnabled(false)
                    WebView(webContext).also { browser ->
                        webView = browser
                        val initStartedAt = SystemClock.elapsedRealtime()
                        val profileAttached = runCatching { BaleWebProfileManager().attachTo(browser) }.getOrDefault(false)
                        if (!profileAttached) {
                            pageError = "پروفایل ایزوله WebView در این دستگاه پشتیبانی نمی‌شود. ورود متوقف شد."
                            application.container.telemetryTracker.diagnostic(
                                hub = "bale", source = "webview", code = "ISOLATED_PROFILE_UNAVAILABLE", severity = "error"
                            )
                        } else {
                            browser.settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                allowFileAccess = false
                                allowContentAccess = false
                                allowFileAccessFromFileURLs = false
                                allowUniversalAccessFromFileURLs = false
                                javaScriptCanOpenWindowsAutomatically = false
                                setGeolocationEnabled(false)
                                mediaPlaybackRequiresUserGesture = true
                                setSupportMultipleWindows(false)
                                mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                safeBrowsingEnabled = true
                            }
                            browser.isSaveEnabled = false
                            browser.overScrollMode = android.view.View.OVER_SCROLL_NEVER
                            browser.setBackgroundColor(android.graphics.Color.WHITE)

                            listenerAvailable = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
                            if (listenerAvailable) {
                                runCatching {
                                    WebViewCompat.addWebMessageListener(
                                        browser,
                                        "HamsafarBaleBridge",
                                        setOf("https://${BaleWebProfileManager.ALLOWED_HOST}"),
                                        object : WebViewCompat.WebMessageListener {
                                            override fun onPostMessage(
                                                view: WebView,
                                                message: WebMessageCompat,
                                                sourceOrigin: Uri,
                                                isMainFrame: Boolean,
                                                replyProxy: JavaScriptReplyProxy
                                            ) {
                                                if (!isMainFrame || sourceOrigin.scheme != "https" ||
                                                    sourceOrigin.host != BaleWebProfileManager.ALLOWED_HOST ||
                                                    sourceOrigin.port !in setOf(-1, 443) || sourceOrigin.userInfo != null
                                                ) return
                                                val bridgeEvent = runCatching {
                                                    BaleDomReader.parseBridgeEvent(message.data ?: "")
                                                }.getOrNull()
                                                if (bridgeEvent == null) {
                                                    application.container.telemetryTracker.diagnostic(
                                                        hub = "bale", source = "dom", code = "CHAT_BRIDGE_EVENT_INVALID", severity = "warning"
                                                    )
                                                    return
                                                }
                                                handleBridgeEvent(bridgeEvent)
                                            }
                                        }
                                    )
                                }.onFailure {
                                    listenerAvailable = false
                                    pageError = "تشخیص خودکار گفتگو در این نسخه WebView در دسترس نیست."
                                }
                            } else {
                                pageError = "برای تشخیص خودکار گفتگو، Android System WebView را به‌روزرسانی کن."
                            }

                            browser.webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    if (request?.isForMainFrame == false) return false
                                    val url = request?.url?.toString() ?: return true
                                    if (BaleWebProfileManager.isAllowedTopLevelUrl(url)) return false
                                    pageError = "انتقال به دامنه خارج از web.bale.ai مسدود شد."
                                    application.container.telemetryTracker.diagnostic(
                                        "bale", "webview", "EXTERNAL_TOP_LEVEL_NAVIGATION_BLOCKED", "warning"
                                    )
                                    return true
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    pageLoaded = false
                                    pageProgress = 5
                                    pageStartedAt = SystemClock.elapsedRealtime()
                                    pageError = null
                                    val targetUri = url?.let { Uri.parse(it) }
                                    val targetSourceKey = targetUri?.let { parsed ->
                                        val targetUid = parsed.getQueryParameter("uid")
                                        val encodedPath = parsed.encodedPath ?: parsed.path
                                        when {
                                            targetUid?.matches(Regex("[A-Za-z0-9_-]{1,120}")) == true -> "provider:uid:$targetUid"
                                            encodedPath == "/chat" || encodedPath?.startsWith("/chat/") == true -> {
                                                val route = buildString {
                                                    append(encodedPath)
                                                    parsed.encodedQuery?.let { append('?').append(it) }
                                                    parsed.encodedFragment?.let { append('#').append(it) }
                                                }.removeSuffix("/")
                                                "route:$route".takeIf { BaleSyncIdentity.isStableSourceKey(it) }
                                            }
                                            else -> null
                                        }
                                    }
                                    latestRouteSourceKey = targetSourceKey
                                    if (targetSourceKey != activeSourceKey) {
                                        activeChatId = null
                                        activeSourceKey = null
                                        pendingAutoSyncChatId = null
                                    }
                                    super.onPageStarted(view, url, favicon)
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    pageLoaded = url?.let { BaleWebProfileManager.isAllowedTopLevelUrl(it) } == true && pageError == null
                                    if (pageLoaded) {
                                        view?.evaluateJavascript(BaleDomReader.DETECT_SESSION_SCRIPT) { sessionRaw ->
                                            val observed = BaleDomReader.parseSessionState(sessionRaw)
                                            viewModel.observeWebSession(observed)
                                            application.container.telemetryTracker.diagnostic(
                                                "bale", "auth", "WEB_SESSION_UI_${observed.uppercase()}",
                                                if (observed == "authenticated_ui") "info" else "warning"
                                            )
                                        }
                                        view?.evaluateJavascript(BaleDomReader.INSTALL_ACTIVE_CHAT_OBSERVER_SCRIPT) { result ->
                                            val installed = result?.contains("installed") == true || result?.contains("already-installed") == true
                                            android.util.Log.i(
                                                "HamsafarBale",
                                                if (installed) "BALE_ROUTE_OBSERVER_READY" else "BALE_ROUTE_OBSERVER_INSTALL_FAILED"
                                            )
                                            application.container.telemetryTracker.diagnostic(
                                                "bale", "dom", if (installed) "BALE_ROUTE_OBSERVER_READY" else "BALE_ROUTE_OBSERVER_INSTALL_FAILED",
                                                if (installed) "info" else "warning"
                                            )
                                        }
                                        val elapsed = (SystemClock.elapsedRealtime() - pageStartedAt).coerceAtLeast(0L)
                                        application.container.telemetryTracker.diagnostic(
                                            "bale", "webview", "MAIN_FRAME_LOAD_MS", "info", elapsed
                                        )
                                        val setupElapsed = (SystemClock.elapsedRealtime() - initStartedAt).coerceAtLeast(0L)
                                        application.container.telemetryTracker.diagnostic(
                                            "bale", "performance", "WEBVIEW_INIT_TO_PAGE_FINISH_MS", "info", setupElapsed
                                        )
                                    }
                                    super.onPageFinished(view, url)
                                }

                                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                                    if (request?.isForMainFrame == true) {
                                        pageLoaded = false
                                        pageError = when (error?.errorCode) {
                                            WebViewClient.ERROR_HOST_LOOKUP -> "نشانی سرور بله پیدا نشد؛ اینترنت یا DNS را بررسی کن."
                                            WebViewClient.ERROR_CONNECT -> "اتصال به سرور بله برقرار نشد؛ چند لحظه بعد دوباره تلاش کن."
                                            WebViewClient.ERROR_TIMEOUT -> "بارگذاری بله بیش از حد طول کشید؛ اتصال را بررسی و دوباره تلاش کن."
                                            WebViewClient.ERROR_IO -> "ارتباط شبکه هنگام بارگذاری بله قطع شد؛ دوباره تلاش کن."
                                            WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> "ارتباط امن با بله برقرار نشد؛ گواهی SSL تأیید نشد."
                                            else -> "بارگذاری صفحه بله کامل نشد؛ اتصال اینترنت را بررسی و دوباره تلاش کن."
                                        }
                                        application.container.telemetryTracker.diagnostic(
                                            "bale", "webview", "MAIN_FRAME_LOAD_ERROR_${error?.errorCode ?: -1}", "error"
                                        )
                                    }
                                    super.onReceivedError(view, request, error)
                                }

                                override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: android.webkit.WebResourceResponse?) {
                                    if (request?.isForMainFrame == true) {
                                        val status = errorResponse?.statusCode ?: 0
                                        if (status == 408 || status == 429 || status >= 500) {
                                            pageLoaded = false
                                            pageError = "سرور بله موقتاً پاسخ‌گو نیست (HTTP $status)؛ کمی بعد دوباره تلاش کن."
                                        } else if (status >= 400) {
                                            pageLoaded = false
                                            pageError = "صفحه بله با خطای HTTP $status بارگذاری نشد."
                                        }
                                        application.container.telemetryTracker.diagnostic(
                                            "bale", "webview", "MAIN_FRAME_HTTP_$status", "warning"
                                        )
                                    }
                                    super.onReceivedHttpError(view, request, errorResponse)
                                }

                                override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                                    handler?.cancel()
                                    pageLoaded = false
                                    pageError = "گواهی SSL تأیید نشد؛ اتصال امن متوقف شد."
                                    application.container.telemetryTracker.diagnostic(
                                        "bale", "webview", "SSL_CERTIFICATE_ERROR_${error?.primaryError ?: -1}", "critical"
                                    )
                                }

                                override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                                    pageLoaded = false
                                    pageError = "فرآیند مرورگر متوقف شد. از صفحه خارج شو و دوباره وارد شو."
                                    application.container.telemetryTracker.diagnostic(
                                        "bale", "webview", if (detail.didCrash()) "RENDERER_CRASH" else "RENDERER_KILLED", "critical"
                                    )
                                    webView = null
                                    runCatching {
                                        view.onPause()
                                        view.stopLoading()
                                        view.removeJavascriptInterface("HamsafarBaleBridge")
                                        view.removeAllViews()
                                    }
                                    view.destroy()
                                    return true
                                }
                            }
                            browser.webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    // Coalesce 0..100 callbacks into only loading/finished state changes.
                                    // Re-composing the full-screen host for every 1% update is unnecessary.
                                    val coarseProgress = if (newProgress in 1..99) 50 else newProgress
                                    if (pageProgress != coarseProgress) pageProgress = coarseProgress
                                }

                                override fun onPermissionRequest(request: android.webkit.PermissionRequest?) {
                                    request?.deny()
                                }

                                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                    if (consoleMessage?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                        val text = consoleMessage.message().orEmpty().lowercase()
                                        val knownPageNoise =
                                            ("cors" in text && "heartbeat" in text && "file-gw" in text) ||
                                            ("content security policy" in text && "time.akamai.com" in text)
                                        val code = when {
                                            "content security policy" in text || "csp" in text -> "CSP_CONSOLE_ERROR"
                                            "cors" in text -> "CORS_CONSOLE_ERROR"
                                            "ssl" in text || "certificate" in text -> "WEBVIEW_SECURITY_CONSOLE_ERROR"
                                            else -> "JAVASCRIPT_CONSOLE_ERROR"
                                        }
                                        val now = SystemClock.elapsedRealtime()
                                        val interval = if (knownPageNoise) 60_000L else 10_000L
                                        val previous = lastConsoleDiagnosticAt[code]
                                        if (previous == null || now - previous >= interval) {
                                            lastConsoleDiagnosticAt[code] = now
                                            application.container.telemetryTracker.diagnostic(
                                                "bale", "javascript", code,
                                                if (knownPageNoise) "info" else "warning"
                                            )
                                        }
                                    }
                                    return super.onConsoleMessage(consoleMessage)
                                }
                            }
                            browser.loadUrl(BaleWebProfileManager.BASE_URL)
                        }
                    }
                },
                update = { }
            )
        }

        // Minimal top overlay; WebView remains full-screen underneath.
        Surface(
            modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
            shape = RoundedCornerShape(24.dp),
            tonalElevation = 2.dp
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::handleWebViewBack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.ArrowBack, contentDescription = "بازگشت")
                }
                Text("بله", modifier = Modifier.padding(end = 14.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }

        Surface(
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
            shape = RoundedCornerShape(22.dp),
            tonalElevation = 2.dp
        ) {
            TextButton(onClick = { showChatManager = true }, enabled = pageLoaded) {
                Icon(Icons.Outlined.FolderOpen, contentDescription = "فهرست همه گفتگوها", modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("همه گفتگوها (${selectionState.chats.size})", fontSize = 11.sp)
            }
        }

        if (!pageLoaded && pageProgress in 1..99) {
            HamsafarLogo(
                modifier = Modifier.align(Alignment.Center),
                markSize = 52.dp,
                showWordmark = true
            )
        }

        val overlayMessage = pageError ?: syncProgress?.statusText ?: statusMessage ?: selectionState.message ?: connectionState.message ?: if (pageLoaded && !listenerAvailable) {
            "این WebView امکان شناسایی خودکار گفتگو را ندارد."
        } else null
        overlayMessage?.let { message ->
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
                color = if (pageError != null) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                shape = RoundedCornerShape(14.dp),
                tonalElevation = 3.dp
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        message,
                        modifier = Modifier.weight(1f).padding(vertical = 3.dp),
                        color = if (pageError != null) MaterialTheme.colorScheme.onErrorContainer else colors.ink,
                        fontSize = 11.sp
                    )
                    if (pageError != null && webView != null) {
                        TextButton(onClick = {
                            pageError = null
                            pageLoaded = false
                            pageProgress = 5
                            webView?.reload()
                        }) {
                            Text("تلاش دوباره", fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }

    if (showChatManager) {
        BaleChatManagerSheet(
            state = selectionState,
            activeChatId = activeChatId,
            isExtractingMessages = isExtractingMessages,
            isDiscoveringChats = isDiscoveringChats,
            onDismiss = { showChatManager = false },
            onDiscover = ::discoverVisibleChats,
            onOpenChatList = ::openAllChatList,
            onSync = ::syncCurrentChat,
            onLoadMessages = selectionViewModel::loadStoredMessages,
            onToggle = { chat, selected ->
                selectionViewModel.setSelected(chat.id, selected)
                if (!selected && activeChatId == chat.id) {
                    activeChatId = null
                    activeSourceKey = null
                    pendingAutoSyncChatId = null
                }
            },
            onDelete = { chat ->
                selectionViewModel.deleteChat(chat.id)
                if (activeChatId == chat.id) {
                    activeChatId = null
                    activeSourceKey = null
                    pendingAutoSyncChatId = null
                }
            },
            onClearMessages = selectionViewModel::clearStoredMessages
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BaleChatManagerSheet(
    state: com.hamsafar.app.feature.plugins.BaleChatSelectionUiState,
    activeChatId: String?,
    isExtractingMessages: Boolean,
    isDiscoveringChats: Boolean,
    onDismiss: () -> Unit,
    onDiscover: () -> Unit,
    onOpenChatList: () -> Unit,
    onSync: (BaleChatSummary) -> Unit,
    onLoadMessages: (String) -> Unit,
    onToggle: (BaleChatSummary, Boolean) -> Unit,
    onDelete: (BaleChatSummary) -> Unit,
    onClearMessages: () -> Unit
) {
    val colors = LocalAppColors.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Chat, contentDescription = "مدیریت گفتگوها", tint = colors.accent1)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("فهرست همه گفتگوهای بله", color = colors.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("بازکردن گفتگو فقط آن را شناسایی می‌کند؛ مجوز با انتخاب خودت فعال می‌شود.", color = colors.muted, fontSize = 10.sp)
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.ArrowBack, contentDescription = "بستن")
                }
            }

            TextButton(onClick = onOpenChatList, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Chat, contentDescription = "رفتن به فهرست اصلی بله", modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("رفتن به فهرست اصلی گفتگوها", fontSize = 11.sp)
            }

            TextButton(onClick = onDiscover, enabled = !isDiscoveringChats) {
                if (isDiscoveringChats) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else Icon(Icons.Outlined.Refresh, contentDescription = "شناسایی گفتگوهای قابل مشاهده", modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("شناسایی گفتگوهای قابل مشاهده", fontSize = 10.sp)
            }

            if (state.chats.isEmpty()) {
                GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Text("هنوز گفتگویی شناسایی نشده است. به فهرست اصلی بله برو و سپس «شناسایی گفتگوهای قابل مشاهده» را بزن.", color = colors.muted, fontSize = 12.sp)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(state.chats, key = { it.id }) { chat ->
                        GlassCard(Modifier.fillMaxWidth(), padding = 10.dp) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = chat.isSelected, onCheckedChange = { onToggle(chat, it) })
                                Column(Modifier.weight(1f)) {
                                    Text(chat.title, color = colors.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${chat.messageCount} پیام ذخیره‌شده · ${if (chat.isSelected) "مجاز" else "غیرمجاز"}",
                                        color = if (chat.isSelected) colors.accent1 else colors.muted,
                                        fontSize = 10.sp
                                    )
                                    Text(
                                        chat.lastSuccessfulSyncAtMillis?.let { "آخرین همگام‌سازی: ${DateFormat.getDateTimeInstance().format(Date(it))}" }
                                            ?: "هنوز همگام‌سازی نشده",
                                        color = colors.muted,
                                        fontSize = 9.sp
                                    )
                                    if (chat.isSelected && !chat.hasStoredRoute) {
                                        Text(
                                            "برای ثبت مسیر امن، این گفتگو را در بله باز کن؛ انتخاب مجوز جداگانه باقی می‌ماند.",
                                            color = colors.gold,
                                            fontSize = 9.sp
                                        )
                                    }
                                }
                            }
                            if (chat.isSelected && activeChatId == chat.id) {
                                Text(
                                    "گفتگوی باز فعلی · شناسایی خودکار",
                                    color = colors.accent1,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (chat.isSelected) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { onLoadMessages(chat.id) }) {
                                        Text("مشاهده پیام‌ها", fontSize = 10.sp)
                                    }
                                    TextButton(onClick = { onDelete(chat) }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "حذف گفتگو", modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(Modifier.weight(1f))
                                    GradientButton(
                                        text = if ((state.isSyncing || isExtractingMessages) && activeChatId == chat.id) "در حال ذخیره…" else "همگام‌سازی",
                                        modifier = Modifier.width(132.dp),
                                        enabled = activeChatId == chat.id && !state.isSyncing && !isExtractingMessages
                                    ) { onSync(chat) }
                                }
                            }
                        }
                    }
                }
            }

            if (state.message != null) {
                Text(state.message, color = colors.muted, fontSize = 10.sp)
            }

            if (state.loadedMessagesChatId != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("پیام‌های ذخیره‌شده", color = colors.ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClearMessages) { Text("بستن") }
                }
                when {
                    state.isLoadingMessages -> CircularProgressIndicator(Modifier.size(24.dp), color = colors.accent1)
                    state.storedMessages.isEmpty() -> Text("برای این گفتگو هنوز پیامی ذخیره نشده است.", color = colors.muted, fontSize = 10.sp)
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(state.storedMessages, key = { it.id }) { message ->
                            GlassCard(Modifier.fillMaxWidth(), padding = 9.dp) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (message.isOutgoing) "ارسالی" else message.sender.ifBlank { "فرستنده" }, color = colors.accent1, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(message.timestampMillis)), color = colors.muted, fontSize = 9.sp)
                                }
                                Text(message.body, color = colors.ink, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
            Text(
                "بازکردن گفتگو فقط آن را به فهرست شناسایی‌شده‌ها اضافه می‌کند و هیچ مجوزی نمی‌دهد. فقط گفتگوهایی که خودت انتخاب می‌کنی برای همگام‌سازی در دسترس هستند. فقط پیام‌های رندرشده در DOM خوانده می‌شوند.",
                color = colors.muted,
                fontSize = 9.sp
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
