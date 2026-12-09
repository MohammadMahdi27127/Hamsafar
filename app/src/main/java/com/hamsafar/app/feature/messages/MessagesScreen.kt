package com.hamsafar.app.feature.messages

import android.animation.ValueAnimator
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hamsafar.app.core.ui.AmbientBackground
import com.hamsafar.app.core.ui.AppIconButton
import com.hamsafar.app.core.ui.GlassCard
import com.hamsafar.app.core.ui.GradientButton
import com.hamsafar.app.core.ui.IconTile
import com.hamsafar.app.core.ui.StaggeredEntrance
import com.hamsafar.app.domain.model.Task
import com.hamsafar.app.feature.calendar.CalendarEngine
import com.hamsafar.app.theme.HamsafarFontFamily
import com.hamsafar.app.theme.LocalAppColors
import com.hamsafar.app.viewmodel.TaskViewModel

private enum class MessageFilter(val label: String) {
    ALL("همه"),
    REQUESTS("درخواست‌ها"),
    COMMITMENTS("تعهدات")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesScreen(
    messagesViewModel: MessagesViewModel,
    taskViewModel: TaskViewModel,
    onMenu: () -> Unit,
    onCheckBale: () -> Unit,
    isBaleSyncRunning: Boolean = false,
    refreshMessage: String? = null
) {
    val c = LocalAppColors.current
    val messages by messagesViewModel.messages.collectAsState()
    val hasMore by messagesViewModel.hasMore.collectAsState()
    val isLoadingMore by messagesViewModel.isLoadingMore.collectAsState()
    val loadError by messagesViewModel.loadError.collectAsState()
    val listState = rememberLazyListState()
    val motionEnabled = remember { ValueAnimator.areAnimatorsEnabled() }
    var filter by remember { mutableStateOf(MessageFilter.ALL) }
    var selectedMessage by remember { mutableStateOf<ImportantMessage?>(null) }
    var taskTitle by remember { mutableStateOf("") }
    val sheetState = rememberModalBottomSheetState()

    val filteredMessages = when (filter) {
        MessageFilter.REQUESTS -> messages.filter { it.type == ImportantMessageType.REQUEST }
        MessageFilter.COMMITMENTS -> messages.filter { it.type == ImportantMessageType.COMMITMENT }
        MessageFilter.ALL -> messages
    }

    LaunchedEffect(listState, filteredMessages.size, hasMore, isLoadingMore) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { lastVisible ->
                val threshold = (filteredMessages.size - 5).coerceAtLeast(0)
                if (filteredMessages.isNotEmpty() && hasMore && !isLoadingMore && lastVisible >= threshold) {
                    messagesViewModel.loadNextPage()
                }
            }
    }

    Box(Modifier.fillMaxSize()) {
        AmbientBackground()
        Column(
            Modifier.fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            StaggeredEntrance(0, Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PlatformTile(
                        platform = MessagePlatform.BALE,
                        size = 46.dp,
                        isHeader = true
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "پیام‌های مهم",
                            color = c.ink,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = HamsafarFontFamily
                        )
                        Text(
                            "درخواست‌ها، تعهدها و تصمیم‌ها",
                            color = c.muted,
                            fontSize = 11.sp,
                            fontFamily = HamsafarFontFamily
                        )
                    }
                    AppIconButton(
                        Icons.Outlined.Menu,
                        "باز کردن منو",
                        onMenu,
                        tint = c.accent1
                    )
                    AppIconButton(
                        Icons.Outlined.FilterList,
                        "تغییر فیلتر پیام‌ها",
                        {
                            filter = when (filter) {
                                MessageFilter.ALL -> MessageFilter.REQUESTS
                                MessageFilter.REQUESTS -> MessageFilter.COMMITMENTS
                                MessageFilter.COMMITMENTS -> MessageFilter.ALL
                            }
                        },
                        tint = c.accent2
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            GradientButton(
                text = if (isBaleSyncRunning) "در حال تحلیل پیام‌های ذخیره‌شده…" else "به‌روزرسانی وضعیت",
                modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                enabled = !isBaleSyncRunning
            ) { onCheckBale() }
            Text(
                "برای دریافت پیام‌های تازه، هم‌سفر در پنجره امن بله فقط گفتگوهایی را بررسی می‌کند که قبلاً به آن‌ها اجازه داده‌ای.",
                color = c.muted,
                fontSize = 10.sp,
                fontFamily = HamsafarFontFamily
            )
            refreshMessage?.let { message ->
                Text(
                    message,
                    color = c.accent1,
                    fontSize = 10.sp,
                    fontFamily = HamsafarFontFamily
                )
            }

            Spacer(Modifier.height(12.dp))
            StaggeredEntrance(1, Modifier.fillMaxWidth()) {
                SummaryCard(messages = messages, hasMore = hasMore)
            }

            Spacer(Modifier.height(12.dp))
            StaggeredEntrance(2, Modifier.fillMaxWidth()) {
                FilterChips(
                    selectedLabel = filter.label,
                    onSelected = { label ->
                        filter = MessageFilter.entries.firstOrNull { it.label == label } ?: MessageFilter.ALL
                    }
                )
            }

            Spacer(Modifier.height(10.dp))
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 14.dp)
            ) {
                itemsIndexed(filteredMessages, key = { _, message -> message.id }) { index, message ->
                    AnimatedVisibility(
                        visible = true,
                        modifier = Modifier.fillMaxWidth().then(
                            if (motionEnabled) Modifier.animateItem() else Modifier
                        ),
                        enter = if (motionEnabled) {
                            fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 14 }
                        } else fadeIn(tween(1))
                    ) {
                        MessageCard(message = message) {
                            selectedMessage = message
                            taskTitle = message.suggestedTaskTitle
                        }
                    }
                }
                if (filteredMessages.isEmpty()) {
                    item {
                        GlassCard(Modifier.fillMaxWidth(), padding = 18.dp) {
                            Text(
                                if (hasMore) "برای پیدا کردن موارد این دسته، پیام‌های بیشتری بارگذاری می‌شوند."
                                else "پیامی در این دسته وجود ندارد.",
                                color = c.muted,
                                fontSize = 12.sp,
                                fontFamily = HamsafarFontFamily
                            )
                        }
                    }
                }
                if (hasMore || isLoadingMore || loadError) {
                    item(key = "messages-load-more") {
                        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            if (isLoadingMore) {
                                androidx.compose.material3.CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.dp,
                                    color = c.accent1
                                )
                                Text("در حال بارگذاری پیام‌های بیشتر…", color = c.muted, fontSize = 10.sp, fontFamily = HamsafarFontFamily)
                            } else {
                                TextButton(onClick = {
                                    if (loadError) messagesViewModel.retryLoadNextPage()
                                    else messagesViewModel.loadNextPage()
                                }) {
                                    Text(if (loadError) "بارگذاری ناموفق بود؛ تلاش دوباره" else "بارگذاری پیام‌های بیشتر", fontFamily = HamsafarFontFamily)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selectedMessage?.let { message ->
        ModalBottomSheet(
            onDismissRequest = { selectedMessage = null },
            sheetState = sheetState,
            containerColor = c.bg,
            contentColor = c.ink
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .imePadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "افزودن کار جدید",
                    color = c.ink,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = HamsafarFontFamily
                )
                Text(
                    "عنوان پیشنهادی از پیام استخراج شده است؛ می‌توانی آن را ویرایش کنی.",
                    color = c.muted,
                    fontSize = 11.sp,
                    fontFamily = HamsafarFontFamily
                )
                OutlinedTextField(
                    value = taskTitle,
                    onValueChange = { taskTitle = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("عنوان کار", fontFamily = HamsafarFontFamily) },
                    shape = RoundedCornerShape(16.dp)
                )
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = .05f))
                        .border(1.dp, c.line, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconTile(
                        Icons.Outlined.Schedule,
                        contentDescription = "مهلت انجام کار",
                        size = 38.dp,
                        first = c.gold,
                        second = c.accent2
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("مهلت انجام", color = c.muted, fontSize = 10.sp, fontFamily = HamsafarFontFamily)
                        Text(
                            message.deadlineLabel?.let { "مهلت: $it" } ?: "بدون مهلت مشخص",
                            color = c.ink,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = HamsafarFontFamily
                        )
                    }
                }
                GradientButton(
                    text = "ذخیره کار",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = taskTitle.isNotBlank()
                ) {
                    taskViewModel.save(
                        Task(
                            title = taskTitle.trim(),
                            dueAtMillis = message.deadlineAtMillis
                        )
                    )
                    selectedMessage = null
                }
                TextButton(
                    onClick = { selectedMessage = null },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                ) {
                    Text("انصراف", fontFamily = HamsafarFontFamily)
                }
            }
        }
    }
}

@Composable
fun SummaryCard(messages: List<ImportantMessage>, hasMore: Boolean = false) {
    val c = LocalAppColors.current
    val urgent = messages.count { it.type == ImportantMessageType.URGENT }
    val commitments = messages.count { it.type == ImportantMessageType.COMMITMENT }
    val requests = messages.count { it.type == ImportantMessageType.REQUEST }
    val decisions = messages.count { it.type == ImportantMessageType.DECISION }

    GlassCard(
        Modifier.fillMaxWidth(),
        padding = 14.dp,
        glow = Color(0xFF8B7CF6)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(
                icon = Icons.Outlined.AutoAwesome,
                contentDescription = "خلاصه هوشمند",
                size = 46.dp,
                first = Color(0xFFC4B5FD),
                second = Color(0xFF6D5BD0)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    "خلاصه هوشمند",
                    color = c.muted,
                    fontSize = 11.sp,
                    fontFamily = HamsafarFontFamily
                )
                Text(
                    if (hasMore) "حداقل ${CalendarEngine.digits(messages.size)} مورد بارگذاری شده"
                    else "${CalendarEngine.digits(messages.size)} پیام نیاز به توجه دارد",
                    color = c.ink,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = HamsafarFontFamily
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TypeChip("فوری", urgent, ImportantMessageType.URGENT)
                    TypeChip("تعهد", commitments, ImportantMessageType.COMMITMENT)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TypeChip("درخواست", requests, ImportantMessageType.REQUEST)
                    TypeChip("تصمیم", decisions, ImportantMessageType.DECISION)
                }
            }
        }
    }
}

@Composable
fun FilterChips(
    selectedLabel: String,
    onSelected: (String) -> Unit
) {
    val c = LocalAppColors.current
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MessageFilter.entries.forEach { option ->
            val isSelected = selectedLabel == option.label
            Box(
                Modifier.weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) {
                            Brush.linearGradient(
                                listOf(
                                    Color(0x4D2DD4BF),
                                    Color(0x528B7CF6)
                                )
                            )
                        } else {
                            Brush.linearGradient(
                                listOf(Color.White.copy(alpha = .06f), Color.White.copy(alpha = .025f))
                            )
                        }
                    )
                    .border(
                        1.dp,
                        if (isSelected) Color.White.copy(alpha = .24f) else c.line,
                        CircleShape
                    )
                    .semantics {
                        role = Role.RadioButton
                        selected = isSelected
                        contentDescription = "فیلتر ${option.label}"
                    }
                    .clickable { onSelected(option.label) }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    option.label,
                    color = if (isSelected) Color.White else c.muted,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    fontFamily = HamsafarFontFamily
                )
            }
        }
    }
}

@Composable
fun MessageCard(
    message: ImportantMessage,
    onCreateTask: () -> Unit
) {
    val c = LocalAppColors.current
    val accent = platformAccent(message.platform)
    GlassCard(
        Modifier.fillMaxWidth(),
        padding = 14.dp,
        glow = accent
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlatformTile(message.platform, size = 46.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    message.sender,
                    color = c.ink,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    fontFamily = HamsafarFontFamily
                )
                Text(
                    "${message.platform.label} · ${message.time}",
                    color = c.muted,
                    fontSize = 11.sp,
                    fontFamily = HamsafarFontFamily
                )
            }
            TypeChip(message.type.label, type = message.type)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            message.text,
            color = c.ink,
            fontSize = 15.sp,
            lineHeight = 28.sp,
            fontFamily = HamsafarFontFamily
        )
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            DeadlineChip(message.deadlineLabel)
            MessageTaskButton(onClick = onCreateTask)
        }
    }
}

@Composable
fun TypeChip(
    label: String,
    count: Int? = null,
    type: ImportantMessageType
) {
    val (foreground, background, outline) = when (type) {
        ImportantMessageType.URGENT -> Triple(Color(0xFFFDBA74), Color(0x23FB923C), Color(0x66FB923C))
        ImportantMessageType.COMMITMENT -> Triple(Color(0xFF5EEAD4), Color(0x222DD4BF), Color(0x665EEAD4))
        ImportantMessageType.REQUEST -> Triple(Color(0xFF93C5FD), Color(0x2260A5FA), Color(0x6660A5FA))
        ImportantMessageType.DECISION -> Triple(Color(0xFFC4B5FD), Color(0x228B7CF6), Color(0x66A78BFA))
    }
    Row(
        Modifier.clip(CircleShape)
            .background(background)
            .border(1.dp, outline, CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (count != null) {
            Text(
                CalendarEngine.digits(count),
                color = foreground,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = HamsafarFontFamily
            )
        }
        Text(
            label,
            color = foreground,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = HamsafarFontFamily
        )
    }
}

@Composable
fun PlatformTile(
    platform: MessagePlatform,
    size: androidx.compose.ui.unit.Dp = 46.dp,
    isHeader: Boolean = false
) {
    val (icon, first, second) = if (isHeader) {
        Triple(Icons.Outlined.Chat, Color(0xFF60A5FA), Color(0xFF2563EB))
    } else when (platform) {
        MessagePlatform.BALE -> Triple(Icons.Outlined.Chat, Color(0xFFFB923C), Color(0xFF8B7CF6))
        MessagePlatform.TELEGRAM -> Triple(Icons.Outlined.Send, Color(0xFF60A5FA), Color(0xFF2563EB))
        MessagePlatform.EITAA -> Triple(Icons.Outlined.Forum, Color(0xFF2DD4BF), Color(0xFF0B7A6F))
        MessagePlatform.EMAIL -> Triple(Icons.Outlined.Mail, Color(0xFFA78BFA), Color(0xFF6D5BD0))
    }
    IconTile(
        icon = icon,
        contentDescription = if (isHeader) "پیام‌های مهم" else platform.label,
        size = size,
        first = first,
        second = second
    )
}

@Composable
private fun DeadlineChip(deadline: String?) {
    val c = LocalAppColors.current
    Row(
        Modifier.heightIn(min = 34.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = .05f))
            .border(1.dp, c.line, CircleShape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        androidx.compose.material3.Icon(
            Icons.Outlined.Schedule,
            contentDescription = "مهلت انجام",
            tint = c.accent1,
            modifier = Modifier.size(15.dp)
        )
        Text(
            deadline?.let { "مهلت: $it" } ?: "بدون مهلت",
            color = c.muted,
            fontSize = 10.sp,
            fontFamily = HamsafarFontFamily
        )
    }
}

@Composable
private fun MessageTaskButton(onClick: () -> Unit) {
    val c = LocalAppColors.current
    val motion = remember { ValueAnimator.areAnimatorsEnabled() }
    val transition = rememberInfiniteTransition(label = "message-task-glint")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = if (motion) 1f else 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (motion) 3_400 else 1, easing = androidx.compose.animation.core.LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "message-task-glint-progress"
    )
    Box(
        Modifier.heightIn(min = 44.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(Brush.linearGradient(listOf(c.accent1, Color(0xFF6AA7E8), c.accent2)))
            .border(1.dp, Color.White.copy(alpha = .42f), RoundedCornerShape(15.dp))
            .drawWithContent {
                drawContent()
                if (motion) {
                    val left = size.width * (progress * 1.6f - .4f)
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = .48f),
                                Color.Transparent
                            ),
                            start = Offset(left, 0f),
                            end = Offset(left + size.width * .42f, size.height)
                        ),
                        topLeft = Offset.Zero,
                        size = Size(size.width, size.height)
                    )
                }
            }
            .semantics {
                role = Role.Button
                contentDescription = "ثبت پیام به‌عنوان کار"
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            androidx.compose.material3.Icon(
                Icons.Outlined.AutoAwesome,
                contentDescription = "جرقه نور",
                tint = Color(0xFF06201C),
                modifier = Modifier.size(16.dp)
            )
            Text(
                "ثبت به‌عنوان کار",
                color = Color(0xFF06201C),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = HamsafarFontFamily
            )
        }
    }
}

private fun platformAccent(platform: MessagePlatform): Color = when (platform) {
    MessagePlatform.BALE -> Color(0xFFFB923C)
    MessagePlatform.TELEGRAM -> Color(0xFF60A5FA)
    MessagePlatform.EITAA -> Color(0xFF2DD4BF)
    MessagePlatform.EMAIL -> Color(0xFFA78BFA)
}
