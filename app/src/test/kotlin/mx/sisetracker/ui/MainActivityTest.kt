package mx.sisetracker.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.work.testing.WorkManagerTestInitHelper
import mx.sisetracker.MainActivity
import mx.sisetracker.testing.saveScreenshot
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The real activity with its navigation: nothing here needs the portal. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class MainActivityTest {
    /** Before the activity starts: it queues the daily check, and Robolectric doesn't run WorkManager's initializer. */
    @get:Rule(order = 0)
    val workManager = object : ExternalResource() {
        override fun before() = WorkManagerTestInitHelper.initializeTestWorkManager(RuntimeEnvironment.getApplication())
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private fun waitForText(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitForSelected(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text) and isSelected()).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun tab(name: String) = compose.onNode(hasText(name) and hasClickAction() and isTab)

    @Test
    fun `the bottom bar opens each main screen and back returns home`() {
        waitForText("Aún no guardas expedientes")
        tab("Expedientes").assertIsSelected()
        compose.onRoot().saveScreenshot("main_home_light")

        tab("Audiencias").performClick()
        waitForText("Sin audiencias próximas")
        compose.onRoot().saveScreenshot("main_agenda_light")

        tab("Buscar").performClick()
        waitForText("Número de expediente")
        tab("Buscar").assertIsSelected()
        compose.onRoot().saveScreenshot("main_search_light")

        tab("Ajustes").performClick()
        waitForText("Revisión automática")
        compose.onNodeWithText("Aún no guardas expedientes").assertDoesNotExist()

        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForText("Aún no guardas expedientes")
        tab("Expedientes").assertIsSelected()
    }

    @Test
    fun `the theme can be fixed to dark`() {
        waitForText("Aún no guardas expedientes")
        tab("Ajustes").performClick()
        waitForText("Oscuro")
        compose.onNodeWithText("Oscuro").performScrollTo().performClick()
        waitForSelected("Oscuro")
        compose.onRoot().saveScreenshot("main_settings_dark")
        compose.onNodeWithText("Como el teléfono").performClick()
        waitForSelected("Como el teléfono")
    }

    private companion object {
        val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    }
}
