package app.hamsafar.android.feature.settings

import android.Manifest
import android.content.Intent
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.HamsafarAppTheme
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.HamsafarThemeManager
import app.hamsafar.android.core.designsystem.IconTile
import app.hamsafar.android.core.designsystem.LocalAppColors
import app.hamsafar.android.core.designsystem.darken
import kotlinx.coroutines.delay

// Fixed saturated gradient stops from the settings board (Section: تنظیمات نسخه حرفه‌ای).
private val TealStart = Color(0xFF2DD4BF)
private val TealEnd = Color(0xFF0B7A6F)
private val BlueStart = Color(0xFF60A5FA)
private val BlueEnd = Color(0xFF2563EB)
private val GoldStart = Color(0xFFF2C94C)
private val GoldEnd = Color(0xFFD97706)
private val PurpleStart = Color(0xFF8B7CF6)
private val PurpleEnd = Color(0xFF5B4BD0)
private val SparkleEnd = Color(0xFF8B7CF6)

/**
 * Settings screen (Section 3.7 / settings professional board).
 * RTL header with the menu on the right, three identity cards, four
 * setting rows, then a version footer.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onNavigateToTheme: () -> Unit = {},
    themeManager: HamsafarThemeManager? = null,
    edgeSwipePage: String = "tasks",
    onEdgeSwipePageChange: (String) -> Unit = {},
) {
    val colors = LocalAppColors.current
    val context = LocalContext.current
    var smartEnabled by remember { mutableStateOf(true) }
    var notificationsGranted by remember { mutableStateOf(notificationsGranted(context)) }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> notificationsGranted = granted }

    AnimatedBackground {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        ) {
            // ── Top bar: menu at the right (start in RTL), titles next to it ──
            Entrance(index = 0) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(HamsafarShape.full)
                            .background(colors.card)
                            .border(1.dp, colors.line, HamsafarShape.full)
                            .clickable(onClick = onBack),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.Menu,
                            contentDescription = "منو",
                            tint = colors.accent1,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text("تنظیمات", color = colors.ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text("مدیریت حساب و ترجیحات", color = colors.muted, fontSize = 13.sp)
                    }
                }
            }

            // ── Identity cards ─────────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Entrance(index = 1, modifier = Modifier.weight(1f)) {
                    InfoCard(
                        icon = Icons.Outlined.Person,
                        gradientStart = TealStart,
                        gradientEnd = TealEnd,
                        label = "نام کاربر",
                        value = "کاربر هم‌سفر",
                    )
                }
                Entrance(index = 2, modifier = Modifier.weight(1f)) {
                    InfoCard(
                        icon = Icons.Outlined.PhoneAndroid,
                        gradientStart = BlueStart,
                        gradientEnd = BlueEnd,
                        label = "دستگاه",
                        value = "Android",
                    )
                }
                Entrance(index = 3, modifier = Modifier.weight(1f)) {
                    InfoCard(
                        icon = Icons.Outlined.VerifiedUser,
                        gradientStart = GoldStart,
                        gradientEnd = GoldEnd,
                        label = "حساب",
                        value = "شخصی",
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // ── Setting rows ───────────────────────────────────────────
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Entrance(index = 4) {
                    SettingRow(
                        icon = Icons.Default.AutoAwesome,
                        gradientStart = TealStart,
                        gradientEnd = SparkleEnd,
                        title = "هوش شخصی‌سازی‌شده",
                        subtitle = "مدیریت حافظه و ترجیحات",
                        badgeText = if (smartEnabled) "فعال" else "غیرفعال",
                        badgeColor = if (smartEnabled) TealStart else colors.muted,
                        onClick = { smartEnabled = !smartEnabled },
                    )
                }

                Entrance(index = 5) {
                    SettingRow(
                        icon = Icons.Outlined.Palette,
                        gradientStart = PurpleStart,
                        gradientEnd = PurpleEnd,
                        title = "تم اپلیکیشن",
                        subtitle = "انتخاب رنگ و ظاهر هم‌سفر",
                        badgeText = themeName(themeManager?.current),
                        badgeColor = PurpleStart,
                        onClick = onNavigateToTheme,
                    )
                }

                Entrance(index = 7) {
                    SettingRow(
                        icon = Icons.Default.Notifications,
                        gradientStart = TealStart,
                        gradientEnd = TealEnd,
                        title = "اعلان‌ها و یادآوری‌ها",
                        subtitle = "یادآوری کارها و رویدادهای برنامه‌ریزی‌شده",
                        badgeText = if (notificationsGranted) "فعال" else "غیرفعال",
                        badgeColor = if (notificationsGranted) TealStart else colors.muted,
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationsGranted) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    )
                                }
                            }
                        },
                    )
                }

                Entrance(index = 8) {
                    SettingRow(
                        icon = Icons.Outlined.VerifiedUser,
                        gradientStart = BlueStart,
                        gradientEnd = BlueEnd,
                        title = "دسترسی‌ها",
                        subtitle = "مجوزهای اعلان و تقویم گوگل",
                        badgeText = null,
                        badgeColor = BlueStart,
                        onClick = {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null),
                            )
                            context.startActivity(intent)
                        },
                    )
                }

                Entrance(index = 9) {
                    SettingRow(
                        icon = Icons.Outlined.Speed,
                        gradientStart = GoldStart,
                        gradientEnd = GoldEnd,
                        title = "میزان استفاده از موبایل",
                        subtitle = "این قابلیت در نسخه بعد اضافه می‌شود",
                        badgeText = "به‌زودی",
                        badgeColor = GoldStart,
                        enabled = false,
                        onClick = { },
                    )
                }

                Entrance(index = 10) {
                    EdgeSwipePickerCard(
                        selectedRoute = edgeSwipePage,
                        onSelect = onEdgeSwipePageChange,
                    )
                }
            }

            // ── Footer ─────────────────────────────────────────────────
            Entrance(index = 11) {
                Spacer(Modifier.height(28.dp))
                Text(
                    // FSI..PDI isolate keeps the Persian digits from being
                    // reordered by the bidi algorithm in the RTL line.
                    text = "⁨هم‌سفر · نسخه ۰٫۱٫۰⁩",
                    color = colors.muted,
                    fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

/** Sequential entrance: fade + 12dp rise, staggered by [index] × 70ms. */
@Composable
private fun Entrance(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(70L * index)
        visible = true
    }
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "entranceAlpha",
    )
    val risePx = with(LocalDensity.current) { 12.dp.toPx() }
    val offsetY by animateFloatAsState(
        targetValue = if (visible) 0f else risePx,
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "entranceOffsetY",
    )
    Box(
        modifier = modifier.graphicsLayer {
            this.alpha = alpha
            translationY = offsetY
        },
    ) {
        content()
    }
}

@Composable
private fun InfoCard(
    icon: ImageVector,
    gradientStart: Color,
    gradientEnd: Color,
    label: String,
    value: String,
) {
    val colors = LocalAppColors.current
    GlassCard(
        modifier = Modifier.fillMaxWidth().heightIn(min = 112.dp),
        cornerRadius = 26.dp,
        glowColor = gradientStart,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
        ) {
            IconTile(gradientStart, size = 36.dp, cornerRadius = 12.dp, gradientEnd = gradientEnd) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text(label, color = colors.muted, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Text(value, color = colors.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    gradientStart: Color,
    gradientEnd: Color,
    title: String,
    subtitle: String,
    badgeText: String?,
    badgeColor: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = LocalAppColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        animationSpec = tween(durationMillis = 160),
        label = "rowPressScale",
    )

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .height(84.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .alpha(if (enabled) 1f else 0.6f)
            .then(
                if (enabled) {
                    Modifier.clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
                } else {
                    Modifier
                },
            ),
        cornerRadius = 26.dp,
        glowColor = gradientStart,
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconTile(gradientStart, size = 50.dp, cornerRadius = 16.dp, gradientEnd = gradientEnd) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, color = colors.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(subtitle, color = colors.muted, fontSize = 13.sp)
            }
            if (badgeText != null) {
                StatusBadge(text = badgeText, color = badgeColor)
            }
            if (enabled) {
                Icon(
                    Icons.Default.KeyboardArrowLeft,
                    contentDescription = null,
                    tint = colors.muted,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

/** 28dp pill status badge: 12% tint fill, same-colour text, no border. */
@Composable
private fun StatusBadge(text: String, color: Color) {
    val colors = LocalAppColors.current
    val textColor = if (colors.isDark) color.lighten(0.35f) else color.darken(0.30f)
    Box(
        modifier = Modifier
            .height(28.dp)
            .clip(HamsafarShape.full)
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = textColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

private fun Color.lighten(amount: Float): Color = Color(
    red = red + (1f - red) * amount,
    green = green + (1f - green) * amount,
    blue = blue + (1f - blue) * amount,
    alpha = alpha,
)

private fun notificationsGranted(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

/** Page opened by swiping in from the left edge (default: My Tasks). */
@Composable
private fun EdgeSwipePickerCard(
    selectedRoute: String,
    onSelect: (String) -> Unit,
) {
    val colors = LocalAppColors.current
    val options = listOf(
        "tasks" to "کارهای من",
        "chat" to "صفحه اصلی (گفتگو)",
        "calendar" to "تقویم",
        "messages" to "پیام‌های مهم",
        "history" to "تاریخچه گفتگوها",
        "settings" to "تنظیمات",
    )
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 26.dp,
        glowColor = TealStart,
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                "صفحه پیش‌فرض با سوایپ از چپ",
                color = colors.ink,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "با کشیدن انگشت از لبهٔ چپ صفحه، این بخش باز می‌شود.",
                color = colors.muted,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(10.dp))
            options.forEach { (route, label) ->
                val selected = selectedRoute == route
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(HamsafarShape.md)
                        .background(if (selected) colors.chip else Color.Transparent)
                        .clickable { onSelect(route) }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        label,
                        color = colors.ink,
                        fontSize = 15.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = "انتخاب‌شده",
                            tint = TealStart,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun themeName(theme: HamsafarAppTheme?): String = when (theme) {
    HamsafarAppTheme.TEAL_BLUE -> "روشن"
    else -> "تیره"
}
