package app.hamsafar.android

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.AppChip
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.HamsafarAvatarSmall
import app.hamsafar.android.core.designsystem.HamsafarBottomNav
import app.hamsafar.android.core.designsystem.HamsafarBottomNavItem
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.IconTile
import app.hamsafar.android.core.designsystem.LocalAppColors
import app.hamsafar.android.core.designsystem.MessageAccentColors
import app.hamsafar.android.core.designsystem.MessageTypeChip
import app.hamsafar.android.feature.sms.SmsImportantMessage
import app.hamsafar.android.feature.sms.SmsMonitoringController
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

// ─── Model ───────────────────────────────────────────────────────────────────

enum class ImportantMessageType(val wire: String, val label: String) {
    URGENT("URGENT", "فوری"),
    COMMITMENT("COMMITMENT", "تعهد"),
    REQUEST("REQUEST", "درخواست"),
    DECISION("DECISION", "تصمیم"),
}

/**
 * Messaging sources shown in the filter bar. Only [SMS] currently has a real
 * on-device data pipeline; the other sources are reserved so a future
 * integration can plug in without replacing the screen architecture.
 */
enum class MessageSource(val wire: String, val label: String) {
    ALL("ALL", "همه"),
    TELEGRAM("TELEGRAM", "تلگرام"),
    SMS("SMS", "SMS"),
    BALE("BALE", "بله"),
    EITAA("EITAA", "ایتا"),
    RUBIKA("RUBIKA", "روبیکا"),
}

data class ImportantMessage(
    val id: String,
    val source: MessageSource = MessageSource.SMS,
    val sender: String,
    val receivedAtEpochMs: Long,
    val receivedAt: String,
    val timeLabel: String,
    val type: ImportantMessageType,
    val text: String,
    val deadline: String? = null,
    val isRead: Boolean = false,
)

// ─── Screen ──────────────────────────────────────────────────────────────────

@Composable
fun ImportantMessagesScreen(
    messages: List<ImportantMessage> = emptyList(),
    smsController: SmsMonitoringController? = null,
    onBack: () -> Unit = {},
    onConvertToTask: (ImportantMessage) -> Unit = {},
    onDismiss: (ImportantMessage) -> Unit = {},
    onOpenDrawer: () -> Unit = {},
    onNavigateHome: () -> Unit = {},
    onNavigateTasks: () -> Unit = {},
) {
    val colors = LocalAppColors.current
    val scope = rememberCoroutineScope()
    val reduceMotion = rememberSystemReduceMotion()

    // Reactive source of truth: observe Room through the controller Flow so new
    // analysis results, read-state and dismissal changes appear immediately.
    // Falls back to the static list when no controller is supplied.
    val source = remember(smsController) {
        smsController?.importantMessagesFlow(100)?.map { list -> list.map { it.toImportantMessage() } }
    }
    val actualMessages by remember(source, messages) {
        source ?: flowOf(messages)
    }.collectAsState(initial = messages)

    var selectedSource by remember { mutableStateOf(MessageSource.ALL) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    // Search over the fields the model actually has (sender + message text).
    val visible = actualMessages
        .filter { selectedSource == MessageSource.ALL || it.source == selectedSource }
        .filter { message ->
            val q = query.trim()
            q.isEmpty() ||
                message.sender.contains(q, ignoreCase = true) ||
                message.text.contains(q, ignoreCase = true)
        }

    // Counters are derived from real records; sources without data stay zero.
    val countBySource = actualMessages.groupingBy { it.source }.eachCount()
    fun countOf(source: MessageSource): Int =
        if (source == MessageSource.ALL) actualMessages.size else countBySource[source] ?: 0

    // Read state and dismissal are persisted through the controller into Room;
    // the reactive query above reflects the result (no separate UI-only state).
    val markRead: (ImportantMessage) -> Unit = { message ->
        if (!message.isRead) smsController?.let { c -> scope.launch { c.markImportantRead(message.id) } }
    }
    val toggleRead: (ImportantMessage) -> Unit = { message ->
        smsController?.let { c ->
            scope.launch {
                if (message.isRead) c.markImportantUnread(message.id) else c.markImportantRead(message.id)
            }
        }
    }
    val dismiss: (ImportantMessage) -> Unit = { message ->
        // Dismiss the analysis card only; the underlying raw SMS record is left
        // to its own retention policy and is never deleted here.
        smsController?.let { c -> scope.launch { c.dismissImportant(message.id) } }
        onDismiss(message)
    }

    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }

    AnimatedBackground {
        Column(Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = if (reduceMotion) true else entered,
                enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(240)) + slideInVertically(tween(240)) { it / 24 },
                exit = ExitTransition.None,
                modifier = Modifier.weight(1f),
            ) {
                Column(Modifier.fillMaxSize()) {
                    // Header: [menu (right/in RTL start)] [brand] [search (left/end)]
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            HeaderCircleButton(onClick = onOpenDrawer) { TwoLineMenuIcon() }
                        }
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.card)
                                .shadow(5.dp, RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            HamsafarAvatarSmall(size = 28.dp)
                        }
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                            HeaderCircleButton(onClick = {
                                searchOpen = !searchOpen
                                if (!searchOpen) query = ""
                            }) {
                                Icon(
                                    Icons.Default.Search,
                                    contentDescription = if (searchOpen) "بستن جستجو" else "جستجو",
                                    tint = if (searchOpen) colors.accent1 else colors.ink,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }

                    // Source filter bar (horizontally scrollable) with back chevron.
                    SourceFilterBar(
                        selected = selectedSource,
                        countOf = { countOf(it) },
                        onSelect = { selectedSource = it },
                        onBack = onBack,
                    )

                    if (searchOpen) {
                        SearchField(
                            query = query,
                            onQueryChange = { query = it },
                            onClear = { query = "" },
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    if (visible.isEmpty()) {
                        EmptyMessages(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            source = selectedSource,
                            query = query.trim(),
                        )
                    } else {
                        val listState = rememberLazyListState()
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            itemsIndexed(visible, key = { _, message -> message.id }) { index, message ->
                                var shown by remember(message.id) { mutableStateOf(reduceMotion) }
                                LaunchedEffect(message.id, reduceMotion) {
                                    if (reduceMotion) {
                                        shown = true
                                    } else {
                                        delay((index.coerceAtMost(8)) * 45L)
                                        shown = true
                                    }
                                }
                                AnimatedVisibility(
                                    visible = shown,
                                    enter = if (reduceMotion) EnterTransition.None
                                    else fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 6 },
                                ) {
                                    ImportantMessageCard(
                                        message = message,
                                        reduceMotion = reduceMotion,
                                        onOpen = { markRead(message) },
                                        onConvertToTask = { onConvertToTask(message) },
                                        onToggleRead = { toggleRead(message) },
                                        onDismiss = { dismiss(message) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Existing shared bottom navigation; Messages is the active tab.
            HamsafarBottomNav(
                items = listOf(
                    HamsafarBottomNavItem(Icons.Default.Home, "خانه"),
                    HamsafarBottomNavItem(Icons.Default.Assignment, "کارها"),
                    HamsafarBottomNavItem(Icons.AutoMirrored.Filled.Message, "پیام‌ها"),
                ),
                selectedIndex = 2,
                onSelect = { index ->
                    when (index) {
                        0 -> onNavigateHome()
                        1 -> onNavigateTasks()
                        else -> Unit // already on Messages
                    }
                },
                reduceMotion = reduceMotion,
            )
        }
    }
}

// ─── Header bits ─────────────────────────────────────────────────────────────

@Composable
private fun HeaderCircleButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    val colors = LocalAppColors.current
    Box(
        modifier = Modifier
            .size(44.dp)
            .shadow(5.dp, CircleShape)
            .clip(CircleShape)
            .background(colors.card)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** Two horizontal lines, upper one longer (brand menu glyph). */
@Composable
private fun TwoLineMenuIcon() {
    val colors = LocalAppColors.current
    Column(
        verticalArrangement = Arrangement.spacedBy(5.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Box(
            Modifier
                .width(18.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(colors.ink),
        )
        Box(
            Modifier
                .width(12.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(colors.ink),
        )
    }
}

// ─── Source filter bar ───────────────────────────────────────────────────────

@Composable
private fun SourceFilterBar(
    selected: MessageSource,
    countOf: (MessageSource) -> Int,
    onSelect: (MessageSource) -> Unit,
    onBack: () -> Unit,
) {
    val colors = LocalAppColors.current
    val scrollState = rememberScrollState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.card)
            .padding(start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(scrollState)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MessageSource.entries.forEach { source ->
                val isSelected = source == selected
                val count = countOf(source)
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelect(source) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = source.label,
                            color = if (isSelected) colors.accent1 else colors.ink,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        )
                        if (count > 0) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(colors.accent1),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = toPersianDigits(count.toString()),
                                    color = colors.buttonText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .width(36.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (isSelected) colors.accent1 else Color.Transparent),
                    )
                }
            }
        }
        // Back chevron at the end of the bar (visual left in RTL).
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.KeyboardArrowLeft,
                contentDescription = "بازگشت",
                tint = colors.ink,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.card)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Search, contentDescription = null, tint = colors.muted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = TextStyle(color = colors.ink, fontSize = 13.sp),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                if (query.isEmpty()) {
                    Text("جستجو در پیام‌ها", color = colors.muted, fontSize = 13.sp)
                }
                inner()
            },
        )
        if (query.isNotEmpty()) {
            Icon(
                Icons.Outlined.Close,
                contentDescription = "پاک کردن جستجو",
                tint = colors.muted,
                modifier = Modifier.size(18.dp).clickable(onClick = onClear),
            )
        }
    }
}

// ─── Message card ────────────────────────────────────────────────────────────

@Composable
private fun ImportantMessageCard(
    message: ImportantMessage,
    reduceMotion: Boolean,
    onOpen: () -> Unit,
    onConvertToTask: () -> Unit,
    onToggleRead: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    val accent = accentOf(message.type)

    var expanded by remember { mutableStateOf(false) }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 22.dp,
        glowColor = accent,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { if (!expanded) onOpen(); expanded = !expanded }
                .then(if (reduceMotion) Modifier else Modifier.animateContentSize(tween(220)))
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SenderAvatar(sender = message.sender)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = message.sender,
                            color = colors.ink,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!message.isRead) {
                            Spacer(Modifier.width(6.dp))
                            Box(Modifier.size(7.dp).clip(CircleShape).background(colors.accent1))
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                SourceBadge(source = message.source)
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = message.text,
                    color = colors.ink,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = message.timeLabel,
                    color = colors.muted,
                    fontSize = 11.sp,
                )
            }

            if (expanded) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "${message.source.label}  •  ${message.receivedAt}",
                    color = colors.muted,
                    fontSize = 11.sp,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MessageTypeChip(type = message.type.wire)
                    message.deadline?.let { deadline ->
                        Spacer(Modifier.width(6.dp))
                        AppChip(text = deadline, selected = true, color = colors.gold, modifier = Modifier)
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Default.Schedule,
                            contentDescription = "مهلت",
                            tint = colors.gold,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Convert to task
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(Brush.horizontalGradient(listOf(accent, accent.copy(alpha = 0.7f))))
                            .clickable(onClick = onConvertToTask)
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.TaskAlt, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تبدیل به کار", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }

                    // Toggle read / unread (persisted)
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(HamsafarShape.full)
                            .background(colors.card)
                            .clickable(onClick = onToggleRead),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (message.isRead) Icons.Outlined.MarkEmailUnread else Icons.Outlined.MarkEmailRead,
                            contentDescription = if (message.isRead) "خوانده‌نشده" else "خوانده‌شده",
                            tint = colors.muted,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    // Dismiss the analysis card (not a raw-message delete)
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(HamsafarShape.full)
                            .background(colors.card)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = "نادیده گرفتن پیام",
                            tint = colors.muted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SenderAvatar(sender: String) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFF7C5CFC), Color(0xFF6366F1)))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = senderInitial(sender),
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** Sensible neutral initial for the avatar (never invents personal data). */
private fun senderInitial(sender: String): String {
    val ch = sender.trim().firstOrNull { it.isLetterOrDigit() }
    return ch?.toString() ?: "؟"
}

@Composable
private fun SourceBadge(source: MessageSource) {
    val colors = LocalAppColors.current
    val (tint, icon) = sourceAppearance(source, colors.accent1)
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(tint),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = "منبع: ${source.label}",
            tint = Color.White,
            modifier = Modifier.size(14.dp),
        )
    }
}

private fun sourceAppearance(source: MessageSource, fallback: Color): Pair<Color, ImageVector> = when (source) {
    MessageSource.TELEGRAM -> Color(0xFF2AABEE) to Icons.AutoMirrored.Filled.Send
    MessageSource.SMS, MessageSource.ALL -> fallback to Icons.Default.Sms
    MessageSource.BALE -> Color(0xFF14B8A6) to Icons.Default.Chat
    MessageSource.EITAA -> Color(0xFFF59E0B) to Icons.Default.Chat
    MessageSource.RUBIKA -> Color(0xFF8B5CF6) to Icons.Default.Chat
}

// ─── Empty state ─────────────────────────────────────────────────────────────

@Composable
private fun EmptyMessages(
    modifier: Modifier = Modifier,
    source: MessageSource = MessageSource.ALL,
    query: String = "",
) {
    val colors = LocalAppColors.current
    val title: String
    val subtitle: String
    when {
        query.isNotEmpty() -> {
            title = "نتیجه‌ای پیدا نشد"
            subtitle = "برای «$query» پیامی در پیام‌های موجود پیدا نشد."
        }
        source == MessageSource.SMS || source == MessageSource.ALL -> {
            title = "پیام مهمی نیست"
            subtitle = "وقتی پیام مهمی از پیام‌های SMS تشخیص داده شود، اینجا نمایش داده می‌شود."
        }
        else -> {
            title = "اتصال ${source.label} هنوز فعال نیست"
            subtitle = "فعلاً فقط پیام‌های مهم SMS روی دستگاه در دسترس‌اند. این منبع پس از اتصال، همین‌جا نمایش داده می‌شود."
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IconTile(colors.accent2, size = 60.dp, cornerRadius = 18.dp) {
                Icon(Icons.Outlined.TaskAlt, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.height(16.dp))
            Text(title, color = colors.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                color = colors.muted,
                fontSize = 12.sp,
                lineHeight = 19.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

// ─── Helpers ─────────────────────────────────────────────────────────────────

private fun accentOf(type: ImportantMessageType): Color = when (type) {
    ImportantMessageType.URGENT -> MessageAccentColors.urgent
    ImportantMessageType.COMMITMENT -> MessageAccentColors.commitment
    ImportantMessageType.REQUEST -> MessageAccentColors.request
    ImportantMessageType.DECISION -> MessageAccentColors.decision
}

/** Convert Latin digits inside [input] to Persian digits. */
internal fun toPersianDigits(input: String): String {
    val sb = StringBuilder(input.length)
    for (c in input) {
        sb.append(
            when (c) {
                '0' -> '۰'; '1' -> '۱'; '2' -> '۲'; '3' -> '۳'; '4' -> '۴'
                '5' -> '۵'; '6' -> '۶'; '7' -> '۷'; '8' -> '۸'; '9' -> '۹'
                else -> c
            }
        )
    }
    return sb.toString()
}

/**
 * System reduced-motion proxy: an animator duration scale of 0 disables the
 * non-essential entrance animations while keeping every action usable.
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

private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

private fun SmsImportantMessage.toImportantMessage(): ImportantMessage {
    val type = when (category) {
        "deadline", "appointment" -> ImportantMessageType.COMMITMENT
        "payment", "banking_transaction" -> ImportantMessageType.DECISION
        "delivery" -> ImportantMessageType.REQUEST
        else -> ImportantMessageType.URGENT
    }
    // Expiry is read from the sanitized extraction JSON; never render the raw
    // JSON blob in the UI.
    val deadline = Regex("\"expiryEpochMs\"\\s*:\\s*(\\d+)")
        .find(extractionJson)?.groupValues?.get(1)?.toLongOrNull()
        ?.let { java.text.DateFormat.getDateInstance().format(java.util.Date(it)) }
    val timeLabel = runCatching {
        toPersianDigits(
            Instant.ofEpochMilli(receivedAtEpochMs)
                .atZone(ZoneId.systemDefault())
                .toLocalTime()
                .format(TIME_FORMAT)
        )
    }.getOrElse {
        toPersianDigits(
            java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
                .format(java.util.Date(receivedAtEpochMs))
        )
    }
    return ImportantMessage(
        id = analysisId,
        source = MessageSource.SMS,
        sender = sender?.takeIf { it.isNotBlank() } ?: "فرستنده ناشناس",
        receivedAtEpochMs = receivedAtEpochMs,
        receivedAt = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(receivedAtEpochMs)),
        timeLabel = timeLabel,
        type = type,
        text = body?.takeIf { it.isNotBlank() } ?: "متن اصلی پس از پایان دورهٔ نگهداری در دسترس نیست.",
        deadline = deadline,
        isRead = isRead,
    )
}
