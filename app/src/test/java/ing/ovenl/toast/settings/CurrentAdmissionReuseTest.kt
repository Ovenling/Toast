package ing.ovenl.toast.settings

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.*
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.display.SafeViewport
import ing.ovenl.toast.text.*
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.themes.ThemeCatalog
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CurrentAdmissionReuseTest {
    @Test fun only_current_input_reuses_verified_layouts_and_appearance_does_not_remeasure() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val fitter=ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(context))
        var measurements=0
        val admission=SignAdmission { measurements++; fitter.fit(it) }
        val rect=Rect(0f,0f,300f,500f)
        val sign=SignSnapshot("Current",ThemeCatalog.classic)
        val request=FitRequest(sign,SafeViewport(rect,rect,0),1,1f,1f,"en-US")
        val original=admission.evaluate(request); assertTrue(original.canShow); assertEquals(3,measurements)
        val recolored=sign.copy(theme=sign.theme.copy(textColor=0xFFFFFF00,palette=listOf(0xFF123456,0xFFFFFF00)))
        val same=admission.evaluate(request.copy(sign=recolored,revision=2))
        assertTrue(same.canShow); assertEquals(recolored,same.sign); assertEquals(2L,same.layout!!.revision)
        assertSame(original.layout!!.textLayout,same.layout.textLayout)
        assertEquals("No fresh shaping/raster work for colors",3,measurements)
        admission.evaluate(request.copy(sign=sign.copy(message="New current"),revision=3)); assertEquals(6,measurements)
        admission.evaluate(request.copy(revision=4)); assertEquals("Revisiting old text deliberately remeasures",9,measurements)
        admission.evaluate(request.copy(fontScale=2f,revision=5)); assertEquals(12,measurements)
    }
}
