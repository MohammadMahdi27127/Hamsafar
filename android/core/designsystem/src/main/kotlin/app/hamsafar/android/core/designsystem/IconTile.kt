package app.hamsafar.android.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Colourful icon tile (Section 2.2 / IconTile).
 * Gradient background (145°, accent to darker shade) + inner highlight + shadow.
 * Sizes: 36, 38, 44, 50 dp.
 */
@Composable
fun IconTile(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    cornerRadius: Dp = 14.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val dark = color.darken(0.35f)

    Box(
        modifier = modifier
            .size(size)
            .drawBehind {
                // Soft shadow glow
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(color.copy(alpha = 0.35f), Color.Transparent),
                        center = Offset(this.size.width / 2, this.size.height * 0.65f),
                        radius = this.size.width * 0.7f,
                    ),
                    center = Offset(this.size.width / 2, this.size.height * 0.65f),
                    radius = this.size.width * 0.7f,
                )
            }
            .clip(RoundedCornerShape(cornerRadius))
            .background(
                Brush.linearGradient(
                    colors = listOf(color, dark),
                    start  = Offset(0f, 0f),
                    end    = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
                )
            )
            .drawBehind {
                // Inner highlight at top
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.28f),
                            Color.White.copy(alpha = 0.16f),
                            Color.Transparent,
                        )
                    ),
                    topLeft = Offset(0f, 0f),
                    size    = androidx.compose.ui.geometry.Size(this.size.width, 2.dp.value),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** Darken a Color by [amount] (0..1). */
fun Color.darken(amount: Float): Color = Color(
    red   = (red   * (1f - amount)).coerceAtLeast(0f),
    green = (green * (1f - amount)).coerceAtLeast(0f),
    blue  = (blue  * (1f - amount)).coerceAtLeast(0f),
    alpha = alpha,
)
