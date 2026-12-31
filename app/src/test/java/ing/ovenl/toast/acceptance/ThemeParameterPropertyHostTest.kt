package ing.ovenl.toast.acceptance

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.display.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.*
import ing.ovenl.toast.text.*
import ing.ovenl.toast.themes.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Random

/** Forty-eight reproducible combined cases, not a Cartesian product or a language coverage claim. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk=[36])
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class ThemeParameterPropertyHostTest {
    @Test fun seeded_unicode_and_theme_parameters_never_publish_partial_signs() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val fitter=ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(context))
        val random=Random(427001L)
        val parts=listOf("00427","Café","Ada","中華","مرحبا 007","שלום 01","नमस्ते","👩‍👩‍👧‍👦")
        val csv=StringBuilder("case,theme,seed,control,fontScale,result,fontSp,complete\n")
        var fitted=0
        val bounds=Rect(0f,0f,480f,300f)
        for((index,preset) in ThemeCatalog.presets.withIndex()) {
            var theme=preset.snapshot.copy(typography=preset.snapshot.typography.copy(maxSizeSp=96f),seed=random.nextLong())
            val descriptors=ThemeControls.descriptors(theme).filter { it.kind==ControlKind.Number && !it.id.contains("weight") }
            val descriptor=descriptors[random.nextInt(descriptors.size)]
            theme=ThemeControls.edited(theme,descriptor.id,ControlValue.Number(if(index%2==0) descriptor.minimum!! else descriptor.maximum!!))
            val text=" 00${index}\n${parts[index%parts.size]}\t${parts[random.nextInt(parts.size)]} \n"
            val sign=SignSnapshot(text,theme)
            assertTrue(InputPolicy().validate(text,false,AndroidTextBoundaries()) is InputDecision.Accepted)
            val payload=CanonicalSign.encode(sign)
            val viewport=SafeAreaPolicy.resolve(bounds,EdgeInsets(0f,0f,0f,0f),null,Rect.Zero,16f,effectAllowancePx(theme.layout,1f),index%4*90)!!
            val result=fitter.fit(FitRequest(sign,viewport,index.toLong(),if(index%3==0) 2f else 1f,1f,"en-US"))
            if(result is FitResult.Fits) {
                fitted++
                csv.append("$index,${preset.id},${theme.seed},${descriptor.id},${if(index%3==0) 2 else 1},fit,${result.layout.fontSizeSp},true\n")
                val layout=result.layout
                assertTrue(layout.matches(sign)); assertEquals(text,layout.originalText)
                assertTrue(viewport.inkLimitRectPx.encloses(layout.inkBoundsPx))
                assertEquals(layout.textLayout.layoutInput.text.length,layout.textLayout.getLineEnd(layout.textLayout.lineCount-1,false))
                assertFalse(layout.textLayout.didOverflowWidth); assertFalse(layout.textLayout.didOverflowHeight)
                for(line in 0 until layout.textLayout.lineCount) assertFalse(layout.textLayout.isLineEllipsized(line))
                val bitmap=android.graphics.Bitmap.createBitmap(480,300,android.graphics.Bitmap.Config.ARGB_8888)
                try { CanvasDrawScope().draw(layout.density,LayoutDirection.Ltr,Canvas(bitmap.asImageBitmap()),bounds.size) {
                    // Shader pixels have separate actual-GLES parity tests. This supplied opaque
                    // backing exercises only the shared verified foreground/geometry path.
                    val gpu=ing.ovenl.toast.themes.layercake.LayercakeCatalog.id(theme)!=null
                    if(gpu) drawRect(androidx.compose.ui.graphics.Color(0xFF334455))
                    assertEquals(ThemeRenderResult.Rendered,drawVerifiedSign(sign,layout,12_000_000_000,backgroundAlreadyDrawn=gpu))
                } } finally { bitmap.recycle() }
            } else { assertTrue((result as FitResult.Rejected).detail.isNotBlank()); csv.append("$index,${preset.id},${theme.seed},${descriptor.id},${if(index%3==0) 2 else 1},${result.reason},,not-published\n") }
            assertEquals(payload,CanonicalSign.encode(sign))
        }
        java.io.File("build/reports/native-host/task-10/seeded-properties.csv").apply { parentFile!!.mkdirs() }.writeText(csv.toString())
        assertTrue("Basic cases must actually admit, not all fail closed",fitted>=16)
    }
}
