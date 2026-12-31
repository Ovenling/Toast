package ing.ovenl.toast.editor

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.model.Draft
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.text.FitFailure
import ing.ovenl.toast.text.FitResult
import ing.ovenl.toast.themes.ThemeCatalog
import ing.ovenl.toast.ui.ToastChromeTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DistanceWarningRemovalHostTest {
    @get:Rule val compose=createComposeRule()
    private var state by mutableStateOf(EditorState(
        Draft("distance-warning","123456789",ThemeCatalog.classic,true,0),
        InputPolicy().validate("123456789",false,AndroidTextBoundaries()),
        hydrated=true,historyNoticeVisible=false))
    private var shows=0

    private fun content(landscape:Boolean=false) {
        compose.setContent {
            val configuration=Configuration(LocalConfiguration.current).apply {
                orientation=if(landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
            }
            CompositionLocalProvider(LocalDensity provides Density(1f),LocalConfiguration provides configuration) {
                ToastChromeTheme {
                    Box(Modifier.requiredSize(if(landscape) 850.dp else 393.dp,if(landscape) 393.dp else 850.dp)) {
                        EditorScreen(state,{ if(it==EditorAction.Show) shows++ })
                    }
                }
            }
        }
    }

    @Test fun small_type_feedback_has_no_distance_warning_or_redundant_edit_action_in_portrait() {
        assertSmallTypeFeedbackDoesNotChangeUi()
    }

    @Test @Config(sdk=[36],qualifiers="w850dp-h393dp-mdpi")
    fun small_type_feedback_has_no_distance_warning_or_redundant_edit_action_in_landscape() {
        assertSmallTypeFeedbackDoesNotChangeUi(landscape=true)
    }

    private fun assertSmallTypeFeedbackDoesNotChangeUi(landscape:Boolean=false) {
        content(landscape)
        val preview=bounds("editor-preview")
        val themes=bounds("browse-themes")
        val show=bounds("show-button")
        compose.runOnIdle { state=state.copy(warnsSmallType=true) }
        compose.onNodeWithText("This message fits, but may be hard to read from a distance.").assertDoesNotExist()
        compose.onNodeWithText("Shorten message").assertDoesNotExist()
        assertEquals(preview,bounds("editor-preview"))
        assertEquals(themes,bounds("browse-themes"))
        assertEquals(show,bounds("show-button"))
        compose.onNodeWithTag("show-button").assertIsEnabled().performClick()
        assertEquals(1,shows)
    }

    @Test fun actual_fit_failure_still_explains_the_problem_and_disables_show() {
        state=state.copy(warnsSmallType=true,fitResult=FitResult.Rejected(
            FitFailure.BelowMinimumSize,"The complete message cannot fit."))
        content()
        compose.onNodeWithText("The complete message cannot fit.").assertExists()
        compose.onNodeWithTag("show-button").assertIsNotEnabled().performClick()
        assertEquals(0,shows)
    }

    private fun bounds(tag:String)=compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
}
