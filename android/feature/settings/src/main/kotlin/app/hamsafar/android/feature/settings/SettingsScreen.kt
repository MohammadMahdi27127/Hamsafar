package app.hamsafar.android.feature.settings

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Brush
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

// Saturated gradient stops reused across the settings board.
private val TealStart = Color(0xFF2DD4BF)
private val TealEnd = Color(0xFF0B7A6F)
private val BlueStart = Color(0xFF60A5FA)
private val BlueEnd = Color(0xFF2563EB)
private val GoldStart = Color(0xFFF2C94C)
private val GoldEnd = Color(0xFFD97706)
private val PurpleStart = Color(0xFF8B7CF6)
private val PurpleEnd = Color(0xFF5B4BD0)
private val OrangeStart = Color(0xFFFB923C)
private val OrangeEnd = Color(0xFFEA580C)
private val SparkleEnd = Color(0xFF8B7CF6)

/**
 * Settings screen (professional settings board).
 *
 * Top to bottom: header, identity hero card, two info tiles (device and
 * plan), the setting rows, then the version footer. Every row keeps its real
 * behaviour (theme picker, notification permission, system app permissions,
 * edge-swipe default page); device, RAM and version labels are read from the
 * running system, so nothing here is decorative fake data.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onNavigateToTheme: () -> Unit = {},
    onNavigateToConnectedAccounts: () -> Unit = {},
    googleConnectionBadge: String = "اتصال",
    googleConnected: Boolean = false,
    themeManager: HamsafarThemeManager? = null,
    edgeSwipePage: String = "tasks",
    onEdgeSwipePageChange: (String) -> Unit = {},
    wakePhrase: String = "Computer",
    onWakePhraseSaved: (String) -> Unit = {},
    onOpenVoiceCompanion: () -> Unit = {},
    voiceEnrollmentAvailable: Boolean = false,
    voiceEnrollmentMessage: String = "",
    voiceWakeMessage: String = "",
    onEnrollVoice: () -> Unit = {},
) {
    val colors = LocalAppColors.current
    val context = LocalContext.current
    var smartEnabled by remember { mutableStateOf(true) }
    var notificationsGranted by remember { mutableStateOf(notificationsGranted(context)) }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> notificationsGranted = granted }

    val deviceLabel = rememberDeviceLabel()
    val ramLabel = rememberRamLabel(context)
    val versionLabel = rememberVersionLabel(context)

    // Real cache footprint of this app (the folder the system would clear),
    // measured off the main thread and shown once available.
    var cacheLabel by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        cacheLabel = withContext(Dispatchers.IO) { formatBytes(cacheBytes(context)) }
    }

    fun openAppSystemSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        )
        context.startActivity(intent)
    }

    AnimatedBackground {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        ) {
            // ── Header: circular menu button at the start, centred title ──
            Entrance(index = 0) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "تنظیمات",
                        color = colors.ink,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(colors.card)
                            .border(1.dp, TealStart.copy(alpha = 0.25f), CircleShape)
                            .clickable(onClick = onBack),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.Menu,
                            contentDescription = "بازگشت",
                            tint = colors.accent1,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            // ── Identity hero card ──────────────────────────────────────
            Entrance(index = 1) {
                ProfileCard(
                    name = "کاربر هم‌سفر",
                    accountLabel = "حساب شخصی",
                    phoneNumber = null,
                )
            }

            Spacer(Modifier.height(14.dp))

            // ── Device + plan tiles ────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Entrance(index = 2, modifier = Modifier.weight(1f)) {
                    SpecTile(
                        icon = Icons.Outlined.PhoneAndroid,
                        gradientStart = BlueStart,
                        gradientEnd = BlueEnd,
                        label = "مشخصات دستگاه",
                        value = deviceLabel,
                        extra = ramLabel,
                    )
                }
                Entrance(index = 3, modifier = Modifier.weight(1f)) {
                    SpecTile(
                        icon = Icons.Filled.Code,
                        gradientStart = OrangeStart,
                        gradientEnd = OrangeEnd,
                        label = "نوع پلن",
                        value = "رایگان",
                        extra = "نسخه $versionLabel",
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // ── Setting rows ───────────────────────────────────────────
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Entrance(index = 4) {
                    VoiceCompanionSettingsCard(
                        wakePhrase = wakePhrase,
                        onWakePhraseSaved = onWakePhraseSaved,
                        onOpenVoiceCompanion = onOpenVoiceCompanion,
                        voiceEnrollmentAvailable = voiceEnrollmentAvailable,
                        voiceEnrollmentMessage = voiceEnrollmentMessage,
                        voiceWakeMessage = voiceWakeMessage,
                        onEnrollVoice = onEnrollVoice,
                    )
                }

                Entrance(index = 5) {
                    SettingRow(
                        icon = Icons.Filled.Link,
                        gradientStart = BlueStart,
                        gradientEnd = TealEnd,
                        title = "حساب‌های متصل",
                        subtitle = "گوگل، جیمیل و تقویم گوگل",
                        badgeText = googleConnectionBadge,
                        badgeColor = if (googleConnected) TealStart else BlueStart,
                        onClick = onNavigateToConnectedAccounts,
                    )
                }

                Entrance(index = 5) {
                    SettingRow(
                        icon = Icons.Outlined.Palette,
                        gradientStart = PurpleStart,
                        gradientEnd = PurpleEnd,
                        title = "تنظیمات ظاهری",
                        subtitle = "تم، رنگ و ظاهر هم‌سفر",
                        badgeText = themeName(themeManager?.current),
                        badgeColor = PurpleStart,
                        onClick = onNavigateToTheme,
                    )
                }

                Entrance(index = 5) {
                    SettingRow(
                        icon = Icons.Filled.AutoAwesome,
                        gradientStart = TealStart,
                        gradientEnd = SparkleEnd,
                        title = "هوش شخصی‌سازی‌شده",
                        subtitle = "حافظه، ترجیحات و موتور هوش مصنوعی",
                        badgeText = if (smartEnabled) "فعال" else "غیرفعال",
                        badgeColor = if (smartEnabled) TealStart else colors.muted,
                        onClick = { smartEnabled = !smartEnabled },
                    )
                }

                Entrance(index = 6) {
                    SettingRow(
                        icon = Icons.Filled.Storage,
                        gradientStart = OrangeStart,
                        gradientEnd = OrangeEnd,
                        title = "تنظیمات حافظه",
                        subtitle = "مدیریت داده‌های ذخیره‌شده",
                        badgeText = cacheLabel ?: "در حال محاسبه",
                        badgeColor = OrangeStart,
                        onClick = { openAppSystemSettings() },
                    )
                }

                Entrance(index = 7) {
                    SettingRow(
                        icon = Icons.Filled.Notifications,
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
                        onClick = { openAppSystemSettings() },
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
                    text = "⁨هم‌سفر · نسخه $versionLabel⁩",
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

@Composable
private fun VoiceCompanionSettingsCard(
    wakePhrase: String,
    onWakePhraseSaved: (String) -> Unit,
    onOpenVoiceCompanion: () -> Unit,
    voiceEnrollmentAvailable: Boolean,
    voiceEnrollmentMessage: String,
    voiceWakeMessage: String,
    onEnrollVoice: () -> Unit,
) {
    val colors = LocalAppColors.current
    var draft by remember(wakePhrase) { mutableStateOf(wakePhrase) }
    var savedMessage by remember(wakePhrase) { mutableStateOf<String?>(null) }
    val normalized = normalizeWakePhraseForSettings(draft)
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 28.dp,
        glowColor = TealStart,
        surfaceColorOverride = colors.card,
        borderAlpha = 0.12f,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconTile(TealStart, size = 48.dp, cornerRadius = 16.dp, gradientEnd = TealEnd) {
                    Icon(Icons.Filled.Mic, contentDescription = null, tint = Color.White, modifier = Modifier.size(23.dp))
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                    Text("\u062a\u0646\u0638\u06cc\u0645 \u0647\u0645\u0631\u0627\u0647", color = colors.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("\u06a9\u0644\u0645\u0647\u0654 \u0628\u06cc\u062f\u0627\u0631\u0628\u0627\u0634 \u0648 \u0627\u062d\u0631\u0627\u0632 \u0647\u0648\u06cc\u062a \u0635\u0648\u062a\u06cc", color = colors.muted, fontSize = 12.sp)
                }
            }
            Text("\u06a9\u0644\u0645\u0647\u200c\u0627\u06cc \u0631\u0627 \u0627\u0646\u062a\u062e\u0627\u0628 \u06a9\u0646\u06cc\u062f \u06a9\u0647 \u062f\u0631 \u0646\u0633\u062e\u0647\u0654 \u062f\u0627\u0631\u0627\u06cc \u0645\u062f\u0644 \u0645\u062d\u0644\u06cc \u0628\u0631\u0627\u06cc \u0628\u06cc\u062f\u0627\u0631 \u06a9\u0631\u062f\u0646 \u0647\u0645\u0631\u0627\u0647 \u0627\u0633\u062a.", color = colors.muted, fontSize = 12.sp)
            OutlinedTextField(
                value = draft,
                onValueChange = { if (it.length <= 40) { draft = it; savedMessage = null } },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("\u06a9\u0644\u0645\u0647\u0654 \u0628\u06cc\u062f\u0627\u0631\u0628\u0627\u0634") },
                placeholder = { Text("Computer") },
                supportingText = { Text("\u06a9\u0644\u0645\u0647\u0654 \u0628\u06cc\u062f\u0627\u0631\u0628\u0627\u0634 \u0627\u0646\u06af\u0644\u06cc\u0633\u06cc \u0627\u0632 \u06a9\u0627\u062a\u0627\u0644\u0648\u06af \u0645\u062f\u0644 \u0645\u062d\u0644\u06cc sherpa-onnx \u0627\u0646\u062a\u062e\u0627\u0628 \u0645\u06cc\u200c\u0634\u0648\u062f\u061b \u067e\u06cc\u0634\u200c\u0641\u0631\u0636: Computer.") },
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { normalized?.let { onWakePhraseSaved(it); draft = it; savedMessage = "\u06a9\u0644\u0645\u0647\u0654 \u0628\u06cc\u062f\u0627\u0631\u0628\u0627\u0634 \u0630\u062e\u06cc\u0631\u0647 \u0634\u062f." } }, enabled = normalized != null && normalized != wakePhrase) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("\u0630\u062e\u06cc\u0631\u0647")
                }
                savedMessage?.let { Text(it, color = TealStart, fontSize = 12.sp) }
            }
            if (voiceWakeMessage.isNotBlank()) {
                Text(voiceWakeMessage, color = colors.muted, fontSize = 12.sp)
            }
            Text(
                if (voiceEnrollmentAvailable) "\u0628\u0631\u0627\u06cc \u0641\u0639\u0627\u0644\u200c\u0633\u0627\u0632\u06cc \u0627\u062d\u0631\u0627\u0632 \u0647\u0648\u06cc\u062a \u0635\u0648\u062a\u06cc\u060c \u06cc\u06a9 \u0646\u0645\u0648\u0646\u0647\u0654 \u06a9\u0648\u062a\u0627\u0647 \u0627\u0632 \u0635\u062f\u0627\u06cc\u062a\u0627\u0646 \u0636\u0628\u0637 \u0645\u06cc\u200c\u0634\u0648\u062f \u0648 \u0641\u0642\u0637 \u0646\u0645\u0627\u06cc\u0647\u0654 \u0631\u0645\u0632\u06af\u0630\u0627\u0631\u06cc\u200c\u0634\u062f\u0647 \u0631\u0648\u06cc \u062f\u0633\u062a\u06af\u0627\u0647 \u0630\u062e\u06cc\u0631\u0647 \u062e\u0648\u0627\u0647\u062f \u0634\u062f." else voiceEnrollmentMessage.ifBlank { "\u0645\u062f\u0644 \u0635\u0648\u062a\u06cc \u0628\u0631\u0627\u06cc \u062b\u0628\u062a \u0646\u0645\u0648\u0646\u0647 \u0622\u0645\u0627\u062f\u0647 \u0646\u06cc\u0633\u062a \u06cc\u0627 \u0627\u062c\u0627\u0632\u0647\u0654 \u0645\u06cc\u06a9\u0631\u0648\u0641\u0648\u0646 \u062f\u0627\u062f\u0647 \u0646\u0634\u062f\u0647 \u0627\u0633\u062a." },
                color = if (voiceEnrollmentAvailable) GoldStart else colors.muted,
                fontSize = 12.sp,
            )
            if (voiceEnrollmentAvailable) {
                Button(onClick = onEnrollVoice, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("\u062b\u0628\u062a \u0646\u0645\u0648\u0646\u0647\u0654 \u0635\u062f\u0627\u06cc \u0645\u0646")
                }
            }
            OutlinedButton(onClick = onOpenVoiceCompanion, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("\u0628\u0627\u0632 \u06a9\u0631\u062f\u0646 \u062f\u0633\u062a\u06cc\u0627\u0631 \u0635\u0648\u062a\u06cc")
            }
            Text("\u0627\u0632 \u0627\u06cc\u0646 \u0628\u062e\u0634 \u0645\u06cc\u200c\u062a\u0648\u0627\u0646\u06cc\u062f \u06a9\u0644\u0645\u0647\u0654 \u0628\u06cc\u062f\u0627\u0631\u0628\u0627\u0634 \u0648 \u0627\u062d\u0631\u0627\u0632 \u0647\u0648\u06cc\u062a \u0635\u0648\u062a\u06cc \u0631\u0627 \u062a\u0646\u0638\u06cc\u0645 \u06a9\u0646\u06cc\u062f. \u0641\u0639\u0627\u0644\u200c\u0633\u0627\u0632\u06cc \u0634\u0646\u0648\u062f \u067e\u0633\u200c\u0632\u0645\u06cc\u0646\u0647 \u0641\u0642\u0637 \u067e\u0633 \u0627\u0632 \u0627\u0639\u0637\u0627\u06cc \u0645\u062c\u0648\u0632\u0647\u0627 \u0627\u0646\u062c\u0627\u0645 \u0645\u06cc\u200c\u0634\u0648\u062f.", color = colors.muted, fontSize = 11.sp)
        }
    }
}

private fun normalizeWakePhraseForSettings(raw: String): String? {
    val normalized = raw.trim().replace(Regex("\\s+"), " ")
    return normalized.takeIf { it.length in 2..40 }
}

// ─── Hero card ──────────────────────────────────────────────────────────────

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
private fun ProfileCard(
    name: String,
    accountLabel: String,
    phoneNumber: String?,
) {
    val colors = LocalAppColors.current
    GlassCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        cornerRadius = 30.dp,
        glowColor = TealStart,
        surfaceColorOverride = colors.card,
        borderAlpha = 0.10f,
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                AvatarBadge()
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.Start,
                ) {
                    Spacer(Modifier.height(6.dp))
                    Text(name, color = colors.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    AccountPill(accountLabel)
                }
            }

            Spacer(Modifier.height(16.dp))

            PhoneRow(phoneNumber = phoneNumber)
        }
    }
}

@Composable
private fun AvatarBadge() {
    val colors = LocalAppColors.current
    Box(modifier = Modifier.size(96.dp)) {
        Box(
            modifier = Modifier
                .size(92.dp)
                .align(Alignment.TopEnd)
                .border(
                    width = 3.dp,
                    brush = Brush.sweepGradient(
                        listOf(TealStart, BlueStart, PurpleStart, GoldStart, TealStart),
                    ),
                    shape = CircleShape,
                )
                .padding(5.dp)
                .clip(CircleShape)
                .background(Color(0xFF0A1B1E)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.Person,
                contentDescription = null,
                tint = TealStart,
                modifier = Modifier.size(42.dp),
            )
        }
        // Camera shortcut badge. No avatar picker is built yet, so the badge
        // is decorative and does not pretend to save anything.
        IconTile(
            color = BlueStart,
            size = 34.dp,
            cornerRadius = 17.dp,
            gradientEnd = BlueEnd,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset(x = 2.dp, y = (-4).dp)
                .border(3.dp, colors.card, CircleShape),
        ) {
            Icon(
                Icons.Filled.PhotoCamera,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun AccountPill(label: String) {
    Box(
        modifier = Modifier
            .height(32.dp)
            .clip(HamsafarShape.full)
            .background(GoldStart.copy(alpha = 0.12f))
            .border(1.dp, GoldStart.copy(alpha = 0.35f), HamsafarShape.full)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                Icons.Outlined.VerifiedUser,
                contentDescription = null,
                tint = GoldStart,
                modifier = Modifier.size(14.dp),
            )
            Text(label, color = GoldStart, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/**
 * Phone row. The app has no profile storage yet, so a null [phoneNumber]
 * renders an honest empty state and keeps its actions disabled instead of
 * inventing a number for the user.
 */
@Composable
private fun PhoneRow(phoneNumber: String?) {
    val colors = LocalAppColors.current
    val enabled = phoneNumber != null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(colors.bg.copy(alpha = 0.55f))
            .border(1.dp, colors.line.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .border(1.dp, colors.line, CircleShape)
                .alpha(if (enabled) 1f else 0.45f),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.Edit,
                contentDescription = "ویرایش شماره",
                tint = TealStart,
                modifier = Modifier.size(17.dp),
            )
        }
        Text(
            text = phoneNumber ?: "شماره‌ای ثبت نشده",
            color = if (enabled) colors.ink else colors.muted,
            fontSize = if (enabled) 17.sp else 13.sp,
            fontWeight = if (enabled) FontWeight.Bold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .width(54.dp)
                .height(44.dp)
                .clip(RoundedCornerShape(15.dp))
                .then(
                    if (enabled) {
                        Modifier.background(Brush.linearGradient(listOf(TealStart, TealEnd)))
                    } else {
                        Modifier.background(TealStart.copy(alpha = 0.18f))
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Phone,
                contentDescription = "تماس",
                tint = if (enabled) Color(0xFF06201C) else TealStart.copy(alpha = 0.55f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

// ─── Info tiles ─────────────────────────────────────────────────────────────

@Composable
private fun SpecTile(
    icon: ImageVector,
    gradientStart: Color,
    gradientEnd: Color,
    label: String,
    value: String,
    extra: String,
) {
    val colors = LocalAppColors.current
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 28.dp,
        glowColor = gradientStart,
        surfaceColorOverride = colors.card,
        borderAlpha = 0.10f,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp, horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IconTile(gradientStart, size = 46.dp, cornerRadius = 15.dp, gradientEnd = gradientEnd) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.height(12.dp))
            Text(label, color = colors.muted, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                value,
                color = colors.ink,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                extra,
                color = colors.muted.copy(alpha = 0.85f),
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// ─── Setting row ────────────────────────────────────────────────────────────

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
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = tween(durationMillis = 160),
        label = "rowPressScale",
    )

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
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
        cornerRadius = 28.dp,
        glowColor = gradientStart,
        surfaceColorOverride = colors.card,
        borderAlpha = 0.10f,
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconTile(gradientStart, size = 50.dp, cornerRadius = 17.dp, gradientEnd = gradientEnd) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                Text(title, color = colors.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(3.dp))
                Text(
                    subtitle,
                    color = colors.muted,
                    fontSize = 12.sp,
                    maxLines = 1,
                )
            }
            if (badgeText != null) {
                StatusBadge(text = badgeText, color = badgeColor)
            }
            if (enabled) {
                Icon(
                    Icons.Default.KeyboardArrowLeft,
                    contentDescription = null,
                    tint = colors.muted.copy(alpha = 0.8f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/** 30dp pill status badge: 14% tint fill with a soft same-colour border. */
@Composable
private fun StatusBadge(text: String, color: Color) {
    val colors = LocalAppColors.current
    val textColor = if (colors.isDark) color.lighten(0.35f) else color.darken(0.30f)
    Box(
        modifier = Modifier
            .height(30.dp)
            .clip(HamsafarShape.full)
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.32f), HamsafarShape.full)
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

// ─── Real device / build data ──────────────────────────────────────────────

@Composable
private fun rememberDeviceLabel(): String = remember {
    val release = Build.VERSION.RELEASE.orEmpty()
    "Android ${faDigits(release)}"
}

@Composable
private fun rememberRamLabel(context: Context): String = remember(context) {
    val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val info = ActivityManager.MemoryInfo()
    activityManager?.getMemoryInfo(info)
    val totalGb = info.totalMem.toDouble() / (1024.0 * 1024.0 * 1024.0)
    if (totalGb <= 0.0) "RAM ناموجود" else "${faDigits(totalGb.roundToInt().toString())} گیگابایت RAM"
}

@Suppress("DEPRECATION")
@Composable
private fun rememberVersionLabel(context: Context): String = remember(context) {
    val version = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty()
    if (version.isEmpty()) "—" else faDigits(version)
}

private fun cacheBytes(context: Context): Long {
    val cacheDir: File = context.cacheDir ?: return 0L
    if (!cacheDir.exists()) return 0L
    return cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L ->
        "${faDigits(String.format(Locale.US, "%.1f", bytes / (1024.0 * 1024.0 * 1024.0)))} گیگابایت"
    bytes >= 1024L * 1024L ->
        "${faDigits((bytes / (1024L * 1024L)).toString())} مگابایت"
    bytes >= 1024L ->
        "${faDigits((bytes / 1024L).toString())} کیلوبایت"
    else -> "${faDigits(bytes.toString())} بایت"
}

private fun faDigits(text: String): String = buildString {
    for (ch in text) {
        append(if (ch in '0'..'9') '۰' + (ch - '0') else ch)
    }
}

private fun notificationsGranted(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

// ─── Edge-swipe default page ────────────────────────────────────────────────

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
        cornerRadius = 28.dp,
        glowColor = TealStart,
        surfaceColorOverride = colors.card,
        borderAlpha = 0.10f,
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
