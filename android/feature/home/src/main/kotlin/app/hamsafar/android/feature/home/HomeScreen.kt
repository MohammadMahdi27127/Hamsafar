package app.hamsafar.android.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.HamsafarLogo
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.IconTile
import app.hamsafar.android.core.designsystem.LocalAppColors

/**
 * Home dashboard (Section 3.1 / reference image 153505).
 * Centered logo + wordmark, greeting, two stat cards, quick-suggestion
 * chips, and a chat input bar pinned to the bottom.
 */
@Composable
fun HomeScreen(
    recentTasks: List<String> = emptyList(),
    onNavigateToChat: () -> Unit,
    onNavigateToTasks: () -> Unit,
    onNavigateToScanner: () -> Unit,
    onNavigateToPlanner: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onAddTask: () -> Unit,
    onProfileClick: () -> Unit,
) {
    val colors = LocalAppColors.current

    Box(Modifier.fillMaxSize().imePadding()) {
        AnimatedBackground {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
            ) {
                // ── Top bar ────────────────────────────────────────────────
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassCircleButton(
                        icon = Icons.Default.Menu,
                        description = "منو",
                        onClick = onProfileClick,
                    )
                    GlassCircleButton(
                        icon = Icons.Default.TaskAlt,
                        description = "کارهای من",
                        onClick = onNavigateToTasks,
                    )
                }

                // ── Logo + wordmark ────────────────────────────────────────
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    HamsafarLogo(size = 104.dp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = spaced("HAMSafAR"),
                        color = colors.gold,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 2.sp,
                    )
                }

                // ── Greeting ───────────────────────────────────────────────
                Spacer(Modifier.height(22.dp))
                Text(
                    text = "صبح بخیر",
                    color = colors.muted,
                    fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "امروز چه کاری از من برمی‌آید؟",
                    color = colors.ink,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )

                // ── Stat cards ─────────────────────────────────────────────
                Spacer(Modifier.height(22.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    HomeStatCard(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Default.ChatBubble,
                        iconColor = Color(0xFF2DD4BF),
                        value = "۱۰",
                        label = "پیام مهم",
                        onClick = onNavigateToChat,
                    )
                    HomeStatCard(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Default.TaskAlt,
                        iconColor = Color(0xFF8B5CF6),
                        value = "۴",
                        label = "کار پیش رو",
                        onClick = onNavigateToTasks,
                    )
                }

                // ── Quick suggestions ──────────────────────────────────────
                Spacer(Modifier.height(24.dp))
                Text(
                    text = "پیشنهاد سریع",
                    color = colors.muted,
                    fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Start,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.Start),
                ) {
                    SuggestionChip("خلاصه پیام‌های امروز", onNavigateToChat)
                    SuggestionChip("کارهای عقب‌افتاده", onNavigateToTasks)
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.Start),
                ) {
                    SuggestionChip("پیدا کردن قرارداد", onNavigateToChat)
                    SuggestionChip("برنامه فردا", onNavigateToPlanner)
                }

                Spacer(Modifier.height(120.dp))
            }
        }

        // ── Bottom chat input bar ──────────────────────────────────────
        HomeInputBar(
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
            onOpenChat = onNavigateToChat,
            onAdd = onAddTask,
        )
    }
}

@Composable
private fun GlassCircleButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    val colors = LocalAppColors.current
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(HamsafarShape.full)
            .background(colors.card)
            .border(1.dp, colors.line, HamsafarShape.full)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = colors.ink, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun HomeStatCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    iconColor: Color,
    value: String,
    label: String,
    onClick: () -> Unit,
) {
    val colors = LocalAppColors.current
    GlassCard(
        modifier = modifier.height(150.dp).clickable(onClick = onClick),
        cornerRadius = 24.dp,
        glowColor = iconColor,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            IconTile(iconColor, size = 44.dp, cornerRadius = 14.dp) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
            Column {
                Text(
                    text = value,
                    color = colors.ink,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = label,
                    color = colors.muted,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
private fun SuggestionChip(text: String, onClick: () -> Unit) {
    val colors = LocalAppColors.current
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(colors.chip)
            .border(1.dp, colors.line, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(text = text, color = colors.chipText, fontSize = 13.sp)
    }
}

@Composable
private fun HomeInputBar(
    modifier: Modifier = Modifier,
    onOpenChat: () -> Unit,
    onAdd: () -> Unit,
) {
    val colors = LocalAppColors.current
    val borderBrush = Brush.linearGradient(
        listOf(colors.accent1, colors.accent2, colors.gold, colors.accent1),
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(colors.card)
            .border(1.5.dp, borderBrush, CircleShape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Send disc
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(colors.accent1, colors.accent2)))
                .clickable(onClick = onOpenChat),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Send, contentDescription = "ارسال پیام", tint = Color.White, modifier = Modifier.size(20.dp))
        }

        Spacer(Modifier.width(10.dp))

        // Placeholder text
        Text(
            text = "برای همسفر بنویس...",
            color = colors.muted,
            fontSize = 14.sp,
            modifier = Modifier.weight(1f).clickable(onClick = onOpenChat),
        )

        Icon(
            Icons.Default.Mic,
            contentDescription = "ورودی صوتی",
            tint = colors.accent1,
            modifier = Modifier.size(22.dp).clickable(onClick = onOpenChat),
        )

        Spacer(Modifier.width(10.dp))

        // Add disc
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(colors.chip)
                .clickable(onClick = onAdd),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Add, contentDescription = "افزودن", tint = colors.accent1, modifier = Modifier.size(20.dp))
        }
    }
}

/** Insert thin spaces between letters for the wordmark. */
private fun spaced(text: String): String = text.toCharArray().joinToString(" ")
