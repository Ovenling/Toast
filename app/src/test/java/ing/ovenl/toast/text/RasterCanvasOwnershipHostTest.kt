package ing.ovenl.toast.text

import android.graphics.Bitmap
import android.graphics.Canvas
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RasterCanvasOwnershipHostTest {
    @Test fun native_canvas_retained_by_a_wrapper_has_no_bitmap_target_after_success() {
        val held=mutableListOf<Canvas>()
        repeat(32) {
            val bitmap=rasterBitmap(16,12) { target -> withRasterCanvas(target) { canvas ->
                assertEquals(16,canvas.width); held+=canvas; canvas.drawColor(android.graphics.Color.WHITE)
            } }!!
            bitmap.recycle()
            // Keep every wrapper strongly reachable: this must not depend on GC timing.
            assertTrue(held.all { it.width==0 && it.height==0 })
        }
    }
    @Test fun exception_detaches_canvas_before_bitmap_cleanup_and_keeps_original_error() {
        var held:Canvas?=null; var owned:Bitmap?=null
        val failure=IllegalStateException("synthetic paint failure")
        try { rasterBitmap(16,12) { bitmap -> owned=bitmap; withRasterCanvas(bitmap) { held=it; throw failure } }; fail() }
        catch(actual:IllegalStateException) { assertSame(failure,actual) }
        assertTrue(owned!!.isRecycled); assertEquals(0,held!!.width); assertEquals(0,held!!.height)
    }
    @Test fun memory_denial_detaches_canvas_and_fails_closed() {
        var held:Canvas?=null; var owned:Bitmap?=null
        assertNull(rasterBitmap(16,12) { bitmap -> owned=bitmap; withRasterCanvas(bitmap) { held=it; throw OutOfMemoryError("synthetic") } })
        assertTrue(owned!!.isRecycled); assertEquals(0,held!!.width); assertEquals(0,held!!.height)
    }
}
