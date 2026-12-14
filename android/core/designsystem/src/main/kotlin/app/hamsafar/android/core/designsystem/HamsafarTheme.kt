package app.hamsafar.android.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color

// ─── Material3 color-scheme builder ──────────────────────────────────────────

private fun AppColors.toMaterial3Scheme() = if (isDark) {
    darkColorScheme(
        primary              = accent1,
        onPrimary            = buttonText,
        primaryContainer     = accent1.copy(alpha = 0.18f),
        onPrimaryContainer   = highlight1,
        secondary            = accent2,
        onSecondary          = Color.White,
        secondaryContainer   = accent2.copy(alpha = 0.18f),
        onSecondaryContainer = highlight2,
        tertiary             = gold,
        onTertiary           = Color(0xFF1A0A00),
        tertiaryContainer    = gold.copy(alpha = 0.18f),
        onTertiaryContainer  = gold,
        error                = Color(0xFFFB7185),
        onError              = Color.White,
        errorContainer       = Color(0xFF93000A),
        onErrorContainer     = Color(0xFFFFDAD6),
        background           = bg,
        onBackground         = ink,
        surface              = card,
        onSurface            = ink,
        surfaceVariant       = line.copy(alpha = 0.4f),
        onSurfaceVariant     = muted,
        outline              = line.copy(alpha = 0.6f),
        outlineVariant       = line.copy(alpha = 0.3f),
        scrim                = Color.Black,
        inverseSurface       = ink,
        inverseOnSurface     = bg,
        inversePrimary       = accent1,
    )
} else {
    lightColorScheme(
        primary              = accent1,
        onPrimary            = Color.White,
        primaryContainer     = accent1.copy(alpha = 0.12f),
        onPrimaryContainer   = accent1,
        secondary            = accent2,
        onSecondary          = Color.White,
        secondaryContainer   = accent2.copy(alpha = 0.12f),
        onSecondaryContainer = accent2,
        tertiary             = gold,
        onTertiary           = Color.White,
        tertiaryContainer    = gold.copy(alpha = 0.12f),
        onTertiaryContainer  = Color(0xFF4A3200),
        error                = Color(0xFFBE123C),
        onError              = Color.White,
        errorContainer       = Color(0xFFFFDAD6),
        onErrorContainer     = Color(0xFF93000A),
        background           = bg,
        onBackground         = ink,
        surface              = card,
        onSurface            = ink,
        surfaceVariant       = line.copy(alpha = 0.5f),
        onSurfaceVariant     = muted,
        outline              = line.copy(alpha = 0.8f),
        outlineVariant       = line.copy(alpha = 0.4f),
        scrim                = Color.Black,
        inverseSurface       = ink,
        inverseOnSurface     = bg,
        inversePrimary       = accent1.copy(alpha = 0.6f),
    )
}

// ─── Typography (Vazirmatn / system fallback) ─────────────────────────────────

val HamsafarTypography = androidx.compose.material3.Typography(
    displayLarge  = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,    fontSize = 57.sp, lineHeight = 64.sp,  letterSpacing = (-0.25).sp),
    displayMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,    fontSize = 45.sp, lineHeight = 52.sp),
    displaySmall  = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,    fontSize = 36.sp, lineHeight = 44.sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,    fontSize = 32.sp, lineHeight = 40.sp),
    headlineMedium= TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,fontSize = 28.sp, lineHeight = 36.sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,fontSize = 24.sp, lineHeight = 32.sp),
    titleLarge    = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium   = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,  fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.15.sp),
    titleSmall    = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,  fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.10.sp),
    bodyLarge     = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,  fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.50.sp),
    bodyMedium    = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,  fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.25.sp),
    bodySmall     = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,  fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.40.sp),
    labelLarge    = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,  fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.10.sp),
    labelMedium   = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,  fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.50.sp),
    labelSmall    = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,  fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.50.sp),
)

// ─── Theme entry point ────────────────────────────────────────────────────────

/**
 * Root composable. Wraps in RTL + Material3 + AppColors local.
 * Pass [themeManager] from the activity so Settings can switch themes live.
 */
@Composable
fun HamsafarTheme(
    themeManager: HamsafarThemeManager? = null,
    content: @Composable () -> Unit,
) {
    val colors = themeManager?.colors ?: HamsafarColorPresets.NightTeal
    val colorScheme = colors.toMaterial3Scheme()

    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalAppColors provides colors,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography  = HamsafarTypography,
            content     = content,
        )
    }
}

// Convenience accessor
@Composable
fun appColors(): AppColors = LocalAppColors.current
