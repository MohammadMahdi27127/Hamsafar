package app.hamsafar.android.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Hamsafar application color scheme - Unified Dark Theme
 *
 * Based on the HTML prototype design tokens:
 * - Background: #1A1A2E (deep navy)
 * - Surface: #16213E (dark blue)
 * - Primary: #E94560 (coral red accent)
 * - Secondary: #0F3460 (midnight blue)
 * - OnBackground: #E8E8E8 (off-white)
 * - OnSurface: #E8E8E8 (off-white)
 * - OnPrimary: #FFFFFF (white)
 */
private val DarkHamsafarColorScheme = darkColorScheme(
    primary = Color(0xFFE94560),           // Coral red - primary accent
    onPrimary = Color(0xFFFFFFFF),          // White
    primaryContainer = Color(0xFF6B1D2E),   // Dark red container
    onPrimaryContainer = Color(0xFFFFDADA), // Light pink

    secondary = Color(0xFF0F3460),          // Midnight blue
    onSecondary = Color(0xFFFFFFFF),        // White
    secondaryContainer = Color(0xFF1E5A9E), // Lighter blue container
    onSecondaryContainer = Color(0xFFD0E4FF), // Light blue

    tertiary = Color(0xFF4ECDC4),           // Teal accent
    onTertiary = Color(0xFF000000),         // Black
    tertiaryContainer = Color(0xFF006E6B),  // Dark teal
    onTertiaryContainer = Color(0xFFA5F5F0), // Light teal

    error = Color(0xFFFF6B6B),              // Soft red
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),

    background = Color(0xFF1A1A2E),         // Deep navy background
    onBackground = Color(0xFFE8E8E8),       // Off-white text

    surface = Color(0xFF16213E),            // Dark blue surface
    onSurface = Color(0xFFE8E8E8),          // Off-white text
    surfaceVariant = Color(0xFF1F2A4A),     // Slightly lighter surface
    onSurfaceVariant = Color(0xFFB0B8D0),   // Muted text

    outline = Color(0xFF4A5570),            // Subtle borders
    outlineVariant = Color(0xFF3A445E),     // Even subtler
    scrim = Color(0xFF000000),

    inverseSurface = Color(0xFFE8E8E8),
    inverseOnSurface = Color(0xFF1A1A2E),
    inversePrimary = Color(0xFFE94560)
)

/**
 * Light color scheme (fallback only - app uses dark theme)
 */
private val LightHamsafarColorScheme = lightColorScheme(
    primary = Color(0xFFE94560),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDADA),
    onPrimaryContainer = Color(0xFF6B1D2E),

    secondary = Color(0xFF0F3460),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD0E4FF),
    onSecondaryContainer = Color(0xFF0F3460),

    tertiary = Color(0xFF4ECDC4),
    onTertiary = Color(0xFF000000),
    tertiaryContainer = Color(0xFFA5F5F0),
    onTertiaryContainer = Color(0xFF006E6B),

    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF93000A),

    background = Color(0xFFF5F5F5),
    onBackground = Color(0xFF1A1A2E),

    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1A1A2E),
    surfaceVariant = Color(0xFFE0E0E0),
    onSurfaceVariant = Color(0xFF4A5570),

    outline = Color(0xFF7A7A7A),
    outlineVariant = Color(0xFFCACACA),
    scrim = Color(0xFF000000),

    inverseSurface = Color(0xFF1A1A2E),
    inverseOnSurface = Color(0xFFE8E8E8),
    inversePrimary = Color(0xFFFF6B6B)
)

/**
 * Entry point for Hamsafar theming.
 * Forces dark theme across the entire application per design requirements.
 */
@Composable
fun HamsafarTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DarkHamsafarColorScheme,
        typography = HamsafarTypography,
        content = content
    )
}

/**
 * Hamsafar typography using Vazirmatn for Persian text
 * and system font for Latin text.
 */
val HamsafarTypography = androidx.compose.material3.Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 57.sp,
        lineHeight = 64.sp,
        letterSpacing = -0.25.sp
    ),
    displayMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 45.sp,
        lineHeight = 52.sp
    ),
    displaySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 44.sp
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 40.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 36.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.25.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    )
)