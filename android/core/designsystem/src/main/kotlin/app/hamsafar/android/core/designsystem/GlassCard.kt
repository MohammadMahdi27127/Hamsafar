package app.hamsafar.android.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Glass-morphism card (Section 2.2 / GlassCard).
 * - Semi-transparent surface
 * - 1dp bright inner border
 * - Soft radial shadow glow behind
 * - Optional colored corner halo
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    glowColor: Color = Color.Transparent,
    borderAlpha: Float = 0.18f,
    surfaceColorOverride: Color? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = LocalAppColors.current

    val surfaceColor = if (colors.isDark)
        Color.White.copy(alpha = 0.06f)
    else
        Color.White.copy(alpha = 0.85f)

    val borderColor = if (colors.isDark)
        Color.White.copy(alpha = borderAlpha)
    else
        colors.line

    val shadowColor = if (colors.isDark)
        Color.Black.copy(alpha = 0.4f)
    else
        Color.Black.copy(alpha = 0.08f)

    val hasGlow = glowColor != Color.Transparent

    Surface(
        modifier = modifier
            .drawBehind {
                // Drop shadow
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(shadowColor, Color.Transparent),
                        center = Offset(size.width / 2, size.height * 0.6f),
                        radius = size.width * 0.7f,
                    ),
                    center = Offset(size.width / 2, size.height * 0.6f),
                    radius = size.width * 0.7f,
                )
                // Corner glow halo
                if (hasGlow) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(glowColor.copy(alpha = 0.18f), Color.Transparent),
                            center = Offset(size.width, 0f),
                            radius = size.width * 0.5f,
                        ),
                        center = Offset(size.width, 0f),
                        radius = size.width * 0.5f,
                    )
                }
            },
        shape        = RoundedCornerShape(cornerRadius),
        color        = surfaceColorOverride ?: surfaceColor,
        border       = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp,
    ) {
        Box(
            modifier = Modifier
                .drawBehind {
                    // Top inner highlight line
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = if (colors.isDark) 0.14f else 0.6f),
                                Color.White.copy(alpha = if (colors.isDark) 0.08f else 0.4f),
                                Color.Transparent,
                            ),
                        ),
                        topLeft = Offset(cornerRadius.value, 0f),
                        size    = androidx.compose.ui.geometry.Size(size.width - cornerRadius.value * 2, 1.dp.value),
                    )
                }
        ) {
            content()
        }
    }
}
