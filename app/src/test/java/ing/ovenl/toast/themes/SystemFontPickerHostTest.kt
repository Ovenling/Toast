package ing.ovenl.toast.themes

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
import ing.ovenl.toast.model.Typography
import ing.ovenl.toast.text.SystemFontCatalog
import ing.ovenl.toast.ui.ToastChromeTheme
import java.io.File
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SystemFontPickerHostTest {
    @get:Rule val compose=createComposeRule()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val owner=ThemeEditorViewModel(ThemeEditorViewModelTest.Personal(),scope)
    @After fun cleanup() {scope.cancel()}

    private fun editor() {
        compose.setContent {ToastChromeTheme {
            val state by owner.state.collectAsState()
            ThemeEditorScreen(owner,state,"00427",false,{},{})
        }}
    }

    @Test fun font_control_opens_searchable_picker_with_generics_first() {
        editor()
        compose.onNodeWithTag("choice-typography.fontId").performScrollTo().performClick()
        compose.onNodeWithTag("font-picker-search").assertIsDisplayed()
        val sans=compose.onNodeWithTag("option-typography.fontId-sans-serif").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val serif=compose.onNodeWithTag("option-typography.fontId-serif").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val mono=compose.onNodeWithTag("option-typography.fontId-monospace").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(sans.top<serif.top && serif.top<mono.top)
        compose.waitUntil(20_000) {compose.onAllNodesWithTag("font-picker-loading").fetchSemanticsNodes().isEmpty()}
        capture("device-fonts-portrait")
    }

    @Test fun sans_serif_is_selected_and_picking_monospace_preserves_other_customizations() {
        val original=ThemeCatalog.classic.copy(typography=Typography(fontId="sans-serif",weight=537,letterSpacingEm=.07f))
        owner.begin(original)
        editor()
        compose.onNodeWithTag("choice-typography.fontId").performScrollTo().performClick()
        compose.onNodeWithTag("option-typography.fontId-sans-serif").assertIsSelected()
        compose.onNodeWithTag("option-typography.fontId-monospace").performClick()
        compose.onNodeWithTag("font-picker-search").assertDoesNotExist()
        assertEquals(original.copy(typography=original.typography.copy(fontId="monospace")),owner.state.value.working)
        compose.onNodeWithTag("choice-typography.fontId").performClick()
        compose.onNodeWithTag("option-typography.fontId-monospace").assertIsSelected()
    }

    @Test fun search_has_empty_state_and_cancel_reopens_with_unfiltered_choices_without_changing_theme() {
        editor()
        val original=owner.state.value.working
        compose.onNodeWithTag("choice-typography.fontId").performScrollTo().performClick()
        compose.onNodeWithTag("font-picker-search").performTextInput("No such font 8ad96c9f")
        compose.waitUntil(20_000) {compose.onAllNodesWithTag("font-picker-empty").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("font-picker-empty").assertIsDisplayed()
        capture("font-search-empty")
        compose.onNodeWithTag("option-typography.fontId-serif").assertDoesNotExist()
        compose.onNodeWithTag("font-picker-close").performClick()
        compose.onNodeWithTag("font-picker-search").assertDoesNotExist()
        assertEquals(original,owner.state.value.working)
        compose.onNodeWithTag("choice-typography.fontId").performClick()
        compose.onNodeWithTag("font-picker-search").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText,AnnotatedString("")))
        compose.onNodeWithTag("option-typography.fontId-serif").assertIsDisplayed()
    }

    @Test fun system_back_closes_only_picker_without_changing_theme_or_editor() {
        editor()
        val original=owner.state.value.working
        compose.onNodeWithTag("choice-typography.fontId").performScrollTo().performClick()
        compose.onNodeWithTag("font-picker-search").assertIsDisplayed()
        compose.runOnIdle {
            (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.activity.ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        compose.onNodeWithTag("font-picker-search").assertDoesNotExist()
        compose.onNodeWithTag("theme-editor-root").assertIsDisplayed()
        assertEquals(original,owner.state.value.working)
    }

    @Test @Config(sdk=[30],qualifiers="w393dp-h850dp-mdpi")
    fun actual_device_face_can_be_found_selected_and_named_in_the_editor() {
        editor()
        compose.onNodeWithTag("choice-typography.fontId").performScrollTo().performClick()
        compose.waitUntil(20_000) {compose.onAllNodesWithTag("font-picker-loading").fetchSemanticsNodes().isEmpty()}
        val deviceFont=SystemFontCatalog.options().first {it.id.startsWith("system:")}
        capture("device-fonts-api30")
        compose.onNodeWithTag("font-picker-search").performTextInput(deviceFont.label)
        compose.onNodeWithTag("option-typography.fontId-${deviceFont.id}").assertIsDisplayed().performClick()
        compose.onNodeWithTag("font-picker-search").assertDoesNotExist()
        assertEquals(deviceFont.id,owner.state.value.working.typography.fontId)
        compose.onNodeWithTag("choice-typography.fontId").assertTextContains(deviceFont.label)
    }

    private fun capture(name:String) {
        compose.waitForIdle()
        compose.runOnIdle {
            val view=org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
            val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val file=File("build/verification/system-fonts/picker/$name.png")
            requireNotNull(file.parentFile).mkdirs()
            file.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            bitmap.recycle()
        }
    }
}
