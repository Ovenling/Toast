package ing.ovenl.toast.text

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.display.SafeViewport
import ing.ovenl.toast.model.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.floor

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TiledRasterHostTest {
    @Test fun strip_proof_matches_every_pixel_of_full_raster_across_seams_effects_and_subpixel_origins() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        for(density in listOf(1f,2f)) {
            val sign=SignSnapshot("Café 00427\nCafé 00427\nCafé 00427\nCafé 00427",ThemeSnapshot(typography=Typography(maxSizeSp=60f),layout=LayoutPreferences(outlineWidthDp=2,shadowRadiusDp=2)))
            val rect=Rect(16f,16f,760f,560f)
            val fitter=ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),Density(density),LayoutDirection.Ltr,cacheSize=0),FontResolver(context))
            val allowance=effectAllowancePx(sign.theme.layout,density)
            val result=fitter.fit(FitRequest(sign,SafeViewport(rect.deflate(allowance),rect,0),1,1f,density,"en-US"))
            assertTrue(result.toString(),result is FitResult.Fits)
            val layout=(result as FitResult.Fits).layout
            val origin=layout.originPx+Offset(.25f,.75f)
            val phase=origin-Offset(floor(origin.x),floor(origin.y))
            val verifier=InkBoundsVerifier()
            val raster=verifier.rasterize(layout.textLayout,layout.effects,layout.density,layout.layoutDirection,phase)!!
            try {
                val bitmap=raster.first; val row=IntArray(bitmap.width)
                var seamHasInk=false
                var l=bitmap.width; var r=-1; var t=bitmap.height; var b=-1
                for(y in 0 until bitmap.height) {
                    bitmap.getPixels(row,0,bitmap.width,0,y,bitmap.width,1)
                    for(x in row.indices) if(row[x] ushr 24!=0) { if(y%256==0) seamHasInk=true; l=minOf(l,x); r=maxOf(r,x); t=minOf(t,y); b=maxOf(b,y) }
                }
                assertTrue("Visible ink must cross an actual strip seam",seamHasInk)
                val expected=Rect(floor(origin.x)+l-raster.second,floor(origin.y)+t-raster.second,floor(origin.x)+r+1-raster.second,floor(origin.y)+b+1-raster.second)
                assertEquals(expected,verifier.verify(layout.textLayout,origin,rect,layout.effects,layout.density,layout.layoutDirection)!!.boundsPx)
                assertNull(verifier.verify(layout.textLayout,origin,expected.deflate(1f),layout.effects,layout.density,layout.layoutDirection))
            } finally { raster.first.recycle() }
        }
    }
    @Test fun tiled_plan_keeps_guard_and_bounds_total_work_while_lowering_peak_allocation() {
        val large=RasterProbePlan.tiled(1080,600,384f,0f,1)!!
        assertEquals(1540,large.guard)
        assertEquals(4160,large.width); assertEquals(3680,large.height)
        assertNull(RasterProbePlan.create(1080,600,384f,0f,1))
        assertTrue(large.width.toLong()*minOf(256,large.height)<=2_097_152)
        assertNull(RasterProbePlan.tiled(8192,8192,512f,0f,64))
    }
}
