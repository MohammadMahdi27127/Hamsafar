package com.hamsafar.app.feature.history

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Summarize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hamsafar.app.domain.model.Conversation
import com.hamsafar.app.feature.calendar.CalendarEngine
import com.hamsafar.app.core.ui.AuraLoadingIndicator
import com.hamsafar.app.core.ui.GlassCard
import com.hamsafar.app.core.ui.IconTile
import com.hamsafar.app.theme.LocalAppColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun ConversationHistoryDrawerSection(
    viewModel: ConversationHistoryViewModel,
    onOpenConversation: (String) -> Unit,
    onUseInAnotherChat: (String) -> Unit,
    onNewConversation: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val colors = LocalAppColors.current
    val filtered = remember(state.conversations, state.searchQuery) {
        if (state.searchQuery.isBlank()) state.conversations
        else state.conversations.filter { it.title.contains(state.searchQuery.trim(), ignoreCase = true) }
    }
    val pinned = filtered.filter { it.isPinned }
    val recent = filtered.filterNot { it.isPinned }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlassCard(
            modifier = Modifier.weight(1f),
            padding = 7.dp,
            onClick = { viewModel.setExpanded(!state.isExpanded) },
            glow = colors.accent2
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Outlined.History, contentDescription = "تاریخچه گفتگوها", size = 38.dp)
                Spacer(Modifier.size(9.dp))
                Text("تاریخچه گفتگوها", color = colors.ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Icon(
                    imageVector = if (state.isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (state.isExpanded) "بستن تاریخچه" else "باز کردن تاریخچه",
                    tint = colors.muted
                )
            }
        }
        IconButton(
            onClick = onNewConversation,
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Add,
                contentDescription = "شروع گفتگوی جدید",
                tint = colors.accent1
            )
        }
    }

    AnimatedVisibility(visible = state.isExpanded) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 4.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::setSearchQuery,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                placeholder = { Text("جستجو در گفتگوهای بارگذاری‌شده", fontSize = 10.sp) },
                leadingIcon = {
                    Icon(Icons.Outlined.Search, contentDescription = "جستجو", modifier = Modifier.size(18.dp))
                },
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 11.sp)
            )

            if (state.isLoading) {
                AuraLoadingIndicator("در حال بارگذاری تاریخچه…", markSize = 27.dp)
            }

            if (pinned.isNotEmpty()) {
                Text("سنجاق‌شده", color = colors.accent1, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 132.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    items(pinned, key = { "pinned-${it.id}" }) { conversation ->
                        ConversationHistoryRow(
                            conversation = conversation,
                            onOpen = { onOpenConversation(conversation.id) },
                            onPin = { viewModel.togglePinned(conversation) },
                            onRename = { viewModel.requestRename(conversation) },
                            onDelete = { viewModel.requestDelete(conversation.id) },
                            onUse = { onUseInAnotherChat(conversation.id) }
                        )
                    }
                }
            }

            if (recent.isNotEmpty()) {
                Text("گفتگوهای اخیر", color = colors.muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    items(recent, key = { "recent-${it.id}" }) { conversation ->
                        ConversationHistoryRow(
                            conversation = conversation,
                            onOpen = { onOpenConversation(conversation.id) },
                            onPin = { viewModel.togglePinned(conversation) },
                            onRename = { viewModel.requestRename(conversation) },
                            onDelete = { viewModel.requestDelete(conversation.id) },
                            onUse = { onUseInAnotherChat(conversation.id) }
                        )
                    }
                }
            }

            if (!state.isLoading && filtered.isEmpty()) {
                Text(
                    if (state.searchQuery.isBlank()) "هنوز گفتگویی ثبت نشده است."
                    else "گفتگویی با این عنوان در موارد بارگذاری‌شده پیدا نشد.",
                    color = colors.muted,
                    fontSize = 10.sp
                )
            }

            if (state.hasMore && !state.isLoading && state.searchQuery.isBlank()) {
                TextButton(
                    onClick = viewModel::loadMore,
                    enabled = !state.isLoadingMore,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (state.isLoadingMore) {
                        AuraLoadingIndicator("در حال دریافت…", markSize = 22.dp)
                    } else {
                        Text("گفتگوهای قدیمی‌تر", fontSize = 10.sp)
                    }
                }
            }

            state.error?.let { Text(it, color = colors.accent2, fontSize = 10.sp) }
            state.notice?.let { Text(it, color = colors.accent1, fontSize = 10.sp) }
        }
    }
}

@Composable
private fun ConversationHistoryRow(
    conversation: Conversation,
    onOpen: () -> Unit,
    onPin: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onUse: () -> Unit
) {
    val colors = LocalAppColors.current
    var menuExpanded by remember(conversation.id) { mutableStateOf(false) }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        padding = 6.dp,
        onClick = onOpen
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    conversation.title,
                    color = colors.ink,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    CalendarEngine.fullDate(
                        Instant.ofEpochMilli(conversation.updatedAtMillis)
                            .atZone(ZoneId.systemDefault()).toLocalDate()
                    ),
                    color = colors.muted,
                    fontSize = 9.sp
                )
            }
            if (conversation.isPinned) {
                Icon(
                    Icons.Outlined.PushPin,
                    contentDescription = "سنجاق‌شده",
                    tint = colors.accent1,
                    modifier = Modifier.size(15.dp)
                )
            }
            Spacer(Modifier.size(2.dp))
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    Icons.Outlined.MoreVert,
                    contentDescription = "عملیات گفتگو",
                    tint = colors.muted,
                    modifier = Modifier.size(18.dp)
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text(if (conversation.isPinned) "برداشتن سنجاق" else "سنجاق گفتگو") },
                    leadingIcon = { Icon(Icons.Outlined.PushPin, contentDescription = null) },
                    onClick = { menuExpanded = false; onPin() }
                )
                DropdownMenuItem(
                    text = { Text("تغییر عنوان") },
                    leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                    onClick = { menuExpanded = false; onRename() }
                )
                DropdownMenuItem(
                    text = { Text("استفاده در گفتگوی دیگر") },
                    leadingIcon = { Icon(Icons.Outlined.Summarize, contentDescription = null) },
                    onClick = { menuExpanded = false; onUse() }
                )
                DropdownMenuItem(
                    text = { Text("حذف گفتگو") },
                    leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                    onClick = { menuExpanded = false; onDelete() }
                )
            }
        }
    }
}
