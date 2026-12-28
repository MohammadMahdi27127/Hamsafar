package app.hamsafar.android.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.AppChip
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.GradientButton
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.LocalAppColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface HistoryUiState {
    data object Loading : HistoryUiState
    data class Loaded(val conversations: List<StoredConversation>) : HistoryUiState
    data class Failed(val message: String) : HistoryUiState
}

/**
 * Conversation history: grouped list, debounced local search, rename,
 * delete-with-confirmation, and a distinct (subtle) Planner treatment.
 * The screen owns loading so callers only react to user intent.
 *
 * [outstandingRunConversationIds] is a set of conversation IDs that have a
 * persisted outstanding Agent run (in-progress or waiting for confirmation).
 * A small visual indicator is shown on matching conversation cards so the
 * user knows which conversations have pending activity and can open them to
 * trigger recovery.
 */
@Composable
fun ConversationHistoryScreen(
    repository: ConversationRepository,
    onBack: () -> Unit,
    onOpenConversation: (StoredConversation) -> Unit,
    onNewChat: () -> Unit,
    outstandingRunConversationIds: Set<String> = emptySet(),
) {
    val colors = LocalAppColors.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var debouncedQuery by remember { mutableStateOf("") }
    var refreshKey by remember { mutableIntStateOf(0) }
    var menuTarget by remember { mutableStateOf<StoredConversation?>(null) }
    var menuAnchor by remember { mutableStateOf<Rect?>(null) }
    var renameTarget by remember { mutableStateOf<StoredConversation?>(null) }
    var deleteTarget by remember { mutableStateOf<StoredConversation?>(null) }

    LaunchedEffect(query) {
        delay(300)
        debouncedQuery = query
    }

    val uiState by produceState<HistoryUiState>(HistoryUiState.Loading, debouncedQuery, refreshKey) {
        value = runCatching { repository.searchConversations(debouncedQuery) }
            .fold(
                onSuccess = { HistoryUiState.Loaded(it) },
                onFailure = { HistoryUiState.Failed("خواندن تاریخچه ناموفق بود.") },
            )
    }

    androidx.activity.compose.BackHandler {
        when {
            renameTarget != null -> renameTarget = null
            deleteTarget != null -> deleteTarget = null
            menuTarget != null -> menuTarget = null
            else -> onBack()
        }
    }

    AnimatedBackground(modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HistoryCircleButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowForward, "بازگشت", tint = colors.ink, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("تاریخچه گفتگوها", color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("همهٔ گفتگوهای قبلی تو", color = colors.muted, fontSize = 11.sp)
                }
                Spacer(Modifier.weight(1f))
                HistoryCircleButton(onClick = onNewChat) {
                    Icon(Icons.Default.Add, "گفتگوی جدید", tint = colors.ink, modifier = Modifier.size(20.dp))
                }
            }

            // Search
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    .clip(HamsafarShape.full)
                    .background(colors.card.copy(alpha = 0.55f))
                    .border(1.dp, colors.line, HamsafarShape.full)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.Search, "جستجو", tint = colors.muted, modifier = Modifier.size(18.dp))
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.ink),
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    decorationBox = { inner ->
                        if (query.isEmpty()) {
                            Text("جستجوی عنوان یا متن گفتگو…", color = colors.muted, fontSize = 13.sp)
                        }
                        inner()
                    },
                )
            }

            Spacer(Modifier.height(8.dp))

            when (val state = uiState) {
                HistoryUiState.Loading -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.CircularProgressIndicator(color = colors.accent1)
                }
                is HistoryUiState.Failed -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.message, color = colors.muted, fontSize = 13.sp)
                        TextButton(onClick = { refreshKey++ }) { Text("تلاش دوباره") }
                    }
                }
                is HistoryUiState.Loaded -> {
                    if (state.conversations.isEmpty()) {
                        HistoryEmptyState(
                            modifier = Modifier.weight(1f),
                            isSearching = debouncedQuery.isNotBlank(),
                        )
                    } else {
                        val sections = ConversationDates.sections(state.conversations, System.currentTimeMillis())
                        val now = System.currentTimeMillis()
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            sections.forEach { section ->
                                item(key = "section-${section.label}") {
                                    Text(
                                        section.label,
                                        color = colors.muted,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                                    )
                                }
                                items(section.conversations, key = { it.id }) { conversation ->
                                    ConversationCard(
                                        conversation = conversation,
                                        timeLabel = ConversationDates.timeLabel(conversation.updatedAtEpochMs, now),
                                        hasOutstandingRun = conversation.id in outstandingRunConversationIds,
                                        onClick = { onOpenConversation(conversation) },
                                        onMenu = { rect -> menuAnchor = rect; menuTarget = conversation },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        menuTarget?.let { target ->
            HistoryAnchoredPopup(anchor = menuAnchor, onDismiss = { menuTarget = null }) {
                GlassCard(
                    modifier = Modifier.width(236.dp),
                    surfaceColorOverride = LocalAppColors.current.card,
                ) {
                    Column(Modifier.padding(8.dp)) {
                        HistoryMenuRow(Icons.Default.Edit, "تغییر نام", colors.accent1) {
                            renameTarget = target
                            menuTarget = null
                        }
                        androidx.compose.material3.HorizontalDivider(
                            color = colors.line,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                        HistoryMenuRow(Icons.Default.Delete, "حذف گفتگو", MaterialTheme.colorScheme.error) {
                            deleteTarget = target
                            menuTarget = null
                        }
                    }
                }
            }
        }

        renameTarget?.let { target ->
            RenameConversationOverlay(
                initialTitle = target.title,
                onDismiss = { renameTarget = null },
                onConfirm = { newTitle ->
                    renameTarget = null
                    scope.launch {
                        runCatching { repository.renameConversation(target.id, newTitle) }
                        refreshKey++
                    }
                },
            )
        }

        deleteTarget?.let { target ->
            DeleteConversationOverlay(
                title = target.title,
                onDismiss = { deleteTarget = null },
                onConfirm = {
                    deleteTarget = null
                    scope.launch {
                        runCatching { repository.deleteConversation(target.id) }
                        refreshKey++
                    }
                },
            )
        }
    }
}

@Composable
private fun ConversationCard(
    conversation: StoredConversation,
    timeLabel: String,
    onClick: () -> Unit,
    onMenu: (Rect) -> Unit,
    hasOutstandingRun: Boolean = false,
) {
    val colors = LocalAppColors.current
    val isPlanner = conversation.type == ConversationType.PLANNER
    val accent = if (isPlanner) colors.accent2 else colors.accent1

    GlassCard(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        glowColor = if (hasOutstandingRun) colors.accent1 else if (isPlanner) colors.accent2 else colors.accent1,
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            Box(contentAlignment = Alignment.TopEnd) {
                Box(
                    modifier = Modifier.size(40.dp).clip(HamsafarShape.sm)
                        .background(accent.copy(alpha = 0.16f))
                        .border(1.dp, accent.copy(alpha = 0.35f), HamsafarShape.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isPlanner) Icons.Default.History else Icons.Default.ChatBubbleOutline,
                        null,
                        tint = accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
                // Outstanding-run indicator: small pulsing dot in the top-left corner
                // of the icon tile. Shown when there is a pending Agent run for this
                // conversation (in-progress or awaiting user confirmation).
                if (hasOutstandingRun) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(HamsafarShape.full)
                            .background(colors.accent1)
                            .border(1.5.dp, colors.card, HamsafarShape.full),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        conversation.title,
                        color = colors.ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(6.dp))
                    if (conversation.isBookmarked) {
                        Icon(
                            Icons.Default.Star,
                            "نشان‌شده",
                            tint = colors.gold,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    if (isPlanner) {
                        AppChip("برنامه‌ریز", selected = true, onClick = null)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    conversation.lastMessagePreview.ifBlank { "بدون پیام" },
                    color = colors.muted,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 18.sp,
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(timeLabel, color = colors.muted, fontSize = 11.sp)
                    Text(
                        " • ${ConversationDates.toPersianDigits(conversation.messageCount.toString())} پیام",
                        color = colors.muted,
                        fontSize = 11.sp,
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            var menuBounds by remember(conversation.id) { mutableStateOf<Rect?>(null) }
            Box(
                modifier = Modifier.size(32.dp).clip(HamsafarShape.full)
                    .onGloballyPositioned { menuBounds = it.boundsInWindow() }
                    .clickable { menuBounds?.let(onMenu) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.MoreVert, "گزینه‌ها", tint = colors.muted, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun HistoryEmptyState(modifier: Modifier = Modifier, isSearching: Boolean) {
    val colors = LocalAppColors.current
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier.size(76.dp).clip(HamsafarShape.full)
                .background(colors.accent1.copy(alpha = 0.12f))
                .border(1.dp, colors.accent1.copy(alpha = 0.3f), HamsafarShape.full),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.History, null, tint = colors.accent1, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(
            if (isSearching) "نتیجه‌ای پیدا نشد" else "هنوز گفتگویی نداری",
            color = colors.ink,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (isSearching) "عبارت دیگری را جستجو کن." else "بعد از شروع اولین گفتگو با هم‌سفر، همهٔ گفتگوها اینجا نگه داشته می‌شوند.",
            color = colors.muted,
            fontSize = 13.sp,
            lineHeight = 21.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun HistoryCircleButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    val colors = LocalAppColors.current
    Box(
        modifier = Modifier.size(44.dp).clip(HamsafarShape.full)
            .background(colors.card.copy(alpha = 0.5f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Small menu popup anchored to the tapped row's ⋯ button. */
@Composable
private fun HistoryAnchoredPopup(
    anchor: Rect?,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val rect = anchor ?: return
    val provider = remember(rect) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: androidx.compose.ui.unit.IntRect,
                windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: androidx.compose.ui.unit.IntSize,
            ): androidx.compose.ui.unit.IntOffset {
                val margin = 24
                val maxX = (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin)
                val x = (rect.right.toInt() - popupContentSize.width).coerceIn(margin, maxX)
                var y = rect.bottom.toInt() + 12
                if (y + popupContentSize.height > windowSize.height - margin) {
                    y = rect.top.toInt() - popupContentSize.height - 12
                }
                val maxY = (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin)
                return androidx.compose.ui.unit.IntOffset(x, y.coerceIn(margin, maxY))
            }
        }
    }
    Popup(
        popupPositionProvider = provider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true),
    ) { content() }
}

@Composable
private fun HistoryOverlay(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize()
            .background(Color.Black.copy(0.55f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun HistoryMenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    color: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(HamsafarShape.sm)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, label, tint = color, modifier = Modifier.size(18.dp))
        Text(label, color = LocalAppColors.current.ink, fontSize = 14.sp)
    }
}

@Composable
private fun RenameConversationOverlay(
    initialTitle: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val colors = LocalAppColors.current
    var title by remember { mutableStateOf(initialTitle) }
    HistoryOverlay(onDismiss = onDismiss) {
        GlassCard(modifier = Modifier.fillMaxWidth().padding(32.dp)) {
            Column(Modifier.padding(20.dp)) {
                Text("تغییر نام گفتگو", color = colors.ink, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier.fillMaxWidth().clip(HamsafarShape.md)
                        .background(colors.chip).padding(12.dp),
                ) {
                    BasicTextField(
                        value = title,
                        onValueChange = { title = it },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.ink),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("انصراف") }
                    Spacer(Modifier.width(8.dp))
                    GradientButton(
                        onClick = { if (title.isNotBlank()) onConfirm(title) },
                        modifier = Modifier.width(140.dp),
                        height = 44.dp,
                        enabled = title.isNotBlank(),
                    ) {
                        Text("ذخیره", color = colors.buttonText, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun DeleteConversationOverlay(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = LocalAppColors.current
    HistoryOverlay(onDismiss = onDismiss) {
        GlassCard(modifier = Modifier.fillMaxWidth().padding(32.dp)) {
            Column(Modifier.padding(20.dp)) {
                Text("حذف گفتگو", color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    "«$title» و همهٔ پیام‌هایش برای همیشه حذف می‌شود. کارها و برنامه‌های ثبت‌شده دست نمی‌خورند.",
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
