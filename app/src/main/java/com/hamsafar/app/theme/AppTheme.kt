package com.hamsafar.app.theme

import android.animation.ValueAnimator
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

enum class ThemeMode(val id: String, val title: String, val isDark: Boolean) {
    NIGHT("night", "شب فیروزه‌ای", true),
    OCEAN("ocean", "آبی فیروزه‌ای", false),
    SUNSET("sunset", "غروب بنفش", false),
    NIGHT_GOLD("night_gold", "طلای شبانه", true),
    MIDNIGHT_NAVY("midnight_navy", "سرمه‌ای نیمه‌شب", true),
    EMERALD("emerald", "سبز زمردی", true),
    ROSE_GOLD("rose_gold", "رزگلد شرابی", true),
    GRAPHITE("graphite", "گرافیت پلاتینی", true);

    companion object {
        fun fromId(id: String): ThemeMode = entries.firstOrNull { it.id == id } ?: NIGHT
    }
}

data class AppColors(
    val bg: Color,
    val ink: Color,
    val muted: Color,
    val card: Color,
    val line: Color,
    val accent1: Color,
    val accent2: Color,
    val highlight1: Color,
    val highlight2: Color,
    val chip: Color,
    val chipText: Color,
    val buttonText: Color,
    val glow1: Color,
    val glow2: Color,
    val glow3: Color,
    val gold: Color = Color(0xFFF2C94C),
    val danger: Color = Color(0xFFEF6A75)
)

private val Night = AppColors(
    bg = Color(0xFF0A1214), ink = Color(0xFFE8F1F0), muted = Color(0xFF9FB3B0),
    card = Color(0xC91B292D), line = Color(0x40D8FFFF),
    accent1 = Color(0xFF2DD4BF), accent2 = Color(0xFF8B7CF6),
    highlight1 = Color(0xFF5EEAD4), highlight2 = Color(0xFFA78BFA),
    chip = Color(0xFF1B3536), chipText = Color(0xFF9CF3E7),
    buttonText = Color(0xFF06201C), glow1 = Color(0xFF2DD4BF),
    glow2 = Color(0xFF8B7CF6), glow3 = Color(0xFF135B67)
)

private val Ocean = AppColors(
    bg = Color(0xFFEEF4FB), ink = Color(0xFF10283E), muted = Color(0xFF64788D),
    card = Color(0xEFFFFFFF), line = Color(0xAFFFFFFF),
    accent1 = Color(0xFF0A6FC2), accent2 = Color(0xFF0B7A6F),
    highlight1 = Color(0xFF38BDF8), highlight2 = Color(0xFF2DD4BF),
    chip = Color(0xFFE2F1FB), chipText = Color(0xFF145783),
    buttonText = Color.White, glow1 = Color(0xFF70C9F5),
    glow2 = Color(0xFF65D7C6), glow3 = Color(0xFF9AABF4)
)

private val Sunset = AppColors(
    bg = Color(0xFFF6F1FB), ink = Color(0xFF302044), muted = Color(0xFF7D6C8E),
    card = Color(0xEFFFFFFF), line = Color(0xAFFFFFFF),
    accent1 = Color(0xFF6D28D9), accent2 = Color(0xFFBE185D),
    highlight1 = Color(0xFFC084FC), highlight2 = Color(0xFFFB7185),
    chip = Color(0xFFF0E5FB), chipText = Color(0xFF7135A7),
    buttonText = Color.White, glow1 = Color(0xFFD8B4FE),
    glow2 = Color(0xFFFDA4AF), glow3 = Color(0xFFA5B4FC)
)

private val NightGold = AppColors(
    bg = Color(0xFF0E0C07), ink = Color(0xFFFFF6D6), muted = Color(0xFFC7B98E),
    card = Color(0xCC2B2415), line = Color(0x55F2C94C),
    accent1 = Color(0xFFC99A1D), accent2 = Color(0xFFF7E08A),
    highlight1 = Color(0xFFFFE58A), highlight2 = Color(0xFFFFF1B0),
    chip = Color(0xFF30250D), chipText = Color(0xFFF2D98A),
    buttonText = Color(0xFF1F1704), glow1 = Color(0xFFC99A1D),
    glow2 = Color(0xFFF2C94C), glow3 = Color(0xFF8A6A12)
)

private val MidnightNavy = AppColors(
    bg = Color(0xFF0A1330), ink = Color(0xFFE8EEFF), muted = Color(0xFFA8B7DD),
    card = Color(0xCC17264C), line = Color(0x557FA7FF),
    accent1 = Color(0xFF3B5BDB), accent2 = Color(0xFF9DBBFF),
    highlight1 = Color(0xFFB7CEFF), highlight2 = Color(0xFFDDE8FF),
    chip = Color(0xFF1B2C5A), chipText = Color(0xFFC6D8FF),
    buttonText = Color(0xFF06102E), glow1 = Color(0xFF3B5BDB),
    glow2 = Color(0xFF8FB4FF), glow3 = Color(0xFF2F4BB8)
)

private val Emerald = AppColors(
    bg = Color(0xFF04201A), ink = Color(0xFFE6FFF3), muted = Color(0xFFA4D6C2),
    card = Color(0xCC0C332A), line = Color(0x553FD6A0),
    accent1 = Color(0xFF0F9E86), accent2 = Color(0xFF8EF0C8),
    highlight1 = Color(0xFF3FD6A0), highlight2 = Color(0xFFD9FFEE),
    chip = Color(0xFF104338), chipText = Color(0xFFB4F7DA),
    buttonText = Color(0xFF03231C), glow1 = Color(0xFF0F766E),
    glow2 = Color(0xFF3FD6A0), glow3 = Color(0xFF0B5F57)
)

private val RoseGold = AppColors(
    bg = Color(0xFF2A0F1A), ink = Color(0xFFFFE9E0), muted = Color(0xFFD9AEB0),
    card = Color(0xCC4A1D2D), line = Color(0x55F0B8A4),
    accent1 = Color(0xFFC45B73), accent2 = Color(0xFFF6C9B8),
    highlight1 = Color(0xFFF0B8A4), highlight2 = Color(0xFFFFE9E0),
    chip = Color(0xFF542437), chipText = Color(0xFFFFD8CB),
    buttonText = Color(0xFF2A0F1A), glow1 = Color(0xFF9B3A55),
    glow2 = Color(0xFFF0B8A4), glow3 = Color(0xFF8E2F4B)
)

private val Graphite = AppColors(
    bg = Color(0xFF121417), ink = Color(0xFFF5F7FA), muted = Color(0xFFB2BBC5),
    card = Color(0xCC272D35), line = Color(0x55C9D1D9),
    accent1 = Color(0xFF8A94A3), accent2 = Color(0xFFE5E9EF),
    highlight1 = Color(0xFFC9D1D9), highlight2 = Color(0xFFF5F7FA),
    chip = Color(0xFF343B45), chipText = Color(0xFFE0E5EB),
    buttonText = Color(0xFF111418), glow1 = Color(0xFF4B5563),
    glow2 = Color(0xFFC9D1D9), glow3 = Color(0xFF6B7684)
)

fun colorsForTheme(mode: ThemeMode): AppColors = when (mode) {
    ThemeMode.NIGHT -> Night
    ThemeMode.OCEAN -> Ocean
    ThemeMode.SUNSET -> Sunset
    ThemeMode.NIGHT_GOLD -> NightGold
    ThemeMode.MIDNIGHT_NAVY -> MidnightNavy
    ThemeMode.EMERALD -> Emerald
    ThemeMode.ROSE_GOLD -> RoseGold
    ThemeMode.GRAPHITE -> Graphite
}

/**
 * The project currently uses Android's Persian-capable sans-serif fallback.
 * Drop the official Vazirmatn TTF into res/font and replace this alias with Font(R.font.vazirmatn_regular).
 */
val HamsafarFontFamily: FontFamily = FontFamily.SansSerif

private fun Typography.withHamsafarFont(): Typography = copy(
    displayLarge = displayLarge.copy(fontFamily = HamsafarFontFamily),
    displayMedium = displayMedium.copy(fontFamily = HamsafarFontFamily),
    displaySmall = displaySmall.copy(fontFamily = HamsafarFontFamily),
    headlineLarge = headlineLarge.copy(fontFamily = HamsafarFontFamily),
    headlineMedium = headlineMedium.copy(fontFamily = HamsafarFontFamily),
    headlineSmall = headlineSmall.copy(fontFamily = HamsafarFontFamily),
    titleLarge = titleLarge.copy(fontFamily = HamsafarFontFamily),
    titleMedium = titleMedium.copy(fontFamily = HamsafarFontFamily),
    titleSmall = titleSmall.copy(fontFamily = HamsafarFontFamily),
    bodyLarge = bodyLarge.copy(fontFamily = HamsafarFontFamily),
    bodyMedium = bodyMedium.copy(fontFamily = HamsafarFontFamily),
    bodySmall = bodySmall.copy(fontFamily = HamsafarFontFamily),
    labelLarge = labelLarge.copy(fontFamily = HamsafarFontFamily),
    labelMedium = labelMedium.copy(fontFamily = HamsafarFontFamily),
    labelSmall = labelSmall.copy(fontFamily = HamsafarFontFamily)
)
val LocalAppColors = staticCompositionLocalOf { Night }

@Composable
fun HamsafarTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val target = colorsForTheme(mode)
    val transitionDuration = if (ValueAnimator.areAnimatorsEnabled()) 360 else 1
    val bg by animateColorAsState(target.bg, tween(transitionDuration), label = "theme-bg")
    val ink by animateColorAsState(target.ink, tween(transitionDuration), label = "theme-ink")
    val muted by animateColorAsState(target.muted, tween(transitionDuration), label = "theme-muted")
    val card by animateColorAsState(target.card, tween(transitionDuration), label = "theme-card")
    val line by animateColorAsState(target.line, tween(transitionDuration), label = "theme-line")
    val accent1 by animateColorAsState(target.accent1, tween(transitionDuration), label = "theme-accent-1")
    val accent2 by animateColorAsState(target.accent2, tween(transitionDuration), label = "theme-accent-2")
    val highlight1 by animateColorAsState(target.highlight1, tween(transitionDuration), label = "theme-highlight-1")
    val highlight2 by animateColorAsState(target.highlight2, tween(transitionDuration), label = "theme-highlight-2")
    val chip by animateColorAsState(target.chip, tween(transitionDuration), label = "theme-chip")
    val chipText by animateColorAsState(target.chipText, tween(transitionDuration), label = "theme-chip-text")
    val buttonText by animateColorAsState(target.buttonText, tween(transitionDuration), label = "theme-button-text")
    val glow1 by animateColorAsState(target.glow1, tween(transitionDuration), label = "theme-glow-1")
    val glow2 by animateColorAsState(target.glow2, tween(transitionDuration), label = "theme-glow-2")
    val glow3 by animateColorAsState(target.glow3, tween(transitionDuration), label = "theme-glow-3")
    val gold by animateColorAsState(target.gold, tween(transitionDuration), label = "theme-gold")
    val danger by animateColorAsState(target.danger, tween(transitionDuration), label = "theme-danger")
    val colors = target.copy(
        bg = bg, ink = ink, muted = muted, card = card, line = line,
        accent1 = accent1, accent2 = accent2, highlight1 = highlight1,
        highlight2 = highlight2, chip = chip, chipText = chipText,
        buttonText = buttonText, glow1 = glow1, glow2 = glow2, glow3 = glow3,
        gold = gold, danger = danger
    )
    val scheme = if (mode.isDark) {
        darkColorScheme(
            primary = accent1, secondary = accent2, tertiary = gold,
            background = bg, surface = card, error = danger,
            onPrimary = buttonText, onBackground = ink, onSurface = ink
        )
    } else {
        lightColorScheme(
            primary = accent1, secondary = accent2, tertiary = gold,
            background = bg, surface = card, error = danger,
            onPrimary = buttonText, onBackground = ink, onSurface = ink
        )
    }
    CompositionLocalProvider(LocalAppColors provides colors) {
        MaterialTheme(
            colorScheme = scheme,
            typography = Typography().withHamsafarFont(),
            content = content
        )
    }
}
