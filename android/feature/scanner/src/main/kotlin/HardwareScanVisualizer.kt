package app.hamsafar.android.feature.scanner

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Realistic 2.5D "micro camera diving inside the phone" stage for the scan
 * screen. One [ScanTimeline] maps the real scan progress (0..1) onto:
 *
 * ```
 * 0%        → realistic phone, screen off (obsidian glass, metal bezel)
 * 1–20%     → zoom into the glass, peel through it (flash)
 * 20–85%    → fly-through of three depth planes:
 *             L1 flex cables, L2 PCB copper traces, L3 core buses
 *             with antibody-like nano-probes flowing on the traces
 * 85–100%   → camera pulls back out through the layers and the phone
 *             reappears, ending with a completion glow on the frame
 * ```
 *
 * Rendering strategy: pure Jetpack Compose Canvas, one draw node per depth
 * plane, all geometry precomputed in normalized units (unit = min(w,h))
 * once at class-init so per-frame work is just drawing cached paths +
 * brushes. Depth planes use `graphicsLayer` rotationX for true perspective
 * parallax; nothing is rasterised at an animation-varying size, so lined
 * art stays crisp at every zoom level. No video, no GL context, no
 * RuntimeShader (AGSL needs API 33 while the app supports API 28).
 *
 * The percent and phase label are the same real worker values the screen
 * already shows; this composable only renders them.
 */
@Composable
fun HardwareScanVisualizer(
    progress: Float,
    phaseText: String,
    isScanning: Boolean,
    completed: Boolean,
    reduceMotion: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val target = progress.coerceIn(0f, 1f)
    // Smoothing only interpolates between reported values — the target is
    // always the real worker percent, so 0% and 100% stay exact.
    val shown by animateFloatAsState(
        targetValue = target,
        animationSpec = tween(
            durationMillis = if (reduceMotion) 0 else 650,
            easing = LinearEasing,
        ),
        label = "scanProgressSmoothing",
    )
    val camera = ScanTimeline.camera(shown)

    var clock by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(reduceMotion) {
        if (reduceMotion) {
            clock = 0f
            return@LaunchedEffect
        }
        var startNanos = -1L
        while (true) {
            withFrameNanos { frame ->
                if (startNanos < 0L) startNanos = frame
                clock = (frame - startNanos) / 1_000_000_000f
            }
        }
    }
    val t = if (reduceMotion) 0f else clock

    val phoneBrushes = remember { PhoneBrushes }
    val density = LocalDensity.current
    val cameraDistancePx = with(density) { 16f * this.density }

    Box(
        modifier = modifier
            .semantics {
                contentDescription =
                    "انیمیشن اسکن سخت‌افزار: ${faNum((shown * 100f).toInt())}٪ — $phaseText"
            },
    ) {
        // ── Depth background (void behind everything) ────────────────
        Canvas(modifier = Modifier.fillMaxSize()) {
            val unit = min(size.width, size.height)
            withTransform({ translate(size.width / 2f, size.height / 2f) }) {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(StageDeep, StageVoid),
                        center = Offset.Zero,
                        radius = unit * 0.95f,
                    ),
                    topLeft = Offset(-size.width, -size.height),
                    size = Size(size.width * 2f, size.height * 2f),
                )
            }
        }

        // ── Phone exterior (zooms in/out with progress) ──────────────
        if (camera.phoneAlpha > 0.002f) {
            Canvas(
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    alpha = camera.phoneAlpha
                },
            ) {
                val unit = min(size.width, size.height)
                withTransform({
                    translate(size.width / 2f, size.height / 2f)
                    scale(unit * camera.phoneZoom, unit * camera.phoneZoom, Offset.Zero)
                }) {
                    drawPhoneScene(
                        n = 1.dp.toPx() / unit,
                        t = t,
                        glassFlash = camera.glassFlash,
                        completionGlow = camera.completionGlow,
                        brushes = phoneBrushes,
                    )
                }
            }
        }

        // ── Interior layers (deepest first) ──────────────────────────
        if (camera.internalAlpha > 0.002f) {
            Box(
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    alpha = camera.internalAlpha
                },
            ) {
                for (index in 2 downTo 0) {
                    val layer = ScanTimeline.layer(camera.travel, index)
                    if (layer.alpha <= 0.002f) continue
                    Canvas(
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            alpha = layer.alpha
                            rotationX = layer.tiltX + sin(t * 0.35f + index * 1.7f) * 1.6f
                            transformOrigin = TransformOrigin(0.5f, 0.5f)
                            this.cameraDistance = cameraDistancePx
                        },
                    ) {
                        val unit = min(size.width, size.height)
                        val n = 1.dp.toPx() / unit
                        withTransform({
                            translate(size.width / 2f, size.height / 2f)
                            scale(unit * layer.scale, unit * layer.scale, Offset.Zero)
                            translate(layer.travelX, layer.travelY)
                        }) {
                            when (index) {
                                0 -> drawFlexLayer(n = n, t = t)
                                1 -> drawPcbLayer(n = n, t = t)
                                else -> drawCoreLayer(
                                    n = n,
                                    t = t,
                                    coreFlash = camera.coreFlash,
                                )
                            }
                        }
                    }
                }
            }
        }

        // ── Atmosphere + brackets + frame (never rotated) ────────────
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawStageOverlay(
                t = t,
                isScanning = isScanning,
                glassFlash = camera.glassFlash,
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
        ) {
            Text(
                text = "${faNum((shown * 100f).toInt())}٪",
                color = Color.White.copy(alpha = 0.94f),
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                style = TextStyle(shadow = Shadow(color = AccentTeal, blurRadius = 12f)),
            )
            Text(
                text = phaseText,
                color = if (completed) AccentTealLight else TextMuted,
                fontSize = 12.sp,
                fontWeight = if (completed) FontWeight.Bold else FontWeight.Normal,
            )
        }
    }
}

// ─── Phone exterior ──────────────────────────────────────────────────────────

/** Normalized phone geometry (unit space, phone centred at origin). */
private const val BodyW = 0.425f
private const val BodyH = 0.90f
private const val BodyCorner = 0.070f
private const val ScreenInset = 0.017f

private object PhoneBrushes {
    private val hw = BodyW / 2f
    private val hh = BodyH / 2f

    /** Metal frame: brushed steel with a cool top-left highlight. */
    val frame: Brush = Brush.linearGradient(
        colors = listOf(
            Color(0xFF8CA3A6), Color(0xFF3A484B), Color(0xFF141C1E),
            Color(0xFF263134), Color(0xFF6E8488),
        ),
        start = Offset(-hw, -hh),
        end = Offset(hw, hh),
    )

    /** Body slab under the glass (thin dark band visible as bezel). */
    val body: Brush = Brush.verticalGradient(
        colors = listOf(Color(0xFF131C1E), Color(0xFF0A1011), Color(0xFF060A0B)),
        startY = -hh,
        endY = hh,
    )

    /** Screen turned off: obsidian glass with a slight cool sheen. */
    val screen: Brush = Brush.linearGradient(
        colors = listOf(
            Color(0xFF0A1214), Color(0xFF05090A), Color(0xFF020405), Color(0xFF04090B),
        ),
        start = Offset(-hw, -hh),
        end = Offset(hw, hh),
    )

    /** Broad specular reflection band across the glass. */
    val sheen: Brush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0f),
            Color(0xFF9FD8D4).copy(alpha = 0.055f),
            Color.White.copy(alpha = 0.075f),
            Color.White.copy(alpha = 0f),
        ),
        start = Offset(-hw * 1.1f, -hh * 0.9f),
        end = Offset(hw * 0.4f, hh * 0.35f),
    )

    /** Cyan rim light bleeding out of the chassis (video reference). */
    val halo: Brush = Brush.radialGradient(
        colors = listOf(
            AccentTeal.copy(alpha = 0.20f),
            Color(0xFF0E3A36).copy(alpha = 0.10f),
            Color.Transparent,
        ),
        center = Offset.Zero,
        radius = 0.46f,
    )

    /** Completion glow ring around the frame. */
    val glowSweep: Brush = Brush.sweepGradient(
        colors = listOf(
            AccentTealLight, AccentTeal, Color(0xFF38BDF8), AccentTealLight,
        ),
        center = Offset.Zero,
    )
}

private fun DrawScope.drawPhoneScene(
    n: Float,
    t: Float,
    glassFlash: Float,
    completionGlow: Float,
    brushes: PhoneBrushes,
) {
    val hw = BodyW / 2f
    val hh = BodyH / 2f

    // Ambient cyan bloom behind the chassis.
    drawOval(
        brush = brushes.halo,
        topLeft = Offset(-hw * 2.2f, -hh * 1.35f),
        size = Size(BodyW * 4.4f, BodyH * 2.7f),
    )

    // Contact shadow under the phone.
    drawOval(
        color = Color.Black.copy(alpha = 0.55f),
        topLeft = Offset(-hw * 1.05f, hh * 0.965f),
        size = Size(BodyW * 2.1f, 0.055f),
    )

    // Metal frame + body.
    drawRoundRect(
        brush = brushes.frame,
        topLeft = Offset(-hw, -hh),
        size = Size(BodyW, BodyH),
        cornerRadius = CornerRadius(BodyCorner),
    )
    drawRoundRect(
        brush = brushes.body,
        topLeft = Offset(-hw + n * 1.4f, -hh + n * 1.4f),
        size = Size(BodyW - n * 2.8f, BodyH - n * 2.8f),
        cornerRadius = CornerRadius(BodyCorner - n * 1.4f),
    )

    // Screen glass (everything inside is clipped to the rounded panel).
    val screenRect = Offset(-hw + ScreenInset, -hh + ScreenInset) to
        Size(BodyW - ScreenInset * 2f, BodyH - ScreenInset * 2f)
    val screenClip = Path().apply {
        addRoundRect(
            RoundRect(
                rect = androidx.compose.ui.geometry.Rect(screenRect.first, screenRect.second),
                cornerRadius = CornerRadius(BodyCorner - ScreenInset * 0.8f),
            ),
        )
    }
    clipPath(screenClip) {
        drawRect(brush = brushes.screen, topLeft = screenRect.first, size = screenRect.second)
        drawRect(brush = brushes.sheen, topLeft = screenRect.first, size = screenRect.second)

        // Punch-hole camera.
        drawCircle(
            color = Color(0xFF020506),
            radius = 0.0155f,
            center = Offset(0f, -hh + ScreenInset + 0.030f),
        )
        drawCircle(
            color = Color(0xFF2A3A3D).copy(alpha = 0.9f),
            radius = 0.0165f,
            center = Offset(0f, -hh + ScreenInset + 0.030f),
            style = Stroke(width = n * 0.8f),
        )

        // Faint reflected sparkle, lower-left (as in the reference still).
        val sparkle = 0.30f + 0.14f * sin(t * 0.9f)
        val sx = -0.085f
        val sy = 0.185f
        drawLine(
            color = Color.White.copy(alpha = 0.30f * sparkle),
            start = Offset(sx - 0.022f, sy),
            end = Offset(sx + 0.022f, sy),
            strokeWidth = n * 0.6f,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = Color.White.copy(alpha = 0.30f * sparkle),
            start = Offset(sx, sy - 0.022f),
            end = Offset(sx, sy + 0.022f),
            strokeWidth = n * 0.6f,
            cap = StrokeCap.Round,
        )
    }

    // Glass edge highlight (top-left arc of the panel).
    drawRoundRect(
        color = Color.White.copy(alpha = 0.10f),
        topLeft = Offset(-hw + ScreenInset, -hh + ScreenInset),
        size = Size(BodyW - ScreenInset * 2f, BodyH - ScreenInset * 2f),
        cornerRadius = CornerRadius(BodyCorner - ScreenInset * 0.8f),
        style = Stroke(width = n * 0.9f),
    )
    // Chassis rim highlight.
    drawRoundRect(
        color = Color.White.copy(alpha = 0.14f),
        topLeft = Offset(-hw, -hh),
        size = Size(BodyW, BodyH),
        cornerRadius = CornerRadius(BodyCorner),
        style = Stroke(width = n * 1.1f),
    )

    // Side buttons (volume rocker + power), metallic.
    fun button(yCenter: Float, height: Float, right: Boolean) {
        val w = 0.008f
        val x = if (right) hw - n * 0.2f else -hw - w + n * 0.2f
        drawRoundRect(
            brush = Brush.verticalGradient(
                listOf(Color(0xFF6C8285), Color(0xFF2C383B), Color(0xFF5A6E71)),
                startY = yCenter - height / 2f,
                endY = yCenter + height / 2f,
            ),
            topLeft = Offset(x, yCenter - height / 2f),
            size = Size(w, height),
            cornerRadius = CornerRadius(w / 2f),
        )
    }
    button(-0.24f, 0.075f, right = false)
    button(-0.10f, 0.055f, right = true)
    button(-0.02f, 0.055f, right = true)

    // Passing through the glass: cyan flash that also widens the reflection.
    if (glassFlash > 0.01f) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.55f * glassFlash),
                    Color(0xFF7BF7FF).copy(alpha = 0.30f * glassFlash),
                    Color.Transparent,
                ),
                center = Offset(0f, -hh * 0.05f),
                radius = 0.30f + 0.45f * glassFlash,
            ),
            radius = 0.30f + 0.45f * glassFlash,
            center = Offset(0f, -hh * 0.05f),
        )
    }

    // 100%: refined glow hugging the frame.
    if (completionGlow > 0.01f) {
        val breathe = 0.85f + 0.15f * sin(t * 1.6f)
        for (ring in 0 until 3) {
            val grow = 0.004f + ring * 0.011f
            drawRoundRect(
                brush = brushes.glowSweep,
                topLeft = Offset(-hw - grow, -hh - grow),
                size = Size(BodyW + grow * 2f, BodyH + grow * 2f),
                cornerRadius = CornerRadius(BodyCorner + grow),
                alpha = completionGlow * breathe * (0.34f - ring * 0.10f),
                style = Stroke(width = (0.010f + ring * 0.008f) * (1f + 0.25f * ring)),
            )
        }
        drawRoundRect(
            brush = brushes.glowSweep,
            topLeft = Offset(-hw, -hh),
            size = Size(BodyW, BodyH),
            cornerRadius = CornerRadius(BodyCorner),
            alpha = completionGlow * breathe * 0.9f,
            style = Stroke(width = 0.006f),
        )
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(
                    AccentTeal.copy(alpha = 0.28f * completionGlow * breathe),
                    Color.Transparent,
                ),
                center = Offset.Zero,
                radius = 0.42f,
            ),
            topLeft = Offset(-hw * 2.2f, -hh * 1.35f),
            size = Size(BodyW * 4.4f, BodyH * 2.7f),
        )
    }
}

// ─── Layer 1: flex cables / upper micro-wiring ───────────────────────────────

private fun DrawScope.drawFlexLayer(n: Float, t: Float) {
    drawRect(
        brush = FlexSubstrateBrush,
        topLeft = Offset(-1.6f, -1.6f),
        size = Size(3.2f, 3.2f),
    )

    // Metal shields in the background (out of focus, very dark).
    drawRoundRect(
        color = Color(0xFF0E2A2B),
        topLeft = Offset(-1.1f, -1.15f),
        size = Size(0.75f, 0.55f),
        cornerRadius = CornerRadius(0.03f),
    )
    drawRoundRect(
        color = Color(0xFF0C2425),
        topLeft = Offset(0.62f, 0.55f),
        size = Size(0.62f, 0.55f),
        cornerRadius = CornerRadius(0.03f),
    )

    // Ribbon flex cables.
    for ((index, cable) in flexCables.withIndex()) {
        val path = Path().apply {
            moveTo(cable.points.first().x, cable.points.first().y)
            cable.points.drop(1).forEach { lineTo(it.x, it.y) }
        }
        // Soft shadow under the ribbon.
        drawPath(
            path = path,
            color = Color.Black.copy(alpha = 0.55f),
            style = Stroke(
                width = cable.weight * 1.9f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
        // Copper body.
        drawPath(
            path = path,
            brush = CopperRibbonBrush,
            style = Stroke(
                width = cable.weight * 1.35f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
        // Conductor stripes (dashed overlay reads as separate traces).
        if (cable.weight > 0.05f) {
            drawPath(
                path = path,
                color = Color(0xFF1D1410).copy(alpha = 0.55f),
                style = Stroke(
                    width = cable.weight * 1.0f,
                    cap = StrokeCap.Butt,
                    pathEffect = PathEffect.dashPathEffect(
                        floatArrayOf(0.020f, 0.014f),
                        phase = t * 0.02f + index,
                    ),
                ),
            )
        }
        // Specular filament on top.
        drawPath(
            path = path,
            color = CopperLight.copy(alpha = 0.30f),
            style = Stroke(
                width = max(n * 0.6f, cable.weight * 0.22f),
                cap = StrokeCap.Round,
            ),
        )
        // Solder pads where the ribbon lands.
        for (end in listOf(cable.points.first(), cable.points.last())) {
            drawRoundRect(
                brush = Brush.linearGradient(
                    listOf(GoldLight, GoldMid, CopperDark),
                    start = Offset(end.x - 0.06f, end.y - 0.02f),
                    end = Offset(end.x + 0.06f, end.y + 0.02f),
                ),
                topLeft = Offset(end.x - 0.055f, end.y - 0.022f),
                size = Size(0.11f, 0.044f),
                cornerRadius = CornerRadius(0.006f),
            )
        }
    }

    // Loose micro-wires crossing the layer.
    for (wire in flexWires) {
        drawPath(
            path = Path().apply {
                moveTo(wire.points.first().x, wire.points.first().y)
                wire.points.drop(1).forEach { lineTo(it.x, it.y) }
            },
            color = Color(0xFF3A4A4C),
            style = Stroke(width = wire.weight, cap = StrokeCap.Round),
        )
        drawPath(
            path = Path().apply {
                moveTo(wire.points.first().x, wire.points.first().y)
                wire.points.drop(1).forEach { lineTo(it.x, it.y) }
            },
            color = CopperLight.copy(alpha = 0.22f),
            style = Stroke(width = wire.weight * 0.4f, cap = StrokeCap.Round),
        )
    }
}

// ─── Layer 2: PCB copper traces / components ─────────────────────────────────

private fun DrawScope.drawPcbLayer(n: Float, t: Float) {
    drawRect(
        brush = PcbSubstrateBrush,
        topLeft = Offset(-1.6f, -1.6f),
        size = Size(3.2f, 3.2f),
    )

    // Board lighting: two soft pools so the plane does not read flat.
    drawCircle(brush = BoardPoolLeftBrush, radius = 0.85f, center = Offset(-0.35f, -0.45f))
    drawCircle(brush = BoardPoolRightBrush, radius = 0.9f, center = Offset(0.55f, 0.6f))

    // Traces: dark halo, copper body, specular core.
    for (trace in pcbTraces) {
        val path = Path().apply {
            moveTo(trace.points.first().x, trace.points.first().y)
            trace.points.drop(1).forEach { lineTo(it.x, it.y) }
        }
        drawPath(
            path = path,
            color = Color(0xFF02100F).copy(alpha = 0.85f),
            style = Stroke(
                width = trace.weight * 3.4f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
        drawPath(
            path = path,
            brush = CopperWireBrush,
            style = Stroke(
                width = trace.weight * 1.6f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
        drawPath(
            path = path,
            color = CopperLight.copy(alpha = 0.28f),
            style = Stroke(
                width = max(n * 0.5f, trace.weight * 0.5f),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }

    // Signal pulses travelling along a few traces (deterministic).
    for (pulse in pcbPulses) {
        val trace = pcbTraces[pulse.traceIndex % pcbTraces.size]
        val progress = ((t * pulse.speed) + pulse.offset) % 1f
        val segments = trace.points.size - 1
        val segF = progress * segments
        val seg = segF.toInt().coerceIn(0, segments - 1)
        val local = segF - seg
        val a = trace.points[seg]
        val b = trace.points[seg + 1]
        val p = Offset(a.x + (b.x - a.x) * local, a.y + (b.y - a.y) * local)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    CyanGlow.copy(alpha = 0.55f),
                    AccentTeal.copy(alpha = 0.22f),
                    Color.Transparent,
                ),
                center = p,
                radius = 0.045f,
            ),
            radius = 0.045f,
            center = p,
        )
        drawCircle(color = Color.White.copy(alpha = 0.9f), radius = 0.005f, center = p)
    }

    // Vias.
    for (via in pcbVias) {
        drawCircle(color = Color(0xFF02100F), radius = via.radius * 1.35f, center = via.center)
        drawCircle(
            color = CopperMid,
            radius = via.radius,
            center = via.center,
            style = Stroke(width = via.radius * 0.55f),
        )
        drawCircle(
            color = CopperLight.copy(alpha = 0.55f),
            radius = via.radius * 0.30f,
            center = via.center,
        )
    }

    // SMD components / IC packages with a 2.5D top face + side shadow.
    for (comp in pcbComponents) {
        val shadowOffset = 0.007f
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.55f),
            topLeft = Offset(comp.topLeft.x + shadowOffset, comp.topLeft.y + shadowOffset),
            size = comp.size,
            cornerRadius = CornerRadius(0.008f),
        )
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = if (comp.kind == 1) {
                    listOf(Color(0xFF1B2B2C), Color(0xFF101A1B), Color(0xFF0A1213))
                } else {
                    listOf(Color(0xFF2A2018), Color(0xFF171211), Color(0xFF0C0908))
                },
                start = comp.topLeft,
                end = Offset(comp.topLeft.x + comp.size.width, comp.topLeft.y + comp.size.height),
            ),
            topLeft = comp.topLeft,
            size = comp.size,
            cornerRadius = CornerRadius(0.008f),
        )
        drawLine(
            color = if (comp.kind == 1) {
                Color(0xFF4C6366).copy(alpha = 0.55f)
            } else {
                CopperLight.copy(alpha = 0.35f)
            },
            start = Offset(comp.topLeft.x + 0.004f, comp.topLeft.y + 0.003f),
            end = Offset(comp.topLeft.x + comp.size.width - 0.004f, comp.topLeft.y + 0.003f),
            strokeWidth = n * 0.7f,
            cap = StrokeCap.Round,
        )
        if (comp.kind == 1) {
            // Pin rows on the two long sides.
            val pins = 4
            for (i in 0 until pins) {
                val px = comp.topLeft.x + comp.size.width * (i + 1f) / (pins + 1f)
                drawLine(
                    color = GoldMid.copy(alpha = 0.5f),
                    start = Offset(px, comp.topLeft.y + comp.size.height),
                    end = Offset(px, comp.topLeft.y + comp.size.height + 0.008f),
                    strokeWidth = n * 0.8f,
                )
                drawLine(
                    color = GoldMid.copy(alpha = 0.5f),
                    start = Offset(px, comp.topLeft.y),
                    end = Offset(px, comp.topLeft.y - 0.008f),
                    strokeWidth = n * 0.8f,
                )
            }
        }
    }
}

// ─── Layer 3: processor / memory core buses + nano-probes ────────────────────

private fun DrawScope.drawCoreLayer(n: Float, t: Float, coreFlash: Float) {
    drawRect(
        brush = CoreSubstrateBrush,
        topLeft = Offset(-1.6f, -1.6f),
        size = Size(3.2f, 3.2f),
    )

    // Central bloom (warm core + cyan spill), as in the reference.
    val pulse = 0.82f + 0.18f * sin(t * 1.1f)
    drawCircle(brush = CoreBloomBrush, radius = 0.9f, center = Offset.Zero, alpha = pulse)

    // Converging buses.
    for (bus in coreBuses) {
        drawLine(
            color = Color(0xFF02100F).copy(alpha = 0.9f),
            start = bus.outer,
            end = bus.inner,
            strokeWidth = bus.weight * 3.2f,
            cap = StrokeCap.Round,
        )
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(CopperDark, CopperMid, CopperLight),
                start = bus.outer,
                end = bus.inner,
            ),
            start = bus.outer,
            end = bus.inner,
            strokeWidth = bus.weight * 1.6f,
            cap = StrokeCap.Round,
        )
    }

    // Outer ring pads.
    for (pad in corePads) {
        drawCircle(color = Color(0xFF02100F), radius = pad.second * 1.4f, center = pad.first)
        drawCircle(
            color = CopperLight.copy(alpha = 0.55f),
            radius = pad.second,
            center = pad.first,
            style = Stroke(width = pad.second * 0.6f),
        )
    }

    // Chip package + die.
    drawRoundRect(
        color = Color.Black.copy(alpha = 0.6f),
        topLeft = Offset(-0.30f + 0.008f, -0.30f + 0.008f),
        size = Size(0.60f, 0.60f),
        cornerRadius = CornerRadius(0.02f),
    )
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(Color(0xFF16302F), Color(0xFF0B1B1C), Color(0xFF061011)),
            start = Offset(-0.3f, -0.3f),
            end = Offset(0.3f, 0.3f),
        ),
        topLeft = Offset(-0.30f, -0.30f),
        size = Size(0.60f, 0.60f),
        cornerRadius = CornerRadius(0.02f),
    )
    // Die surface with a warm hot-spot.
    drawRoundRect(
        brush = DieFaceBrush,
        topLeft = Offset(-0.237f, -0.237f),
        size = Size(0.474f, 0.474f),
        cornerRadius = CornerRadius(0.012f),
    )
    // Bond pads grid on the die.
    for (gx in 0 until 5) {
        for (gy in 0 until 5) {
            val x = -0.19f + gx * 0.095f
            val y = -0.19f + gy * 0.095f
            drawCircle(
                color = GoldLight.copy(alpha = 0.28f),
                radius = 0.0075f,
                center = Offset(x, y),
            )
        }
    }
    drawCircle(
        brush = CoreHotspotBrush,
        radius = 0.16f,
        center = Offset.Zero,
        alpha = (0.60f + 0.40f * coreFlash) * pulse,
    )

    // Nano-probes flowing along the buses, inspecting nodes.
    for (probe in coreProbes) {
        val bus = coreBuses[probe.busIndex % coreBuses.size]
        val s = ((t * probe.speed) + probe.offset) % 1f
        val p = Offset(
            bus.outer.x + (bus.inner.x - bus.outer.x) * s,
            bus.outer.y + (bus.inner.y - bus.outer.y) * s,
        )
        val bodyColor = if (probe.violet) ProbeViolet else AccentTealLight
        val halo = 0.055f + 0.010f * sin(t * 3.1f + probe.offset * 9f)
        // Comet trail.
        val tailS = (s - 0.075f).coerceAtLeast(0f)
        val tail = Offset(
            bus.outer.x + (bus.inner.x - bus.outer.x) * tailS,
            bus.outer.y + (bus.inner.y - bus.outer.y) * tailS,
        )
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(Color.Transparent, bodyColor.copy(alpha = 0.55f)),
                start = tail,
                end = p,
            ),
            start = tail,
            end = p,
            strokeWidth = 0.008f,
            cap = StrokeCap.Round,
        )
        // Organic halo.
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    bodyColor.copy(alpha = 0.42f),
                    bodyColor.copy(alpha = 0.14f),
                    Color.Transparent,
                ),
                center = p,
                radius = halo,
            ),
            radius = halo,
            center = p,
        )
        // Core.
        drawCircle(color = Color.White.copy(alpha = 0.95f), radius = 0.0065f, center = p)
        // Antibody-like feelers: four short radial arms.
        for (arm in 0 until 4) {
            val ang = t * 0.9f + arm * (PI.toFloat() / 2f) + probe.offset * 6f
            drawLine(
                color = bodyColor.copy(alpha = 0.45f),
                start = Offset(p.x + cos(ang) * 0.015f, p.y + sin(ang) * 0.015f),
                end = Offset(p.x + cos(ang) * 0.032f, p.y + sin(ang) * 0.032f),
                strokeWidth = n * 0.8f,
                cap = StrokeCap.Round,
            )
        }
    }

    // Slow inspection rings sweeping outward.
    for (ring in 0 until 2) {
        val phase = ((t * 0.22f) + ring * 0.5f) % 1f
        val radius = 0.18f + phase * 0.95f
        drawCircle(
            color = AccentTeal.copy(alpha = 0.16f * (1f - phase)),
            radius = radius,
            center = Offset.Zero,
            style = Stroke(width = n * 1.1f),
        )
    }
}

/**
 * System reduced-motion proxy: animator duration scale at 0 (Developer
 * options / accessibility tooling) freezes the decorative camera clock.
 * The progress-driven scene still reflects the real percent.
 */
@Composable
internal fun rememberSystemReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) { systemReduceMotion(context) }
}

private fun systemReduceMotion(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f
}.getOrDefault(false)

// ─── Atmosphere / HUD overlay ────────────────────────────────────────────────

private fun DrawScope.drawStageOverlay(
    t: Float,
    isScanning: Boolean,
    glassFlash: Float,
) {
    val w = size.width
    val h = size.height
    val unit = min(w, h)

    // Floating dust motes (bokeh).
    for (mote in dustMotes) {
        val x = w / 2f + mote.x * unit + sin(t * mote.driftSpeed + mote.phase) * unit * 0.012f
        val y = h / 2f + mote.y * unit + cos(t * mote.driftSpeed * 0.7f + mote.phase) * unit * 0.010f
        val r = mote.radius * unit
        val twinkle = 0.55f + 0.45f * sin(t * mote.twinkleSpeed + mote.phase)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.18f * twinkle),
                    AccentTeal.copy(alpha = 0.06f * twinkle),
                    Color.Transparent,
                ),
                center = Offset(x, y),
                radius = r * 2.2f,
            ),
            radius = r * 2.2f,
            center = Offset(x, y),
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.35f * twinkle),
            radius = r,
            center = Offset(x, y),
        )
    }

    // Glass-peel flash blooming over the whole frame.
    if (glassFlash > 0.01f) {
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF7BF7FF).copy(alpha = 0.20f * glassFlash),
                    Color.Transparent,
                ),
                center = Offset(w / 2f, h / 2f),
                radius = unit * (0.35f + 0.6f * glassFlash),
            ),
        )
    }

    // Scan line while the real job is running.
    if (isScanning) {
        val phase = (t * 0.32f) % 1f
        val y = phase * h
        val fade = sin(PI.toFloat() * phase).coerceIn(0f, 1f)
        val band = unit * 0.09f
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    AccentTeal.copy(alpha = 0.10f * fade),
                    Color.Transparent,
                ),
                startY = y - band,
                endY = y + band,
            ),
            topLeft = Offset(0f, y - band),
            size = Size(w, band * 2f),
        )
        drawLine(
            color = AccentTealLight.copy(alpha = 0.16f * fade),
            start = Offset(0f, y),
            end = Offset(w, y),
            strokeWidth = 1.dp.toPx(),
        )
    }

    // Vignette for depth.
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.Transparent,
                Color.Black.copy(alpha = 0.30f),
                Color.Black.copy(alpha = 0.55f),
            ),
            center = Offset(w / 2f, h / 2f),
            radius = max(w, h) * 0.78f,
        ),
    )

    // Bottom scrim so the percent / phase text stays legible.
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)),
            startY = h * 0.72f,
            endY = h,
        ),
        topLeft = Offset(0f, h * 0.72f),
        size = Size(w, h * 0.28f),
    )

    // Corner brackets (kept from the previous stage).
    val bracketPulse = 0.5f + 0.5f * sin(2f * PI.toFloat() * t / 2.4f - PI.toFloat() / 2f)
    val bracketScale = 0.94f + 0.06f * bracketPulse
    val bracketAlpha = 0.42f + 0.48f * bracketPulse
    val inset = 14.dp.toPx()
    val arm = 22.dp.toPx() * bracketScale
    val corners = listOf(
        Triple(Offset(inset, inset), Offset(1f, 0f), Offset(0f, 1f)),
        Triple(Offset(w - inset, inset), Offset(-1f, 0f), Offset(0f, 1f)),
        Triple(Offset(inset, h - inset), Offset(1f, 0f), Offset(0f, -1f)),
        Triple(Offset(w - inset, h - inset), Offset(-1f, 0f), Offset(0f, -1f)),
    )
    for ((anchor, dirX, dirY) in corners) {
        val path = Path().apply {
            moveTo(anchor.x + dirX.x * arm, anchor.y + dirX.y * arm)
            lineTo(anchor.x, anchor.y)
            lineTo(anchor.x + dirY.x * arm, anchor.y + dirY.y * arm)
        }
        drawPath(
            path = path,
            color = AccentTeal.copy(alpha = 0.14f * bracketAlpha),
            style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = path,
            color = AccentTealLight.copy(alpha = bracketAlpha),
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }

    // Frame border.
    drawRoundRect(
        color = BorderTeal.copy(alpha = 0.42f),
        topLeft = Offset(0.5f, 0.5f),
        size = Size(w - 1f, h - 1f),
        cornerRadius = CornerRadius(32.dp.toPx()),
        style = Stroke(width = 1.dp.toPx()),
    )
}

// ─── Palette ─────────────────────────────────────────────────────────────────

private val StageVoid = Color(0xFF03100F)
private val StageDeep = Color(0xFF071B1B)
private val CopperDark = Color(0xFF4C2E1E)
private val CopperMid = Color(0xFF9A5F3C)
private val CopperLight = Color(0xFFE7B48A)
private val GoldMid = Color(0xFFC99A4E)
private val GoldLight = Color(0xFFF2D9A0)
private val AccentTeal = Color(0xFF2DD4BF)
private val AccentTealLight = Color(0xFF7BF7FF)
private val CyanGlow = Color(0xFFB4FBFF)
private val ProbeViolet = Color(0xFFA78BFA)
private val WarmCore = Color(0xFFFFD4A1)
private val TextMuted = Color(0xFF9FB3B0)
private val BorderTeal = Color(0xFF3E6F6E)

// Constant brushes in normalized unit space: created once, reused every frame
// (no per-frame shader allocation on the hot path).
private val CopperWireBrush: Brush = Brush.linearGradient(
    colors = listOf(CopperDark, CopperMid, CopperLight, CopperMid),
    start = Offset(-1.2f, -1.2f),
    end = Offset(1.2f, 1.2f),
)
private val CopperRibbonBrush: Brush = Brush.linearGradient(
    colors = listOf(CopperDark, CopperMid, CopperLight, CopperMid, CopperDark),
    start = Offset(-1.2f, 0f),
    end = Offset(1.2f, 0f),
)
private val FlexSubstrateBrush: Brush = Brush.linearGradient(
    colors = listOf(Color(0xFF07191A), Color(0xFF0A2526), Color(0xFF041011)),
    start = Offset(-1.4f, -1.4f),
    end = Offset(1.4f, 1.4f),
)
private val PcbSubstrateBrush: Brush = Brush.linearGradient(
    colors = listOf(Color(0xFF06191A), Color(0xFF0A2A29), Color(0xFF051314)),
    start = Offset(-1.4f, -1.4f),
    end = Offset(1.4f, 1.4f),
)
private val CoreSubstrateBrush: Brush = Brush.linearGradient(
    colors = listOf(Color(0xFF041314), Color(0xFF072021), Color(0xFF030C0D)),
    start = Offset(-1.4f, -1.4f),
    end = Offset(1.4f, 1.4f),
)
private val BoardPoolLeftBrush: Brush = Brush.radialGradient(
    colors = listOf(Color(0xFF1B5654).copy(alpha = 0.55f), Color.Transparent),
    center = Offset(-0.35f, -0.45f),
    radius = 0.85f,
)
private val BoardPoolRightBrush: Brush = Brush.radialGradient(
    colors = listOf(Color(0xFF0D3B3A).copy(alpha = 0.5f), Color.Transparent),
    center = Offset(0.55f, 0.6f),
    radius = 0.9f,
)
private val CoreBloomBrush: Brush = Brush.radialGradient(
    colors = listOf(
        WarmCore.copy(alpha = 0.32f),
        AccentTeal.copy(alpha = 0.16f),
        Color.Transparent,
    ),
    center = Offset.Zero,
    radius = 0.9f,
)
private val DieFaceBrush: Brush = Brush.radialGradient(
    colors = listOf(WarmCore.copy(alpha = 0.34f), Color(0xFF1C4A46).copy(alpha = 0.85f), Color(0xFF0A1B1C)),
    center = Offset.Zero,
    radius = 0.26f,
)
private val CoreHotspotBrush: Brush = Brush.radialGradient(
    colors = listOf(Color.White.copy(alpha = 0.45f), WarmCore.copy(alpha = 0.22f), Color.Transparent),
    center = Offset.Zero,
    radius = 0.16f,
)

// ─── Precomputed normalized geometry (built once, drawn many) ────────────────

private data class UnitTrace(val points: List<Offset>, val weight: Float)

private data class UnitVia(val center: Offset, val radius: Float)

private data class UnitComp(val topLeft: Offset, val size: Size, val kind: Int)

private data class UnitBus(val outer: Offset, val inner: Offset, val weight: Float)

private data class UnitPulse(val traceIndex: Int, val speed: Float, val offset: Float)

private data class UnitProbe(val busIndex: Int, val speed: Float, val offset: Float, val violet: Boolean)

private data class DustMote(
    val x: Float,
    val y: Float,
    val radius: Float,
    val phase: Float,
    val driftSpeed: Float,
    val twinkleSpeed: Float,
)

private val pcbTraces: List<UnitTrace> = run {
    val rnd = Random(0x51C7)
    buildList {
        repeat(34) {
            var x = -0.95f + rnd.nextFloat() * 1.9f
            var y = -0.95f + rnd.nextFloat() * 1.9f
            val points = mutableListOf(Offset(x, y))
            var horizontal = rnd.nextBoolean()
            repeat(4) {
                val length = 0.14f + rnd.nextFloat() * 0.34f
                val sign = if (rnd.nextFloat() < 0.5f) -1f else 1f
                if (horizontal) x += length * sign else y += length * sign
                points += Offset(x, y)
                horizontal = !horizontal
            }
            add(UnitTrace(points, 0.0032f + rnd.nextFloat() * 0.0042f))
        }
    }
}

private val pcbVias: List<UnitVia> = run {
    val rnd = Random(0x7A22)
    List(46) {
        UnitVia(
            center = Offset(-1.0f + rnd.nextFloat() * 2.0f, -1.0f + rnd.nextFloat() * 2.0f),
            radius = 0.006f + rnd.nextFloat() * 0.007f,
        )
    }
}

private val pcbComponents: List<UnitComp> = run {
    val rnd = Random(0xC0DE)
    buildList {
        repeat(16) {
            val w = 0.03f + rnd.nextFloat() * 0.055f
            val h = 0.02f + rnd.nextFloat() * 0.045f
            add(
                UnitComp(
                    topLeft = Offset(-0.95f + rnd.nextFloat() * 1.75f, -0.95f + rnd.nextFloat() * 1.75f),
                    size = Size(w, h),
                    kind = if (rnd.nextFloat() < 0.3f) 1 else 0,
                ),
            )
        }
        // Two bigger IC packages.
        add(UnitComp(Offset(-0.62f, 0.30f), Size(0.16f, 0.14f), 1))
        add(UnitComp(Offset(0.48f, -0.62f), Size(0.14f, 0.12f), 1))
    }
}

private val pcbPulses: List<UnitPulse> = listOf(
    UnitPulse(traceIndex = 2, speed = 0.16f, offset = 0.00f),
    UnitPulse(traceIndex = 9, speed = 0.21f, offset = 0.35f),
    UnitPulse(traceIndex = 17, speed = 0.13f, offset = 0.70f),
    UnitPulse(traceIndex = 25, speed = 0.19f, offset = 0.15f),
    UnitPulse(traceIndex = 31, speed = 0.11f, offset = 0.55f),
)

private val flexCables: List<UnitTrace> = run {
    val rnd = Random(0xF1E7)
    buildList {
        repeat(4) { index ->
            val baseX = -0.62f + index * 0.42f
            val amplitude = 0.07f + rnd.nextFloat() * 0.10f
            val points = (0..14).map { step ->
                val y = -1.15f + step * (2.3f / 14f)
                Offset(
                    baseX + sin(step * 0.55f + index * 1.3f) * amplitude,
                    y + cos(step * 0.4f + index) * 0.03f,
                )
            }
            add(UnitTrace(points, if (index % 2 == 0) 0.075f else 0.034f))
        }
    }
}

private val flexWires: List<UnitTrace> = run {
    val rnd = Random(0x3C0D)
    buildList {
        repeat(7) { wireIndex ->
            val startX = -1.0f + rnd.nextFloat() * 2.0f
            val points = (0..9).map { step ->
                Offset(
                    startX + sin(step * 0.7f + wireIndex) * 0.10f,
                    -1.1f + step * (2.2f / 9f),
                )
            }
            add(UnitTrace(points, 0.004f + rnd.nextFloat() * 0.002f))
        }
    }
}

private val coreBuses: List<UnitBus> = (0 until 34).map { index ->
    val angle = index * (2f * PI.toFloat() / 34f) + 0.11f
    UnitBus(
        outer = Offset(cos(angle) * 1.30f, sin(angle) * 1.30f),
        inner = Offset(cos(angle) * 0.205f, sin(angle) * 0.205f),
        weight = if (index % 3 == 0) 0.0055f else 0.0035f,
    )
}

private val corePads: List<Pair<Offset, Float>> = (0 until 34).map { index ->
    val angle = index * (2f * PI.toFloat() / 34f) + 0.11f
    Offset(cos(angle) * 0.255f, sin(angle) * 0.255f) to 0.011f
}

private val coreProbes: List<UnitProbe> = listOf(
    UnitProbe(busIndex = 1, speed = 0.20f, offset = 0.00f, violet = false),
    UnitProbe(busIndex = 4, speed = 0.26f, offset = 0.30f, violet = true),
    UnitProbe(busIndex = 8, speed = 0.16f, offset = 0.65f, violet = false),
    UnitProbe(busIndex = 12, speed = 0.23f, offset = 0.15f, violet = false),
    UnitProbe(busIndex = 17, speed = 0.19f, offset = 0.52f, violet = true),
    UnitProbe(busIndex = 21, speed = 0.27f, offset = 0.08f, violet = false),
    UnitProbe(busIndex = 26, speed = 0.15f, offset = 0.78f, violet = false),
    UnitProbe(busIndex = 30, speed = 0.21f, offset = 0.40f, violet = true),
)

private val dustMotes: List<DustMote> = run {
    val rnd = Random(0xD057)
    List(26) {
        DustMote(
            x = -0.62f + rnd.nextFloat() * 1.24f,
            y = -0.58f + rnd.nextFloat() * 1.16f,
            radius = 0.0015f + rnd.nextFloat() * 0.0040f,
            phase = rnd.nextFloat() * 2f * PI.toFloat(),
            driftSpeed = 0.16f + rnd.nextFloat() * 0.35f,
            twinkleSpeed = 0.6f + rnd.nextFloat() * 1.4f,
        )
    }
}

@Preview(showBackground = true, widthDp = 358, heightDp = 300)
@Composable
private fun HardwareScanVisualizerIdlePreview() {
    Box(Modifier.fillMaxSize()) {
        HardwareScanVisualizer(
            progress = 0f,
            phaseText = "برای شروع اسکن آماده است",
            isScanning = false,
            completed = false,
            reduceMotion = true,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Preview(showBackground = true, widthDp = 358, heightDp = 300)
@Composable
private fun HardwareScanVisualizerCorePreview() {
    Box(Modifier.fillMaxSize()) {
        HardwareScanVisualizer(
            progress = 0.72f,
            phaseText = "تحلیل برنامه‌ها…",
            isScanning = true,
            completed = false,
            reduceMotion = true,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
