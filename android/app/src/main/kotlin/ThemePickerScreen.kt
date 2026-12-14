package app.hamsafar.android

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamsafar.android.core.designsystem.AnimatedBackground
import app.hamsafar.android.core.designsystem.AppChip
import app.hamsafar.android.core.designsystem.AppColors
import app.hamsafar.android.core.designsystem.GlassCard
import app.hamsafar.android.core.designsystem.HamsafarAppTheme
import app.hamsafar.android.core.designsystem.HamsafarColorPresets
import app.hamsafar.android.core.designsystem.HamsafarShape
import app.hamsafar.android.core.designsystem.HamsafarThemeManager
import app.hamsafar.android.core.designsystem.LocalAppColors

/** Theme picker (Section 3.7 / reference image 175040). */
@Composable
fun ThemePickerScreen(
    themeManager: HamsafarThemeManager,
    onBack: () -> Unit = {},
) {
    val colors = LocalAppColors.current
    val selected = themeManager.current

    AnimatedBackground {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.width(46.dp))
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("تم رنگی", color = colors.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                Box(
                    modifier = Modifier.size(46.dp).clip(HamsafarShape.full)
                        .background(colors.card).clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "بازگشت", tint = colors.ink, modifier = Modifier.size(20.dp))
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                HamsafarAppTheme.entries.forEach { theme ->
                    ThemePreviewCard(
                        preset = HamsafarColorPresets.forTheme(theme),
                        title = titleOf(theme),
                        subtitle = subtitleOf(theme),
                        selected = theme == selected,
                        onApply = { themeManager.setTheme(theme) },
                    )
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun ThemePreviewCard(
    preset: AppColors,
    title: String,
    subtitle: String,
    selected: Boolean,
    onApply: () -> Unit,
) {
    val colors = LocalAppColors.current

    GlassCard(
        modifier = Modifier.fillMaxWidth()
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) preset.accent1 else Color.Transparent,
                shape = RoundedCornerShape(24.dp),
            )
            .clickable(onClick = onApply),
        cornerRadius = 24.dp,
        glowColor = preset.accent1,
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            // Colour dot cluster (top-start)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start,
            ) {
                Dot(preset.accent1, preset.bg)
                Spacer(Modifier.width(8.dp))
                Dot(preset.accent2, preset.bg)
                Spacer(Modifier.width(8.dp))
                Dot(preset.highlight1, preset.bg)
                Spacer(Modifier.width(8.dp))
                Dot(preset.gold, preset.bg)
            }

            Spacer(Modifier.height(12.dp))

            // Glass-card demo
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(74.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = if (preset.isDark) 0.08f else 0.7f))
                    .border(1.dp, preset.line, RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("کارت شیشه‌ای", color = preset.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "لایه‌های رنگی پشت آن دیده می‌شود",
                        color = preset.muted,
                        fontSize = 11.sp,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // Main-button demo (aligned start)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                Box(
                    modifier = Modifier
                        .height(38.dp)
                        .clip(CircleShape)
                        .background(Brush.horizontalGradient(listOf(preset.accent1, preset.accent2)))
                        .padding(horizontal = 22.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("دکمه اصلی", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(Modifier.height(16.dp))

            // Title / subtitle + action
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (selected) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = "انتخاب‌شده",
                            tint = preset.accent1,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        AppChip(text = "انتخاب‌شده", color = preset.accent1, selected = true)
                    }
                } else {
                    AppChip(
                        text = "اعمال",
                        color = preset.accent1,
                        selected = false,
                        onClick = onApply,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(title, color = colors.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(subtitle, color = colors.muted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun Dot(color: Color, behind: Color) {
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(behind)
            .border(2.dp, Color.White.copy(alpha = 0.5f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(18.dp).clip(CircleShape).background(color))
    }
}

private fun titleOf(theme: HamsafarAppTheme): String = when (theme) {
    HamsafarAppTheme.NIGHT_TEAL -> "شب فیروزه‌ای"
    HamsafarAppTheme.SUNSET_PURPLE -> "غروب بنفش"
    HamsafarAppTheme.TEAL_BLUE -> "آبی فیروزه‌ای"
}

private fun subtitleOf(theme: HamsafarAppTheme): String = when (theme) {
    HamsafarAppTheme.NIGHT_TEAL -> "تیره • مناسب شب"
    HamsafarAppTheme.SUNSET_PURPLE -> "روشن • گرم"
    HamsafarAppTheme.TEAL_BLUE -> "روشن • پیش‌فرض"
}
