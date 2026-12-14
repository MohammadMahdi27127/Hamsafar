package app.hamsafar.android.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

// ─── Color token model ───────────────────────────────────────────────────────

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
    val gold: Color,
    val isDark: Boolean,
    val themeName: HamsafarAppTheme,
)

// ─── Theme enum ──────────────────────────────────────────────────────────────

enum class HamsafarAppTheme(val displayName: String, val description: String) {
    NIGHT_TEAL("شب فیروزه‌ای", "تیره، پیش‌فرض"),
    SUNSET_PURPLE("غروب بنفش", "روشن گرم"),
    TEAL_BLUE("آبی فیروزه‌ای", "روشن"),
}

// ─── Preset palettes ─────────────────────────────────────────────────────────

object HamsafarColorPresets {

    val NightTeal = AppColors(
        bg         = Color(0xFF0A1214),
        ink        = Color(0xFFE8F1F0),
        muted      = Color(0xFF9FB3B0),
        card       = Color(0xFF0F1E22),
        line       = Color(0x1AFFFFFF),
        accent1    = Color(0xFF2DD4BF),
        accent2    = Color(0xFF8B7CF6),
        highlight1 = Color(0xFF5EEAD4),
        highlight2 = Color(0xFFC4B5FD),
        chip       = Color(0x14FFFFFF),
        chipText   = Color(0xFF9FB3B0),
        buttonText = Color(0xFF06201C),
        glow1      = Color(0x1F2DD4BF),
        glow2      = Color(0x1F8B7CF6),
        glow3      = Color(0x14F2C94C),
        gold       = Color(0xFFF2C94C),
        isDark     = true,
        themeName  = HamsafarAppTheme.NIGHT_TEAL,
    )

    val SunsetPurple = AppColors(
        bg         = Color(0xFFF6F1FB),
        ink        = Color(0xFF2A1650),
        muted      = Color(0xFF6A5A86),
        card       = Color(0xFFFFFFFF),
        line       = Color(0x1A6D28D9),
        accent1    = Color(0xFF6D28D9),
        accent2    = Color(0xFFBE185D),
        highlight1 = Color(0xFFC084FC),
        highlight2 = Color(0xFFFB7185),
        chip       = Color(0xFFF0E6FC),
        chipText   = Color(0xFF6D28D9),
        buttonText = Color(0xFFFFFFFF),
        glow1      = Color(0x1F6D28D9),
        glow2      = Color(0x1FBE185D),
        glow3      = Color(0x14C084FC),
        gold       = Color(0xFFE5B93C),
        isDark     = false,
        themeName  = HamsafarAppTheme.SUNSET_PURPLE,
    )

    val TealBlue = AppColors(
        bg         = Color(0xFFEEF4FB),
        ink        = Color(0xFF0F2740),
        muted      = Color(0xFF566B82),
        card       = Color(0xFFFFFFFF),
        line       = Color(0x1A0A6FC2),
        accent1    = Color(0xFF0A6FC2),
        accent2    = Color(0xFF0B7A6F),
        highlight1 = Color(0xFF38BDF8),
        highlight2 = Color(0xFF2DD4BF),
        chip       = Color(0xFFE0EDF8),
        chipText   = Color(0xFF0A6FC2),
        buttonText = Color(0xFFFFFFFF),
        glow1      = Color(0x1F0A6FC2),
        glow2      = Color(0x1F0B7A6F),
        glow3      = Color(0x1438BDF8),
        gold       = Color(0xFFE5B93C),
        isDark     = false,
        themeName  = HamsafarAppTheme.TEAL_BLUE,
    )

    fun forTheme(theme: HamsafarAppTheme): AppColors = when (theme) {
        HamsafarAppTheme.NIGHT_TEAL    -> NightTeal
        HamsafarAppTheme.SUNSET_PURPLE -> SunsetPurple
        HamsafarAppTheme.TEAL_BLUE     -> TealBlue
    }
}

// ─── Shared accent colors (independent of theme) ─────────────────────────────

object AccentColors {
    val teal       = Color(0xFF2DD4BF)
    val tealLight  = Color(0xFF5EEAD4)
    val purple     = Color(0xFF8B7CF6)
    val purpleLight = Color(0xFFC4B5FD)
    val gold       = Color(0xFFF2C94C)
    val blue       = Color(0xFF60A5FA)
    val pink       = Color(0xFFF472B6)
    val orange     = Color(0xFFFB923C)
    val lavender   = Color(0xFFC4B5FD)
    val green      = Color(0xFF10B981)
}

// Message type accent colors
object MessageAccentColors {
    val urgent     = Color(0xFFFB923C)   // نارنجی
    val commitment = Color(0xFF2DD4BF)   // فیروزه‌ای
    val request    = Color(0xFF60A5FA)   // آبی
    val decision   = Color(0xFF8B7CF6)   // بنفش
}

// ─── CompositionLocal ─────────────────────────────────────────────────────────

val LocalAppColors = compositionLocalOf<AppColors> { HamsafarColorPresets.NightTeal }

// ─── Theme manager ────────────────────────────────────────────────────────────

/**
 * Holds the current theme selection; persisted by the caller (MainActivity)
 * via the [onPersist] callback.
 */
class HamsafarThemeManager(
    initial: HamsafarAppTheme = HamsafarAppTheme.NIGHT_TEAL,
    private val onPersist: (HamsafarAppTheme) -> Unit = {},
) {
    var current by mutableStateOf(initial)
        private set

    fun setTheme(theme: HamsafarAppTheme) {
        current = theme
        onPersist(theme)
    }

    val colors: AppColors get() = HamsafarColorPresets.forTheme(current)
}
