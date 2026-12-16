package app.hamsafar.android.feature.scanner

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Pure, testable camera model for [HardwareScanVisualizer].
 *
 * Everything is a function of the REAL scan progress (0f..1f) reported by
 * the WorkManager job — no invented values. The mapping is:
 *
 * ```
 * 0           0.20            0.85        1.0
 * |-- phone --|---- interior layers ----|-- phone --|
 *    dive-in      L1 → L2 → L3 fly-through   pull-out
 * ```
 *
 * [ScanCamera.travel] is a continuous camera depth in `0f..MAX_TRAVEL`:
 * layer *i* peaks around depth `i + 0.15f`. Reversing travel while the
 * progress climbs out of the interior phase reproduces the fly-through
 * backwards, so the animation always ends exactly where it began.
 */
internal object ScanTimeline {

    /** Progress where the interior view starts to appear. */
    const val INTERNAL_START = 0.17f

    /** Progress where the interior traversal ends. */
    const val INTERNAL_END = 0.85f

    /** Camera depth value at [INTERNAL_END] (index of the last layer + 0.75). */
    const val MAX_TRAVEL = 3.35f

    /** Per-layer centre depth inside [0, MAX_TRAVEL]. */
    val layerCenters = floatArrayOf(0.30f, 1.45f, 2.60f)

    /** Half-width of a layer's visible depth window. */
    private const val LAYER_HALF = 1.05f

    fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge0 == edge1) return if (x < edge0) 0f else 1f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Bell curve: 1 at [center], 0 at `center ± halfWidth`, smooth in between. */
    fun bell(x: Float, center: Float, halfWidth: Float): Float {
        if (halfWidth <= 0f) return if (x == center) 1f else 0f
        val d = (abs(x - center) / halfWidth).coerceIn(0f, 1f)
        val t = 1f - d
        return t * t * (3f - 2f * t)
    }

    /** Camera + phone state for a given real progress. */
    fun camera(progress: Float): ScanCamera {
        val p = progress.coerceIn(0f, 1f)

        // Zoom into the screen, then out of it at the end.
        val diveIn = smoothstep(0f, 0.20f, p)
        val diveOut = smoothstep(INTERNAL_END, 0.975f, p)
        val phoneAndInterior = p <= INTERNAL_END

        val phoneAlpha = if (phoneAndInterior) {
            1f - smoothstep(0.075f, 0.20f, p)
        } else {
            smoothstep(0.90f, 0.985f, p)
        }

        val phoneZoom = if (phoneAndInterior) {
            1f + 4.2f * diveIn
        } else {
            1f + 4.2f * (1f - diveOut)
        }

        val travel = if (p <= INTERNAL_END) {
            // smoothstep keeps the first (glass) and last (core) moments calm.
            val local = smoothstep(INTERNAL_START, INTERNAL_END, p)
            local * MAX_TRAVEL
        } else {
            MAX_TRAVEL * (1f - smoothstep(INTERNAL_END, 0.955f, p))
        }

        val internalAlpha = smoothstep(INTERNAL_START, INTERNAL_START + 0.055f, p) *
            (1f - smoothstep(0.855f, 0.93f, p))

        return ScanCamera(
            progress = p,
            phoneAlpha = phoneAlpha.coerceIn(0f, 1f),
            phoneZoom = phoneZoom,
            internalAlpha = internalAlpha.coerceIn(0f, 1f),
            travel = travel.coerceIn(0f, MAX_TRAVEL),
            // Bright moment when the camera pierces the glass / core glow.
            glassFlash = bell(p, 0.135f, 0.135f),
            coreFlash = bell(p, 0.79f, 0.14f),
            completionGlow = smoothstep(0.955f, 1f, p),
        )
    }

    /**
     * Fade/zoom/tilt of one interior layer at a given camera depth.
     * Alpha is 0 at both window edges (layer enters from distance and is
     * flown through), [ScanLayer.scale] grows from 0.62 to ~1.64 so the
     * camera feels like it passes through the plane.
     */
    fun layer(travel: Float, index: Int): ScanLayer {
        val center = layerCenters[index.coerceIn(0, layerCenters.lastIndex)]
        val x = ((travel - (center - LAYER_HALF)) / (2f * LAYER_HALF)).coerceIn(0f, 1f)
        val envelope = sin(PI.toFloat() * x).coerceIn(0f, 1f)
        val baseTilt = when (index) {
            0 -> 9f
            1 -> -7f
            else -> 5f
        }
        val swing = when (index) {
            0 -> -15f
            1 -> 13f
            else -> -9f
        }
        return ScanLayer(
            alpha = envelope,
            scale = 0.62f + 1.02f * x,
            tiltX = baseTilt + swing * x,
            travelX = (x - 0.5f) * 0.10f,
            travelY = (x - 0.5f) * 0.06f,
        )
    }
}

/** Camera / phone state produced by [ScanTimeline.camera]. */
internal data class ScanCamera(
    val progress: Float,
    val phoneAlpha: Float,
    val phoneZoom: Float,
    val internalAlpha: Float,
    val travel: Float,
    val glassFlash: Float,
    val coreFlash: Float,
    val completionGlow: Float,
)

/** One interior layer's presentation state produced by [ScanTimeline.layer]. */
internal data class ScanLayer(
    val alpha: Float,
    val scale: Float,
    val tiltX: Float,
    val travelX: Float,
    val travelY: Float,
)
