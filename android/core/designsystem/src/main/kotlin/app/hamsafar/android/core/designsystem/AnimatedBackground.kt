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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * Full-screen animated gradient background (Section 2.2).
 * Three radial glow gradients + two slowly drifting color blobs.
 * All animation with graphicsLayer — no recomposition per frame.
 */
@Composable
fun AnimatedBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = LocalAppColors.current
    val transition = rememberInfiniteTransition(label = "bg")

    // Blob 1 position (9s cycle)
    val blob1X by transition.animateFloat(
        initialValue = 0.0f, targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Reverse),
        label = "blob1x"
    )
    val blob1Y by transition.animateFloat(
        initialValue = 1.0f, targetValue = 0.0f,
        animationSpec = infiniteRepeatable(tween(9000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "blob1y"
    )
    // Blob 2 position (10s, different phase)
    val blob2X by transition.animateFloat(
        initialValue = 1.0f, targetValue = 0.2f,
        animationSpec = infiniteRepeatable(tween(10000, easing = LinearEasing), RepeatMode.Reverse),
        label = "blob2x"
    )
    val blob2Y by transition.animateFloat(
        initialValue = 0.2f, targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(10000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "blob2y"
    )

    val bg       = colors.bg
    val glow1    = colors.glow1
    val glow2    = colors.glow2
    val glow3    = colors.glow3

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                // Base background
                drawRect(bg)

                // Static glow 1 (top-right)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glow1, Color.Transparent),
                        center = Offset(size.width * 0.85f, size.height * 0.12f),
                        radius = size.width * 0.55f
                    ),
                    center = Offset(size.width * 0.85f, size.height * 0.12f),
                    radius = size.width * 0.55f
                )

                // Static glow 2 (bottom-left)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glow2, Color.Transparent),
                        center = Offset(size.width * 0.15f, size.height * 0.88f),
                        radius = size.width * 0.5f
                    ),
                    center = Offset(size.width * 0.15f, size.height * 0.88f),
                    radius = size.width * 0.5f
                )

                // Static glow 3 (side)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glow3, Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.5f),
                        radius = size.width * 0.65f
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.5f),
                    radius = size.width * 0.65f
                )

                // Animated blob 1
                val b1cx = size.width * blob1X
                val b1cy = size.height * blob1Y
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(glow1.copy(alpha = 0.18f), Color.Transparent),
                        center = Offset(b1cx, b1cy),
                        radius = size.width * 0.38f
                    ),
                    topLeft = Offset(b1cx - size.width * 0.38f, b1cy - size.width * 0.28f),
                    size = Size(size.width * 0.76f, size.width * 0.56f)
                )

                // Animated blob 2
                val b2cx = size.width * blob2X
                val b2cy = size.height * blob2Y
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(glow2.copy(alpha = 0.14f), Color.Transparent),
                        center = Offset(b2cx, b2cy),
                        radius = size.width * 0.35f
                    ),
                    topLeft = Offset(b2cx - size.width * 0.35f, b2cy - size.width * 0.26f),
                    size = Size(size.width * 0.70f, size.width * 0.52f)
                )
            },
        content = content,
    )
}
