package ing.ovenl.toast.themes

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.data.PersonalTheme
import ing.ovenl.toast.model.ThemeSnapshot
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

/** Production Compose behavior on the native host; not device/GPU acceptance. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeCustomizationRefinementHostTest {
    @get:Rule val compose=createComposeRule()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val repository=ThemeEditorViewModelTest.Personal()
    private val owner=ThemeEditorViewModel(repository,scope)
    private lateinit var view:View
    @After fun cleanup() {scope.cancel()}

    private fun content(snapshot:ThemeSnapshot=ThemeCatalog.classic,width:Int=393,height:Int=850) {
        owner.begin(snapshot)
        owner.beginCustomization()
        compose.setContent {
            view=LocalView.current
            ToastChromeTheme {Surface(Modifier.requiredSize(width.dp,height.dp),color=ToastChrome.Background) {
                val state by owner.state.collectAsState()
                ThemeEditorScreen(owner,state,"Order 4827",false,{},{})
            }}
        }
    }
    private fun assertPreviewName(name:String) {
        compose.waitUntil(20_000) {
            compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("editor-preview-sign").assertContentDescriptionEquals(name)
        compose.onNodeWithText(name).assertDoesNotExist()
        compose.onNodeWithContentDescription("Order 4827").assertDoesNotExist()
    }
    @Test fun font_weight_slider_exposes_only_the_nine_hundred_weight_stops() {
        content()
        val slider=compose.onNodeWithTag("slider-typography.weight").performScrollTo()
        val range=slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(100f..900f,range.range)
        assertEquals("Nine choices have seven interior stops",7,range.steps)
        for((request,expected) in listOf(100f to 100,149f to 100,151f to 200,249f to 200,
            301f to 300,449f to 400,537f to 500,649f to 600,749f to 700,849f to 800,900f to 900)) {
            slider.performSemanticsAction(SemanticsActions.SetProgress) { it(request) }
            compose.runOnIdle { assertEquals("Slider request $request",expected,owner.state.value.working.typography.weight) }
        }
    }
    @Test fun font_weight_touch_drag_snaps_without_normalizing_an_existing_custom_weight() {
        val original=ThemeCatalog.classic.copy(typography=ThemeCatalog.classic.typography.copy(weight=537))
        content(original)
        compose.runOnIdle { assertEquals(537,owner.state.value.working.typography.weight) }
        val slider=compose.onNodeWithTag("slider-typography.weight").performScrollTo()
        for(fraction in listOf(.07f,.21f,.38f,.57f,.73f,.92f)) {
            slider.performTouchInput { click(androidx.compose.ui.geometry.Offset(width*fraction,center.y)) }
            compose.runOnIdle {
                val weight=owner.state.value.working.typography.weight
                assertTrue("Touch selected unsupported slider weight $weight",weight in 100..900 && weight%100==0)
            }
        }
    }
    @Test fun built_in_theme_name_is_preview_text_and_survives_customization() {
        val taxi=ThemeCatalog.presets.first { it.name=="Taxi Yellow" }
        content(taxi.snapshot)
        assertPreviewName(taxi.name)
        compose.runOnIdle { owner.set("textColor",ControlValue.Color(0xFF123456)) }
        assertTrue(owner.state.value.custom)
        assertPreviewName(taxi.name)
        capture("portrait-theme-name")
    }
    @Test fun personal_theme_keeps_its_exact_name_in_preview_after_edits() {
        val snapshot=ThemeCatalog.classic.copy(textColor=0xFF22CCAA)
        repository.rows.value=listOf(PersonalTheme("personal-name","My evening sign",snapshot,1L,1L))
        content(snapshot)
        assertPreviewName("My evening sign")
        compose.runOnIdle { owner.set("typography.weight",ControlValue.Number(700f)) }
        assertPreviewName("My evening sign")
    }
    @Test fun long_personal_name_is_abbreviated_only_in_preview_and_keeps_saved_identity() {
        val name="Café ".repeat(60)
        val snapshot=ThemeCatalog.classic.copy(textColor=0xFF22CCAA)
        val original=PersonalTheme("long-name",name,snapshot,1L,1L)
        repository.rows.value=listOf(original)
        content(snapshot)
        compose.waitUntil(20_000) {compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty()}
        val preview=compose.onNodeWithTag("editor-preview-sign").fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].single()
        assertTrue(preview.startsWith("Café "))
        assertTrue("Long preview name signals abbreviation",preview.endsWith("…"))
        assertTrue(ing.ovenl.toast.text.AndroidTextBoundaries().graphemeEnds(preview).size<=240)
        compose.runOnIdle { assertEquals(original,repository.rows.value.single()) }
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-name").assertTextContains(name)
    }
    @Test fun unsupported_controls_in_personal_name_use_preview_only_spaces() {
        val name="My\u0000 evening\u0085 sign"
        val snapshot=ThemeCatalog.classic.copy(textColor=0xFF22CCAA)
        val original=PersonalTheme("control-name",name,snapshot,1L,1L)
        repository.rows.value=listOf(original)
        content(snapshot)
        assertPreviewName("My  evening  sign")
        compose.runOnIdle { assertEquals(original,repository.rows.value.single()) }
    }
    @Test fun oversized_grapheme_in_personal_name_is_replaced_only_in_preview() {
        val name="e"+"\u0301".repeat(64)+" sign"
        val snapshot=ThemeCatalog.classic.copy(textColor=0xFF22CCAA)
        val original=PersonalTheme("cluster-name",name,snapshot,1L,1L)
        repository.rows.value=listOf(original)
        content(snapshot)
        assertPreviewName("� sign")
        compose.runOnIdle { assertEquals(original,repository.rows.value.single()) }
    }
    @Test @Config(sdk=[36],qualifiers="w850dp-h393dp-mdpi")
    fun landscape_uses_theme_name_in_preview_without_duplicate_label() {
        val sunrise=ThemeCatalog.presets.first { it.name=="Sunrise" }
        content(sunrise.snapshot,850,393)
        assertPreviewName(sunrise.name)
        capture("landscape-theme-name")
    }
    @Test fun save_label_is_concise_in_footer_and_new_theme_dialog() {
        content()
        compose.onNodeWithTag("theme-save-personal").assertTextEquals("Save").performClick()
        compose.onNodeWithTag("personal-save-confirm").assertTextEquals("Save")
        compose.onAllNodesWithText("Save as new theme").assertCountEquals(0)
    }
    private fun capture(name:String) = compose.runOnIdle {
        val root=view.rootView
        val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File("build/reports/customizer-refinement/$name.png").apply {parentFile!!.mkdirs()}.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    }
}
