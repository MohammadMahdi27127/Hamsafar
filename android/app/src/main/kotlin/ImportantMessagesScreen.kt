package app.hamsafar.android

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.AppChip
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.IconTile
import app.hamsafar.android.core.designsystem.LocalAppColors
import app.hamsafar.android.core.designsystem.MessageAccentColors
import app.hamsafar.android.core.designsystem.MessageTypeChip

// ─── Model (mirrors important_messages table, Section 7) ─────────────────────

enum class ImportantMessageType(val wire: String, val label: String) {
    URGENT("URGENT", "فوری"),
    COMMITMENT("COMMITMENT", "تعهد"),
    REQUEST("REQUEST", "درخواست"),
    DECISION("DECISION", "تصمیم"),
}

data class ImportantMessage(
    val id: String,
    val platform: String,
    val sender: String,
    val receivedAt: String,
    val type: ImportantMessageType,
    val text: String,
    val deadline: String? = null,
    val isRead: Boolean = false,
)

private val sampleMessages = listOf(
    ImportantMessage(
        id = "1",
        platform = "تلگرام",
        sender = "سارا محمدی",
        receivedAt = "۱۰ دقیقه پیش",
        type = ImportantMessageType.URGENT,
        text = "فایل قرارداد تا ساعت ۱۴ امروز باید ارسال بشه، لطفاً سریع چک کن.",
    ),
    ImportantMessage(
        id = "2",
        platform = "واتس‌اپ",
        sender = "تیم محصول",
        receivedAt = "۱ ساعت پیش",
        type = ImportantMessageType.COMMITMENT,
        text = "قول دادم نسخه اولیه طراحی صفحه پرداخت رو تا جمعه تحویل بدم.",
        deadline = "جمعه این هفته",
    ),
    ImportantMessage(
        id = "3",
        platform = "اینستاگرام",
        sender = "رضا کریمی",
        receivedAt = "دیروز",
        type = ImportantMessageType.REQUEST,
        text = "می‌تونی لینک مقاله‌ای که درباره‌ش حرف زدیم رو برام بفرستی؟",
    ),
    ImportantMessage(
        id = "4",
        platform = "تلگرام",
        sender = "مدیرعامل",
        receivedAt = "دیروز",
        type = ImportantMessageType.DECISION,
        text = "تصمیم گرفتیم کمپین پاییزه رو یک هفته به تعویق بندازیم.",
    ),
)

// ─── Screen ──────────────────────────────────────────────────────────────────

private data class MessageFilter(val label: String, val type: ImportantMessageType?)

@Composable
fun ImportantMessagesScreen(
    messages: List<ImportantMessage> = sampleMessages,
    onBack: () -> Unit = {},
    onConvertToTask: (ImportantMessage) -> Unit = {},
    onDismiss: (ImportantMessage) -> Unit = {},
) {
    val colors = LocalAppColors.current
    var selectedFilter by remember { mutableStateOf<ImportantMessageType?>(null) }
    var dismissed by remember { mutableStateOf(setOf<String>()) }

    val visible = messages
        .filter { it.id !in dismissed }
        .filter { selectedFilter == null || it.type == selectedFilter }

    val filters = listOf(
        MessageFilter("همه", null),
        MessageFilter("فوری", ImportantMessageType.URGENT),
        MessageFilter("تعهد", ImportantMessageType.COMMITMENT),
        MessageFilter("درخواست", ImportantMessageType.REQUEST),
        MessageFilter("تصمیم", ImportantMessageType.DECISION),
    )

    AnimatedBackground {
        Column(Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(44.dp).clip(HamsafarShape.full)
                        .background(colors.card).clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "بازگشت", tint = colors.ink, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("پیام‌های مهم", color = colors.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("استخراج‌شده از اپ‌های پیام‌رسان", color = colors.muted, fontSize = 12.sp)
                }
                IconTile(colors.accent2, size = 44.dp, cornerRadius = 14.dp) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
            }

            // Safety banner — untrusted data
            GlassCard(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                cornerRadius = 18.dp,
                glowColor = colors.gold,
            ) {
                Row(
                    Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        Icons.Default.NotificationsActive,
                        contentDescription = null,
                        tint = colors.gold,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        "این پیام‌ها داده‌ی غیرقابل‌اعتمادند؛ فقط نمایش داده می‌شوند و هرگز به‌عنوان دستور اجرا نمی‌شوند.",
                        color = colors.chipText,
                        fontSize = 12.sp,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // Filter chips
            Row(
                modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                filters.forEach { filter ->
                    AppChip(
                        text = filter.label,
                        selected = selectedFilter == filter.type,
                        color = filter.type?.let { accentOf(it) } ?: colors.accent1,
                        onClick = { selectedFilter = filter.type },
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Text(
                text = "${toPersianDigits(visible.size.toString())} پیام",
                color = colors.muted,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )

            if (visible.isEmpty()) {
                EmptyMessages(Modifier.weight(1f).fillMaxWidth())
            } else {
                val listState = rememberLazyListState()
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(visible, key = { it.id }) { message ->
                        ImportantMessageCard(
                            message = message,
                            onConvertToTask = { onConvertToTask(message) },
                            onDismiss = {
                                dismissed = dismissed + message.id
                                onDismiss(message)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportantMessageCard(
    message: ImportantMessage,
    onConvertToTask: () -> Unit,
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
                .clickable { expanded = !expanded }
                .animateContentSize(tween(220))
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(accent, size = 38.dp, cornerRadius = 12.dp) {
                    Icon(
                        Icons.Default.NotificationsActive,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(message.sender, color = colors.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(message.platform, color = colors.muted, fontSize = 11.sp)
                        Text("  •  ", color = colors.muted, fontSize = 11.sp)
                        Text(message.receivedAt, color = colors.muted, fontSize = 11.sp)
                    }
                }
                MessageTypeChip(type = message.type.wire)
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = message.text,
                color = colors.ink,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
            )

            message.deadline?.let { deadline ->
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppChip(
                        text = deadline,
                        selected = true,
                        color = colors.gold,
                        modifier = Modifier,
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Default.Schedule, contentDescription = "مهلت", tint = colors.gold, modifier = Modifier.size(14.dp))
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
                        .background(
                            Brush.horizontalGradient(listOf(accent, accent.copy(alpha = 0.7f)))
                        )
                        .clickable(onClick = onConvertToTask)
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.TaskAlt, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("تبدیل به کار", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }

                // Dismiss
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(HamsafarShape.full)
                        .background(colors.card)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Delete, contentDescription = "حذف پیام", tint = colors.muted, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun EmptyMessages(modifier: Modifier = Modifier) {
    val colors = LocalAppColors.current
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            IconTile(colors.accent2, size = 60.dp, cornerRadius = 18.dp) {
                Icon(Icons.Outlined.TaskAlt, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.height(16.dp))
            Text("پیام مهمی نیست", color = colors.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("وقتی پیام مهمی از اپ‌های پیام‌رسان تشخیص داده شود، اینجا نمایش داده می‌شود.", color = colors.muted, fontSize = 12.sp)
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
