package app.hamsafar.android.feature.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The scan stage must stay locked to the real 0..100% progress: idle shows
 * exactly the phone, the interior only exists between the dive boundaries,
 * the camera depth advances monotonically inward and everything returns to
 * the initial phone view at 100%.
 */
class HardwareScanTimelineTest {

    @Test
    fun `zero progress shows the phone and no interior`() {
        val camera = ScanTimeline.camera(0f)
        assertEquals(1f, camera.phoneAlpha, 0.0001f)
        assertEquals(1f, camera.phoneZoom, 0.0001f)
        assertEquals(0f, camera.internalAlpha, 0.0001f)
        assertEquals(0f, camera.travel, 0.0001f)
        assertEquals(0f, camera.completionGlow, 0.0001f)
    }

    @Test
    fun `phone fades out during the dive and interior takes over`() {
        val camera = ScanTimeline.camera(0.25f)
        assertEquals(0f, camera.phoneAlpha, 0.0001f)
        assertEquals(1f, camera.internalAlpha, 0.0001f)
        assertTrue(camera.travel > 0f)
    }

    @Test
    fun `interior stays fully visible across the traversal phase`() {
        for (step in 0..20) {
            val progress = 0.23f + step * (0.60f / 20f)
            val camera = ScanTimeline.camera(progress)
            assertEquals("progress=$progress", 1f, camera.internalAlpha, 0.0001f)
            assertEquals("phone hidden at $progress", 0f, camera.phoneAlpha, 0.0001f)
        }
    }

    @Test
    fun `camera travel increases monotonically toward the core`() {
        var previous = -1f
        for (step in 0..100) {
            val progress = 0.17f + step * (0.68f / 100f)
            val travel = ScanTimeline.camera(progress).travel
            assertTrue("travel went backwards at $progress", travel >= previous - 0.0001f)
            previous = travel
        }
        assertEquals(
            ScanTimeline.MAX_TRAVEL,
            ScanTimeline.camera(ScanTimeline.INTERNAL_END).travel,
            0.0001f,
        )
    }

    @Test
    fun `full progress returns to the phone with a completion glow`() {
        val at100 = ScanTimeline.camera(1f)
        assertEquals(1f, at100.phoneAlpha, 0.0001f)
        assertEquals(1f, at100.phoneZoom, 0.0001f)
        assertEquals(0f, at100.internalAlpha, 0.0001f)
        assertEquals(0f, at100.travel, 0.005f)
        assertEquals(1f, at100.completionGlow, 0.0001f)

        val near100 = ScanTimeline.camera(0.99f)
        assertTrue(near100.phoneAlpha > 0.9f)
        assertTrue(near100.completionGlow > 0.8f)
    }

    @Test
    fun `progress is clamped to the unit range`() {
        val below = ScanTimeline.camera(-3f)
        val above = ScanTimeline.camera(7f)
        assertEquals(ScanTimeline.camera(0f), below)
        assertEquals(ScanTimeline.camera(1f), above)
    }

    @Test
    fun `each layer peaks at its own depth window`() {
        for (index in 0..2) {
            val center = ScanTimeline.layerCenters[index]
            val atCenter = ScanTimeline.layer(center, index)
            assertEquals("layer $index peak alpha", 1f, atCenter.alpha, 0.02f)
            assertTrue("layer $index scale grows", atCenter.scale > 1f)
            assertEquals(
                "layer $index fades before its window",
                0f,
                ScanTimeline.layer(center - 1.05f, index).alpha,
                0.02f,
            )
            assertEquals(
                "layer $index fades after its window",
                0f,
                ScanTimeline.layer(center + 1.05f, index).alpha,
                0.02f,
            )
        }
    }

    @Test
    fun `layers do not all overlap at the same depth`() {
        // At the first layer's centre the deepest layer must be invisible.
        assertEquals(0f, ScanTimeline.layer(ScanTimeline.layerCenters[0], 2).alpha, 0.02f)
        // At the last layer's centre the first layer must be invisible.
        assertEquals(0f, ScanTimeline.layer(ScanTimeline.layerCenters[2], 0).alpha, 0.02f)
    }

    @Test
    fun `layer envelope never exceeds one`() {
        for (index in 0..2) {
            var travel = 0f
            while (travel <= ScanTimeline.MAX_TRAVEL) {
                val layer = ScanTimeline.layer(travel, index)
                assertTrue(layer.alpha in 0f..1f)
                assertTrue(layer.scale > 0f)
                travel += 0.05f
            }
        }
    }
}
