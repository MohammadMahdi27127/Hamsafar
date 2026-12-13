package app.hamsafar.android.feature.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import app.hamsafar.android.core.designsystem.HamsafarScaffold
import app.hamsafar.android.core.designsystem.HamsafarPrimaryButton
import app.hamsafar.android.core.designsystem.HamsafarText
import app.hamsafar.android.core.designsystem.HamsafarTextField
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.HamsafarMenu
import app.hamsafar.android.core.designsystem.HamsafarMenuItem
import app.hamsafar.android.core.designsystem.HamsafarMenuDivider
import app.hamsafar.android.core.designsystem.HamsafarStatusIndicator
import app.hamsafar.android.core.designsystem.TopAppBarAction
import app.hamsafar.android.core.network.ChatProviderMessage
import app.hamsafar.android.core.network.ChatRole
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Chat message types
 */
sealed interface ChatMessage {
    data class User(
        val id: String,
        val text: String,
        val timestamp: Long,
        val hasContextMenu: Boolean = true
    ) : ChatMessage

    data class Assistant(
        val id: String,
        val text: String,
        val timestamp: Long,
        val isStreaming: Boolean = false,
        val hasContextMenu: Boolean = true
    ) : ChatMessage

    data class System(
        val text: String,
        val timestamp: Long
    ) : ChatMessage
}

/**
 * Chat screen state
 */
data class ChatScreenState(
    val messages: List<ChatMessage> = emptyList(),
    val inputText: String = "",
    val isSending: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val selectedMessageId: String? = null,
    val showUserMenu: Boolean = false,
    val showAssistantMenu: Boolean = false,
    val editingMessageId: String? = null,
    val editText: String = "",
    val showFeedbackMenu: Boolean = false,
    val feedbackTargetId: String? = null,
    val feedbackByMessageId: Map<String, Boolean> = emptyMap()
)

/**
 * Chat screen - main entry point
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    onBack: () -> Unit,
    onNavigateToSettings: () -> Unit,
    chatRepository: ChatRepository? = null
) {
    val context = LocalContext.current
    val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    var state by remember {
        mutableStateOf(
            ChatScreenState(
                messages = listOf(
                    ChatMessage.System(
                        text = "سلام! من هم‌سفر هستم. چطور می‌توانم کمکتان کنم؟",
                        timestamp = System.currentTimeMillis()
                    )
                )
            )
        )
    }

    val scope = rememberCoroutineScope()
    var sendJob by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(Unit) {
        onDispose { sendJob?.cancel() }
    }

    suspend fun executeRequest(history: List<ChatProviderMessage>, assistantId: String) {
        val repository = chatRepository ?: return
        var failureMessage: String? = null
        try {
            repository.streamConversation(history).collect { event ->
                when (event) {
                    is ChatRepository.Event.Delta ->
                        state = ChatStateLogic.appendDelta(state, assistantId, event.text)
                    ChatRepository.Event.Done -> Unit
                    is ChatRepository.Event.Failed -> {
                        failureMessage = if (event.retryable) {
                            "ارسال پیام ناموفق بود؛ لطفاً دوباره تلاش کنید."
                        } else {
                            "ارسال پیام انجام نشد."
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failureMessage = "ارسال پیام ناموفق بود؛ لطفاً دوباره تلاش کنید."
        }
        val failure = failureMessage
        state = if (failure == null) {
            ChatStateLogic.succeed(state, assistantId)
        } else {
            ChatStateLogic.fail(state, assistantId, failure)
        }
    }

    fun startSend(isRetry: Boolean) {
        if (state.isSending) return
        val repository = chatRepository
        if (!isRetry) {
            if (!ChatStateLogic.canSend(state)) return
            val userId = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val optimisticMessages = state.messages + ChatMessage.User(
                id = userId,
                text = state.inputText.trim(),
                timestamp = now,
            )
            val history = ChatRepository.toProviderMessages(optimisticMessages)
            state = ChatStateLogic.appendUser(state, userId, now)
            if (repository == null) {
                state = state.copy(
                    isSending = false,
                    errorMessage = "چت هوشمند در این نسخه فعال نیست.",
                )
                return
            }
            val assistantId = UUID.randomUUID().toString()
            state = ChatStateLogic.beginAssistant(state, assistantId, System.currentTimeMillis())
            sendJob = scope.launch { executeRequest(history, assistantId) }
        } else {
            if (repository == null) return
            val history = ChatRepository.toProviderMessages(state.messages)
            if (history.none { it.role == ChatRole.USER }) return
            val assistantId = UUID.randomUUID().toString()
            state = ChatStateLogic.beginAssistant(
                state.copy(isSending = true, errorMessage = null),
                assistantId,
                System.currentTimeMillis(),
            )
            sendJob = scope.launch { executeRequest(history, assistantId) }
        }
    }

    HamsafarScaffold(
        title = "چت",
        leadingIcon = Icons.Default.ArrowBack,
        onLeadingClick = onBack,
        trailingActions = listOf(
            TopAppBarAction(
                icon = Icons.Default.MoreVert,
                description = "تنظیمات چت",
                onClick = onNavigateToSettings
            )
        )
    ) { innerPadding ->
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier.fillMaxSize()
            ) {
                // Messages area
                MessagesArea(
                    messages = state.messages,
                    onUserMessageClick = { id ->
                        state = state.copy(selectedMessageId = id, showUserMenu = true)
                    },
                    onAssistantMessageClick = { id ->
                        state = state.copy(selectedMessageId = id, showAssistantMenu = true)
                    },
                    onFeedbackClick = { id ->
                        state = state.copy(feedbackTargetId = id, showFeedbackMenu = true)
                    }
                )

                if (state.errorMessage != null) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = state.errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            if (chatRepository != null) {
                                TextButton(onClick = { startSend(isRetry = true) }) {
                                    Text("تلاش مجدد")
                                }
                            }
                        }
                    }
                }

                // Input area
                InputArea(
                    text = state.inputText,
                    onTextChange = { state = state.copy(inputText = it) },
                    onSend = { startSend(isRetry = false) },
                    isSending = state.isSending
                )
            }
        }

        // User message context menu
        if (state.showUserMenu) {
            val selectedId = state.selectedMessageId
            val selectedText = (state.messages.find { (it as? ChatMessage.User)?.id == selectedId } as? ChatMessage.User)?.text.orEmpty()
            if (selectedId != null) {
                UserMessageMenu(
                    messageId = selectedId,
                    messageText = selectedText,
                    onDismiss = { state = state.copy(showUserMenu = false, selectedMessageId = null) },
                    onEdit = { text ->
                        state = state.copy(editingMessageId = selectedId, editText = text, showUserMenu = false)
                    },
                    onDelete = {
                        state = state.copy(
                            messages = state.messages.filterNot { (it as? ChatMessage.User)?.id == selectedId },
                            showUserMenu = false,
                            selectedMessageId = null
                        )
                    },
                    onCopy = { clipboardManager?.setPrimaryClip(ClipData.newPlainText("Hamsafar", selectedText)) }
                )
            }
        }

        // Assistant message context menu
        if (state.showAssistantMenu) {
            val selectedId = state.selectedMessageId
            val selectedText = (state.messages.find { (it as? ChatMessage.Assistant)?.id == selectedId } as? ChatMessage.Assistant)?.text.orEmpty()
            if (selectedId != null) {
                AssistantMessageMenu(
                    messageId = selectedId,
                    onDismiss = { state = state.copy(showAssistantMenu = false, selectedMessageId = null) },
                    onCopy = { clipboardManager?.setPrimaryClip(ClipData.newPlainText("Hamsafar", selectedText)) },
                    onFeedback = { state = state.copy(showAssistantMenu = false, showFeedbackMenu = true, feedbackTargetId = selectedId) }
                )
            }
        }

        // Feedback menu
        if (state.showFeedbackMenu) {
            val feedbackId = state.feedbackTargetId
            if (feedbackId != null) {
                FeedbackMenu(
                    targetId = feedbackId,
                    onDismiss = { state = state.copy(showFeedbackMenu = false, feedbackTargetId = null) },
                    onThumbsUp = {
                        state = state.copy(
                            feedbackByMessageId = state.feedbackByMessageId + (feedbackId to true),
                            showFeedbackMenu = false,
                            feedbackTargetId = null
                        )
                    },
                    onThumbsDown = {
                        state = state.copy(
                            feedbackByMessageId = state.feedbackByMessageId + (feedbackId to false),
                            showFeedbackMenu = false,
                            feedbackTargetId = null
                        )
                    }
                )
            }
        }

        // Edit message overlay
        if (state.editingMessageId != null) {
            val editingId = state.editingMessageId!!
            EditMessageOverlay(
                messageId = editingId,
                initialText = state.editText,
                onDismiss = { state = state.copy(editingMessageId = null, editText = "") },
                onSave = { newText ->
                    state = state.copy(
                        messages = state.messages.map { message ->
                            val userMessage = message as? ChatMessage.User
                            if (userMessage != null && userMessage.id == editingId) {
                                userMessage.copy(text = newText)
                            } else {
                                message
                            }
                        },
                        editingMessageId = null,
                        editText = ""
                    )
                },
                onTextChange = { state = state.copy(editText = it) }
            )
        }
    }
}

@Composable
fun ColumnScope.MessagesArea(
    messages: List<ChatMessage>,
    onUserMessageClick: (String) -> Unit,
    onAssistantMessageClick: (String) -> Unit,
    onFeedbackClick: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .weight(1f),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        reverseLayout = true
    ) {
        items(messages.reversed()) { message ->
            when (message) {
                is ChatMessage.User -> UserMessageBubble(
                    message = message,
                    onClick = { onUserMessageClick(message.id) },
                    onFeedbackClick = { onFeedbackClick(message.id) }
                )
                is ChatMessage.Assistant -> AssistantMessageBubble(
                    message = message,
                    onClick = { onAssistantMessageClick(message.id) },
                    onFeedbackClick = { onFeedbackClick(message.id) }
                )
                is ChatMessage.System -> SystemMessageBubble(message = message)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserMessageBubble(
    message: ChatMessage.User,
    onClick: () -> Unit,
    onFeedbackClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .padding(horizontal = 8.dp)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(
                    topStart = 20.dp,
                    topEnd = 4.dp,
                    bottomStart = 20.dp,
                    bottomEnd = 20.dp
                ),
                color = MaterialTheme.colorScheme.primaryContainer,
                onClick = onClick
            ) {
                Column(
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        app.hamsafar.android.core.designsystem.HamsafarText(
                            text = "شما",
                            style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
                        )
                        if (message.hasContextMenu) {
                            androidx.compose.material3.IconButton(onClick = onClick) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "منو",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                    androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 4.dp))
                    app.hamsafar.android.core.designsystem.HamsafarText(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantMessageBubble(
    message: ChatMessage.Assistant,
    onClick: () -> Unit,
    onFeedbackClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .padding(horizontal = 8.dp)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(
                    topStart = 4.dp,
                    topEnd = 20.dp,
                    bottomStart = 20.dp,
                    bottomEnd = 20.dp
                ),
                color = MaterialTheme.colorScheme.surfaceVariant,
                onClick = onClick
            ) {
                Column(
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            app.hamsafar.android.core.designsystem.HamsafarStatusIndicator(
                                color = MaterialTheme.colorScheme.tertiary,
                                size = 8.dp
                            )
                            app.hamsafar.android.core.designsystem.HamsafarText(
                                text = "هم‌سفر",
                                style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                            )
                            if (message.isStreaming) {
                                androidx.compose.material3.CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.tertiary,
                                )
                            }
                        }
                        if (message.hasContextMenu) {
                            androidx.compose.material3.IconButton(onClick = onClick) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "منو",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                    androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 4.dp))
                    app.hamsafar.android.core.designsystem.HamsafarText(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    // Feedback row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        app.hamsafar.android.core.designsystem.HamsafarText(
                            text = "این پاسخ چقدر مفید بود؟",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        androidx.compose.material3.IconButton(onClick = onFeedbackClick) {
                            Icon(
                                imageVector = Icons.Default.ThumbUp,
                                contentDescription = "مفید بود",
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        androidx.compose.material3.IconButton(onClick = onFeedbackClick) {
                            Icon(
                                imageVector = Icons.Default.ThumbDown,
                                contentDescription = "مفید نبود",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SystemMessageBubble(message: ChatMessage.System) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center
    ) {
        Surface(
            modifier = Modifier.padding(horizontal = 32.dp, vertical = 4.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ) {
            app.hamsafar.android.core.designsystem.HamsafarText(
                text = message.text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

@Composable
fun InputArea(
    text: String,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    isSending: Boolean
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        color = MaterialTheme.colorScheme.surface,
        shape = app.hamsafar.android.core.designsystem.HamsafarShape.large,
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            app.hamsafar.android.core.designsystem.HamsafarTextField(
                value = text,
                onValueChange = onTextChange,
                modifier = Modifier.weight(1f),
                placeholder = "پیام خود را تایپ کنید...",
                singleLine = false,
                maxLines = 4
            )
            androidx.compose.material3.IconButton(
                onClick = { if (text.isNotBlank() && !isSending) onSend() },
                enabled = text.isNotBlank() && !isSending,
                modifier = Modifier.padding(start = 8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Send,
                    contentDescription = "ارسال",
                    tint = if (text.isNotBlank() && !isSending) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

// Context Menus
@Composable
fun UserMessageMenu(
    messageId: String,
    messageText: String,
    onDismiss: () -> Unit,
    onEdit: (String) -> Unit,
    onDelete: () -> Unit,
    onCopy: () -> Unit
) {
    app.hamsafar.android.core.designsystem.HamsafarMenu(
        expanded = true,
        onDismissRequest = onDismiss
    ) {
        app.hamsafar.android.core.designsystem.HamsafarMenuItem(
            text = "ویرایش",
            leadingIcon = { Icon(imageVector = Icons.Default.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            onClick = { onEdit(messageText); onDismiss() }
        )
        app.hamsafar.android.core.designsystem.HamsafarMenuItem(
            text = "کپی",
            leadingIcon = { Icon(imageVector = Icons.Default.ContentCopy, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            onClick = { onCopy(); onDismiss() }
        )
        app.hamsafar.android.core.designsystem.HamsafarMenuDivider()
        app.hamsafar.android.core.designsystem.HamsafarMenuItem(
            text = "حذف",
            leadingIcon = { Icon(imageVector = Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            isDestructive = true,
            onClick = { onDelete(); onDismiss() }
        )
    }
}

@Composable
fun AssistantMessageMenu(
    messageId: String,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onFeedback: () -> Unit
) {
    app.hamsafar.android.core.designsystem.HamsafarMenu(
        expanded = true,
        onDismissRequest = onDismiss
    ) {
        app.hamsafar.android.core.designsystem.HamsafarMenuItem(
            text = "کپی متن",
            leadingIcon = { Icon(imageVector = Icons.Default.ContentCopy, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            onClick = { onCopy(); onDismiss() }
        )
        app.hamsafar.android.core.designsystem.HamsafarMenuDivider()
        app.hamsafar.android.core.designsystem.HamsafarMenuItem(
            text = "بازخورد",
            leadingIcon = { Icon(imageVector = Icons.Default.FavoriteBorder, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary) },
            onClick = { onFeedback(); onDismiss() }
        )
    }
}

@Composable
fun FeedbackMenu(
    targetId: String,
    onDismiss: () -> Unit,
    onThumbsUp: () -> Unit,
    onThumbsDown: () -> Unit
) {
    app.hamsafar.android.core.designsystem.HamsafarBottomSheet(
        expanded = true,
        onDismissRequest = onDismiss
    ) {
        app.hamsafar.android.core.designsystem.HamsafarText(
            text = "بازخورد شما درباره این پاسخ",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            app.hamsafar.android.core.designsystem.HamsafarSecondaryButton(
                onClick = { onThumbsUp(); onDismiss() },
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(imageVector = Icons.Default.ThumbUp, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp).padding(end = 8.dp))
                    app.hamsafar.android.core.designsystem.HamsafarText(text = "مفید بود")
                }
            }
            app.hamsafar.android.core.designsystem.HamsafarOutlinedButton(
                onClick = { onThumbsDown(); onDismiss() },
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(imageVector = Icons.Default.ThumbDown, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp).padding(end = 8.dp))
                    app.hamsafar.android.core.designsystem.HamsafarText(text = "مفید نبود")
                }
            }
        }
    }
}

@Composable
fun EditMessageOverlay(
    messageId: String,
    initialText: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onTextChange: (String) -> Unit
) {
    var text by remember { mutableStateOf(initialText) }
    // Sync with initialText if needed
    if (initialText != text) text = initialText

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        // Backdrop
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable { onDismiss() }
        )

        // Dialog
        Surface(
            modifier = Modifier
                .width(320.dp)
                .align(Alignment.Center),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 16.dp
        ) {
            Column(
                modifier = Modifier.padding(24.dp)
            ) {
                app.hamsafar.android.core.designsystem.HamsafarText(
                    text = "ویرایش پیام",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
                )
                app.hamsafar.android.core.designsystem.HamsafarTextField(
                    value = text,
                    onValueChange = { onTextChange(it); text = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "متن پیام را ویرایش کنید",
                    singleLine = false,
                    maxLines = 4
                )
                androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 24.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    app.hamsafar.android.core.designsystem.HamsafarTextButton(onClick = onDismiss) {
                        Text("انصراف")
                    }
                    androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(start = 8.dp))
                    app.hamsafar.android.core.designsystem.HamsafarPrimaryButton(onClick = { onSave(text); onDismiss() }) {
                        Text("ذخیره")
                    }
                }
            }
        }
    }
}
