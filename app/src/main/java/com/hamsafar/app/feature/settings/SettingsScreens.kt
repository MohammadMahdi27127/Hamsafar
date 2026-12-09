package com.hamsafar.app.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hamsafar.app.core.ui.AmbientBackground
import com.hamsafar.app.core.ui.AppIconButton
import com.hamsafar.app.core.ui.GlassCard
import com.hamsafar.app.core.ui.IconTile
import com.hamsafar.app.core.ui.StaggeredEntrance
import com.hamsafar.app.theme.HamsafarFontFamily
import com.hamsafar.app.theme.LocalAppColors
import com.hamsafar.app.theme.ThemeMode
import com.hamsafar.app.theme.colorsForTheme

@Composable
fun SettingsScreen(
    settingsViewModel: SettingsViewModel,
    onMenu: () -> Unit,
    onTheme: () -> Unit,
    onMemory: () -> Unit,
    telemetryEnabled: Boolean,
    onTelemetryEnabledChange: (Boolean) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onConnectGoogleCalendar: () -> Unit,
    themeMode: ThemeMode
) {
    val c = LocalAppColors.current
    val profile by settingsViewModel.profile.collectAsState()
    val items by settingsViewModel.items.collectAsState()
    var showAccessDialog by remember { mutableStateOf(false) }

    if (showAccessDialog) {
        AlertDialog(
            onDismissRequest = { showAccessDialog = false },
            title = { Text("دسترسی‌ها", fontFamily = HamsafarFontFamily, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "برای یادآوری کارها و همگام‌سازی رویدادها، دسترسی‌های دلخواهت را مدیریت کن.",
                        color = c.muted,
                        fontFamily = HamsafarFontFamily,
                        fontSize = 12.sp
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("گزارش فنی و آمار استفاده", color = c.ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("اختیاری؛ بدون متن پیام یا اطلاعات ورود", color = c.muted, fontSize = 10.sp)
                        }
                        Switch(checked = telemetryEnabled, onCheckedChange = onTelemetryEnabledChange)
                    }
                    OutlinedButton(
                        onClick = {
                            showAccessDialog = false
                            onRequestNotificationPermission()
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text("مجوز اعلان‌ها", fontFamily = HamsafarFontFamily) }
                    OutlinedButton(
                        onClick = {
                            showAccessDialog = false
                            onConnectGoogleCalendar()
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text("اتصال تقویم گوگل", fontFamily = HamsafarFontFamily) }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAccessDialog = false }) {
                    Text("بستن", fontFamily = HamsafarFontFamily)
                }
            }
        )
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
                    AppIconButton(
                        Icons.Outlined.Menu,
                        "باز کردن منو",
                        onMenu,
                        tint = c.accent1
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "تنظیمات",
                            color = c.ink,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = HamsafarFontFamily
                        )
                        Text(
                            "مدیریت حساب و ترجیحات",
                            color = c.muted,
                            fontSize = 13.sp,
                            fontFamily = HamsafarFontFamily
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            StaggeredEntrance(1, Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InfoCard(
                        title = "نام کاربر",
                        value = profile.userName,
                        icon = Icons.Outlined.PersonOutline,
                        accent = Color(0xFF2DD4BF),
                        modifier = Modifier.weight(1f)
                    )
                    InfoCard(
                        title = "دستگاه",
                        value = profile.deviceModel,
                        icon = Icons.Outlined.Smartphone,
                        accent = Color(0xFF60A5FA),
                        modifier = Modifier.weight(1f)
                    )
                    InfoCard(
                        title = "حساب",
                        value = profile.accountType,
                        icon = Icons.Outlined.VerifiedUser,
                        accent = Color(0xFFF2C94C),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Column(
                Modifier.weight(1f, fill = true),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items.forEachIndexed { index, item ->
                    val accent = when (item.id) {
                        "personalization" -> Color(0xFF2DD4BF)
                        "theme" -> Color(0xFF8B7CF6)
                        "permissions" -> Color(0xFF60A5FA)
                        else -> Color(0xFFF2C94C)
                    }
                    val status = if (item.id == "theme") themeMode.title else item.status
                    val action: () -> Unit = when (item.id) {
                        "personalization" -> onMemory
                        "theme" -> onTheme
                        "permissions" -> ({ showAccessDialog = true })
                        else -> ({})
                    }
                    StaggeredEntrance(index + 2, Modifier.fillMaxWidth()) {
                        SettingsRow(
                            item = item,
                            status = status,
                            accent = accent,
                            onClick = action
                        )
                    }
                }
            }

            StaggeredEntrance(7, Modifier.fillMaxWidth()) {
                Text(
                    "هم‌سفر · نسخه ۰٫۹٫۲۳",
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                    color = c.muted.copy(alpha = .8f),
                    fontFamily = HamsafarFontFamily,
                    fontSize = 11.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
    }
}

@Composable
fun InfoCard(
    title: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val c = LocalAppColors.current
    GlassCard(
        modifier = modifier.heightIn(min = 108.dp),
        padding = 10.dp,
        glow = accent
    ) {
        IconTile(
            icon = icon,
            size = 36.dp,
            first = accent,
            second = accent.copy(alpha = .72f),
            contentDescription = title
        )
        Spacer(Modifier.height(7.dp))
        Text(title, color = c.muted, fontSize = 10.sp, fontFamily = HamsafarFontFamily)
        Text(
            value,
            color = c.ink,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            fontFamily = HamsafarFontFamily
        )
    }
}

@Composable
fun SettingsRow(
    item: SettingsItem,
    status: String?,
    accent: Color,
    onClick: () -> Unit
) {
    val c = LocalAppColors.current
    val rowModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 84.dp)
        .then(if (!item.enabled) Modifier.alpha(.62f) else Modifier)
        .then(
            if (!item.enabled) Modifier.semantics { disabled() }
            else Modifier.semantics { role = Role.Button }
        )

    GlassCard(
        modifier = rowModifier,
        padding = 12.dp,
        onClick = if (item.enabled) onClick else null,
        glow = accent
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 58.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconTile(
                icon = item.icon,
                contentDescription = item.title,
                size = 50.dp,
                first = accent,
                second = if (item.id == "personalization") c.accent2 else accent.copy(alpha = .68f)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    item.title,
                    color = if (item.enabled) c.ink else c.muted,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = HamsafarFontFamily
                )
                Text(
                    item.subtitle,
                    color = c.muted,
                    fontSize = 13.sp,
                    fontFamily = HamsafarFontFamily
                )
            }
            if (status != null) {
                val gold = status == "به‌زودی"
                Box(
                    Modifier.clip(CircleShape)
                        .background(if (gold) Color(0x1AF2C94C) else accent.copy(alpha = .13f))
                        .border(
                            1.dp,
                            if (gold) Color(0x55F2C94C) else accent.copy(alpha = .28f),
                            CircleShape
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        status,
                        color = if (gold) Color(0xFFF2D36B) else accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        fontFamily = HamsafarFontFamily
                    )
                }
            }
            Spacer(Modifier.width(5.dp))
            Text("‹", color = c.muted, fontSize = 25.sp)
        }
    }
}

@Composable
fun ThemeScreen(mode: ThemeMode, onSelect: (ThemeMode) -> Unit, onBack: () -> Unit) {
    val c = LocalAppColors.current
    Box(Modifier.fillMaxSize()) {
        AmbientBackground()
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(Icons.Outlined.ArrowForward, "بازگشت", onBack, tint = c.accent1)
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text("تم اپلیکیشن", color = c.ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text("ظاهر دلخواهت را انتخاب کن؛ تغییر رنگ در کل برنامه اعمال می‌شود.", color = c.muted, fontSize = 10.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 18.dp)) {
                itemsIndexed(ThemeMode.entries.toList(), key = { _, theme -> theme.id }) { index, theme ->
                    StaggeredEntrance(index, Modifier.fillMaxWidth()) {
                        ThemePreview(theme, mode == theme, onSelect)
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemePreview(mode: ThemeMode, selected: Boolean, onSelect: (ThemeMode) -> Unit) {
    val palette = colorsForTheme(mode)
    val c = LocalAppColors.current
    GlassCard(Modifier.fillMaxWidth(), padding = 13.dp, glow = palette.accent1) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(mode.title, color = c.ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val dots = listOf(palette.highlight2, palette.accent1, palette.accent2, palette.bg)
                    dots.forEachIndexed { index, color ->
                        Box(
                            Modifier.offset(x = (-index * 6).dp).size(24.dp)
                                .clip(CircleShape).background(color)
                                .border(1.dp, Color.White.copy(alpha = .8f), CircleShape)
                        )
                    }
                }
            }
            Box(
                Modifier.width(122.dp).height(76.dp).clip(RoundedCornerShape(18.dp))
                    .background(Brush.linearGradient(listOf(palette.bg, palette.accent1, palette.highlight2)))
                    .padding(9.dp)
            ) {
                Column {
                    Text("هم‌سفر", color = palette.ink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(7.dp))
                    Box(
                        Modifier.fillMaxWidth(.78f).height(15.dp).clip(CircleShape)
                            .background(Brush.horizontalGradient(listOf(palette.accent1, palette.accent2)))
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier.fillMaxWidth(.46f).height(8.dp).clip(CircleShape)
                            .background(Color.White.copy(alpha = .38f))
                    )
                }
            }
        }
        Spacer(Modifier.height(11.dp))
        Box(
            Modifier.fillMaxWidth().height(1.dp)
                .background(Brush.horizontalGradient(listOf(Color.Transparent, palette.accent1.copy(alpha = .45f), Color.Transparent)))
        )
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.fillMaxWidth().height(48.dp).clip(CircleShape)
                .background(Brush.linearGradient(listOf(palette.accent1, palette.accent2)))
                .border(1.dp, if (selected) Color.White.copy(alpha = .78f) else Color.White.copy(alpha = .45f), CircleShape)
                .semantics { role = Role.Button }
                .clickable { onSelect(mode) },
            contentAlignment = Alignment.Center
        ) {
            Text("اعمال", color = palette.buttonText, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun ReportScreen(onBack: () -> Unit) {
    val c = LocalAppColors.current
    Box(Modifier.fillMaxSize()) {
        AmbientBackground()
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(Icons.Outlined.ArrowForward, "بازگشت", onBack, tint = c.accent1)
                Text("گزارش روزانه", color = c.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(12.dp))
            GlassCard(Modifier.fillMaxWidth()) {
                Text("گزارش امروز شما", color = c.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("این گزارش فعلاً بر اساس داده‌های محلی کارها ساخته می‌شود.", color = c.muted, fontSize = 11.sp)
            }
            listOf("کارهای ثبت‌شده در گوشی", "یادآوری‌های زمان‌بندی‌شده", "رویدادهای تقویم انتخابی", "پیام‌رسان‌های متصل در نسخه‌های بعدی").forEach { item ->
                GlassCard(Modifier.fillMaxWidth().padding(top = 9.dp), padding = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(Icons.Outlined.Settings, contentDescription = "بخش گزارش", size = 38.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(item, color = c.ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}
