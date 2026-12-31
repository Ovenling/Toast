package ing.ovenl.toast.settings

import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.data.Preferences
import ing.ovenl.toast.ui.ToastChromeTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrightnessSettingsHostTest {
    @get:Rule val compose=createComposeRule()

    @Test fun display_precedes_messages_and_brightness_defaults_on_with_only_the_approved_help() {
        lateinit var view:android.view.View
        compose.setContent { view=androidx.compose.ui.platform.LocalView.current; ToastChromeTheme {
            Surface(Modifier.requiredSize(393.dp,850.dp),color=ing.ovenl.toast.ui.ToastChrome.Background) {
                SettingsScreen(SettingsState(ready=true),"Classic","Classic",{},{},{},{},{})
            }
        } }
        val display=compose.onNodeWithText("Display").assertIsDisplayed()
        display.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        val brightness=compose.onNodeWithTag("settings-brightness").assertIsOn().assertIsEnabled()
        brightness.assertTextContains("Increase screen brightness")
            .assertTextContains("Use maximum brightness while showing a message.")
        val messages=compose.onNodeWithText("Messages").assertIsDisplayed()
        assertTrue(display.fetchSemanticsNode().boundsInRoot.bottom<brightness.fetchSemanticsNode().boundsInRoot.top)
        assertTrue(brightness.fetchSemanticsNode().boundsInRoot.bottom<messages.fetchSemanticsNode().boundsInRoot.top)
        compose.onNodeWithText("Off: keeps your system brightness.").assertDoesNotExist()
        compose.onNodeWithText("When enabled, brightness returns to normal when you leave fullscreen.").assertDoesNotExist()
        compose.onNodeWithTag("settings-history").assertIsOn()
        compose.onNodeWithTag("settings-draft").assertIsOff().assertTextContains("Remember last message")
        compose.runOnIdle {
            val root=view.rootView
            val bitmap=android.graphics.Bitmap.createBitmap(root.width,root.height,android.graphics.Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(bitmap))
            java.io.File("build/reports/ui-mockups/brightness-settings.png").apply {parentFile!!.mkdirs()}.outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
            }
            bitmap.recycle()
        }
    }

    @Test fun both_edges_of_each_settings_row_toggle_once() {
        var preferences by mutableStateOf(Preferences())
        var writes = 0
        compose.setContent { ToastChromeTheme {
            SettingsScreen(SettingsState(preferences, ready=true), "Classic", "Classic",
                { change -> writes++; preferences = change(preferences) }, {}, {}, {}, {})
        } }
        val screen = compose.onNodeWithTag("settings-root").fetchSemanticsNode().boundsInRoot
        for (tag in listOf("settings-brightness", "settings-history", "settings-draft")) {
            val row = compose.onNodeWithTag(tag).performScrollTo()
            val bounds = row.fetchSemanticsNode().boundsInRoot
            assertEquals(tag, screen.left, bounds.left, 0f)
            assertEquals(tag, screen.right, bounds.right, 0f)
            val before = writes
            row.performTouchInput { click(Offset(1f, center.y)) }
            if (tag == "settings-draft") row.assertIsOn() else row.assertIsOff()
            assertEquals(before + 1, writes)
            row.performTouchInput { click(Offset(width - 1f, center.y)) }
            compose.runOnIdle {
                assertEquals(before + 2, writes)
                assertEquals(Preferences(), preferences)
            }
        }
    }

    @Test fun brightness_toggle_changes_only_its_own_persisted_preference() {
        var preferences by mutableStateOf(Preferences(historyEnabled=false,draftRestoreEnabled=false,historyNoticeSeen=true))
        compose.setContent { ToastChromeTheme {
            SettingsScreen(SettingsState(preferences,ready=true),"Classic","Classic",
                { transform -> preferences=transform(preferences) },{},{},{},{})
        } }
        compose.onNodeWithTag("settings-brightness").assertIsOn().performClick().assertIsOff()
        compose.onNodeWithTag("settings-history").assertIsOff()
        compose.onNodeWithTag("settings-draft").assertIsOff()
        compose.runOnIdle { assertTrue(preferences.historyNoticeSeen) }
        compose.onNodeWithTag("settings-brightness").performClick().assertIsOn()
    }

    @Test fun brightness_waits_for_preference_read_and_durable_write() {
        var state by mutableStateOf(SettingsState())
        var writes=0
        compose.setContent { ToastChromeTheme {
            SettingsScreen(state,"Classic","Classic",{ writes++ },{},{},{},{})
        } }
        compose.onNodeWithTag("settings-brightness").assertIsNotEnabled()
        compose.runOnIdle { state=state.copy(ready=true,saving=true) }
        compose.onNodeWithTag("settings-brightness").assertIsNotEnabled().assertIsOn()
        compose.runOnIdle { state=state.copy(saving=false) }
        compose.onNodeWithTag("settings-brightness").assertIsEnabled().performClick().assertIsOn()
        compose.runOnIdle { assertEquals(1,writes) }
    }

    @Test @Config(sdk=[36],qualifiers="w320dp-h850dp-mdpi")
    fun narrow_large_text_keeps_brightness_and_message_controls_reachable() {
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,2f)) {
            ToastChromeTheme { Surface(Modifier.requiredSize(320.dp,850.dp)) {
                SettingsScreen(SettingsState(ready=true),"Classic","Classic",{},{},{},{},{})
            } }
        } }
        compose.onNodeWithTag("settings-brightness").performScrollTo().assertIsDisplayed().assertIsOn()
        compose.onNodeWithTag("settings-history").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings-draft").performScrollTo().assertIsDisplayed()
    }
}
