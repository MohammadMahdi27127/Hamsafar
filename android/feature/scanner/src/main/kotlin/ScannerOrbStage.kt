package app.hamsafar.android.feature.scanner

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Animated AI-network sphere stage (single Canvas, one shared clock).
 *
 * Everything is drawn in one [Canvas] back-to-front: radial frame
 * background, twinkling stars, pulsing corner brackets, HUD rings,
 * tilted orbits, the sphere with its true 3D-projected node network
 * (14 nodes, meridians/parallels polylines, neighbour links), the
 * pulsing core, floating molecules and the scan line. [progressPercent]
 * is the only data input and always comes from the real WorkManager
 * scan job — this composable invents no numbers of its own.
 *
 * With reduce-motion on, the clock is frozen (static scene; the
 * progress ring still shows the real percent). Brushes are created
 * once per measured size inside drawWithCache; per-frame work is
 * transform/projection math over precomputed unit vectors only.
 */
@Composable
fun ScanOrbStage(
    progressPercent: Int,
    phaseText: String,
    isRunning: Boolean,
    completed: Boolean,
    reduceMotion: Boolean? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val reduced = reduceMotion ?: remember(context) { systemReduceMotion(context) }

    var timeSeconds by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(reduced) {
        if (reduced) return@LaunchedEffect
        var startNanos = -1L
        while (true) {
            withFrameNanos { frame ->
                if (startNanos < 0L) startNanos = frame
                timeSeconds = (frame - startNanos) / 1_000_000_000f
            }
        }
    }

    val percent = progressPercent.coerceIn(0, 100)
    Box(modifier = modifier) {
        Canvas(
            modifier = Modifier.fillMaxSize()
                .semantics {
                    contentDescription = "انیمیشن کره اسکن: ${faNum(percent)}٪ — $phaseText"
                }
                .drawWithCache {
                    val center = Offset(size.width / 2f, size.height * 0.38f)
                    val sphereR = 62.dp.toPx()
                    val brushes = OrbBrushes(
                        background = Brush.radialGradient(
                            0f to OrbBgTop,
                            0.42f to OrbBgMid,
                            1f to OrbBgBottom,
                            center = center,
                            radius = max(size.width, size.height) * 0.9f,
                        ),
                        sphereGlow = Brush.radialGradient(
                            colors = listOf(
                                OrbSphereMid.copy(alpha = 0.38f),
                                OrbProgressEnd.copy(alpha = 0.16f),
                                Color.Transparent,
                            ),
                            center = center,
                            radius = sphereR * 1.5f,
                        ),
                        sphere = Brush.radialGradient(
                            0f to OrbSphereLight.copy(alpha = 0.55f),
                            0.55f to OrbSphereMid,
                            1f to OrbSphereEdge,
                            center = Offset(center.x - sphereR * 0.35f, center.y - sphereR * 0.35f),
                            radius = sphereR * 1.45f,
                        ),
                        progressSweep = Brush.sweepGradient(
                            colors = listOf(OrbProgressStart, OrbProgressEnd),
                            center = center,
                        ),
                        coreUnit = Brush.radialGradient(
                            0f to Color.White,
                            0.35f to OrbCorePink,
                            0.65f to OrbCorePurple,
                            1f to Color.Transparent,
                            center = Offset.Zero,
                            radius = 1f,
                        ),
                        nodeUnits = OrbNodeColors.map { nodeColor ->
                            Brush.radialGradient(
                                0f to Color.White,
                                0.45f to nodeColor,
                                1f to Color.Transparent,
                                center = Offset.Zero,
                                radius = 1f,
                            )
                        },
                        whiteGlowUnit = Brush.radialGradient(
                            colors = listOf(
                                Color.White,
                                Color.White.copy(alpha = 0.55f),
                                Color.Transparent,
                            ),
                            center = Offset.Zero,
                            radius = 1f,
                        ),
                    )
                    onDrawBehind {
                        val t = if (reduced) 0f else timeSeconds
                        drawOrbScene(
                            t = t,
                            progressPercent = percent,
                            isRunning = isRunning && !reduced,
                            brushes = brushes,
                        )
                    }
                }
        ) {}

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
        ) {
            Text(
                text = "${faNum(percent)}٪",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                style = TextStyle(
                    shadow = Shadow(color = OrbProgressStart, blurRadius = 12f),
                ),
            )
            AnimatedContent(
                targetState = phaseText,
                transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(300)) },
                label = "phase",
            ) { text ->
                Text(
                    text = text,
                    color = if (completed) Color.White else OrbPhaseText,
                    fontSize = 13.sp,
                    fontWeight = if (completed) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}

/**
 * System reduced-motion proxy: animator duration scale set to 0
 * (Developer options / accessibility tooling) forzes decorative
 * animation clocks like this stage's.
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

// ─── Scene ────────────────────────────────────────────────────────────────────

private val OrbBgTop = Color(0xFF1E2FA8)
private val OrbBgMid = Color(0xFF0C1450)
private val OrbBgBottom = Color(0xFF050818)
private val OrbBorderBlue = Color(0xFF8296FF)
private val OrbBracketBlue = Color(0xFF7AA2FF)
private val OrbGridBlue = Color(0xFF96BEFF)
private val OrbProgressStart = Color(0xFF5B8CFF)
private val OrbProgressEnd = Color(0xFFC07CFF)
private val OrbTurquoise = Color(0xFF2DD4BF)
private val OrbPhaseText = Color(0xFFB8C6FF)
private val OrbSphereLight = Color(0xFFAACDFF)
private val OrbSphereMid = Color(0xFF325AFF)
private val OrbSphereEdge = Color(0xFF141E8C)
private val OrbCorePink = Color(0xFFFFC2FF)
private val OrbCorePurple = Color(0xFF9A66FF)
private val OrbScanBlue = Color(0xFF78AAFF)
private val OrbScanBright = Color(0xFFAACDFF)
private val OrbNodeColors = listOf(
    Color(0xFF7CC4FF),
    Color(0xFFB58CFF),
    Color(0xFFC79BFF),
)

private class OrbBrushes(
    val background: Brush,
    val sphereGlow: Brush,
    val sphere: Brush,
    val progressSweep: Brush,
    val coreUnit: Brush,
    val nodeUnits: List<Brush>,
    val whiteGlowUnit: Brush,
)

private data class Vec3(val x: Float, val y: Float, val z: Float)

private data class Projected(val point: Offset, val zNorm: Float, val scale: Float)

private data class OrbStar(val x: Float, val y: Float, val radiusDp: Float, val phase: Float)

private val orbStars: List<OrbStar> = Random(0x5CA1).let { rnd ->
    List(40) {
        OrbStar(
            x = rnd.nextFloat(),
            y = rnd.nextFloat(),
            radiusDp = 0.8f + rnd.nextFloat() * 1.4f,
            phase = rnd.nextFloat() * 2f * PI.toFloat(),
        )
    }
}

private data class SphereNode(val unit: Vec3, val colorIndex: Int)

private val sphereNodes: List<SphereNode> = buildList {
    fun add(lat: Float, lon: Float) {
        val idx = size
        add(SphereNode(latLonVec(lat, lon), idx % OrbNodeColors.size))
    }
    listOf(0f, 60f, 120f, 180f, 240f, 300f).forEach { add(0f, it) } // equator
    listOf(0f, 120f, 240f).forEach { add(30f, it) }                  // +30 latitude
    listOf(60f, 180f, 300f).forEach { add(-30f, it) }                // -30 latitude
    add(90f, 0f)                                                     // north pole
    add(-90f, 0f)                                                    // south pole
}

/** Node pairs at most 60° apart on the unit sphere (rotation-invariant). */
private val neighbourPairs: List<Pair<Int, Int>> = buildList {
    for (i in sphereNodes.indices) {
        for (j in i + 1 until sphereNodes.size) {
            val a = sphereNodes[i].unit
            val b = sphereNodes[j].unit
            val dot = a.x * b.x + a.y * b.y + a.z * b.z
            if (dot >= 0.5f) add(i to j)
        }
    }
}

private data class MoleculeSpec(
    val xFrac: Float,
    val yFrac: Float,
    val periodSec: Float,
    val phase: Float,
    val colorIndex: Int,
)

private val moleculeSpecs = listOf(
    MoleculeSpec(0.15f, 0.26f, 5f, 0f, 1),
    MoleculeSpec(0.85f, 0.24f, 6f, 1.7f, 0),
    MoleculeSpec(0.13f, 0.62f, 7f, 3.1f, 0),
    MoleculeSpec(0.87f, 0.65f, 8f, 4.4f, 1),
)

private val moleculeOffsetsDp = listOf(0f to 0f, 11f to -7f, 19f to 3f)
private val moleculeNodeRadiiDp = listOf(5f, 3.5f, 4.5f)

private fun rad(deg: Float): Float = deg * PI.toFloat() / 180f

private fun latLonVec(latDeg: Float, lonDeg: Float): Vec3 {
    val lat = rad(latDeg)
    val lon = rad(lonDeg)
    val c = cos(lat)
    return Vec3(c * cos(lon), sin(lat), c * sin(lon))
}

private fun rotateY(v: Vec3, deg: Float): Vec3 {
    val r = rad(deg)
    val c = cos(r)
    val s = sin(r)
    return Vec3(v.x * c + v.z * s, v.y, -v.x * s + v.z * c)
}

private fun rotateX(v: Vec3, deg: Float): Vec3 {
    val r = rad(deg)
    val c = cos(r)
    val s = sin(r)
    return Vec3(v.x, v.y * c - v.z * s, v.y * s + v.z * c)
}

private fun rotateZ(v: Vec3, deg: Float): Vec3 {
    val r = rad(deg)
    val c = cos(r)
    val s = sin(r)
    return Vec3(v.x * c - v.y * s, v.x * s + v.y * c, v.z)
}

private fun frac(value: Float): Float = value - floor(value)

private fun DrawScope.projectSphere(v: Vec3, center: Offset, radiusPx: Float): Projected {
    val d = radiusPx * 3.2f
    val scale = d / (d - v.z * radiusPx)
    return Projected(
        point = Offset(
            center.x + v.x * radiusPx * scale,
            center.y - v.y * radiusPx * scale,
        ),
        zNorm = v.z,
        scale = scale,
    )
}

private fun DrawScope.drawOrbScene(
    t: Float,
    progressPercent: Int,
    isRunning: Boolean,
    brushes: OrbBrushes,
) {
    val w = size.width
    val h = size.height
    val center = Offset(w / 2f, h * 0.38f)
    val sphereR = 62.dp.toPx()

    // 2) Frame background
    drawRect(brush = brushes.background, size = size)

    // 3.a) Stars (seeded, 3.2s twinkle)
    for (star in orbStars) {
        val twinkle = 0.5f + 0.5f * sin(2f * PI.toFloat() * t / 3.2f + star.phase)
        val alpha = (0.35f + 0.65f * twinkle) * 0.85f
        drawCircle(
            color = Color.White.copy(alpha = alpha),
            radius = star.radiusDp.dp.toPx(),
            center = Offset(star.x * w, star.y * h),
        )
    }

    // 3.b) Corner brackets (2.4s pulse, scale 0.92..1)
    val bracketPulse = 0.5f + 0.5f * sin(2f * PI.toFloat() * t / 2.4f - PI.toFloat() / 2f)
    val bracketScale = 0.92f + 0.08f * bracketPulse
    val bracketAlpha = 0.45f + 0.55f * bracketPulse
    val inset = 14.dp.toPx()
    val arm = 24.dp.toPx() * bracketScale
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
            color = OrbBracketBlue.copy(alpha = 0.20f * bracketAlpha),
            style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = path,
            color = OrbBracketBlue.copy(alpha = bracketAlpha),
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }

    // 3.c) HUD rings
    val hud116 = 116.dp.toPx()
    val hudStart = -90f + 360f * frac(t / 40f)
    for (i in 0 until 36) {
        drawArc(
            color = OrbBorderBlue.copy(alpha = 0.8f),
            startAngle = hudStart + i * 10f,
            sweepAngle = 4f,
            useCenter = false,
            topLeft = Offset(center.x - hud116, center.y - hud116),
            size = Size(hud116 * 2f, hud116 * 2f),
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
        )
    }
    val hud110 = 110.dp.toPx()
    drawCircle(
        color = OrbGridBlue.copy(alpha = 0.30f),
        radius = hud110,
        center = center,
        style = Stroke(width = 1.dp.toPx()),
    )
    val hud100 = 100.dp.toPx()
    drawArc(
        color = OrbProgressEnd.copy(alpha = 0.75f),
        startAngle = -90f - 360f * frac(t / 18f),
        sweepAngle = 70f,
        useCenter = false,
        topLeft = Offset(center.x - hud100, center.y - hud100),
        size = Size(hud100 * 2f, hud100 * 2f),
        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
    )
    if (progressPercent > 0) {
        // Glow pass, then the crisp sweep-gradient arc.
        drawArc(
            brush = brushes.progressSweep,
            startAngle = -90f,
            sweepAngle = progressPercent * 3.6f,
            useCenter = false,
            topLeft = Offset(center.x - hud110, center.y - hud110),
            size = Size(hud110 * 2f, hud110 * 2f),
            alpha = 0.18f,
            style = Stroke(width = 9.dp.toPx(), cap = StrokeCap.Round),
        )
        drawArc(
            brush = brushes.progressSweep,
            startAngle = -90f,
            sweepAngle = progressPercent * 3.6f,
            useCenter = false,
            topLeft = Offset(center.x - hud110, center.y - hud110),
            size = Size(hud110 * 2f, hud110 * 2f),
            style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round),
        )
    }

    // 3.d) Big turquoise orbit behind the sphere (tilt 80°, 22s precession)
    drawOrbitSegments(
        center = center,
        radiusPx = 126.dp.toPx(),
        tiltDeg = 80f,
        precessionDeg = 360f * frac(t / 22f),
        color = OrbTurquoise,
        nodeAngleDeg = null,
        widthPx = 2.5.dp.toPx(),
        frontOnly = false,
        backOnly = false,
        baseAlpha = 0.85f,
    )

    // 3.e/f) Front orbits: back segments before the sphere, front after.
    val blueRadius = 118.dp.toPx()
    val blueTilt = 72f
    val bluePrecession = 360f * frac(t / 14f)
    val blueNode = 360f * frac(t / 5f)
    val purpleRadius = 104.dp.toPx()
    val purpleTilt = 62f
    val purplePrecession = -360f * frac(t / 18f)
    val purpleNode = -360f * frac(t / 3.4f)
    drawOrbitSegments(
        center, blueRadius, blueTilt, bluePrecession,
        OrbProgressStart, blueNode, 2.5.dp.toPx(), frontOnly = false, backOnly = true, baseAlpha = 1f,
    )
    drawOrbitSegments(
        center, purpleRadius, purpleTilt, purplePrecession,
        OrbProgressEnd, purpleNode, 2.5.dp.toPx(), frontOnly = false, backOnly = true, baseAlpha = 1f,
    )

    // 3.c) Sphere glow + sphere
    drawCircle(brush = brushes.sphereGlow, radius = sphereR * 1.5f, center = center)
    drawCircle(brush = brushes.sphere, radius = sphereR, center = center)

    // 3.e) Core (46dp at 0%, scaled by 0.7 + percent * 0.006, 1.8s pulse)
    val coreRadius = 23.dp.toPx() * (0.7f + progressPercent * 0.006f)
    val coreAlpha = 0.89f + 0.11f * sin(2f * PI.toFloat() * t / 1.8f)
    withTransform({
        translate(center.x, center.y)
        scale(coreRadius, coreRadius, Offset.Zero)
    }) {
        drawCircle(brush = brushes.coreUnit, radius = 1f, center = Offset.Zero, alpha = coreAlpha)
    }

    // 3.d) Network: meridians, parallels, neighbour links, then nodes.
    val rotYDeg = 360f * frac(t / 16f)
    fun projectedNode(node: SphereNode): Projected {
        val rotated = rotateZ(rotateX(rotateY(node.unit, rotYDeg), 18f), 10f)
        return projectSphere(rotated, center, sphereR)
    }
    val projectedNodes = sphereNodes.map { projectedNode(it) }

    fun drawGridLine(points: List<Projected>) {
        for (i in 0 until points.lastIndex) {
            val a = points[i]
            val b = points[i + 1]
            val front = (a.zNorm + b.zNorm) / 2f > 0f
            drawLine(
                color = OrbGridBlue.copy(alpha = if (front) 0.60f else 0.20f),
                start = a.point,
                end = b.point,
                strokeWidth = 1.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }

    // Three meridians (lon 0/60/120), 64 segments each.
    for (lon in listOf(0f, 60f, 120f)) {
        val pts = (0..64).map { s ->
            projectedNode(SphereNode(latLonVec(-90f + 180f * s / 64f, lon), 0))
        }
        drawGridLine(pts)
    }
    // Three parallels (lat 0/+30/-30), 64 segments each.
    for (lat in listOf(0f, 30f, -30f)) {
        val pts = (0..64).map { s ->
            projectedNode(SphereNode(latLonVec(lat, 360f * s / 64f), 0))
        }
        drawGridLine(pts)
    }
    // Thin links between neighbouring nodes (angular distance <= 60°).
    for ((i, j) in neighbourPairs) {
        val a = projectedNodes[i]
        val b = projectedNodes[j]
        val avgZ = (a.zNorm + b.zNorm) / 2f
        val alpha = 0.22f + 0.38f * ((avgZ + 1f) / 2f)
        drawLine(
            color = OrbGridBlue.copy(alpha = alpha),
            start = a.point,
            end = b.point,
            strokeWidth = 1.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
    // Nodes back-to-front; front nodes larger and fully opaque.
    projectedNodes
        .mapIndexed { index, projected -> projected to sphereNodes[index].colorIndex }
        .sortedBy { it.first.zNorm }
        .forEach { (projected, colorIndex) ->
            val diameterDp = 9f + 4f * ((projected.zNorm + 1f) / 2f)
            val radiusPx = (diameterDp / 2f).dp.toPx() * projected.scale
            val alpha = if (projected.zNorm > 0f) 1f else 0.35f
            withTransform({
                translate(projected.point.x, projected.point.y)
                scale(radiusPx, radiusPx, Offset.Zero)
            }) {
                drawCircle(
                    brush = brushes.nodeUnits[colorIndex],
                    radius = 1f,
                    center = Offset.Zero,
                    alpha = alpha,
                )
            }
        }

    // 4) Floating molecules
    drawMolecules(t = t, width = w, height = h, brushes = brushes)

    // 3.f) Front-orbit front segments + their glowing nodes.
    drawOrbitSegments(
        center, blueRadius, blueTilt, bluePrecession,
        OrbProgressStart, blueNode, 2.5.dp.toPx(), frontOnly = true, backOnly = false, baseAlpha = 1f,
    )
    drawOrbitSegments(
        center, purpleRadius, purpleTilt, purplePrecession,
        OrbProgressEnd, purpleNode, 2.5.dp.toPx(), frontOnly = true, backOnly = false, baseAlpha = 1f,
    )
    drawOrbitNode(center, blueRadius, blueTilt, bluePrecession, blueNode, brushes)
    drawOrbitNode(center, purpleRadius, purpleTilt, purplePrecession, purpleNode, brushes)

    // 5) Scan line (3.6s sweep, only while a real scan is running)
    if (isRunning) {
        val band = 60.dp.toPx()
        val phase = frac(t / 3.6f)
        val y = -band + phase * (h + band * 2f)
        val fade = sin(PI.toFloat() * phase).coerceIn(0f, 1f)
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    OrbScanBlue.copy(alpha = 0.26f * fade),
                ),
                startY = y - band,
                endY = y,
            ),
            topLeft = Offset(0f, y - band),
            size = Size(w, band),
        )
        drawLine(
            color = OrbScanBright.copy(alpha = 0.85f * fade),
            start = Offset(0f, y),
            end = Offset(w, y),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }

    // Frame border (1dp, #8296FF at 40%, 32dp corners)
    drawRoundRect(
        color = OrbBorderBlue.copy(alpha = 0.40f),
        topLeft = Offset(0.5f, 0.5f),
        size = Size(w - 1f, h - 1f),
        cornerRadius = CornerRadius(32.dp.toPx()),
        style = Stroke(width = 1.dp.toPx()),
    )
}

private fun DrawScope.orbitPoint(
    angleDeg: Float,
    radiusPx: Float,
    tiltDeg: Float,
    precessionDeg: Float,
    center: Offset,
): Pair<Offset, Float> {
    val a = rad(angleDeg)
    val local = Vec3(cos(a) * radiusPx, sin(a) * radiusPx, 0f)
    val tilted = rotateZ(rotateX(local, tiltDeg), precessionDeg)
    return Offset(center.x + tilted.x, center.y + tilted.y) to tilted.z
}

private fun DrawScope.drawOrbitSegments(
    center: Offset,
    radiusPx: Float,
    tiltDeg: Float,
    precessionDeg: Float,
    color: Color,
    nodeAngleDeg: Float?,
    widthPx: Float,
    frontOnly: Boolean,
    backOnly: Boolean,
    baseAlpha: Float,
) {
    val segments = 72
    var prev = orbitPoint(0f, radiusPx, tiltDeg, precessionDeg, center)
    for (i in 1..segments) {
        val angle = i * 360f / segments
        val current = orbitPoint(angle, radiusPx, tiltDeg, precessionDeg, center)
        val midAngle = angle - 180f / segments
        val midZ = (prev.second + current.second) / 2f
        val visible = (!frontOnly || midZ >= 0f) && (!backOnly || midZ < 0f)
        if (visible) {
            var alpha = baseAlpha
            if (nodeAngleDeg != null) {
                val behind = (((nodeAngleDeg - midAngle) % 360f) + 360f) % 360f / 360f
                alpha *= (1f - behind) * (1f - behind) * 0.92f + 0.08f
            }
            if (midZ < 0f) alpha *= 0.5f
            drawLine(
                color = color.copy(alpha = alpha.coerceIn(0f, 1f)),
                start = prev.first,
                end = current.first,
                strokeWidth = widthPx,
                cap = StrokeCap.Round,
            )
        }
        prev = current
    }
}

private fun DrawScope.drawOrbitNode(
    center: Offset,
    radiusPx: Float,
    tiltDeg: Float,
    precessionDeg: Float,
    nodeAngleDeg: Float,
    brushes: OrbBrushes,
) {
    val (point, z) = orbitPoint(nodeAngleDeg, radiusPx, tiltDeg, precessionDeg, center)
    if (z < 0f) return // behind the sphere: the glow would lie over it
    val glowRadius = 13.dp.toPx()
    withTransform({
        translate(point.x, point.y)
        scale(glowRadius, glowRadius, Offset.Zero)
    }) {
        drawCircle(brush = brushes.whiteGlowUnit, radius = 1f, center = Offset.Zero, alpha = 0.9f)
    }
    drawCircle(color = Color.White, radius = 4.dp.toPx(), center = point)
}

private fun DrawScope.drawMolecules(
    t: Float,
    width: Float,
    height: Float,
    brushes: OrbBrushes,
) {
    for (spec in moleculeSpecs) {
        val bobPhase = 2f * PI.toFloat() * t / spec.periodSec + spec.phase
        val bobX = sin(bobPhase) * 3.dp.toPx()
        val bobY = cos(bobPhase) * 4.dp.toPx()
        val sway = sin(bobPhase * 0.7f) * 0.15f
        val rot = spec.phase + sway
        val rc = cos(rot)
        val rs = sin(rot)
        val baseX = spec.xFrac * width + bobX
        val baseY = spec.yFrac * height + bobY
        val points = moleculeOffsetsDp.map { (dxDp, dyDp) ->
            val dx = dxDp.dp.toPx()
            val dy = dyDp.dp.toPx()
            Offset(baseX + dx * rc - dy * rs, baseY + dx * rs + dy * rc)
        }
        val lineColor = OrbNodeColors[spec.colorIndex]
        for (i in 0 until points.lastIndex) {
            drawLine(
                color = lineColor.copy(alpha = 0.65f),
                start = points[i],
                end = points[i + 1],
                strokeWidth = 1.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        points.forEachIndexed { index, point ->
            val radiusPx = moleculeNodeRadiiDp[index].dp.toPx()
            withTransform({
                translate(point.x, point.y)
                scale(radiusPx, radiusPx, Offset.Zero)
            }) {
                drawCircle(
                    brush = brushes.nodeUnits[(spec.colorIndex + index) % OrbNodeColors.size],
                    radius = 1f,
                    center = Offset.Zero,
                    alpha = 0.95f,
                )
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 300)
@Composable
private fun ScanOrbStagePreview() {
    ScanOrbStage(
        progressPercent = 68,
        phaseText = "تحلیل برنامه‌ها…",
        isRunning = true,
        completed = false,
        reduceMotion = true,
        modifier = Modifier.size(358.dp, 300.dp),
    )
}
