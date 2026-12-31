package ing.ovenl.toast.text

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap

/** Own the allocation until a successful paint transfers it to the caller. */
internal fun rasterBitmap(width: Int, height: Int,
                          allocate: (Int, Int) -> Bitmap = { w,h -> createBitmap(w,h,Bitmap.Config.ARGB_8888) },
                          paint: (Bitmap) -> Unit): Bitmap? {
    var owned: Bitmap? = null
    try {
        val bitmap=allocate(width,height)
        owned=bitmap
        paint(bitmap)
        owned=null // Successful ownership transfer; verify() now owns recycling.
        return bitmap
    } catch (_: OutOfMemoryError) {
        // The bounded offscreen proof may still exceed the platform's available raster memory.
        return null
    } finally {
        // Cancellation and programming errors propagate unchanged after releasing our allocation.
        owned?.recycle()
    }
}

/** The software Canvas and its bitmap target have one explicit ownership scope. */
internal fun <T> withRasterCanvas(bitmap: Bitmap, paint: (android.graphics.Canvas) -> T): T {
    val canvas=android.graphics.Canvas(bitmap)
    try { return paint(canvas) }
    finally { canvas.setBitmap(null) } // Detach even if a wrapper remains reachable until GC.
}
