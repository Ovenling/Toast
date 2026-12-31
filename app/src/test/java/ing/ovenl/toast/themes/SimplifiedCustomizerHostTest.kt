package ing.ovenl.toast.themes

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.ui.ToastChrome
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
class SimplifiedCustomizerHostTest {
    @get:Rule val compose=createComposeRule()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val repository=ThemeEditorViewModelTest.Personal()
    private val owner=ThemeEditorViewModel(repository,scope)
    private lateinit var view:View
    @After fun cleanup() {scope.cancel()}
    private fun content() {
        val snapshot=ThemeCatalog.classic.copy(textColor=0xFFFFBF47,typography=ThemeCatalog.classic.typography.copy(weight=700))
        repository.rows.value=listOf(ing.ovenl.toast.data.PersonalTheme("mockup-amber","My amber",snapshot,1L,1L))
        owner.begin(snapshot)
        owner.beginCustomization()
        compose.setContent {
            view=LocalView.current
            ToastChromeTheme { Surface(Modifier.requiredSize(393.dp,850.dp),color=ToastChrome.Background) {
                val state by owner.state.collectAsState()
                ThemeEditorScreen(owner,state,"Order 4827",false,{},{})
            } }
        }
    }
    @Test fun text_page_has_font_color_weight_rows_and_collapsed_spacing_without_inline_hex_or_numbers() {
        content()
        val font=compose.onNodeWithTag("choice-typography.fontId").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val color=compose.onNodeWithTag("picker-textColor").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val weight=compose.onNodeWithTag("choice-typography.weight").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(font.top<color.top && color.top<weight.top)
        compose.onNodeWithText("700 · Bold").assertExists()
        compose.onNodeWithText("9 weights").assertExists()
        compose.onNodeWithTag("theme-spacing-layout").assertIsDisplayed()
        compose.onNodeWithTag("number-layout.paddingDp").assertDoesNotExist()
        compose.onNodeWithTag("hex-textColor").assertDoesNotExist()
        compose.onNodeWithTag("number-typography.weight").assertDoesNotExist()
        compose.onNodeWithTag("theme-reset-all").assertDoesNotExist()
        capture("customizer-text")
    }
    @Test fun spacing_expands_preserves_all_existing_fields_and_can_collapse() {
        content()
        compose.onNodeWithTag("theme-spacing-layout").performClick()
        for(tag in listOf("slider-typography.letterSpacingEm","slider-typography.lineHeightEm","slider-typography.maxSizeSp","choice-layout.horizontal","choice-layout.vertical","slider-layout.paddingDp"))
            compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-spacing-layout").performScrollTo().performClick()
        compose.onNodeWithTag("slider-layout.paddingDp").assertDoesNotExist()
    }
    @Test fun color_button_opens_exact_rgba_editor_and_cancel_keeps_working_color() {
        content()
        compose.onNodeWithTag("picker-textColor").performClick()
        compose.onNode(hasTestTag("hex-textColor") and hasAnyAncestor(isDialog())).performTextReplacement("#112233FF")
        compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(0xFFFFBF47,owner.state.value.working.textColor)
        compose.onNodeWithTag("picker-textColor").performClick()
        compose.onNode(hasTestTag("hex-textColor") and hasAnyAncestor(isDialog())).performTextReplacement("#112233FF")
        compose.onNodeWithTag("color-picker-confirm").performClick()
        assertEquals(0xFF112233,owner.state.value.working.textColor)
    }
    @Test fun weight_dropdown_has_nine_values_and_updates_the_existing_typography() {
        content()
        compose.onNodeWithTag("choice-typography.weight").performClick()
        compose.onNodeWithTag("option-typography.weight-300").performClick()
        assertEquals(300,owner.state.value.working.typography.weight)
        val range=compose.onNodeWithTag("slider-typography.weight").fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(7,range.steps)
    }
    @Test fun overflow_reset_and_undo_preserve_the_existing_reset_contract() {
        content()
        val original=owner.state.value.working
        compose.runOnIdle {owner.set("textColor",ControlValue.Color(0xFF112233))}
        compose.onNodeWithTag("theme-customize-options").performClick()
        compose.onNodeWithTag("theme-reset-section").performClick()
        assertEquals(original.textColor,owner.state.value.working.textColor)
        compose.onNodeWithTag("theme-customize-options").performClick()
        compose.onNodeWithTag("theme-undo").performClick()
        assertEquals(0xFF112233,owner.state.value.working.textColor)
    }
    @Test fun weight_track_matches_the_thin_mockup_line_between_discrete_stops() {
        content()
        val slider=compose.onNodeWithTag("slider-typography.weight").fetchSemanticsNode().boundsInRoot
        compose.runOnIdle {
            val root=view.rootView
            val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            val x=(slider.left+slider.width*.31f).toInt()
            val primary=android.graphics.Color.rgb(216,239,131)
            val colored=(slider.top.toInt() until slider.bottom.toInt()).count {y ->bitmap.getPixel(x,y)==primary}
            bitmap.recycle()
            assertTrue("A thin track should occupy at most 4 pixels between ticks, got $colored",colored in 1..4)
        }
    }
    @Test fun normal_portrait_shows_all_four_section_labels_without_horizontal_clipping() {
        content()
        val tabs=compose.onNodeWithTag("theme-sections").fetchSemanticsNode().boundsInRoot
        for(section in ThemeSection.entries) {
            val node=compose.onNodeWithTag("section-${section.name}").fetchSemanticsNode()
            assertTrue("${section.name} label fits in the normal portrait tabs",node.positionInRoot.x+node.size.width<=tabs.right+.5f)
        }
    }
    @Test fun hex_draft_and_visual_sliders_edit_the_same_color_before_confirmation() {
        content()
        compose.onNodeWithTag("picker-textColor").performClick()
        compose.onNodeWithTag("hex-textColor").performTextReplacement("#112233FF")
        compose.onNodeWithTag("color-alpha-textColor").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) {it(.5f)}
        compose.onNodeWithTag("hex-textColor").assertTextContains("#11223380")
        compose.onNodeWithTag("color-picker-confirm").performClick()
        assertEquals(0x80112233,owner.state.value.working.textColor)
    }
    @Test fun background_color_dialog_labels_its_actual_field() {
        content()
        compose.onNodeWithTag("section-Background").performClick()
        compose.onNodeWithTag("picker-layers[0].color").performScrollTo().performClick()
        compose.onNode(hasText("Text color") and hasAnyAncestor(isDialog())).assertDoesNotExist()
        compose.onNodeWithTag("hex-layers[0].color").assertTextContains("RGBA hex").assertContentDescriptionEquals("Fill color, Layer 1 hex color")
        compose.onNode(hasText("Fill color") and hasAnyAncestor(isDialog())).assertExists()
    }
    private fun capture(name:String) {
        compose.waitUntil(20_000) {compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty()}
        compose.runOnIdle {
        val root=view.rootView
        val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File("build/reports/ui-mockups/$name.png").apply {parentFile!!.mkdirs()}.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
        }
    }
}
