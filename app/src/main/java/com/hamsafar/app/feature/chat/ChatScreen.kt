package com.hamsafar.app.feature.chat

import android.animation.ValueAnimator
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hamsafar.app.core.ui.ChatComposer
import com.hamsafar.app.core.ui.HamsafarLogo
import com.hamsafar.app.domain.model.ChatMessageStatus
import com.hamsafar.app.domain.model.FeedbackRating
import com.hamsafar.app.feature.calendar.CalendarEngine
import com.hamsafar.app.feature.planner.PlannerMessage
import com.hamsafar.app.feature.planner.PlannerViewModel
import com.hamsafar.app.theme.HamsafarFontFamily
import com.hamsafar.app.viewmodel.TaskViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

private val ChatPurple = Color(0xFF6D28D9)
private val ChatPink = Color(0xFFBE185D)
private val ChatGold = Color(0xFFE5B93C)
private val ChatInk = Color(0xFF2A1650)
private val ChatMuted = Color(0xFF6A5A86)
private val ChatBackground = Color(0xFFF6F1FB)

@Composable
fun ChatScreen(
    viewModel: PlannerViewModel,
    onMenu: () -> Unit,
    onTasks: () -> Unit,
    onMessages: () -> Unit,
    onAddAttachment: () -> Unit,
    onVoiceInput: () -> Unit,
    voiceInputText: String?,
    onVoiceInputConsumed: () -> Unit,
    quickSuggestions: List<String> = emptyList(),
    importantMessagesCount: Int = 0,
    upcomingTaskCount: Int = 0,
    taskViewModel: TaskViewModel? = null,
    onRequestNotificationPermission: (() -> Unit)? = null,
    headerTitle: String = "هم‌سفر",
    headerSubtitle: String = "دستیار هوشمند شخصی",
    welcomeTitle: String = "امروز چه کاری از من برمی‌آید؟",
    welcomeSubtitle: String = "می‌توانی سؤال بپرسی، برنامه‌ریزی کنی یا گفتگوهایت را مرور کنی.",
    welcomeGreeting: String = "سلام! من هم‌سفرم"
) {
    val state by viewModel.uiState.collectAsState()
    val activeConversationId by viewModel.activeConversationId.collectAsState()
    var draft by remember(state.homeChatSessionKey, activeConversationId) { mutableStateOf("") }
    val listState = rememberLazyListState()
    val scrollScope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }
    var isNearBottom by remember { mutableStateOf(true) }
    var pendingDelete by remember { mutableStateOf<PlannerMessage?>(null) }
    var editDraft by remember { mutableStateOf("") }
    val menuMessage = state.messages.firstOrNull { it.id == state.contextMenuMessageId }
    val feedbackMessage = state.messages.firstOrNull { it.id == state.feedbackSheetMessageId }
    val lastAssistant = state.messages.lastOrNull { !it.fromUser }
    val motionEnabled = remember { ValueAnimator.areAnimatorsEnabled() }

    LaunchedEffect(voiceInputText, activeConversationId) {
        voiceInputText?.takeIf { it.isNotBlank() }?.let { spoken ->
            draft = listOf(draft.trim(), spoken.trim()).filter { it.isNotBlank() }.joinToString(" ")
            onVoiceInputConsumed()
        }
    }

    LaunchedEffect(listState) {
        androidx.compose.runtime.snapshotFlow {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = listState.layoutInfo.totalItemsCount
            total == 0 || lastVisible >= total - 2
        }.collect { isNearBottom = it }
    }

    LaunchedEffect(state.messages.lastOrNull()?.id, state.streamingText, state.isLoadingHistory) {
        if (state.messages.isNotEmpty() && isNearBottom && !state.isLoadingHistory) {
            val last = (state.messages.size - 1).coerceAtLeast(0)
            if (motionEnabled) listState.animateScrollToItem(last) else listState.scrollToItem(last)
        }
    }

    LaunchedEffect(state.snackbarMessage) {
        val message = state.snackbarMessage ?: return@LaunchedEffect
        val undoAvailable = state.undoMessageIds.isNotEmpty()
        val dismissJob = launch {
            if (undoAvailable) {
                delay(5_000L)
                snackbarHostState.currentSnackbarData?.dismiss()
            }
        }
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = if (undoAvailable) "بازگردانی" else null,
            withDismissAction = true,
            duration = if (undoAvailable) SnackbarDuration.Indefinite else SnackbarDuration.Short
        )
        dismissJob.cancel()
        if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) viewModel.undoDelete()
        viewModel.dismissSnackbar()
    }

    BackHandler(enabled = state.contextMenuMessageId != null) { viewModel.closeMessageActions() }
    BackHandler(enabled = state.feedbackSheetMessageId != null) { viewModel.closeFeedbackSheet() }

    Box(Modifier.fillMaxSize().background(ChatBackground)) {
        ChatAmbientBackground()
        Column(
            Modifier.fillMaxSize()
                .blur(if (state.contextMenuMessageId != null) 5.dp else 0.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            ChatHeader(onMenu = onMenu, onTasks = onTasks, title = headerTitle, subtitle = headerSubtitle)
            Spacer(Modifier.height(8.dp))

            if (state.isLoadingHistory && state.messages.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        HamsafarLogo(markSize = 58.dp, showWordmark = false)
                        Spacer(Modifier.height(10.dp))
                        Text("در حال بازیابی گفتگو…", color = ChatMuted, fontSize = 12.sp)
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 12.dp)
                ) {
                    if (state.hasOlderMessages || state.isLoadingOlderMessages) {
                        item(key = "older-messages") {
                            TextButton(
                                onClick = viewModel::loadOlderMessages,
                                enabled = !state.isLoadingOlderMessages,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                            ) {
                                if (state.isLoadingOlderMessages) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                else Text("نمایش پیام‌های قدیمی‌تر", color = ChatPurple, fontSize = 11.sp)
                            }
                        }
                    }

                    if (state.messages.isEmpty()) {
                        item(key = "welcome") {
                            WelcomePanel(
                                quickSuggestions = quickSuggestions,
                                importantMessagesCount = importantMessagesCount,
                                upcomingTaskCount = upcomingTaskCount,
                                onMessages = onMessages,
                                onTasks = onTasks,
                                onSuggestion = { viewModel.sendMessage(it) },
                                greeting = welcomeGreeting,
                                title = welcomeTitle,
                                subtitle = welcomeSubtitle
                            )
                        }
                    }

                    items(state.messages, key = { it.id }) { message ->
                        val isEditing = state.editingMessageId == message.id
                        val displayText = if (state.streamingMessageId == message.id) state.streamingText else message.text
                        AnimatedVisibility(
                            visible = true,
                            enter = if (motionEnabled) fadeIn() + slideInVertically(initialOffsetY = { it / 12 }) else EnterTransition.None
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                if (isEditing && message.fromUser) {
                                    EditMessageCard(
                                        text = editDraft,
                                        onTextChange = { editDraft = it },
                                        onSave = { viewModel.editMessage(message.id, editDraft) },
                                        onCancel = viewModel::cancelEdit
                                    )
                                } else {
                                    MessageBubble(
                                        message = message,
                                        text = displayText,
                                        isStreaming = state.streamingMessageId == message.id || message.status == ChatMessageStatus.STREAMING,
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.openMessageActions(message.id)
                                        },
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            viewModel.openMessageActions(message.id)
                                        },
                                        onVersionSelected = { versionId -> viewModel.selectVersion(message.id, versionId) }
                                    )
                                    if (!message.fromUser && message.id == lastAssistant?.id) {
                                        MessageActionsBar(
                                            message = message,
                                            onCopy = {
                                                clipboard.setText(AnnotatedString(displayText))
                                                viewModel.showSnackbar("کپی شد")
                                            },
                                            onLike = { viewModel.submitFeedback(message.id, FeedbackRating.LIKE) },
                                            onDislike = { viewModel.openFeedbackSheet(message.id) },
                                            onResume = { viewModel.resumeResponse(message.id) },
                                            onRegenerate = { viewModel.regenerateResponse(message.id) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    state.historyError?.let { error ->
                        item(key = "history-error") {
                            Surface(
                                color = Color(0xFFFFF0F2),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(error, color = Color(0xFF9F1239), fontSize = 11.sp)
                                    val failed = state.messages.lastOrNull { !it.fromUser && it.status == ChatMessageStatus.ERROR }
                                    if (failed != null) {
                                        TextButton(onClick = { viewModel.retryResponse(failed.id) }) {
                                            Text("تلاش دوباره", color = ChatPurple)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    state.suggestions.forEach { proposal ->
                        item(key = "proposal-${proposal.id}") {
                            TaskProposalCard(
                                title = proposal.title,
                                dueAtMillis = proposal.dueAtMillis,
                                onSave = {
                                    if (proposal.reminderAtMillis != null) onRequestNotificationPermission?.invoke()
                                    taskViewModel?.confirmProposal(proposal) { saved ->
                                        if (saved) viewModel.markSaved(proposal)
                                    }
                                },
                                onDismiss = { viewModel.dismissSuggestion(proposal.id) }
                            )
                        }
                    }
                }
            }

            if (!isNearBottom && state.messages.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    Surface(
                        modifier = Modifier.heightIn(min = 44.dp),
                        shape = CircleShape,
                        color = Color.White,
                        shadowElevation = 6.dp,
                        onClick = {
                            val lastItem = (state.messages.size - 1).coerceAtLeast(0)
                            scrollScope.launch {
                                if (motionEnabled) listState.animateScrollToItem(lastItem)
                                else listState.scrollToItem(lastItem)
                            }
                        }
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.ArrowDownward, contentDescription = "رفتن به آخرین پیام", tint = ChatPurple, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("رفتن به آخرین پیام", color = ChatPurple, fontSize = 11.sp)
                        }
                    }
                }
                Spacer(Modifier.height(5.dp))
            }

            ChatComposer(
                value = draft,
                onValueChange = { draft = it },
                onSend = {
                    if (draft.isNotBlank() && !state.isProcessing) {
                        viewModel.sendMessage(draft)
                        draft = ""
                    }
                },
                onAddAttachment = onAddAttachment,
                onVoiceInput = onVoiceInput,
                placeholder = "برای هم‌سفر بنویس…",
                isProcessing = state.isProcessing,
                onStop = viewModel::stopGeneration
            )
            Spacer(Modifier.height(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().coerceAtMost(10.dp)))
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 82.dp, start = 16.dp, end = 16.dp)
        ) { data ->
            Snackbar(
                snackbarData = data,
                containerColor = Color(0xFF321B55),
                contentColor = Color.White,
                actionColor = Color(0xFFFDE68A)
            )
        }
    }

    if (menuMessage != null) {
        val menuDisplayMessage = if (state.streamingMessageId == menuMessage.id) menuMessage.copy(text = state.streamingText) else menuMessage
        MessageContextMenu(
            message = menuDisplayMessage,
            onDismiss = viewModel::closeMessageActions,
            onCopy = {
                clipboard.setText(AnnotatedString(menuDisplayMessage.text))
                viewModel.closeMessageActions()
                viewModel.showSnackbar("کپی شد")
            },
            onEdit = { editDraft = menuMessage.text; viewModel.beginEdit(menuMessage.id) },
            onDelete = {
                viewModel.closeMessageActions()
                if (menuMessage.fromUser) pendingDelete = menuMessage else viewModel.deleteMessage(menuMessage.id)
            },
            onLike = { viewModel.submitFeedback(menuMessage.id, FeedbackRating.LIKE); viewModel.closeMessageActions() },
            onDislike = { viewModel.openFeedbackSheet(menuMessage.id) },
            onResume = { viewModel.resumeResponse(menuMessage.id); viewModel.closeMessageActions() },
            onRegenerate = { viewModel.regenerateResponse(menuMessage.id); viewModel.closeMessageActions() }
        )
    }

    if (feedbackMessage != null) {
        FeedbackSheet(
            reasons = state.feedbackDraftReasons,
            comment = state.feedbackDraftComment,
            onReasonToggle = viewModel::toggleFeedbackReason,
            onCommentChange = viewModel::updateFeedbackComment,
            onSubmit = viewModel::submitFeedbackDraft,
            onDismiss = viewModel::closeFeedbackSheet
        )
    }

    pendingDelete?.let { message ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("حذف این پیام؟", color = ChatInk, fontWeight = FontWeight.Bold) },
            text = { Text("این پیام و پاسخ‌های بعد از آن حذف نرم می‌شوند. تا ۵ ثانیه امکان بازگردانی وجود دارد.", color = ChatMuted) },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteMessage(message.id); pendingDelete = null }) {
                    Text("حذف پیام‌ها", color = ChatPink)
                }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("انصراف", color = ChatMuted) } },
            containerColor = Color.White
        )
    }
}

@Composable
private fun ChatAmbientBackground() {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(ChatBackground)
        val r = size.minDimension * .78f
        drawCircle(Brush.radialGradient(listOf(Color(0x336D28D9), Color.Transparent), Offset(size.width * .92f, size.height * .04f), r), r, Offset(size.width * .92f, size.height * .04f))
        drawCircle(Brush.radialGradient(listOf(Color(0x22BE185D), Color.Transparent), Offset(size.width * .06f, size.height * .94f), r), r, Offset(size.width * .06f, size.height * .94f))
        drawCircle(Brush.radialGradient(listOf(Color(0x1C67D5C9), Color.Transparent), Offset(size.width * .48f, size.height * .56f), r * .8f), r * .8f, Offset(size.width * .48f, size.height * .56f))
    }
}

@Composable
private fun ChatHeader(
    onMenu: () -> Unit,
    onTasks: () -> Unit,
    title: String,
    subtitle: String
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        GlassIconButton(Icons.Outlined.Menu, "باز کردن منو", onMenu)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            HamsafarLogo(markSize = 36.dp, showWordmark = false, animate = false, modifier = Modifier.size(36.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, color = ChatInk, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(subtitle, color = ChatMuted, fontSize = 9.sp)
            }
        }
        GlassIconButton(Icons.Outlined.TaskAlt, "برنامه‌های من", onTasks)
    }
}

@Composable
private fun GlassIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.size(46.dp),
        shape = CircleShape,
        color = Color.White.copy(alpha = .62f),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = .92f)),
        shadowElevation = 4.dp,
        onClick = onClick
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, tint = ChatPurple, modifier = Modifier.size(21.dp))
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun WelcomePanel(
    quickSuggestions: List<String>,
    importantMessagesCount: Int,
    upcomingTaskCount: Int,
    onMessages: () -> Unit,
    onTasks: () -> Unit,
    onSuggestion: (String) -> Unit,
    greeting: String,
    title: String,
    subtitle: String
) {
    Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        HamsafarLogo(markSize = 104.dp, showWordmark = false, modifier = Modifier.padding(bottom = 8.dp))
        Text(greeting, color = ChatGold.copy(red = .55f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(5.dp))
        Text(title, color = ChatInk, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(subtitle, color = ChatMuted, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        if (importantMessagesCount > 0 || upcomingTaskCount > 0) {
            Spacer(Modifier.height(17.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (importantMessagesCount > 0) WelcomeStat(CalendarEngine.digits(importantMessagesCount), "پیام مهم", onMessages)
                if (upcomingTaskCount > 0) WelcomeStat(CalendarEngine.digits(upcomingTaskCount), "کار پیش رو", onTasks)
            }
        }
        if (quickSuggestions.isNotEmpty()) {
            Spacer(Modifier.height(19.dp))
            Text("پیشنهاد شروع گفتگو", color = ChatMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                quickSuggestions.take(6).forEach { suggestion ->
                    ChatSuggestionChip(text = suggestion, onClick = { onSuggestion(suggestion) })
                }
            }
        }
    }
}

@Composable
private fun ChatSuggestionChip(text: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.heightIn(min = 44.dp),
        color = Color.White.copy(alpha = .88f),
        shape = CircleShape,
        border = androidx.compose.foundation.BorderStroke(1.dp, ChatPurple.copy(alpha = .22f)),
        onClick = onClick
    ) {
        Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
            Text(text, color = ChatPurple, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun FeedbackReasonChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.heightIn(min = 44.dp),
        color = if (selected) ChatPurple.copy(alpha = .12f) else Color(0xFFF7F3FB),
        shape = CircleShape,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) ChatPurple.copy(alpha = .42f) else Color(0xFFE9E0F1)),
        onClick = onClick
    ) {
        Box(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
            Text(text, color = if (selected) ChatPurple else ChatMuted, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
        }
    }
}

@Composable
private fun WelcomeStat(value: String, label: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.heightIn(min = 48.dp),
        color = Color.White.copy(alpha = .82f),
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White),
        shadowElevation = 3.dp,
        onClick = onClick
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(value, color = ChatPurple, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(7.dp))
            Text(label, color = ChatMuted, fontSize = 10.sp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    message: PlannerMessage,
    text: String,
    isStreaming: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onVersionSelected: (String) -> Unit
) {
    val isUser = message.fromUser
    val shape = if (isUser) RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp) else RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.Start else Arrangement.End
    ) {
        Column(
            Modifier.fillMaxWidth(.88f)
                .shadow(if (isUser) 10.dp else 7.dp, shape, spotColor = ChatPurple.copy(alpha = .17f))
                .clip(shape)
                .background(
                    if (isUser) Brush.linearGradient(listOf(ChatPurple, Color(0xFFA21CAF), ChatPink), start = Offset(1_000f, 0f), end = Offset(0f, 1_000f))
                    else Brush.verticalGradient(listOf(Color.White.copy(alpha = .86f), Color(0xFFFDFBFF).copy(alpha = .82f)))
                )
                .border(1.dp, if (isUser) Color.White.copy(alpha = .24f) else Color.White, shape)
                .then(
                    if (isUser) Modifier else Modifier.drawAssistantAccent()
                )
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 14.dp, vertical = 11.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!isUser) {
                    Box(Modifier.size(26.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFFFFE7A1), ChatGold))), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Star, contentDescription = "آواتار هم‌سفر", tint = Color.White, modifier = Modifier.size(14.dp))
                    }
                }
                Text(if (isUser) "شما" else "هم‌سفر", color = if (isUser) Color.White.copy(alpha = .9f) else Color(0xFF8A6413), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(formatPersianTime(message.createdAtMillis), color = if (isUser) Color.White.copy(alpha = .72f) else ChatMuted, fontSize = 9.sp)
            }
            if (message.editedAtMillis != null && isUser) {
                Text("ویرایش‌شده", color = Color.White.copy(alpha = .7f), fontSize = 9.sp, modifier = Modifier.padding(top = 2.dp))
            }
            if (isStreaming) {
                Spacer(Modifier.height(7.dp))
                StreamingIndicator()
            }
            if (text.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                MarkdownText(
                    markdown = text,
                    color = if (isUser) Color.White else ChatInk,
                    modifier = Modifier.fillMaxWidth(),
                    isStreaming = isStreaming
                )
            } else if (isStreaming) {
                Spacer(Modifier.height(3.dp))
                Text("در حال آماده‌سازی پاسخ…", color = ChatMuted, fontSize = 11.sp)
            }
            when (message.status) {
                ChatMessageStatus.STOPPED -> {
                    Spacer(Modifier.height(7.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("متوقف شد", color = if (isUser) Color.White.copy(alpha = .8f) else ChatMuted, fontSize = 9.sp)
                        Spacer(Modifier.width(8.dp))
                        Text("برای ادامه لمس کن", color = if (isUser) Color.White else ChatPurple, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                ChatMessageStatus.ERROR -> {
                    Spacer(Modifier.height(6.dp))
                    Text("تولید پاسخ ناموفق بود؛ برای تلاش دوباره لمس کن.", color = if (isUser) Color.White else ChatPink, fontSize = 10.sp)
                }
                else -> Unit
            }
            if (!isUser && message.versionCount > 1) {
                Spacer(Modifier.height(7.dp))
                VersionPager(message, onVersionSelected)
            }
        }
    }
}

private fun Modifier.drawAssistantAccent(): Modifier = this.then(
    Modifier.drawBehind {
        drawLine(
            brush = Brush.verticalGradient(listOf(ChatGold, ChatPurple)),
            start = Offset(1.5.dp.toPx(), 16.dp.toPx()),
            end = Offset(1.5.dp.toPx(), size.height - 16.dp.toPx()),
            strokeWidth = 3.dp.toPx()
        )
    }
)

@Composable
private fun StreamingIndicator() {
    val motion = remember { ValueAnimator.areAnimatorsEnabled() }
    val alpha = if (motion) {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "streaming-glow")
        val animated by transition.animateFloat(
            initialValue = .45f,
            targetValue = 1f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = androidx.compose.animation.core.tween(900),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
            ),
            label = "streaming-alpha"
        )
        animated
    } else .72f
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        CircularProgressIndicator(Modifier.size(12.dp), color = ChatPurple, strokeWidth = 1.6.dp)
        Text("در حال تحلیل پیام‌ها…", color = ChatPurple.copy(alpha = alpha), fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun VersionPager(message: PlannerMessage, onVersionSelected: (String) -> Unit) {
    if (message.versionIds.size < 2) return
    val currentIndex = (message.versionIndex - 1).coerceIn(0, message.versionIds.lastIndex)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        IconButton(
            onClick = { if (currentIndex > 0) onVersionSelected(message.versionIds[currentIndex - 1]) },
            enabled = currentIndex > 0,
            modifier = Modifier.size(44.dp)
        ) {
            Icon(Icons.Outlined.ChevronLeft, contentDescription = "نسخه قبلی پاسخ", tint = if (currentIndex > 0) ChatPurple else ChatMuted.copy(alpha = .35f), modifier = Modifier.size(17.dp))
        }
        Text("${CalendarEngine.digits(currentIndex + 1)} / ${CalendarEngine.digits(message.versionIds.size)}", color = ChatMuted, fontSize = 9.sp)
        IconButton(
            onClick = { if (currentIndex < message.versionIds.lastIndex) onVersionSelected(message.versionIds[currentIndex + 1]) },
            enabled = currentIndex < message.versionIds.lastIndex,
            modifier = Modifier.size(44.dp)
        ) {
            Icon(Icons.Outlined.ChevronRight, contentDescription = "نسخه بعدی پاسخ", tint = if (currentIndex < message.versionIds.lastIndex) ChatPurple else ChatMuted.copy(alpha = .35f), modifier = Modifier.size(17.dp))
        }
    }
}

@Composable
private fun MessageActionsBar(
    message: PlannerMessage,
    onCopy: () -> Unit,
    onLike: () -> Unit,
    onDislike: () -> Unit,
    onResume: () -> Unit,
    onRegenerate: () -> Unit
) {
    Row(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.End) {
        Row(
            Modifier.fillMaxWidth(.88f).padding(start = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SmallAction(Icons.Outlined.ContentCopy, "کپی پاسخ", onCopy)
            SmallAction(if (message.feedbackRating == FeedbackRating.LIKE) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, "پسندیدم", onLike, selected = message.feedbackRating == FeedbackRating.LIKE)
            SmallAction(if (message.feedbackRating == FeedbackRating.DISLIKE) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown, "نپسندیدم", onDislike, selected = message.feedbackRating == FeedbackRating.DISLIKE)
            when (message.status) {
                ChatMessageStatus.STOPPED -> LabeledAction("ادامه", Icons.Outlined.Refresh, onResume)
                ChatMessageStatus.ERROR -> LabeledAction("تلاش دوباره", Icons.Outlined.Refresh, onRegenerate)
                else -> SmallAction(Icons.Outlined.Refresh, "تولید دوباره پاسخ", onRegenerate)
            }
        }
    }
}

@Composable
private fun LabeledAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.heightIn(min = 44.dp),
        shape = CircleShape,
        color = ChatPurple.copy(alpha = .10f),
        border = androidx.compose.foundation.BorderStroke(1.dp, ChatPurple.copy(alpha = .25f)),
        onClick = onClick
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(icon, contentDescription = label, tint = ChatPurple, modifier = Modifier.size(16.dp))
            Text(label, color = ChatPurple, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun SmallAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
    selected: Boolean = false
) {
    Surface(
        modifier = Modifier.size(44.dp),
        shape = CircleShape,
        color = if (selected) ChatPurple.copy(alpha = .12f) else Color.White.copy(alpha = .66f),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) ChatPurple.copy(alpha = .35f) else Color.White),
        onClick = onClick
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, tint = if (selected) ChatPurple else ChatMuted, modifier = Modifier.size(17.dp))
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun EditMessageCard(text: String, onTextChange: (String) -> Unit, onSave: () -> Unit, onCancel: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(.94f),
        shape = RoundedCornerShape(20.dp),
        color = Color.White,
        border = androidx.compose.foundation.BorderStroke(1.dp, ChatPurple.copy(alpha = .22f)),
        shadowElevation = 6.dp
    ) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("ویرایش پیام", color = ChatInk, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            OutlinedTextField(
                value = text,
                onValueChange = onTextChange,
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 6,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = ChatInk,
                    unfocusedTextColor = ChatInk,
                    focusedBorderColor = ChatPurple,
                    unfocusedBorderColor = ChatPurple.copy(alpha = .28f),
                    focusedLabelColor = ChatPurple,
                    unfocusedLabelColor = ChatMuted,
                    cursorColor = ChatPurple
                )
            )
            Text("پاسخ‌های بعد از این پیام دوباره تولید می‌شوند.", color = ChatMuted, fontSize = 10.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onSave, modifier = Modifier.weight(1f)) { Text("ذخیره و ارسال مجدد", color = ChatPurple) }
                TextButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text("انصراف", color = ChatMuted) }
            }
        }
    }
}

@Composable
private fun MessageContextMenu(
    message: PlannerMessage,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onLike: () -> Unit,
    onDislike: () -> Unit,
    onResume: () -> Unit,
    onRegenerate: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        AnimatedVisibility(
            visible = true,
            enter = if (ValueAnimator.areAnimatorsEnabled()) scaleIn(initialScale = .92f) + fadeIn() else EnterTransition.None
        ) {
            Column(
                Modifier.widthIn(max = 236.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xF7FFFFFF))
                    .border(1.dp, Color.White, RoundedCornerShape(24.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
            Text(if (message.fromUser) "عملیات پیام شما" else "عملیات پاسخ هم‌سفر", color = ChatInk, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Surface(color = if (message.fromUser) ChatPurple else Color(0xFFF4EFFA), shape = RoundedCornerShape(16.dp)) {
                Text(message.text.take(240), modifier = Modifier.fillMaxWidth().padding(11.dp), color = if (message.fromUser) Color.White else ChatInk, fontSize = 11.sp, maxLines = 5)
            }
            if (!message.fromUser) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MenuAction(if (message.feedbackRating == FeedbackRating.LIKE) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, "پسندیدم", onLike, Modifier.weight(1f), selected = message.feedbackRating == FeedbackRating.LIKE)
                    MenuAction(if (message.feedbackRating == FeedbackRating.DISLIKE) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown, "نپسندیدم", onDislike, Modifier.weight(1f), selected = message.feedbackRating == FeedbackRating.DISLIKE)
                }
                if (message.status == ChatMessageStatus.STOPPED) MenuAction(Icons.Outlined.Refresh, "از سرگیری پاسخ", onResume)
                else MenuAction(Icons.Outlined.Refresh, "تولید دوباره پاسخ", onRegenerate)
            } else {
                MenuAction(Icons.Outlined.Edit, "ویرایش", onEdit)
            }
            MenuAction(Icons.Outlined.ContentCopy, "کپی", onCopy)
            MenuAction(Icons.Outlined.DeleteOutline, "حذف", onDelete, danger = true)
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) { Text("بستن", color = ChatMuted) }
            }
        }
    }
}

@Composable
private fun MenuAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    danger: Boolean = false
) {
    Surface(
        modifier = modifier.fillMaxWidth().heightIn(min = 46.dp),
        color = if (selected) ChatPurple.copy(alpha = .10f) else Color.White.copy(alpha = .85f),
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) ChatPurple.copy(alpha = .25f) else Color(0xFFEDE7F4)),
        onClick = onClick
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = label, tint = if (danger) ChatPink else ChatPurple, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(10.dp))
            Text(label, color = if (danger) ChatPink else ChatInk, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            if (selected) {
                Spacer(Modifier.weight(1f))
                Icon(Icons.Outlined.Check, contentDescription = "انتخاب‌شده", tint = ChatPurple, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FeedbackSheet(
    reasons: Set<String>,
    comment: String,
    onReasonToggle: (String) -> Unit,
    onCommentChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf("نادرست بود", "ناقص بود", "بی‌ربط بود", "طولانی بود", "لحن مناسب نبود")
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color.White) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("چه چیزی خوب نبود؟", color = ChatInk, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("می‌توانی چند مورد را انتخاب کنی.", color = ChatMuted, fontSize = 11.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { option ->
                    FeedbackReasonChip(text = option, selected = option in reasons, onClick = { onReasonToggle(option) })
                }
            }
            OutlinedTextField(
                value = comment,
                onValueChange = onCommentChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("توضیح اختیاری") },
                minLines = 2,
                maxLines = 4,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = ChatInk,
                    unfocusedTextColor = ChatInk,
                    focusedBorderColor = ChatPurple,
                    unfocusedBorderColor = ChatPurple.copy(alpha = .28f),
                    focusedLabelColor = ChatPurple,
                    unfocusedLabelColor = ChatMuted,
                    cursorColor = ChatPurple
                )
            )
            Text("بازخورد تو روی همین گوشی ذخیره می‌شود.", color = ChatMuted, fontSize = 10.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(modifier = Modifier.weight(1f).heightIn(min = 48.dp), color = ChatPurple, shape = CircleShape, onClick = onSubmit) {
                    Box(contentAlignment = Alignment.Center) { Text("ثبت بازخورد", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                }
                Surface(modifier = Modifier.weight(1f).heightIn(min = 48.dp), color = Color(0xFFF2EDF8), shape = CircleShape, onClick = onDismiss) {
                    Box(contentAlignment = Alignment.Center) { Text("انصراف", color = ChatMuted, fontSize = 12.sp) }
                }
            }
        }
    }
}

@Composable
private fun TaskProposalCard(title: String, dueAtMillis: Long?, onSave: () -> Unit, onDismiss: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Color.White.copy(alpha = .94f),
        shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White),
        shadowElevation = 5.dp
    ) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("پیشنهاد کار", color = ChatPurple, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text(title, color = ChatInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            if (dueAtMillis != null) Text("موعد: ${formatPersianDateTime(dueAtMillis)}", color = ChatMuted, fontSize = 10.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onSave, modifier = Modifier.weight(1f)) { Text("ثبت در برنامه‌های من", color = ChatPurple) }
                TextButton(onClick = onDismiss) { Text("رد", color = ChatMuted) }
            }
        }
    }
}

@Composable
private fun MarkdownText(
    markdown: String,
    color: Color,
    modifier: Modifier = Modifier,
    isStreaming: Boolean = false
) {
    val uriHandler = LocalUriHandler.current
    val motion = remember { ValueAnimator.areAnimatorsEnabled() }
    val cursorAlpha = if (motion && isStreaming) {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "chat-stream-cursor")
        val animated by transition.animateFloat(
            initialValue = .2f,
            targetValue = 1f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = androidx.compose.animation.core.tween(520),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
            ),
            label = "chat-stream-cursor-alpha"
        )
        animated
    } else .75f
    val blocks = markdown.split("```")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        blocks.forEachIndexed { index, block ->
            if (index % 2 == 1) {
                Surface(color = Color(0xFFF1ECF7), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(block.trim(), modifier = Modifier.padding(10.dp), color = ChatInk, fontSize = 12.sp, lineHeight = 19.sp)
                }
            } else {
                val lines = block.lines()
                lines.forEachIndexed { lineIndex, rawLine ->
                    if (rawLine.isNotBlank()) {
                        val line = when {
                            rawLine.trimStart().startsWith("- ") || rawLine.trimStart().startsWith("* ") -> "• " + rawLine.trimStart().drop(2)
                            rawLine.trimStart().matches(Regex("^\\d+[.)]\\s+.*")) -> rawLine.trimStart()
                            rawLine.trimStart().startsWith("#") -> rawLine.trimStart().trimStart('#').trim()
                            else -> rawLine
                        }
                        val isLastLine = isStreaming && indexOfLastVisibleBlock(blocks, index) && lineIndex == lines.lastIndex
                        val annotated = remember(line, color, isLastLine, cursorAlpha) {
                            androidx.compose.ui.text.buildAnnotatedString {
                                append(parseInlineMarkdown(line, color))
                                if (isLastLine) withStyle(SpanStyle(color = color.copy(alpha = cursorAlpha))) { append("▍") }
                            }
                        }
                        ClickableText(
                            text = annotated,
                            modifier = Modifier.fillMaxWidth(),
                            style = TextStyle(color = color, fontSize = 15.sp, lineHeight = 29.sp, textDirection = TextDirection.ContentOrRtl, fontFamily = HamsafarFontFamily),
                            onClick = { offset ->
                                annotated.getStringAnnotations("URL", offset, offset).firstOrNull()?.let { annotation ->
                                    runCatching { uriHandler.openUri(annotation.item) }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

private fun indexOfLastVisibleBlock(blocks: List<String>, currentIndex: Int): Boolean =
    currentIndex == blocks.indexOfLast { it.isNotBlank() }

private fun parseInlineMarkdown(text: String, color: Color): AnnotatedString = androidx.compose.ui.text.buildAnnotatedString {
    val pattern = Regex("\\*\\*(.+?)\\*\\*|`([^`]+)`|(https?://[^\\s]+)")
    var cursor = 0
    pattern.findAll(text).forEach { match ->
        append(text.substring(cursor, match.range.first))
        when {
            match.groups[1] != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(match.groups[1]!!.value) }
            match.groups[2] != null -> withStyle(SpanStyle(background = Color(0xFFECE4F5), color = ChatPurple)) { append(match.groups[2]!!.value) }
            match.groups[3] != null -> {
                val url = match.groups[3]!!.value.trimEnd('.', ',', ')', '،')
                pushStringAnnotation("URL", url)
                withStyle(SpanStyle(color = ChatPurple, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)) { append(url) }
                pop()
            }
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) append(text.substring(cursor))
}

private fun formatPersianTime(millis: Long): String = runCatching {
    val formatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    val value = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(formatter)
    CalendarEngine.digits(value)
}.getOrDefault("")

private fun formatPersianDateTime(millis: Long): String = runCatching {
    val value = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("yyyy/MM/dd · HH:mm", Locale.US))
    CalendarEngine.digits(value)
}.getOrDefault("")
