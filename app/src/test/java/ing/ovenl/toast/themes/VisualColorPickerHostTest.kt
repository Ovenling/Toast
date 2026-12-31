package ing.ovenl.toast.themes

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.model.*
import ing.ovenl.toast.ui.*
import java.io.File
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VisualColorPickerHostTest {
    @get:Rule val compose=createComposeRule()
    private val restoration=StateRestorationTester(compose)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val repository=ThemeEditorViewModelTest.Personal()
    private val owner=ThemeEditorViewModel(repository,scope)
    private var orientation by mutableIntStateOf(Configuration.ORIENTATION_UNDEFINED)
    @After fun cleanup() {scope.cancel()}
    private fun content(width:Int=393,height:Int=850,font:Float=1f,theme:ThemeSnapshot=ThemeCatalog.classic,rtl:Boolean=false) {
        org.robolectric.RuntimeEnvironment.setFontScale(font)
        owner.begin(theme);owner.beginCustomization()
        restoration.setContent {
            val config=Configuration(LocalConfiguration.current).apply {if(this@VisualColorPickerHostTest.orientation!=Configuration.ORIENTATION_UNDEFINED) orientation=this@VisualColorPickerHostTest.orientation}
            CompositionLocalProvider(LocalDensity provides Density(1f,font),LocalConfiguration provides config,LocalLayoutDirection provides if(rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            ToastChromeTheme {Surface(Modifier.requiredSize(width.dp,height.dp),color=ToastChrome.Background) {
                val state by owner.state.collectAsState()
                ThemeEditorScreen(owner,state,"Order 4827",false,{},{owner.discardCustomization()})
            }}
        }}
    }
    private fun open(id:String="textColor") {compose.onNodeWithTag("picker-$id").performScrollTo().performClick()}
    private fun progress(tag:String,value:Float) {compose.onNodeWithTag(tag).performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) {it(value)}}
    @Test fun visual_surface_hue_opacity_and_alpha_last_hex_are_present() {
        content();open()
        compose.onNodeWithTag("color-sv-textColor").assertIsDisplayed()
        compose.onNodeWithTag("color-hue-textColor").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("color-alpha-textColor").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("hex-textColor").performScrollTo().assertTextContains("#FFFFFFFF")
        compose.onNodeWithText("#RGBA or #RRGGBBAA · alpha last").assertExists()
        capture("picker-portrait")
    }
    @Test fun partial_edits_stay_intact_and_cannot_apply_until_valid() {
        content();open()
        val before=owner.state.value.working
        for(text in listOf("#","#12","#12345","#1234567","#xyz!")) {
            compose.onNodeWithTag("hex-textColor").performScrollTo().performTextReplacement(text)
            compose.onNodeWithTag("hex-textColor").assertTextContains(text)
            compose.onNodeWithTag("color-picker-confirm").performClick()
            compose.onNodeWithTag("hex-textColor").assertExists()
            assertEquals(before,owner.state.value.working)
        }
        compose.onNodeWithTag("hex-textColor").performTextReplacement("#1a38")
        compose.onNodeWithTag("color-picker-confirm").performClick()
        assertEquals(0x8811AA33,owner.state.value.working.textColor)
    }
    @Test fun hex_hue_surface_and_opacity_stay_synchronized_without_committing_the_theme() {
        content();open()
        val before=owner.state.value.working
        compose.onNodeWithTag("hex-textColor").performScrollTo().performTextReplacement("#FF000080")
        progress("color-hue-textColor",120f)
        compose.onNodeWithTag("hex-textColor").performScrollTo().assertTextContains("#00FF0080")
        progress("color-alpha-textColor",.25f)
        compose.onNodeWithTag("hex-textColor").performScrollTo().assertTextContains("#00FF0040")
        compose.onNodeWithTag("color-sv-textColor").performScrollTo().performTouchInput {click(Offset(width*.5f,height*.5f))}
        assertEquals(before,owner.state.value.working)
        compose.onNodeWithTag("color-picker-confirm").performClick()
        val color=owner.state.value.working.textColor
        assertEquals(64L,color shr 24)
        assertTrue(((color shr 8) and 255) in 125L..130L)
        assertTrue(((color shr 16) and 255) in 61L..67L)
        assertTrue(repository.rows.value.isEmpty())
        compose.onNodeWithTag("theme-cancel").performClick()
        assertEquals(before,owner.state.value.working)
    }
    @Test fun picker_cancel_and_reopening_restore_original_even_after_visual_changes() {
        content();open()
        val before=owner.state.value.working
        compose.onNodeWithTag("hex-textColor").performScrollTo().performTextReplacement("#FF000080")
        progress("color-hue-textColor",240f)
        compose.onNodeWithTag("color-picker-cancel").performClick()
        assertEquals(before,owner.state.value.working)
        open();compose.onNodeWithTag("hex-textColor").performScrollTo().assertTextContains("#FFFFFFFF")
    }
    @Test fun base_opacity_is_explicit_and_other_color_roles_use_the_same_picker() {
        val theme=ThemeCatalog.classic.copy(layers=listOf(LayerSpec.Solid(0xFF000000,1f),
            LayerSpec.Gradient(listOf(GradientStop(0f,0xFF112233),GradientStop(1f,0xFF445566)),90f,.5f,.5f,1f),
            LayerSpec.Pattern("waves",listOf(0xFF123456),.5f,1f,0f,.4f),
            LayerSpec.Motifs("star",0xFF778899,.1f,2,.5f,.5f,.8f),LayerSpec.Solid(0xFF334455,.5f)))
        content(theme=theme)
        for(d in ThemeControls.descriptors(theme).filter {it.kind==ControlKind.Color}) {
            compose.onNodeWithTag("section-${d.section.name}").performClick();open(d.id)
            compose.onNodeWithTag("color-sv-${d.id}").assertExists()
            compose.onNodeWithTag("hex-${d.id}").performScrollTo().performTextReplacement("#1238")
            compose.onNodeWithTag("color-picker-confirm").performClick()
            assertEquals(if(d.id=="layers[0].color") 0xFF112233 else 0x88112233,(owner.value(d.id) as ControlValue.Color).value)
        }
        compose.onNodeWithTag("section-Background").performClick();open("layers[0].color")
        compose.onNodeWithTag("color-alpha-layers[0].color").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("The base always stays fully opaque.").assertExists()
    }
    @Test @Config(sdk=[36],qualifiers="w320dp-h480dp-mdpi")
    fun compact_large_font_keeps_picker_controls_and_actions_reachable() {
        content(320,480,2f);open()
        compose.onNodeWithTag("hex-textColor").performScrollTo().assertTextContains("RGBA hex")
        for(tag in listOf("color-sv-textColor","color-hue-textColor","color-alpha-textColor","hex-textColor"))
            compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("hex-textColor").performTextReplacement("#1238")
        compose.onNodeWithTag("color-picker-confirm").assertIsDisplayed()
        compose.onNodeWithTag("color-picker-cancel").assertIsDisplayed()
        capture("picker-font2")
        compose.onNodeWithTag("color-picker-confirm").performClick();assertEquals(0x88112233,owner.state.value.working.textColor)
    }
    @Test @Config(sdk=[36],qualifiers="w850dp-h393dp-mdpi")
    fun landscape_keeps_editing_and_cancel_reachable() {
        content(850,393);open()
        compose.onNodeWithTag("color-sv-textColor").performScrollTo().assertIsDisplayed()
        capture("picker-landscape")
        compose.onNodeWithTag("hex-textColor").performScrollTo().performTextReplacement("#11223344")
        compose.onNodeWithTag("color-picker-confirm").assertIsDisplayed().performClick()
        assertEquals(0x44112233,owner.state.value.working.textColor)
    }
    @Test fun orientation_switch_preserves_open_picker_partial_typing_and_uncommitted_color() {
        content();open()
        val original=owner.state.value.working
        compose.onNodeWithTag("hex-textColor").performScrollTo().performTextReplacement("#FF000080")
        progress("color-hue-textColor",240f)
        compose.onNodeWithTag("hex-textColor").performScrollTo().performTextReplacement("#12")
        compose.runOnIdle {orientation=Configuration.ORIENTATION_LANDSCAPE}
        compose.onNodeWithTag("hex-textColor").performScrollTo().assertTextContains("#12")
        assertEquals(original,owner.state.value.working)
        progress("color-alpha-textColor",.5f)
        compose.onNodeWithTag("hex-textColor").performScrollTo().assertTextContains("#0000FF80")
        compose.runOnIdle {orientation=Configuration.ORIENTATION_PORTRAIT}
        compose.onNodeWithTag("color-picker-cancel").performClick()
        assertEquals(original,owner.state.value.working)
    }
    @Test fun accessibility_adjustments_and_continuing_surface_drag_update_the_draft() {
        content();open()
        compose.onNodeWithTag("hex-textColor").performScrollTo().performTextReplacement("#FF000080")
        val surface=compose.onNodeWithTag("color-sv-textColor").performScrollTo()
        val actions=surface.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.CustomActions]
        assertEquals(4,actions.size)
        compose.runOnIdle {assertTrue(actions.first {it.label=="Decrease saturation"}.action())}
        compose.onNodeWithTag("hex-textColor").performScrollTo().assertTextContains("#FF0D0D80")
        surface.performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus) {it()}
        surface.performKeyInput {pressKey(Key.DirectionRight)}
        compose.onNodeWithTag("hex-textColor").performScrollTo().assertTextContains("#FF080880")
        surface.performScrollTo().performTouchInput {
            down(Offset(width*.2f,height*.2f));moveTo(Offset(width*.4f,height*.4f));moveTo(Offset(width*.8f,height*.2f));up()
        }
        compose.onNodeWithTag("color-picker-confirm").performClick()
        val color=owner.state.value.working.textColor
        assertEquals(128L,color shr 24)
        assertTrue(((color shr 16) and 255) in 201L..206L)
        assertTrue(((color shr 8) and 255) in 38L..43L)
    }
    @Test fun rtl_opacity_gradient_matches_reversed_slider_value_direction() {
        content(rtl=true);open()
        compose.onNodeWithTag("hex-textColor").performScrollTo().performTextReplacement("#FF0000FF")
        val bounds=compose.onNodeWithTag("color-alpha-textColor").performScrollTo().fetchSemanticsNode().boundsInRoot
        compose.runOnIdle {
            val root=ShadowDialog.getLatestDialog().window!!.decorView
            val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888);root.draw(Canvas(bitmap))
            fun green(fraction:Float):Int=(bitmap.getPixel((bounds.left+bounds.width*fraction).toInt(),bounds.center.y.toInt()) shr 8) and 255
            assertTrue("RTL opaque end must be on the left: ${green(.25f)} vs ${green(.75f)}",green(.25f)<green(.75f))
            bitmap.recycle()
        }
    }
    @Test fun saved_state_restores_partial_hex_latent_hue_and_picker_cancellation() {
        content();open()
        val original=owner.state.value.working
        compose.onNodeWithTag("hex-textColor").performScrollTo().performTextReplacement("#FF000040")
        progress("color-hue-textColor",240f)
        compose.onNodeWithTag("hex-textColor").performScrollTo().performTextReplacement("#12")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("hex-textColor").performScrollTo().assertTextContains("#12")
        progress("color-alpha-textColor",.5f)
        compose.onNodeWithTag("hex-textColor").performScrollTo().assertTextContains("#0000FF80")
        compose.onNodeWithTag("color-picker-cancel").performClick()
        assertEquals(original,owner.state.value.working)
    }
    @Test fun named_color_shortcuts_edit_only_the_dialog_until_set() {
        content();open()
        val original=owner.state.value.working
        compose.onNodeWithContentDescription("Use Amber").performScrollTo().performClick()
        compose.onNodeWithTag("hex-textColor").performScrollTo().assertTextContains("#FFBF47FF")
        assertEquals(original,owner.state.value.working)
        compose.onNodeWithTag("color-picker-confirm").performClick()
        assertEquals(0xFFFFBF47,owner.state.value.working.textColor)
        assertTrue(repository.rows.value.isEmpty())
        compose.waitUntil(20_000) {compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("editor-preview-sign").assertExists()
    }
    private fun capture(name:String) {compose.runOnIdle {
        val root=ShadowDialog.getLatestDialog().window!!.decorView
        val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File("build/reports/color-pickers/$name.png").apply {parentFile!!.mkdirs()}.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    }}
}
