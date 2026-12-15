package app.hamsafar.android.core.designsystem

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * Full-width gradient CTA button (Section 2.2 / GradientButton).
 * Gradient: #2DD4BF → #6AA7E8 → #8B7CF6 (teal→blue→purple), or theme-based for light themes.
 * Has a "light shimmer" that sweeps across every 3.4 s.
 */
@Composable
fun GradientButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 56.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = LocalAppColors.current

    // Gradient colours per theme
    val gradStart   = if (colors.isDark) Color(0xFF2DD4BF) else colors.accent1
    val gradMid     = if (colors.isDark) Color(0xFF6AA7E8) else colors.highlight1
    val gradEnd     = if (colors.isDark) Color(0xFF8B7CF6) else colors.accent2

    // Shimmer sweep (3.4s cycle)
    val transition  = rememberInfiniteTransition(label = "gradBtn")
    val shimmerX by transition.animateFloat(
        initialValue = -0.5f,
        targetValue  =  1.5f,
        animationSpec = infiniteRepeatable(
            tween(3400, easing = FastOutSlowInEasing),
            RepeatMode.Restart,
        ),
        label = "shimmer",
    )

    androidx.compose.material3.Surface(
        onClick       = onClick,
        enabled       = enabled,
        shape         = RoundedCornerShape(50),
        color         = Color.Transparent,
        modifier      = modifier
            .fillMaxWidth()
            .height(height)
            .drawBehind {
                val grad = Brush.linearGradient(
                    colors = listOf(gradStart, gradMid, gradEnd),
                    start  = Offset(0f, 0f),
                    end    = Offset(size.width, 0f),
                )
                drawRoundRect(
                    brush         = grad,
                    cornerRadius  = androidx.compose.ui.geometry.CornerRadius(size.height / 2),
                    alpha         = if (enabled) 1f else 0.5f,
                )

                // Inner highlight top
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = 0.18f), Color.Transparent),
                        startY = 0f,
                        endY   = size.height * 0.5f,
                    ),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2),
                )

                // Inner shadow bottom
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.18f)),
                        startY = size.height * 0.5f,
                        endY   = size.height,
                    ),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2),
                )

                // Shimmer sweep
                val sx = size.width * shimmerX
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.30f),
                            Color.White.copy(alpha = 0.18f),
                            Color.Transparent,
                        ),
                        start = Offset(sx - size.width * 0.15f, 0f),
                        end   = Offset(sx + size.width * 0.15f, size.height),
                    ),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2),
                )
            }
    ) {
        Box(
            modifier          = Modifier.fillMaxWidth().height(height),
            contentAlignment  = Alignment.Center,
        ) {
            content()
        }
    }
}
