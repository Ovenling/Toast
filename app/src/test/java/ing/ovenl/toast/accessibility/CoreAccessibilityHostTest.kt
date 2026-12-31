package ing.ovenl.toast.accessibility

import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.display.*
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.themes.ThemeCatalog
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoreAccessibilityHostTest {
    @get:Rule val compose=createComposeRule()
    @Test fun screen_reader_can_pause_resume_and_exit_without_visible_buttons() {
        var paused by mutableStateOf(false)
        var exited=false
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,2f)) {
            DisplayScreen(SignSnapshot("00427",ThemeCatalog.presets.first { it.id == "starfield" }.snapshot),0,0,false,true,
                motionPaused=paused,onMotionPausedChanged={ paused=it },onExit={ exited=true },
                readFrameGeometry={ DisplayGeometry(it,EdgeInsets(0f,0f,0f,0f),null,0,0,1f,2f) })
        } }
        action("Pause motion")
        compose.runOnIdle { assertTrue(paused); assertFalse(exited) }
        compose.mainClock.advanceTimeBy(5000)
        compose.onNodeWithTag("display-controls").assertDoesNotExist()
        compose.onNodeWithText("Resume motion").assertDoesNotExist()
        action("Resume motion")
        compose.runOnIdle { assertFalse(paused); assertFalse(exited) }
        action("Exit display")
        compose.runOnIdle { assertTrue(exited) }
    }
    @Test fun keyboard_keys_never_reveal_controls_and_escape_exits() {
        var exited=false
        lateinit var inputMode:InputModeManager
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,2f)) {
            inputMode=LocalInputModeManager.current
            DisplayScreen(SignSnapshot("00427",ThemeCatalog.presets.first { it.id == "starfield" }.snapshot),0,0,false,true,onExit={ exited=true },
                readFrameGeometry={ DisplayGeometry(it,EdgeInsets(0f,0f,0f,0f),null,0,0,1f,2f) })
        } }
        compose.runOnIdle { assertTrue(inputMode.requestInputMode(InputMode.Keyboard)) }
        compose.onNodeWithTag("display-root").assertIsFocused()
        compose.onNodeWithTag("display-root").performKeyInput { pressKey(Key.Enter); pressKey(Key.Spacebar) }
        compose.onNodeWithTag("display-controls").assertDoesNotExist()
        compose.runOnIdle { assertFalse(exited) }
        compose.onNodeWithTag("display-root").performKeyInput { pressKey(Key.Escape) }
        compose.runOnIdle { assertTrue(exited) }
    }
    @Test fun standard_accessibility_click_exits_without_revealing_controls() {
        var exited=false
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            DisplayScreen(SignSnapshot("00427",ThemeCatalog.presets.first { it.id == "starfield" }.snapshot),0,0,false,true,onExit={ exited=true },
                readFrameGeometry={ DisplayGeometry(it,EdgeInsets(0f,0f,0f,0f),null,0,0,1f,1f) })
        } }
        compose.onNodeWithTag("display-root").performSemanticsAction(SemanticsActions.OnClick) { action -> assertTrue(action()) }
        compose.runOnIdle { assertTrue(exited) }
        compose.onNodeWithTag("display-controls").assertDoesNotExist()
    }
    private fun action(label:String) {
        val action=compose.onNodeWithTag("display-root").fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label==label }
        compose.runOnIdle { assertTrue(action.action()) }
    }
}
