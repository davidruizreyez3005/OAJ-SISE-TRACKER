package mx.sisetracker.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import mx.sisetracker.testing.saveScreenshot
import mx.sisetracker.ui.theme.SiseTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The five tabs on a narrow phone, in both themes. Screenshots with `SISE_SCREENSHOTS_DIR`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h640dp-xxhdpi")
class MainBarTest {
    @get:Rule
    val compose = createComposeRule()

    private fun check(name: String) {
        var opened: MainTab? = null
        compose.setContent {
            Column {
                listOf(false, true).forEach { dark ->
                    SiseTrackerTheme(darkTheme = dark) {
                        MainBar(MainTab.SENTENCIAS, unseen = 12, onOpen = { if (!dark) opened = it })
                    }
                }
            }
        }
        compose.onRoot().saveScreenshot(name)
        compose.onAllNodesWithText("Agenda")[0].assertIsDisplayed().performClick()
        assertEquals(MainTab.AGENDA, opened)
    }

    @Test
    fun `every tab fits`() = check("bar")

    @Test
    @Config(fontScale = 2f)
    fun `every tab fits at 200 percent`() = check("large_bar")
}
