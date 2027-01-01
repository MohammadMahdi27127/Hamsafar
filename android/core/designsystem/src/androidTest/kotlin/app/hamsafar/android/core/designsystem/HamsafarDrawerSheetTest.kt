package app.hamsafar.android.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Device/emulator validation of the repaired navigation drawer:
 * responsive width, scrollable navigation, Settings reachability, RTL.
 */
@RunWith(AndroidJUnit4::class)
class HamsafarDrawerSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private fun setDrawer(currentRoute: String = "planner", onNavigate: (String) -> Unit = {}) {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Box(Modifier.fillMaxSize()) {
                    HamsafarDrawerSheet(
                        currentRoute = currentRoute,
                        onNavigate = onNavigate,
                        isOpen = false,
                    )
                }
            }
        }
    }

    @Test
    fun sheetWidthIsBoundedAndResponsive() {
        setDrawer()
        val bounds = compose.onNodeWithTag("hamsafar-drawer-sheet").fetchSemanticsNode().boundsInRoot
        val widthDp = with(compose.density) { bounds.width.toDp() }
        assertTrue("drawer too narrow: $widthDp", widthDp >= 240.dp)
        assertTrue("drawer too wide: $widthDp", widthDp <= 304.dp)
    }

    @Test
    fun settingsIsReachableByScrollingAndNavigates() {
        var navigated: String? = null
        setDrawer(onNavigate = { navigated = it })

        // Every destination remains present.
        for (label in listOf("صفحه اصلی", "کارهای من", "تنظیمات")) {
            compose.onNodeWithText(label).assertExists()
        }

        // Settings is the lowest destination: it must be scrollable into view
        // (never clipped) and must emit its route when tapped.
        compose.onNodeWithText("تنظیمات").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("تنظیمات").performClick()
        assertEquals("settings", navigated)
    }

    @Test
    fun longPersianLabelsDoNotHideSettings() {
        setDrawer()
        compose.onNodeWithText("تاریخچه گفتگوها").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("تنظیمات").performScrollTo().assertIsDisplayed()
    }
}
