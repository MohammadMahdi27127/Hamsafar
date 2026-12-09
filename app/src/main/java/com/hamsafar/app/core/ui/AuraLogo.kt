package com.hamsafar.app.core.ui

import android.animation.ValueAnimator
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hamsafar.app.theme.HamsafarFontFamily
import kotlin.math.cos
import kotlin.math.sin

private val GoldLight = Color(0xFFFFF1A8)
private val Gold = Color(0xFFF2C94C)
private val GoldMid = Color(0xFFC99A1D)
private val GoldDark = Color(0xFF9A7209)
private val GoldWhite = Color(0xFFFFF6C4)

/** Native Compose version of the supplied six-node geometric mark. */
@Composable
fun HamsafarLogo(
    modifier: Modifier = Modifier,
    markSize: Dp = 116.dp,
    showWordmark: Boolean = true,
    animate: Boolean = true,
    contentDescription: String = "نشان هم‌سفر"
) {
    val motionEnabled = remember(animate) { animate && ValueAnimator.areAnimatorsEnabled() }
    val transition = rememberInfiniteTransition(label = "hamsafar-logo")
    val breathe by transition.animateFloat(
        1f, if (motionEnabled) 1.055f else 1f,
        infiniteRepeatable(tween(3_200), RepeatMode.Reverse),
        label = "logo-breathe"
    )
    val glow by transition.animateFloat(
        .28f, if (motionEnabled) .62f else .28f,
        infiniteRepeatable(tween(3_200), RepeatMode.Reverse),
        label = "logo-glow"
    )
    val orbit by transition.animateFloat(
        0f, if (motionEnabled) 360f else 0f,
        infiniteRepeatable(tween(5_800), RepeatMode.Restart),
        label = "logo-orbit"
    )
    val floatY by transition.animateFloat(
        2f, if (motionEnabled) -3f else 2f,
        infiniteRepeatable(tween(4_000), RepeatMode.Reverse),
        label = "logo-float"
    )

    Column(
        modifier = modifier.offset(y = floatY.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Canvas(
            Modifier.size(markSize).semantics { this.contentDescription = contentDescription }
        ) {
            val scaleFactor = size.minDimension / 200f
            val center = Offset(100f, 100f)
            val goldBrush = Brush.linearGradient(
                listOf(GoldLight, Gold, GoldMid, GoldDark),
                Offset(20f, 18f), Offset(180f, 184f)
            )
            val starBrush = Brush.linearGradient(
                listOf(Color(0xFFD4A017), Color(0xFFFFE45E), Color.White),
                Offset(52f, 148f), Offset(148f, 52f)
            )
            scale(scaleFactor, pivot = Offset.Zero) {
                drawCircle(
                    Brush.radialGradient(listOf(Gold.copy(alpha = glow * .42f), Color.Transparent), center, 112f),
                    112f, center
                )
                val outer = Path().apply {
                    moveTo(100f, 16f); lineTo(172f, 58f); lineTo(172f, 142f)
                    lineTo(100f, 184f); lineTo(28f, 142f); lineTo(28f, 58f); close()
                }
                val inner = Path().apply {
                    moveTo(100f, 38f); lineTo(153f, 69f); lineTo(153f, 131f)
                    lineTo(100f, 162f); lineTo(47f, 131f); lineTo(47f, 69f); close()
                }
                drawPath(outer, goldBrush, style = Stroke(5f))
                drawPath(inner, goldBrush, alpha = .58f, style = Stroke(1.5f))
                val spokes = listOf(
                    Offset(100f,16f) to Offset(100f,55f),
                    Offset(172f,58f) to Offset(140f,82f),
                    Offset(172f,142f) to Offset(140f,118f),
                    Offset(100f,184f) to Offset(100f,145f),
                    Offset(28f,142f) to Offset(60f,118f),
                    Offset(28f,58f) to Offset(60f,82f)
                )
                spokes.forEach { (a,b) ->
                    val path = Path().apply { moveTo(a.x,a.y); lineTo(b.x,b.y) }
                    drawPath(path, goldBrush, alpha = .62f, style = Stroke(1.5f))
                }
                val star = Path().apply {
                    moveTo(100f,52f)
                    cubicTo(104f,84f,116f,96f,148f,100f)
                    cubicTo(116f,104f,104f,116f,100f,148f)
                    cubicTo(96f,116f,84f,104f,52f,100f)
                    cubicTo(84f,96f,96f,84f,100f,52f)
                    close()
                }
                withTransform({ scale(breathe, breathe, center) }) {
                    drawPath(star, starBrush)
                }
                val nodes = listOf(
                    Offset(100f,16f), Offset(172f,58f), Offset(172f,142f),
                    Offset(100f,184f), Offset(28f,142f), Offset(28f,58f)
                )
                nodes.forEach { point ->
                    drawCircle(Gold.copy(alpha = glow * .28f), 12f, point)
                    drawCircle(goldBrush, 6f, point)
                }
                // A moving light travels around the outer ring.
                for (tailIndex in 1..8) {
                    val tailRadians = Math.toRadians((orbit - tailIndex * 4.2f).toDouble())
                    val tailPoint = Offset(
                        100f + cos(tailRadians).toFloat() * 82f,
                        100f + sin(tailRadians).toFloat() * 82f
                    )
                    val tailAlpha = .20f * (1f - tailIndex / 9f)
                    drawCircle(Gold.copy(alpha = tailAlpha), 5.5f - tailIndex * .45f, tailPoint)
                }
                val radians = Math.toRadians(orbit.toDouble())
                val lightPoint = Offset(
                    100f + cos(radians).toFloat() * 82f,
                    100f + sin(radians).toFloat() * 82f
                )
                drawCircle(Color.White.copy(alpha = .22f), 13f, lightPoint)
                drawCircle(Brush.radialGradient(listOf(Color.White, Gold, Color.Transparent), lightPoint, 10f), 8f, lightPoint)
            }
        }
        if (showWordmark) {
            Spacer(Modifier.height(4.dp))
            Text(
                "هم‌سفر",
                color = Gold,
                fontFamily = HamsafarFontFamily,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = .7.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

/** Backwards-compatible name for existing call sites. */
@Composable
fun AuraLogo(
    modifier: Modifier = Modifier,
    markSize: Dp = 128.dp,
    showWordmark: Boolean = false,
    showTagline: Boolean = false,
    animate: Boolean = true,
    contentDescription: String = "نشان هم‌سفر"
) = HamsafarLogo(modifier, markSize, showWordmark, animate, contentDescription)

@Composable
fun AuraLoadingIndicator(
    label: String,
    modifier: Modifier = Modifier,
    markSize: Dp = 34.dp
) {
    val c = com.hamsafar.app.theme.LocalAppColors.current
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        HamsafarLogo(
            markSize = markSize,
            showWordmark = false,
            contentDescription = "نشان هم‌سفر"
        )
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                "هم‌سفر",
                color = Gold,
                fontFamily = HamsafarFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                label,
                color = c.muted,
                fontFamily = HamsafarFontFamily,
                fontSize = 11.sp
            )
        }
    }
}

/**
 * Full-screen loading artwork translated from the supplied AURA HTML reference.
 * The AURA wordmark is intentionally replaced with the Persian product name.
 */
@Composable
fun HamsafarLoadingScreen(
    modifier: Modifier = Modifier,
    label: String = "در حال بارگذاری",
    showProgress: Boolean = true
) {
    val motionEnabled = remember { ValueAnimator.areAnimatorsEnabled() }
    val transition = rememberInfiniteTransition(label = "hamsafar-loading")
    val ringProgress by transition.animateFloat(
        initialValue = if (motionEnabled) 0f else .78f,
        targetValue = if (motionEnabled) 1f else .78f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (motionEnabled) 5_000 else 1, easing = androidx.compose.animation.core.LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "loading-ring-progress"
    )
    val headRotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = if (motionEnabled) 360f else 0f,
        animationSpec = infiniteRepeatable(tween(if (motionEnabled) 5_000 else 1), RepeatMode.Restart),
        label = "loading-head-rotation"
    )
    val starRotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = if (motionEnabled) 360f else 0f,
        animationSpec = infiniteRepeatable(tween(if (motionEnabled) 9_000 else 1), RepeatMode.Restart),
        label = "loading-star-rotation"
    )
    val starScale by transition.animateFloat(
        initialValue = if (motionEnabled) .9f else 1f,
        targetValue = if (motionEnabled) 1.12f else 1f,
        animationSpec = infiniteRepeatable(tween(if (motionEnabled) 1_800 else 1), RepeatMode.Reverse),
        label = "loading-star-pulse"
    )
    val nodePhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = if (motionEnabled) 1f else 0f,
        animationSpec = infiniteRepeatable(
            tween(if (motionEnabled) 1_500 else 1),
            RepeatMode.Restart
        ),
        label = "loading-node-phase"
    )

    val percentage = (ringProgress * 100f).toInt().coerceIn(0, 100)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0C0A06), Color(0xFF17120A), Color(0xFF2A200C))
                )
            )
            .semantics { contentDescription = "هم‌سفر؛ $label" },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width * .5f, size.height * .46f)
            val radius = size.minDimension * .48f
            drawCircle(
                Brush.radialGradient(
                    listOf(Gold.copy(alpha = .10f), Color.Transparent),
                    center,
                    radius
                ),
                radius,
                center
            )
            drawCircle(
                Brush.radialGradient(
                    listOf(GoldMid.copy(alpha = .08f), Color.Transparent),
                    Offset(size.width * .12f, size.height * .22f),
                    radius * .75f
                ),
                radius * .75f,
                Offset(size.width * .12f, size.height * .22f)
            )
        }

        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Canvas(
                Modifier.size(230.dp).semantics {
                    contentDescription = "نشان هندسی طلایی هم‌سفر در حال بارگذاری"
                }
            ) {
                val scaleFactor = size.minDimension / 200f
                val center = Offset(100f, 100f)
                val goldBrush = Brush.linearGradient(
                    listOf(GoldLight, Gold, GoldMid, GoldDark),
                    Offset(20f, 18f),
                    Offset(180f, 184f)
                )
                val starBrush = Brush.linearGradient(
                    listOf(Color(0xFFD4A017), Color(0xFFFFE45E), Color.White),
                    Offset(52f, 148f),
                    Offset(148f, 52f)
                )
                scale(scaleFactor, pivot = Offset.Zero) {
                    drawCircle(
                        color = Gold.copy(alpha = .08f),
                        radius = 105f,
                        center = center
                    )
                    drawCircle(
                        color = Gold.copy(alpha = .20f),
                        radius = 98f,
                        center = center,
                        style = Stroke(5f)
                    )
                    drawArc(
                        brush = goldBrush,
                        startAngle = -90f,
                        sweepAngle = 360f * ringProgress,
                        useCenter = false,
                        topLeft = Offset(2f, 2f),
                        size = androidx.compose.ui.geometry.Size(196f, 196f),
                        style = Stroke(5f)
                    )

                    val headRadians = Math.toRadians((headRotation - 90f).toDouble())
                    val head = Offset(
                        100f + cos(headRadians).toFloat() * 98f,
                        100f + sin(headRadians).toFloat() * 98f
                    )
                    drawCircle(Color(0xFFFFF1A8), 4.5f, head)

                    val outer = Path().apply {
                        moveTo(100f, 16f)
                        lineTo(172f, 58f)
                        lineTo(172f, 142f)
                        lineTo(100f, 184f)
                        lineTo(28f, 142f)
                        lineTo(28f, 58f)
                        close()
                    }
                    val inner = Path().apply {
                        moveTo(100f, 38f)
                        lineTo(153f, 69f)
                        lineTo(153f, 131f)
                        lineTo(100f, 162f)
                        lineTo(47f, 131f)
                        lineTo(47f, 69f)
                        close()
                    }
                    drawPath(outer, goldBrush, style = Stroke(5f))
                    drawPath(inner, goldBrush, alpha = .5f, style = Stroke(1.5f))

                    val spokes = listOf(
                        Offset(100f, 16f) to Offset(100f, 55f),
                        Offset(172f, 58f) to Offset(140f, 82f),
                        Offset(172f, 142f) to Offset(140f, 118f),
                        Offset(100f, 184f) to Offset(100f, 145f),
                        Offset(28f, 142f) to Offset(60f, 118f),
                        Offset(28f, 58f) to Offset(60f, 82f)
                    )
                    spokes.forEach { (from, to) ->
                        drawPath(
                            Path().apply {
                                moveTo(from.x, from.y)
                                lineTo(to.x, to.y)
                            },
                            goldBrush,
                            alpha = .55f,
                            style = Stroke(1.5f)
                        )
                    }

                    val star = Path().apply {
                        moveTo(100f, 52f)
                        cubicTo(104f, 84f, 116f, 96f, 148f, 100f)
                        cubicTo(116f, 104f, 104f, 116f, 100f, 148f)
                        cubicTo(96f, 116f, 84f, 104f, 52f, 100f)
                        cubicTo(84f, 96f, 96f, 84f, 100f, 52f)
                        close()
                    }
                    rotate(starRotation, center) {
                        scale(starScale, starScale, center) {
                            drawPath(star, starBrush)
                        }
                    }

                    val nodes = listOf(
                        Offset(100f, 16f),
                        Offset(172f, 58f),
                        Offset(172f, 142f),
                        Offset(100f, 184f),
                        Offset(28f, 142f),
                        Offset(28f, 58f)
                    )
                    nodes.forEachIndexed { index, point ->
                        val phase = ((nodePhase - index * .17f) % 1f + 1f) % 1f
                        val pulse = if (motionEnabled) {
                            (1f - kotlin.math.abs(phase - .2f) / .2f).coerceIn(0f, 1f)
                        } else 0f
                        drawCircle(
                            Gold.copy(alpha = .24f + pulse * .42f),
                            radius = 12f + pulse * 2f,
                            center = point
                        )
                        drawCircle(goldBrush, radius = 6f + pulse * 1.5f, center = point)
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                "هم‌سفر",
                color = Gold,
                fontFamily = HamsafarFontFamily,
                fontSize = 44.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.4.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(3.dp))
            Text(
                "دستیار هوشمند شخصی",
                color = Color(0xFFEBD58E),
                fontFamily = HamsafarFontFamily,
                fontSize = 12.sp,
                letterSpacing = 2.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    label,
                    color = Color(0xFFEBD58E),
                    fontFamily = HamsafarFontFamily,
                    fontSize = 13.sp
                )
                if (showProgress && motionEnabled) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "${persianDigits(percentage)}٪",
                        color = Color(0xFFFFE8A3),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            if (motionEnabled) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(3) { index ->
                        val alpha = when ((percentage / 12 + index) % 3) {
                            0 -> .95f
                            1 -> .58f
                            else -> .28f
                        }
                        androidx.compose.foundation.layout.Box(
                            Modifier.size(5.dp)
                                .clip(CircleShape)
                                .background(Gold.copy(alpha = alpha))
                        )
                    }
                }
            }
        }
    }
}

private fun persianDigits(value: Int): String =
    value.toString().map { char ->
        if (char in '0'..'9') ('۰'.code + (char.code - '0'.code)).toChar() else char
    }.joinToString("")
