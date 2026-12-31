package ing.ovenl.toast.editor

import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.*
import ing.ovenl.toast.text.AndroidTextBoundaries
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog

/** Synthetic native-host UI evidence, not TalkBack or device screenshot enforcement. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w320dp-h480dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DirectionalInspectionHostTest {
    @get:Rule val compose=createComposeRule()
    @Test fun warning_opens_logical_original_read_only_closes_and_allows_capture() {
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        val original="AB\u202ECD\u202C"
        val state=EditorState(Draft("inspection",original,ThemeSnapshot(),true,0),
            InputPolicy().validate(original,false,AndroidTextBoundaries()),hydrated=true,historyNoticeVisible=false)
        val actions=mutableListOf<EditorAction>()
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,2f)) {
            MaterialTheme { EditorScreen(state,{ actions+=it }) }
        } }
        compose.onNodeWithTag("logical-text-inspection").assertDoesNotExist()
        compose.onNodeWithText("Inspect original text").performScrollTo().performClick()
        compose.onNodeWithTag("logical-text-inspection").assertTextEquals("AB\\u202ECD\\u202C")
        compose.onNodeWithText("U+202E RIGHT-TO-LEFT OVERRIDE").assertExists()
        compose.onNodeWithText("U+202C POP DIRECTIONAL FORMATTING").assertExists()
        val dialog=ShadowDialog.getLatestDialog()
        assertEquals(2f,dialog.context.resources.configuration.fontScale,0f)
        assertEquals(0,dialog.window!!.attributes.flags and FLAG_SECURE)
        assertEquals(0,dialog.window!!.attributes.flags and FLAG_SECURE)
        assertEquals(0,dialog.window!!.attributes.flags and FLAG_SECURE)
        assertSame(dialog,ShadowDialog.getLatestDialog())
        compose.onNodeWithTag("logical-text-inspection").performScrollTo().assertIsDisplayed()
        compose.runOnIdle {
            val root=dialog.window!!.decorView
            val bitmap=android.graphics.Bitmap.createBitmap(root.width,root.height,android.graphics.Bitmap.Config.ARGB_8888)
            try {
                root.draw(android.graphics.Canvas(bitmap))
                val file=java.io.File("build/reports/final-repairs/host-rendering/logical-inspection-200-percent.png")
                file.parentFile!!.mkdirs()
                file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
            } finally { bitmap.recycle() }
        }
        compose.onNodeWithText("Close").assertIsDisplayed().performClick()
        compose.onNodeWithTag("logical-text-inspection").assertDoesNotExist()
        assertEquals(original,state.value.text)
        assertEquals(original,state.draft.message)
        assertTrue("Inspection must dispatch no edit or save actions",actions.isEmpty())
    }
}
