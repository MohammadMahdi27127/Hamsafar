package app.hamsafar.android.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// Golden palette
private val GoldGrad1  = Color(0xFFFFF1A8)
private val GoldGrad2  = Color(0xFFF2C94C)
private val GoldGrad3  = Color(0xFFC99A1D)
private val GoldGrad4  = Color(0xFF9A7209)
private val StarCenter = Color(0xFFD4A017)
private val StarMid    = Color(0xFFFFE45E)
private val TrailYellow = Color(0xFFFFD23E)

/**
 * The cinematic intro plays exactly once per app process (when the
 * app is first opened). After it settles, the emblem stays perfectly
 * still — no breathing, orbiting dot or floating — and later
 * recompositions/remounts (navigation, theme changes) never replay it.
 */
private object LogoIntroGate {
    @Volatile var played: Boolean = false
}

@Composable
fun HamsafarLogo(
    size: Dp = 116.dp,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "logo")

    // Star breathing (idle, after ignition) — frozen once settled.
    val starBreath by transition.animateFloat(
        initialValue = 1.0f, targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            tween(4000, easing = FastOutSlowInEasing), RepeatMode.Reverse
        ),
        label = "starBreathe"
    )

    // Orbiting dot (0..360deg in 9s)
    val dotAngle by transition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(
            tween(9000, easing = LinearEasing), RepeatMode.Restart
        ),
        label = "dotOrbit"
    )

    // Gentle float, faded in only once the emblem has settled
    val floatOffset by transition.animateFloat(
        initialValue = -4f, targetValue = 4f,
        animationSpec = infiniteRepeatable(
            tween(3500, easing = FastOutSlowInEasing), RepeatMode.Reverse
        ),
        label = "float"
    )

    // 5-second cinematic timeline — once per process, then static.
    val intro = remember { Animatable(if (LogoIntroGate.played) 1f else 0f) }
    var settled by remember { mutableStateOf(LogoIntroGate.played) }
    LaunchedEffect(Unit) {
        if (!LogoIntroGate.played) {
            intro.animateTo(1f, tween(durationMillis = 5000, easing = LinearEasing))
            LogoIntroGate.played = true
        }
        settled = true
    }
    val p = intro.value
    val effectiveBreath = if (settled) 1f else starBreath
    val effectiveFloat = if (settled) 0f else floatOffset

    Box(
        modifier = modifier.size(width = size * 3.2f, height = size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier.size(width = size * 3.2f, height = size),
        ) {
            val homeCx = this.size.width / 2f
            val settledPhase = phase(p, 0.96f, 1f)
            val homeCy = this.size.height / 2f + effectiveFloat.dp.toPx() * settledPhase
            val r = minOf(this.size.width, this.size.height) * 0.44f
            val exitX = this.size.width / 2f + r * 1.3f

            // Comet legs
            val shootRaw = phase(p, 0.58f, 0.75f)
            val shootX = exitX * easeInCubic(shootRaw)
            val returnRaw = phase(p, 0.82f, 0.96f)
            val returnX = -exitX * (1f - easeOutCubic(returnRaw))
            val xOff = when {
                returnRaw > 0f -> returnX
                shootRaw > 0f -> shootX
                else -> 0f
            }

            // Settle pulse at the very end + slight shrink while flying
            val settlePulse = 1f + 0.045f * sin(PI.toFloat() * phase(p, 0.94f, 1f))
            val flyShrink = 1f - 0.06f * maxOf(shootRaw, returnRaw * (1f - returnRaw) * 4f).coerceAtMost(1f)
            val emblemScale = settlePulse * flyShrink
            val cx = homeCx + xOff
            val emblemR = r * emblemScale

            // Phase values shared by the emblem draws below
            val drawProgress = phase(p, 0.0f, 0.30f)
            val ringProgress = phase(p, 0.08f, 0.38f)
            val starIgnite = easeOutBack(phase(p, 0.40f, 0.54f))
            val starScale = starIgnite * effectiveBreath
            val nodeScale: (Int) -> Float = { i ->
                easeOutBack(phase(p, 0.10f + 0.04f * i, 0.18f + 0.04f * i))
            }

            // Motion-blur ghosts behind the comet head while shooting right
            if (shootRaw in 0.01f..0.99f) {
                val ghostAlpha = sin(PI.toFloat() * shootRaw)
                for ((fraction, alpha) in listOf(0.84f to 0.16f, 0.66f to 0.08f)) {
                    drawAnimatedEmblem(
                        cx = homeCx + shootX * fraction,
                        cy = homeCy,
                        r = emblemR,
                        drawProgress = drawProgress,
                        ringProgress = ringProgress,
                        nodeScale = nodeScale,
                        starScale = starScale,
                        dotAngle = dotAngle,
                        alpha = alpha * ghostAlpha,
                    )
                }
            }

            // Golden-yellow comet trail
            val trailAlpha = when {
                shootRaw in 0.01f..0.99f -> sin(PI.toFloat() * shootRaw)
                returnRaw in 0.01f..0.99f -> sin(PI.toFloat() * returnRaw)
                else -> 0f
            }
            if (trailAlpha > 0.01f) {
                val tailX = if (returnRaw > 0f) homeCx - exitX else homeCx
                drawCometTrail(tailX, cx, homeCy, emblemR, trailAlpha)
            }

            // Ignition flare burst (centre star igniting + engine firing)
            val flare = phase(p, 0.52f, 0.63f)
            if (flare in 0.01f..0.99f) {
                val flareAlpha = 1f - flare
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.95f * flareAlpha),
                            GoldGrad1.copy(alpha = 0.7f * flareAlpha),
                            Color.Transparent,
                        ),
                        center = Offset(cx, homeCy),
                        radius = emblemR * (0.5f + 2.1f * flare),
                    ),
                    center = Offset(cx, homeCy),
                    radius = emblemR * (0.5f + 2.1f * flare),
                )
                drawFourStar(cx, homeCy, emblemR * (1.1f + 1.7f * flare), alpha = 0.65f * flareAlpha)
            }

            // The emblem itself
            drawAnimatedEmblem(
                cx = cx,
                cy = homeCy,
                r = emblemR,
                drawProgress = drawProgress,
                ringProgress = ringProgress,
                nodeScale = nodeScale,
                starScale = starScale,
                dotAngle = dotAngle,
                alpha = 1f,
                showDot = !settled,
            )
        }
    }
}

/**
 * Fixed brand wordmark with a gentle golden shine sweeping across it.
 * The text itself never moves — only a bright band travels through the
 * gold gradient, then pauses off-edge before sweeping again.
 */
@Composable
fun HamsafarWordmark(
    text: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 13.sp,
) {
    var textWidthPx by remember { mutableFloatStateOf(1f) }
    val transition = rememberInfiniteTransition(label = "wordmarkShine")
    val sweep by transition.animateFloat(
        initialValue = 0f, targetValue = 1.4f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = 3000, easing = LinearEasing), RepeatMode.Restart
        ),
        label = "shineSweep"
    )
    val band = sweep - 0.2f
    val brush = Brush.linearGradient(
        0f to GoldGrad3,
        (band - 0.18f).coerceIn(0f, 1f) to GoldGrad2,
        band.coerceIn(0f, 1f) to Color.White,
        (band + 0.18f).coerceIn(0f, 1f) to GoldGrad2,
        1f to GoldGrad3,
        start = Offset(0f, 0f),
        end = Offset(textWidthPx, 0f),
    )
    androidx.compose.material3.Text(
        text = text,
        modifier = modifier,
        style = TextStyle(
            brush = brush,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = 3.sp,
            fontFamily = FontFamily.Default,
        ),
        onTextLayout = { textWidthPx = it.size.width.toFloat() },
    )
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

// ─── Timeline easing helpers ──────────────────────────────────────────────────

private fun phase(p: Float, start: Float, end: Float): Float =
    ((p - start) / (end - start)).coerceIn(0f, 1f)

private fun easeInCubic(t: Float): Float = t * t * t

private fun easeOutCubic(t: Float): Float = 1f - (1f - t) * (1f - t) * (1f - t)

private fun easeOutBack(t: Float): Float {
    if (t <= 0f) return 0f
    if (t >= 1f) return 1f
    val c1 = 1.70158f
    val c3 = c1 + 1f
    val u = t - 1f
    return 1f + c3 * u * u * u + c1 * u * u
}

// ─── DrawScope helpers ────────────────────────────────────────────────────────

private fun DrawScope.drawHamsafarHex(
    cx: Float, cy: Float, r: Float,
    dotAngle: Float, starScale: Float,
) {
    drawAnimatedEmblem(
        cx = cx, cy = cy, r = r,
        drawProgress = 1f,
        ringProgress = 1f,
        nodeScale = { 1f },
        starScale = starScale,
        dotAngle = dotAngle,
        alpha = 1f,
    )
}

private fun DrawScope.drawAnimatedEmblem(
    cx: Float, cy: Float, r: Float,
    drawProgress: Float,
    ringProgress: Float,
    nodeScale: (Int) -> Float,
    starScale: Float,
    dotAngle: Float,
    alpha: Float,
    showDot: Boolean = true,
) {
    if (alpha <= 0f) return
    val goldBrush = Brush.sweepGradient(
        listOf(GoldGrad1, GoldGrad2, GoldGrad3, GoldGrad4, GoldGrad2, GoldGrad1)
            .map { it.copy(alpha = it.alpha * alpha) },
        center = Offset(cx, cy),
    )

    // Vertices (starting upper-right, clockwise)
    val vertices = List(6) { i ->
        val a = (i * 60 - 30) * PI.toFloat() / 180f
        Offset(cx + r * cos(a), cy + r * sin(a))
    }

    // 1) Hexagonal outline — drawn edge by edge
    val strokeWidth = 2.dp.toPx()
    val total = drawProgress * 6f
    for (i in 0..5) {
        val local = (total - i).coerceIn(0f, 1f)
        if (local <= 0f) break
        val from = vertices[i]
        val to = vertices[(i + 1) % 6]
        val end = Offset(from.x + (to.x - from.x) * local, from.y + (to.y - from.y) * local)
        drawLine(goldBrush, from, end, strokeWidth, StrokeCap.Round)
    }

    // 2) Inner ring — sweeps in as an arc
    if (ringProgress > 0f) {
        val ringR = r * 0.78f
        drawArc(
            brush = goldBrush,
            startAngle = -90f,
            sweepAngle = 360f * ringProgress,
            useCenter = false,
            topLeft = Offset(cx - ringR, cy - ringR),
            size = Size(ringR * 2f, ringR * 2f),
            style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round),
        )
    }

    // 3) Vertex nodes — pop in one by one
    val nodeBase = 3.5.dp.toPx()
    for (i in 0..5) {
        val s = nodeScale(i)
        if (s <= 0.01f) continue
        val center = vertices[i]
        drawCircle(color = GoldGrad2.copy(alpha = alpha), radius = nodeBase * s, center = center)
        if (s < 1.4f) {
            // Expanding halo while the node is popping
            val raw = (s - 0.01f).coerceIn(0f, 1f)
            drawCircle(
                color = GoldGrad1.copy(alpha = alpha * 0.55f * (1f - raw)),
                center = center,
                radius = nodeBase * (1f + 2.2f * raw),
                style = Stroke(width = 1.dp.toPx()),
            )
        }
    }

    // 4) Orbiting light dot on the inner ring (idle shimmer)
    if (showDot && ringProgress >= 1f) {
        val da = dotAngle * PI.toFloat() / 180f
        val dx = cx + r * 0.78f * cos(da)
        val dy = cy + r * 0.78f * sin(da)
        drawCircle(
            brush = Brush.radialGradient(
                listOf(
                    Color.White.copy(alpha = alpha),
                    GoldGrad1.copy(alpha = alpha),
                    Color.Transparent,
                ),
                center = Offset(dx, dy),
                radius = 5.dp.toPx(),
            ),
            center = Offset(dx, dy),
            radius = 4.dp.toPx(),
        )
    }

    // 5) Four-pointed star in the centre (ignites, then breathes)
    if (starScale > 0.01f) {
        drawFourStar(cx, cy, r * 0.32f * starScale, alpha = alpha)
    }
}

/** Tapered golden-yellow comet trail from [tailX] to the emblem head at [headX]. */
private fun DrawScope.drawCometTrail(
    tailX: Float, headX: Float, cy: Float, r: Float, alpha: Float,
) {
    if (alpha <= 0.01f || abs(headX - tailX) < 1f) return
    val forward = headX >= tailX
    val midX = (tailX + headX) / 2f

    val body = Path().apply {
        moveTo(tailX, cy)
        quadraticBezierTo(midX, cy - r * 0.40f, headX, cy - r * 0.30f)
        lineTo(headX, cy + r * 0.30f)
        quadraticBezierTo(midX, cy + r * 0.40f, tailX, cy)
        close()
    }
    val bodyBrush = if (forward) {
        Brush.horizontalGradient(
            colors = listOf(
                Color.Transparent,
                TrailYellow.copy(alpha = 0.55f * alpha),
                GoldGrad1.copy(alpha = 0.85f * alpha),
            ),
            startX = tailX, endX = headX,
        )
    } else {
        Brush.horizontalGradient(
            colors = listOf(
                GoldGrad1.copy(alpha = 0.85f * alpha),
                TrailYellow.copy(alpha = 0.55f * alpha),
                Color.Transparent,
            ),
            startX = tailX, endX = headX,
        )
    }
    drawPath(body, brush = bodyBrush)

    // Bright core streak
    val core = Path().apply {
        moveTo(tailX, cy)
        quadraticBezierTo(midX, cy - r * 0.14f, headX, cy - r * 0.10f)
        lineTo(headX, cy + r * 0.10f)
        quadraticBezierTo(midX, cy + r * 0.14f, tailX, cy)
        close()
    }
    val coreBrush = if (forward) {
        Brush.horizontalGradient(
            colors = listOf(
                Color.Transparent,
                Color.White.copy(alpha = 0.75f * alpha),
            ),
            startX = tailX, endX = headX,
        )
    } else {
        Brush.horizontalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.75f * alpha),
                Color.Transparent,
            ),
            startX = tailX, endX = headX,
        )
    }
    drawPath(core, brush = coreBrush)

    // Glowing head halo
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.8f * alpha),
                TrailYellow.copy(alpha = 0.45f * alpha),
                Color.Transparent,
            ),
            center = Offset(headX, cy),
            radius = r * 0.85f,
        ),
        center = Offset(headX, cy),
        radius = r * 0.85f,
    )
}

private fun DrawScope.drawFourStar(cx: Float, cy: Float, r: Float, alpha: Float = 1f) {
    if (r <= 0f || alpha <= 0f) return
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
        colors = listOf(
            Color.White.copy(alpha = alpha),
            StarMid.copy(alpha = alpha),
            StarCenter.copy(alpha = alpha),
        ),
        center = Offset(cx, cy),
        radius = r,
    )
    drawPath(starPath, brush = starBrush)

    // Centre glow
    drawCircle(
        brush = Brush.radialGradient(
            listOf(Color.White.copy(alpha = 0.9f * alpha), Color.Transparent),
            center = Offset(cx, cy), radius = r * 0.3f,
        ),
        center = Offset(cx, cy),
        radius = r * 0.3f,
    )
}
