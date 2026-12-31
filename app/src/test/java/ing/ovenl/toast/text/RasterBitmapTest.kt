package ing.ovenl.toast.text

import android.graphics.Bitmap
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
class RasterBitmapTest {
    @Test fun failed_draw_recycles_and_preserves_programming_failure() {
        val bitmap=Bitmap.createBitmap(2,2,Bitmap.Config.ARGB_8888)
        val error=IllegalStateException("paint bug")
        try { rasterBitmap(2,2,{ _,_ -> bitmap }) { throw error }; fail("Must throw programming failure") }
        catch(actual:IllegalStateException) { assertSame(error,actual) }
        assertTrue("Failed draw must recycle its owned bitmap",bitmap.isRecycled)
    }
    @Test fun cancellation_is_rethrown_and_owned_bitmap_is_recycled() {
        val bitmap=Bitmap.createBitmap(2,2,Bitmap.Config.ARGB_8888)
        val cancelled=CancellationException("obsolete fit")
        try { rasterBitmap(2,2,{ _,_ -> bitmap }) { throw cancelled }; fail("Must rethrow cancellation") }
        catch(actual:CancellationException) { assertSame(cancelled,actual) }
        assertTrue(bitmap.isRecycled)
    }
    @Test fun allocation_or_paint_memory_exhaustion_is_explicitly_recoverable() {
        assertNull(rasterBitmap(2,2,{ _,_ -> throw OutOfMemoryError() }) { })
        val bitmap=Bitmap.createBitmap(2,2,Bitmap.Config.ARGB_8888)
        assertNull(rasterBitmap(2,2,{ _,_ -> bitmap }) { throw OutOfMemoryError() })
        assertTrue(bitmap.isRecycled)
    }
    @Test fun successful_paint_transfers_live_bitmap_to_verifier() {
        val result=rasterBitmap(2,2) { it.eraseColor(android.graphics.Color.WHITE) }!!
        assertFalse(result.isRecycled); assertEquals(android.graphics.Color.WHITE,result.getPixel(0,0)); result.recycle()
    }
}
