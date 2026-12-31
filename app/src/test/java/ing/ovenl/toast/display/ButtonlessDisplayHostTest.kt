package ing.ovenl.toast.display

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.themes.ThemeCatalog
import ing.ovenl.toast.themes.ThemePlayback
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Real Display input and semantics; no fitting or physical-device claim. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w400dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ButtonlessDisplayHostTest {
    @get:Rule val compose=createComposeRule()
    private var exits=0
    private fun start(physical:Int?=0,playback:ThemePlayback?=null) {
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            DisplayScreen(SignSnapshot("00427",ThemeCatalog.presets.first { it.id == "starfield" }.snapshot),physical,0,false,true,
                onExit={ exits++ },playback=playback,
                readFrameGeometry={ DisplayGeometry(it,EdgeInsets(0f,0f,0f,0f),null,physical,0,1f,1f) })
        } }
    }
    private fun assertNoButtons() {
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role,Role.Button)).assertCountEquals(0)
        compose.onNodeWithTag("display-controls").assertDoesNotExist()
        for(label in listOf("Edit","Pause motion","Resume motion","Background paused · Retry")) {
            compose.onNodeWithText(label).assertDoesNotExist()
        }
    }
    @Test fun single_tap_never_exits_or_reveals_controls() {
        start()
        compose.onNodeWithTag("display-root").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(500)
        assertNoButtons()
        compose.runOnIdle { assertEquals(0,exits) }
    }
    @Test fun double_tap_exits_exactly_once_without_revealing_controls() {
        start()
        compose.onNodeWithTag("display-root").performTouchInput { doubleClick() }
        compose.runOnIdle { assertEquals(1,exits) }
        assertNoButtons()
    }
    @Test fun enter_and_space_do_not_reveal_controls_but_escape_exits() {
        start()
        compose.onNodeWithTag("display-root").performKeyInput { pressKey(Key.Enter); pressKey(Key.Spacebar) }
        assertNoButtons()
        compose.runOnIdle { assertEquals(0,exits) }
        compose.onNodeWithTag("display-root").performKeyInput { pressKey(Key.Escape) }
        compose.runOnIdle { assertEquals(1,exits) }
    }
    @Test fun screen_reader_has_direct_exit_action_without_a_visible_button() {
        start()
        val root=compose.onNodeWithTag("display-root").fetchSemanticsNode()
        val action=root.config[SemanticsActions.CustomActions].single { it.label=="Exit display" }
        compose.runOnIdle { assertTrue(action.action()); assertEquals(1,exits) }
        assertNoButtons()
    }
    @Test fun orientation_waiting_has_no_exit_button_and_still_accepts_double_tap() {
        start(physical=null)
        compose.onNodeWithText("Hold this device upright to detect its physical orientation.").assertExists()
        assertNoButtons()
        compose.onNodeWithTag("display-root").performTouchInput { doubleClick() }
        compose.runOnIdle { assertEquals(1,exits) }
    }
    @Test fun renderer_failure_offers_semantic_retry_without_controls() {
        val playback=ThemePlayback().apply { renderingFailed() }
        start(playback=playback)
        assertNoButtons()
        val action=compose.onNodeWithTag("display-root").fetchSemanticsNode()
            .config[SemanticsActions.CustomActions].single { it.label=="Background paused · Retry" }
        compose.runOnIdle { assertTrue(action.action()); assertFalse(playback.failed); assertEquals(0,exits) }
    }
}
