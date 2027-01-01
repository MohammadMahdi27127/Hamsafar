package app.hamsafar.android.core.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Responsive drawer width (sidebar repair): the sheet must be a fraction of
 * the available width, never a fixed size that eats small screens, and never
 * narrower than a comfortable minimum.
 */
class DrawerSizingTest {

    @Test
    fun smallPhoneGetsASafeMinimum() {
        // 320dp-wide phones: 80% would be 256dp; never below the 240dp floor.
        assertTrue(DrawerSizing.widthDp(300) >= 240)
        assertEquals(256, DrawerSizing.widthDp(320))
    }

    @Test
    fun typicalPhoneUsesAboutEightyPercent() {
        assertEquals(288, DrawerSizing.widthDp(360))
        assertEquals(296, DrawerSizing.widthDp(370))
    }

    @Test
    fun largePhoneIsCapped() {
        assertEquals(304, DrawerSizing.widthDp(411))
        assertEquals(304, DrawerSizing.widthDp(600))
    }

    @Test
    fun invalidWidthFallsBackSafely() {
        assertEquals(288, DrawerSizing.widthDp(0))
        assertEquals(288, DrawerSizing.widthDp(-1))
    }

    @Test
    fun widthNeverExceedsAvailableScreen() {
        for (screen in listOf(240, 280, 300, 320, 360, 411, 480)) {
            assertTrue(
                "drawer wider than screen at $screen",
                DrawerSizing.widthDp(screen) <= screen,
            )
        }
    }
}
