package ing.ovenl.toast.text

/** Accumulates every nontransparent pixel in the unchanged virtual raster proof. */
internal class RasterAlphaScanner(private val width: Int,height: Int) {
    var left=width; private set
    var top=height; private set
    var right=-1; private set
    var bottom=-1; private set
    // Reused across strips. At the probe's maximum width of 8192 this is 512 KiB,
    // independent of total proof height, and replaces one native read per row.
    private val rowsPerRead=minOf(16,height)
    private val pixels=IntArray(width*rowsPerRead)

    // readRows fills rows*width pixels from index zero, using a strip-local first row.
    // Only those valid rows are scanned; a short last read leaves stale scratch behind.
    fun scanStrip(stripTop: Int,stripHeight: Int,readRows: (IntArray,Int,Int) -> Unit) {
        for(firstRow in 0 until stripHeight step rowsPerRead) {
            if(Thread.currentThread().isInterrupted) throw java.util.concurrent.CancellationException("Obsolete raster proof")
            val rows=minOf(rowsPerRead,stripHeight-firstRow)
            readRows(pixels,firstRow,rows)
            for(row in 0 until rows) {
                val offset=row*width
                val y=stripTop+firstRow+row
                for(x in 0 until width) if((pixels[offset+x] ushr 24)!=0) {
                    left=minOf(left,x); right=maxOf(right,x)
                    top=minOf(top,y); bottom=maxOf(bottom,y)
                }
            }
        }
    }
}
