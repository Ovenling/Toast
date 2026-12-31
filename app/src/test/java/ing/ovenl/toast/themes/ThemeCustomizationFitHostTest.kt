package ing.ovenl.toast.themes

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.data.StorageCodec
import ing.ovenl.toast.display.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.*
import java.io.File
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Measured parameter extremes at 100% and 200%, host native shaping/rasterization only. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeCustomizationFitHostTest {
    @Test fun every_preset_extreme_refits_complete_message_and_never_publishes_unsafe_ink() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val evidence=StringBuilder("preset,extreme,fontScale,result,fontSp,complete,safe\n")
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        val vm=ThemeEditorViewModel(ThemeEditorViewModelTest.Personal(),scope)
        var revision=0L
        try {
            for(fontScale in listOf(1f,2f)) {
                val fitter=ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),Density(1f,fontScale),LayoutDirection.Ltr,cacheSize=0),FontResolver(context))
                for(preset in ThemeCatalog.presets) for(maximum in listOf(false,true)) {
                    vm.begin(preset.snapshot)
                    for(d in ThemeControls.descriptors(preset.snapshot).filter { it.kind==ControlKind.Number })
                        vm.set(d.id,ControlValue.Number(if(maximum) d.maximum!! else d.minimum!!))
                    vm.set("typography.fontId",ControlValue.Choice(if(maximum) "serif" else "sans-serif"))
                    vm.set("typography.weight",ControlValue.Number(if(maximum) 900f else 100f))
                    val theme=vm.apply(); StorageCodec.validate(theme)
                    val sign=SignSnapshot(" 00427\nAda ",theme)
                    val geometry=DisplayGeometry(Rect(0f,0f,360f,640f),EdgeInsets(0f,0f,0f,0f),null,0,0,1f,fontScale)
                    val target=requireNotNull(displayFitTarget(sign,geometry))
                    val request=FitRequest(sign,target.viewport,++revision,fontScale,1f,"en-US")
                    val result=SignAdmission(fitter).evaluate(request)
                    val layout=result.layout
                    if(result.canShow) {
                        requireNotNull(layout); assertTrue(layout.matches(sign)); assertEquals(sign.message,layout.originalText)
                        assertTrue(target.viewport.inkLimitRectPx.encloses(layout.inkBoundsPx))
                        assertFalse(layout.textLayout.didOverflowHeight); assertFalse(layout.textLayout.didOverflowWidth)
                        assertEquals(layout.textLayout.layoutInput.text.length,layout.textLayout.getLineEnd(layout.textLayout.lineCount-1,visibleEnd=false))
                        evidence.append("${preset.id},${if(maximum) "max" else "min"},$fontScale,fit,${layout.fontSizeSp},true,true\n")
                    } else {
                        // The measured minimum-geometry contract may refuse an extreme; it cannot publish unsafe text.
                        assertNotNull(result.failure); assertNull(layout)
                        evidence.append("${preset.id},${if(maximum) "max" else "min"},$fontScale,${result.failure!!.reason},,not-published,true\n")
                    }
                }
            }
        } finally { scope.cancel() }
        assertEquals(ThemeCatalog.presets.size*4+1,evidence.lines().size-1)
        File("build/reports/native-host/task-8/customization-extremes.csv").apply { parentFile!!.mkdirs() }.writeText(evidence.toString())
    }
}
