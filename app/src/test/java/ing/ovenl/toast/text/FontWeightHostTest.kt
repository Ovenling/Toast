package ing.ovenl.toast.text

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.display.SafeViewport
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.model.Typography
import ing.ovenl.toast.themes.ThemeCatalog
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FontWeightHostTest {
    private val context=ApplicationProvider.getApplicationContext<android.content.Context>()
    @Test fun every_integer_weight_loads_with_distinct_identity_and_unknown_weights_fail_closed() {
        val resolver=FontResolver(context)
        for(family in listOf("sans-serif","serif","monospace")) {
            val keys=(100..900).map { weight ->
                val font=resolver.resolveForLayout(Typography(fontId=family,weight=weight))
                assertTrue("$family/$weight must resolve a system face: $font",font is FontResolution.Ready)
                (font as FontResolution.Ready).key
            }
            assertEquals(801,keys.distinct().size)
            for(weight in listOf(99,901)) assertTrue(resolver.resolveForLayout(Typography(fontId=family,weight=weight)) is FontResolution.Unavailable)
        }
    }
    @Test fun system_font_identity_records_family_weight_and_platform() {
        val resolver=FontResolver(context)
        for(family in listOf("sans-serif","serif","monospace")) for(weight in listOf(400,700)) {
            val font=resolver.resolveForLayout(Typography(fontId=family,weight=weight)) as FontResolution.Ready
            assertEquals("system-v1/$family/$weight/fallback-${android.os.Build.FINGERPRINT}",font.key)
        }
    }
    @Test @Config(sdk=[30,36])
    fun requested_weights_render_native_ink_and_invalidate_existing_proof() {
        val resolver=FontResolver(context)
        val fitter=ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),Density(1f),LayoutDirection.Ltr,cacheSize=0),resolver)
        for(family in listOf("sans-serif","serif","monospace")) {
            val fingerprints=mutableSetOf<Int>()
            var previous:ing.ovenl.toast.model.SignSnapshot?=null
            for(weight in listOf(100,399,400,537,538,700,701,900)) {
                val sign=SignSnapshot("Toast 00427",ThemeCatalog.classic.copy(typography=Typography(fontId=family,weight=weight,maxSizeSp=64f)))
                val rect=Rect(0f,0f,640f,360f)
                val fit=fitter.fit(FitRequest(sign,SafeViewport(rect,rect,0),weight.toLong(),1f,1f,"en-US"))
                assertTrue("$family/$weight: $fit",fit is FitResult.Fits)
                val layout=(fit as FitResult.Fits).layout
                assertTrue(layout.matches(sign)); previous?.let { assertFalse(layout.matches(it)) }; previous=sign
                val bitmap=Bitmap.createBitmap(640,360,Bitmap.Config.ARGB_8888)
                try {
                    CanvasDrawScope().draw(Density(1f),LayoutDirection.Ltr,Canvas(bitmap.asImageBitmap()),Size(640f,360f)) {
                        paintSignText(layout.textLayout,layout.originPx,layout.effects,Color.White,Color.White,Color.White)
                    }
                    val pixels=IntArray(640*360); bitmap.getPixels(pixels,0,640,0,0,640,360)
                    assertTrue("$family/$weight must contain ink",pixels.any { it ushr 24>0 })
                    fingerprints.add(pixels.contentHashCode()) // Discrete system faces may share ink across adjacent requested weights.
                    File("build/reports/customizer-refinement/weights/$family-$weight-api${android.os.Build.VERSION.SDK_INT}.png").apply {parentFile!!.mkdirs()}.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
                } finally {bitmap.recycle()}
            }
            assertTrue("$family must expose at least two weight appearances",fingerprints.size>=2)
        }
    }
}
