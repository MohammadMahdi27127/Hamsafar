package app.hamsafar.android.core.designsystem

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ─── Drawer colour constants (always dark regardless of theme) ────────────────

private val DrawerBg      = Color(0xFF0D1A1F)
private val DrawerBg2     = Color(0xFF0A1214)
private val DrawerGold    = Color(0xFFF2C94C)
private val DrawerBorder  = Color(0x1AFFFFFF)
private val DrawerMuted   = Color(0xFF7A9B96)

// Icon colours per item
private val ColorTeal    = Color(0xFF2DD4BF)
private val ColorPurple  = Color(0xFF8B7CF6)
private val ColorBlue    = Color(0xFF60A5FA)
private val ColorGold    = Color(0xFFF2C94C)
private val ColorPink    = Color(0xFFF472B6)
private val ColorSkyBlue = Color(0xFF38BDF8)
private val ColorOrange  = Color(0xFFFB923C)
private val ColorLavend  = Color(0xFFC4B5FD)

// ─── Main drawer sheet ────────────────────────────────────────────────────────

@Composable
fun HamsafarDrawerSheet(
    currentRoute: String,
    onNavigate: (String) -> Unit,
) {
    Box(
        modifier = Modifier
            .widthIn(min = 280.dp, max = 300.dp)
            .fillMaxHeight()
            .drawBehind {
                // Dark glass background
                drawRect(DrawerBg)
                // Gold glow top-right
                drawCircle(
                    brush  = Brush.radialGradient(
                        colors = listOf(DrawerGold.copy(alpha = 0.08f), Color.Transparent),
                        center = Offset(size.width, 0f),
                        radius = size.width * 0.7f,
                    ),
                    center = Offset(size.width, 0f),
                    radius = size.width * 0.7f,
                )
                // Purple glow bottom-left
                drawCircle(
                    brush  = Brush.radialGradient(
                        colors = listOf(Color(0xFF8B7CF6).copy(alpha = 0.08f), Color.Transparent),
                        center = Offset(0f, size.height),
                        radius = size.width * 0.7f,
                    ),
                    center = Offset(0f, size.height),
                    radius = size.width * 0.7f,
                )
            }
            .background(DrawerBg.copy(alpha = 0f)),   // transparent – drawBehind handles bg
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 16.dp)
        ) {
            // Header
            DrawerHeader()

            Spacer(Modifier.height(8.dp))

            // Items 1-5
            DrawerItem(route = "home",     icon = Icons.Default.Home,          label = "صفحه اصلی",          color = ColorTeal,    current = currentRoute, onNav = onNavigate)
            DrawerItem(route = "planner",  icon = Icons.Default.Route,         label = "برنامه‌ریز من",       color = ColorPurple,  current = currentRoute, onNav = onNavigate)
            DrawerItem(route = "tasks",    icon = Icons.Default.CheckCircle,   label = "کارهای من",           color = ColorTeal,    current = currentRoute, onNav = onNavigate)
            DrawerItem(route = "messages", icon = Icons.Default.Message,       label = "پیام‌های مهم",        color = ColorBlue,    current = currentRoute, onNav = onNavigate)
            DrawerItem(route = "calendar", icon = Icons.Default.CalendarMonth, label = "تقویم",               color = ColorGold,    current = currentRoute, onNav = onNavigate)

            // Divider
            HorizontalDivider(
                modifier  = Modifier.padding(vertical = 8.dp),
                color     = DrawerBorder,
                thickness = 1.dp,
            )

            // Items 6-8
            DrawerItem(route = "plugins", icon = Icons.Default.Extension,    label = "افزونه‌ها",            color = ColorPink,    current = currentRoute, onNav = onNavigate)
            DrawerItem(route = "scanner", icon = Icons.Default.QrCodeScanner, label = "اسکن",               color = ColorSkyBlue, current = currentRoute, onNav = onNavigate)
            DrawerItem(route = "history", icon = Icons.Default.History,       label = "تاریخچه گفتگوها",     color = ColorOrange,  current = currentRoute, onNav = onNavigate)

            Spacer(Modifier.weight(1f))

            // Bottom separator + Settings
            HorizontalDivider(
                modifier  = Modifier.padding(vertical = 8.dp),
                color     = DrawerBorder,
                thickness = 1.dp,
            )
            DrawerItem(route = "settings", icon = Icons.Default.Settings, label = "تنظیمات", color = ColorLavend, current = currentRoute, onNav = onNavigate)

            // Version
            Text(
                text      = "نسخه ۰.۱.۰",
                color     = DrawerMuted,
                fontSize  = 11.sp,
                modifier  = Modifier.padding(start = 16.dp, bottom = 16.dp, top = 4.dp),
            )
        }
    }
}

// ─── Drawer header ────────────────────────────────────────────────────────────

@Composable
private fun DrawerHeader() {
    Row(
        modifier          = Modifier
            .fillMaxWidth()
            .padding(vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HamsafarAvatarSmall(size = 54.dp)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                text       = "هم‌سفر",
                color      = Color.White,
                fontSize   = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text       = "دستیار هوشمند شخصی",
                color      = DrawerMuted,
                fontSize   = 13.sp,
            )
        }
    }
}

// ─── Single drawer item ───────────────────────────────────────────────────────

@Composable
private fun DrawerItem(
    route: String,
    icon: ImageVector,
    label: String,
    color: Color,
    current: String,
    onNav: (String) -> Unit,
) {
    val isActive = current == route

    // Pulsing line for active item
    val transition = rememberInfiniteTransition(label = "line")
    val pulse by transition.animateFloat(
        initialValue = 0.6f, targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(HamsafarShape.lg)
            .background(
                if (isActive) color.copy(alpha = 0.12f) else Color.Transparent
            )
            .clickable { onNav(route) }
    ) {
        Row(
            modifier          = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Icon tile
            IconTile(color = color, size = 38.dp, cornerRadius = 10.dp) {
                Icon(
                    imageVector     = icon,
                    contentDescription = label,
                    tint            = Color.White,
                    modifier        = Modifier.size(20.dp),
                )
            }

            Spacer(Modifier.width(14.dp))

            // Label
            Text(
                text      = label,
                color     = if (isActive) color else Color.White.copy(alpha = 0.85f),
                fontSize  = 15.sp,
                fontWeight= if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                modifier  = Modifier.weight(1f),
            )
        }

        // Active indicator: vertical line on right edge
        if (isActive) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(3.dp)
                    .height(32.dp)
                    .clip(RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                color.copy(alpha = pulse),
                                color.copy(alpha = pulse * 0.5f),
                            )
                        )
                    )
            )
        }
    }
}

// ─── Legacy compat wrappers (kept so existing MainActivity references compile) ─

@Composable
fun HamsafarDrawerItem(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    badge: String? = null,
) {
    DrawerItem(
        route   = text,
        icon    = icon,
        label   = text,
        color   = ColorTeal,
        current = if (selected) text else "",
        onNav   = { onClick() },
    )
}

@Composable fun HamsafarDrawerSectionHeader(text: String) {
    Text(
        text     = text,
        color    = DrawerMuted,
        fontSize = 11.sp,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

@Composable fun HamsafarDrawerDivider() {
    HorizontalDivider(color = DrawerBorder, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
}

@Composable fun HamsafarDrawerHeader(
    userName: String,
    userEmail: String? = null,
    avatarInitials: String? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    DrawerHeader()
}

@Composable fun HamsafarBadge(text: String, color: Color = Color(0xFF2DD4BF)) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.18f))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(text = text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}
