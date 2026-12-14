package app.hamsafar.android.core.designsystem

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Golden palette
private val GoldGrad1  = Color(0xFFFFF1A8)
private val GoldGrad2  = Color(0xFFF2C94C)
private val GoldGrad3  = Color(0xFFC99A1D)
private val GoldGrad4  = Color(0xFF9A7209)
private val StarCenter = Color(0xFFD4A017)
private val StarMid    = Color(0xFFFFE45E)

/**
 * Animated Hamsafar logo:
 * - Hexagonal outline with golden gradient
 * - Inner ring + 6 vertex dots
 * - Four-pointed glowing star in centre
 * - Breathing star scale (4s)
 * - Light dot orbiting the ring (9s)
 * - Gentle float (whole logo, 3.5s)
 */
@Composable
fun HamsafarLogo(
    size: Dp = 116.dp,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "logo")

    // Star breathing
    val starScale by transition.animateFloat(
        initialValue = 1.0f, targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            tween(4000, easing = FastOutSlowInEasing), RepeatMode.Reverse
        ),
        label = "starBreathe"
    )

    // Orbiting dot (0..2π in 9s)
    val dotAngle by transition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(
            tween(9000, easing = LinearEasing), RepeatMode.Restart
        ),
        label = "dotOrbit"
    )

    // Float offset (-4..+4 dp, 3.5s)
    val floatOffset by transition.animateFloat(
        initialValue = -4f, targetValue = 4f,
        animationSpec = infiniteRepeatable(
            tween(3500, easing = FastOutSlowInEasing), RepeatMode.Reverse
        ),
        label = "float"
    )

    Box(
        modifier = modifier
            .size(size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .size(size),
        ) {
            val cx = this.size.width / 2
            val cy = this.size.height / 2 + floatOffset.dp.toPx()
            val r  = this.size.width * 0.44f   // hex radius

            drawHamsafarHex(cx, cy, r, dotAngle, starScale)
        }
    }
}

/** Small avatar version (26-36 dp, circular). */
@Composable
fun HamsafarAvatarSmall(size: Dp = 32.dp, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "avatarLogo")
    val starScale by transition.animateFloat(
        initialValue = 1f, targetValue = 1.07f,
        animationSpec = infiniteRepeatable(tween(4000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "s"
    )
    Canvas(modifier = modifier.size(size)) {
        val cx = this.size.width / 2
        val cy = this.size.height / 2
        val r  = this.size.width * 0.38f
        drawHamsafarHex(cx, cy, r, 0f, starScale)
    }
}

// ─── DrawScope helper ─────────────────────────────────────────────────────────

private fun DrawScope.drawHamsafarHex(
    cx: Float, cy: Float, r: Float,
    dotAngle: Float, starScale: Float,
) {
    val goldBrush = Brush.sweepGradient(
        listOf(GoldGrad1, GoldGrad2, GoldGrad3, GoldGrad4, GoldGrad2, GoldGrad1),
        center = Offset(cx, cy),
    )

    // 1) Hexagonal outline
    val hexPath = Path()
    for (i in 0..5) {
        val a   = (i * 60 - 30) * PI.toFloat() / 180f
        val px  = cx + r * cos(a)
        val py  = cy + r * sin(a)
        if (i == 0) hexPath.moveTo(px, py) else hexPath.lineTo(px, py)
    }
    hexPath.close()
    drawPath(hexPath, brush = goldBrush, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))

    // 2) Inner ring
    drawCircle(
        brush  = goldBrush,
        center = Offset(cx, cy),
        radius = r * 0.78f,
        style  = Stroke(width = 1.dp.toPx()),
    )

    // 3) Six vertex dots
    for (i in 0..5) {
        val a   = (i * 60 - 30) * PI.toFloat() / 180f
        val px  = cx + r * cos(a)
        val py  = cy + r * sin(a)
        drawCircle(color = GoldGrad2, radius = 3.5.dp.toPx(), center = Offset(px, py))
    }

    // 4) Orbiting light dot on inner ring
    val da = dotAngle * PI.toFloat() / 180f
    val dx = cx + r * 0.78f * cos(da)
    val dy = cy + r * 0.78f * sin(da)
    drawCircle(
        brush  = Brush.radialGradient(listOf(Color.White, GoldGrad1, Color.Transparent), center = Offset(dx, dy), radius = 5.dp.toPx()),
        center = Offset(dx, dy),
        radius = 4.dp.toPx(),
    )

    // 5) Four-pointed star in centre (breathing)
    val sr  = r * 0.32f * starScale
    drawFourStar(cx, cy, sr)
}

private fun DrawScope.drawFourStar(cx: Float, cy: Float, r: Float) {
    val r2  = r * 0.35f
    val starPath = Path()
    for (i in 0..3) {
        val a1 = i * 90f * PI.toFloat() / 180f
        val a2 = (i * 90f + 45f) * PI.toFloat() / 180f
        val px1 = cx + r  * cos(a1)
        val py1 = cy + r  * sin(a1)
        val px2 = cx + r2 * cos(a2)
        val py2 = cy + r2 * sin(a2)
        if (i == 0) starPath.moveTo(px1, py1) else starPath.lineTo(px1, py1)
        starPath.lineTo(px2, py2)
    }
    starPath.close()

    val starBrush = Brush.radialGradient(
        colors = listOf(Color.White, StarMid, StarCenter),
        center = Offset(cx, cy),
        radius = r,
    )
    drawPath(starPath, brush = starBrush)

    // Centre glow
    drawCircle(
        brush  = Brush.radialGradient(listOf(Color.White.copy(0.9f), Color.Transparent), center = Offset(cx, cy), radius = r * 0.3f),
        center = Offset(cx, cy),
        radius = r * 0.3f,
    )
}
