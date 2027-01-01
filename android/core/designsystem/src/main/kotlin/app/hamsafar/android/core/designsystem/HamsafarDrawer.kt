package app.hamsafar.android.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// ─── Drawer colour constants (always dark regardless of theme) ────────────────

private val DrawerBg      = Color(0xFF0D1A1F)
private val DrawerGold    = Color(0xFFF2C94C)
private val DrawerBorder  = Color(0x1AFFFFFF)
private val DrawerMuted   = Color(0xFF7A9B96)

// Per-item gradient pairs (start → end), top-to-bottom as in the spec.
private val GradHomeStart    = Color(0xFF8B7CF6); private val GradHomeEnd    = Color(0xFF4F46E5)
private val GradTasksStart   = Color(0xFF2DD4BF); private val GradTasksEnd   = Color(0xFF059669)
private val GradMsgStart     = Color(0xFF60A5FA); private val GradMsgEnd     = Color(0xFF2563EB)
private val GradCalStart     = Color(0xFFF2C94C); private val GradCalEnd     = Color(0xFFD97706)
private val GradPluginStart  = Color(0xFFF472B6); private val GradPluginEnd  = Color(0xFFC026D3)
private val GradScanStart    = Color(0xFF22D3EE); private val GradScanEnd    = Color(0xFF0284C7)
private val GradHistStart    = Color(0xFFFB923C); private val GradHistEnd    = Color(0xFFEA580C)
private val GradSetStart     = Color(0xFFC4B5FD); private val GradSetEnd     = Color(0xFF7C3AED)
private val GradSmsStart     = Color(0xFF34D399); private val GradSmsEnd     = Color(0xFF0F766E)

/**
 * Sequential "wave" shake while the drawer is open: icons shake one
 * after another (top→bottom), pause, then the cycle repeats. The wave
 * only runs while [isOpen]; closing the drawer cancels it instantly.
 * Tapping an icon also triggers its shake immediately.
 */
object DrawerWaveConfig {
    const val staggerDelayMs: Long = 300L
    const val shakeDurationMs: Int = 520
    const val cyclePauseMs: Long = 1750L
    const val maxRotationDegrees: Float = 10f
}

/**
 * Responsive drawer width: a comfortable fraction of the current screen width
 * (never a fixed size that eats the screen on small phones or overflows on
 * narrow RTL layouts), clamped to phone-friendly bounds.
 */
object DrawerSizing {
    fun widthDp(screenWidthDp: Int): Int {
        val safeWidth = if (screenWidthDp > 0) screenWidthDp else 360
        return (safeWidth * 0.80f).roundToInt().coerceIn(240, 304)
    }
}

// Smart-home glyph = Home icon with wifi arcs drawn over it (see badge content).

// ─── Main drawer sheet ────────────────────────────────────────────────────────

@Composable
fun HamsafarDrawerSheet(
    currentRoute: String,
    onNavigate: (String) -> Unit,
    isOpen: Boolean = true,
) {
    // Wave driver: ticks once per full cycle while the drawer is open.
    var waveTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(isOpen) {
        if (isOpen) {
            while (true) {
                waveTick++
                delay(
                    DrawerWaveConfig.shakeDurationMs +
                        7 * DrawerWaveConfig.staggerDelayMs +
                        DrawerWaveConfig.cyclePauseMs,
                )
            }
        }
    }

    val drawerWidth = DrawerSizing.widthDp(LocalConfiguration.current.screenWidthDp)

    Box(
        modifier = Modifier
            .width(drawerWidth.dp)
            .fillMaxHeight()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("hamsafar-drawer-sheet")
            .drawBehind {
                drawRect(DrawerBg)
                drawCircle(
                    brush  = Brush.radialGradient(
                        colors = listOf(DrawerGold.copy(alpha = 0.08f), Color.Transparent),
                        center = Offset(size.width, 0f),
                        radius = size.width * 0.7f,
                    ),
                    center = Offset(size.width, 0f),
                    radius = size.width * 0.7f,
                )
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
            .background(DrawerBg.copy(alpha = 0f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                // The navigation list must scroll: on short screens (or with
                // large font scale) the lower destinations — including
                // Settings — must never be clipped or unreachable.
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            DrawerHeader()

            Spacer(Modifier.height(6.dp))

            DrawerItem(0, "planner",  Icons.Default.Home,          "صفحه اصلی",       GradHomeStart,   GradHomeEnd,   currentRoute, onNavigate, waveTick, isOpen, smartHome = true)
            DrawerItem(1, "tasks",    Icons.Default.CheckCircle, "کارهای من",     GradTasksStart,  GradTasksEnd,  currentRoute, onNavigate, waveTick, isOpen)
            DrawerItem(2, "messages", Icons.Default.Message,     "پیام‌های مهم",  GradMsgStart,    GradMsgEnd,    currentRoute, onNavigate, waveTick, isOpen, starBadge = true)
            DrawerItem(3, "sms",      Icons.Default.Sms,         "رصد پیامک",     GradSmsStart,    GradSmsEnd,    currentRoute, onNavigate, waveTick, isOpen)
            DrawerItem(4, "search",   Icons.Default.Search,      "جستجو و تحقیق", GradSmsStart,    GradCalEnd,    currentRoute, onNavigate, waveTick, isOpen)
            DrawerItem(5, "calendar", Icons.Default.CalendarMonth, "تقویم",       GradCalStart,    GradCalEnd,    currentRoute, onNavigate, waveTick, isOpen)
            DrawerItem(6, "voice",    Icons.Default.RecordVoiceOver, "همراه صوتی", GradPluginStart, GradMsgEnd,   currentRoute, onNavigate, waveTick, isOpen)
            DrawerItem(7, "gmail",    Icons.Default.Email,         "جیمیل",       GradMsgStart,    GradCalEnd,    currentRoute, onNavigate, waveTick, isOpen)
            DrawerItem(8, "connected_accounts", Icons.Default.Link, "حساب‌های متصل", GradTasksStart, GradMsgEnd, currentRoute, onNavigate, waveTick, isOpen)

            HorizontalDivider(
                modifier  = Modifier.padding(vertical = 8.dp),
                color     = DrawerBorder,
                thickness = 1.dp,
            )

            DrawerItem(9, "plugins", Icons.Default.Extension,     "افزونه‌ها",        GradPluginStart, GradPluginEnd, currentRoute, onNavigate, waveTick, isOpen)
            DrawerItem(10, "scanner", Icons.Default.QrCodeScanner, "اسکن",             GradScanStart,   GradScanEnd,   currentRoute, onNavigate, waveTick, isOpen, scanLaser = true)
            DrawerItem(11, "history", Icons.Default.History,       "تاریخچه گفتگوها",  GradHistStart,   GradHistEnd,   currentRoute, onNavigate, waveTick, isOpen)
            DrawerItem(12, "settings", Icons.Default.Settings,    "تنظیمات",          GradSetStart,    GradSetEnd,    currentRoute, onNavigate, waveTick, isOpen, gearTurn = true)

            // The version footer follows the scrollable list (no weight spacer
            // inside a scrollable column) so it can never push items off-screen.
            Text(
                text      = "نسخه ۰.۱.۰",
                color     = DrawerMuted,
                fontSize  = 11.sp,
                modifier  = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 16.dp),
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
            .padding(top = 14.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HamsafarAvatarSmall(size = 46.dp)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                text       = "هم‌سفر",
                color      = Color.White,
                fontSize   = 18.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text       = "دستیار هوشمند شخصی",
                color      = DrawerMuted,
                fontSize   = 12.sp,
            )
        }
    }
}

// ─── Single drawer item ───────────────────────────────────────────────────────

@Composable
private fun DrawerItem(
    index: Int,
    route: String,
    icon: ImageVector,
    label: String,
    gradientStart: Color,
    gradientEnd: Color,
    current: String,
    onNav: (String) -> Unit,
    waveTick: Int = 0,
    drawerOpen: Boolean = true,
    starBadge: Boolean = false,
    scanLaser: Boolean = false,
    gearTurn: Boolean = false,
    smartHome: Boolean = false,
) {
    val isActive = current == route
    val scope = rememberCoroutineScope()

    val rotation = remember { Animatable(0f) }
    val scale = remember { Animatable(1f) }
    val halo = remember { Animatable(0f) }

    suspend fun playShake() {
        val maxR = DrawerWaveConfig.maxRotationDegrees
        val leg = DrawerWaveConfig.shakeDurationMs / 6
        kotlinx.coroutines.coroutineScope {
            launch {
                scale.animateTo(1.1f, tween(leg * 2, easing = FastOutSlowInEasing))
                scale.animateTo(1f, tween(leg * 4, easing = FastOutSlowInEasing))
            }
            launch {
                halo.animateTo(1f, tween(leg * 2, easing = FastOutSlowInEasing))
                halo.animateTo(0f, tween(leg * 4, easing = FastOutSlowInEasing))
            }
            rotation.animateTo(-maxR, tween(leg, easing = FastOutSlowInEasing))
            rotation.animateTo(maxR, tween(leg * 2, easing = FastOutSlowInEasing))
            rotation.animateTo(-maxR * 0.6f, tween(leg, easing = FastOutSlowInEasing))
            rotation.animateTo(maxR * 0.6f, tween(leg, easing = FastOutSlowInEasing))
            rotation.animateTo(0f, tween(leg, easing = FastOutSlowInEasing))
        }
    }

    LaunchedEffect(waveTick, drawerOpen) {
        if (drawerOpen && waveTick > 0) {
            delay(index * DrawerWaveConfig.staggerDelayMs)
            if (drawerOpen) playShake()
        }
    }
    LaunchedEffect(drawerOpen) {
        if (!drawerOpen) {
            rotation.snapTo(0f)
            scale.snapTo(1f)
            halo.snapTo(0f)
        }
    }

    // Pulsing line for active item
    val transition = rememberInfiniteTransition(label = "line-$route")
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
                if (isActive) gradientStart.copy(alpha = 0.12f) else Color.Transparent
            )
            .clickable {
                scope.launch { playShake() }
                onNav(route)
            }
    ) {
        Row(
            modifier          = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Gradient badge with wave shake + halo
            Box(contentAlignment = Alignment.Center) {
                if (halo.value > 0.01f) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .graphicsLayer {
                                val s = 1f + halo.value * 0.45f
                                scaleX = s; scaleY = s
                            }
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        gradientStart.copy(alpha = halo.value * 0.55f),
                                        Color.Transparent,
                                    )
                                )
                            ),
                    )
                }
                Box(
                    modifier = Modifier.graphicsLayer {
                        rotationZ = rotation.value + if (gearTurn) halo.value * 90f else 0f
                        scaleX = scale.value
                        scaleY = scale.value
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    IconTile(
                        color = gradientStart,
                        size = 40.dp,
                        cornerRadius = 14.dp,
                        gradientEnd = gradientEnd,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector     = icon,
                                contentDescription = label,
                                tint            = if (scanLaser) Color.White else Color.White,
                                modifier        = Modifier
                                    .size(21.dp)
                                    .then(
                                        if (gearTurn) Modifier.graphicsLayer { rotationZ = 0f } else Modifier,
                                    ),
                            )
                            if (smartHome) {
                                Canvas(Modifier.size(21.dp)) {
                                    val cx = size.width / 2f
                                    val cy = size.height * 0.52f
                                    val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                                    listOf(3.2.dp.toPx(), 5.6.dp.toPx(), 8.dp.toPx()).forEach { r ->
                                        drawArc(
                                            color = Color.White,
                                            startAngle = -165f,
                                            sweepAngle = 150f,
                                            useCenter = false,
                                            topLeft = Offset(cx - r, cy - r),
                                            size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
                                            style = stroke,
                                        )
                                    }
                                    drawCircle(Color.White, radius = 1.4.dp.toPx(), center = Offset(cx, cy))
                                }
                            }
                            if (starBadge) {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = null,
                                    tint = Color(0xFFFFE45E),
                                    modifier = Modifier
                                        .size(11.dp)
                                        .align(Alignment.TopEnd)
                                        .offset(x = 3.dp, y = (-3).dp)
                                        .graphicsLayer {
                                            val s = 1f + halo.value * 0.6f
                                            scaleX = s; scaleY = s
                                        },
                                )
                            }
                            if (scanLaser && halo.value > 0.01f) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .offset(y = (halo.value * 18f - 9f).dp)
                                        .width(16.dp)
                                        .height(2.dp)
                                        .clip(RoundedCornerShape(1.dp))
                                        .background(Color.White.copy(alpha = halo.value)),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.width(14.dp))

            Text(
                text      = label,
                color     = if (isActive) gradientStart else Color.White.copy(alpha = 0.85f),
                fontSize  = 15.sp,
                fontWeight= if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                modifier  = Modifier.weight(1f),
            )
        }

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
                                gradientStart.copy(alpha = pulse),
                                gradientStart.copy(alpha = pulse * 0.5f),
                            )
                        )
                    )
            )
        }
    }
}

// ─── Legacy compat wrappers (kept so existing references compile) ─────────────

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
        0, text, icon, text,
        Color(0xFF2DD4BF), Color(0xFF0B7A6F),
        if (selected) text else "",
        { onClick() },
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
