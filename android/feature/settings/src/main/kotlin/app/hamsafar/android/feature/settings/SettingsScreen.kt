package app.hamsafar.android.feature.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.AppChip
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.HamsafarAppTheme
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.HamsafarThemeManager
import app.hamsafar.android.core.designsystem.IconTile
import app.hamsafar.android.core.designsystem.LocalAppColors

/**
 * Settings screen (Section 3.7 / reference image 153904).
 * Three identity cards, then concise setting rows, then a version footer.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onNavigateToTheme: () -> Unit = {},
    themeManager: HamsafarThemeManager? = null,
) {
    val colors = LocalAppColors.current
    val context = LocalContext.current
    var smartEnabled by remember { mutableStateOf(true) }

    AnimatedBackground {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        ) {
            // ── Top bar ────────────────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.width(46.dp))
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("تنظیمات", color = colors.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("مدیریت حساب و ترجیحات", color = colors.muted, fontSize = 12.sp)
                }
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(HamsafarShape.full)
                        .background(colors.card)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Menu, contentDescription = "بستن", tint = colors.ink, modifier = Modifier.size(22.dp))
                }
            }

            // ── Identity cards ─────────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                InfoCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.Shield,
                    color = colors.gold,
                    label = "کاربر همسفر",
                    value = "نام کاربر",
                )
                InfoCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.Phone,
                    color = Color(0xFF60A5FA),
                    label = "دستگاه",
                    value = "Android",
                )
                InfoCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.Person,
                    color = Color(0xFF2DD4BF),
                    label = "حساب",
                    value = "شخصی",
                )
            }

            Spacer(Modifier.height(10.dp))

            // ── Setting rows ───────────────────────────────────────────
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SettingRow(
                    icon = Icons.Default.AutoAwesome,
                    iconColor = Color(0xFF2DD4BF),
                    title = "هوش شخصی‌سازی‌شده",
                    subtitle = "مدیریت حافظه و ترجیحات",
                    stateChip = {
                        AppChip(
                            text = if (smartEnabled) "فعال" else "غیرفعال",
                            color = Color(0xFF2DD4BF),
                            selected = smartEnabled,
                        )
                    },
                    onClick = { smartEnabled = !smartEnabled },
                )

                SettingRow(
                    icon = Icons.Default.Palette,
                    iconColor = Color(0xFF8B7CF6),
                    title = "تم اپلیکیشن",
                    subtitle = "انتخاب رنگ و ظاهر همسفر",
                    stateChip = {
                        AppChip(
                            text = themeName(themeManager?.current),
                            color = Color(0xFF8B7CF6),
                            selected = false,
                        )
                    },
                    onClick = onNavigateToTheme,
                )

                SettingRow(
                    icon = Icons.Default.Shield,
                    iconColor = Color(0xFF60A5FA),
                    title = "دسترسی‌ها",
                    subtitle = "مجوزهای اعلان و تقویم کوکل",
                    stateChip = null,
                    onClick = {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        )
                        context.startActivity(intent)
                    },
                )

                SettingRow(
                    icon = Icons.Default.Speed,
                    iconColor = colors.gold,
                    title = "میزان استفاده از موبایل",
                    subtitle = "این قابلیت در نسخه بعد اضافه می‌شود",
                    stateChip = { AppChip(text = "به‌زودی", color = colors.gold, selected = true) },
                    onClick = { },
                )
            }

            // ── Footer ─────────────────────────────────────────────────
            Spacer(Modifier.height(28.dp))
            Text(
                text = "همسفر • نسخه ۰.۱.۰",
                color = colors.muted,
                fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun InfoCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    color: Color,
    label: String,
    value: String,
) {
    val colors = LocalAppColors.current
    GlassCard(modifier = modifier.height(104.dp), cornerRadius = 20.dp, glowColor = color) {
        Column(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconTile(color, size = 36.dp, cornerRadius = 11.dp) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(label, color = colors.muted, fontSize = 11.sp)
            Text(value, color = colors.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    iconColor: Color,
    title: String,
    subtitle: String,
    stateChip: (@Composable () -> Unit)?,
    onClick: () -> Unit,
) {
    val colors = LocalAppColors.current
    GlassCard(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        cornerRadius = 20.dp,
        glowColor = iconColor,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconTile(iconColor, size = 44.dp, cornerRadius = 14.dp) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, color = colors.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = colors.muted, fontSize = 12.sp)
            }
            if (stateChip != null) {
                stateChip()
            } else {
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

/** Held chip slot so rows can render either a chip or a chevron. */
private fun themeName(theme: HamsafarAppTheme?): String = when (theme) {
    HamsafarAppTheme.SUNSET_PURPLE -> "غروب بنفش"
    HamsafarAppTheme.TEAL_BLUE -> "آبی فیروزه‌ای"
    else -> "شب فیروزه‌ای"
}
