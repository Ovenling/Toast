package ing.ovenl.toast.display

import androidx.compose.ui.geometry.Rect
import kotlin.math.max

data class EdgeInsets(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    /** Reserve maximum transient-bar and hardware insets even while the bars are hidden. */
    fun reserve(other: EdgeInsets): EdgeInsets = EdgeInsets(max(left,other.left),max(top,other.top),max(right,other.right),max(bottom,other.bottom))
}
data class SafeViewport(val textRectPx: Rect, val inkLimitRectPx: Rect, val orientationDegrees: Int)

object SafeAreaPolicy {
    fun resolveTransformed(transform: SignTransform, insetsPx: EdgeInsets, hingePx: Rect?, railPx: Rect,
                           paddingPx: Float, effectsPx: Float, orientationDegrees: Int): SafeViewport? {
        if(!listOf(insetsPx.left,insetsPx.top,insetsPx.right,insetsPx.bottom).all { it.isFinite() && it>=0f }) return null
        val window=transform.windowBoundsPx
        val hardware=Rect(window.left+insetsPx.left,window.top+insetsPx.top,window.right-insetsPx.right,window.bottom-insetsPx.bottom)
        if(!hardware.valid()) return null
        val logical=transform.logicalBoundsPx
        val transformedHardware=transform.windowToLogical(hardware)
        return resolve(logical,EdgeInsets(transformedHardware.left,transformedHardware.top,
            logical.right-transformedHardware.right,logical.bottom-transformedHardware.bottom),
            hingePx?.let(transform::windowToLogical),transform.windowToLogical(railPx),paddingPx,effectsPx,orientationDegrees)
    }

    fun resolve(windowPx: Rect, insetsPx: EdgeInsets, hingePx: Rect?, railPx: Rect,
                paddingPx: Float, effectsPx: Float, orientationDegrees: Int): SafeViewport? {
        if (!windowPx.valid() || !listOf(insetsPx.left,insetsPx.top,insetsPx.right,insetsPx.bottom,paddingPx,effectsPx).all { it.isFinite() && it >= 0f } ||
            orientationDegrees !in listOf(0,90,180,270) || !railPx.finite() || hingePx?.finite() == false) return null
        val hardware = Rect(windowPx.left+insetsPx.left,windowPx.top+insetsPx.top,windowPx.right-insetsPx.right,windowPx.bottom-insetsPx.bottom)
        if (!hardware.valid()) return null
        val region=largestUnobstructedRegion(hardware,listOfNotNull(hingePx,railPx)) ?: return null
        val ink = region.deflate(paddingPx)
        val text = ink.deflate(effectsPx)
        return if (ink.valid() && text.valid()) SafeViewport(text,ink,orientationDegrees) else null
    }
}

private fun largestUnobstructedRegion(hardware: Rect, obstructions: List<Rect>,minimumWidth: Float=0f,minimumHeight: Float=0f): Rect? {
        val obstacles=obstructions.map { it.intersect(hardware) }.filter { it.valid() }
        // Enumerate obstacle edges together: subtracting each separately can miss the largest region.
        val xs = (listOf(hardware.left,hardware.right)+obstacles.flatMap { listOf(it.left,it.right) }).distinct().sorted()
        val ys = (listOf(hardware.top,hardware.bottom)+obstacles.flatMap { listOf(it.top,it.bottom) }).distinct().sorted()
        val regions = mutableListOf<Rect>()
        for (l in xs.indices) for (r in l+1 until xs.size) for (t in ys.indices) for (b in t+1 until ys.size) {
            val region = Rect(xs[l],ys[t],xs[r],ys[b])
            if (region.width>=minimumWidth && region.height>=minimumHeight && obstacles.none { region.overlaps(it) }) regions.add(region)
        }
        return regions.sortedWith(compareByDescending<Rect> { it.width*it.height }.thenBy { it.top }.thenBy { it.left }).firstOrNull()
}

internal fun Rect.encloses(other: Rect): Boolean = finite() && other.finite() && left <= other.left && top <= other.top && right >= other.right && bottom >= other.bottom
internal fun Rect.finite(): Boolean = listOf(left,top,right,bottom).all(Float::isFinite)
internal fun Rect.valid(): Boolean = finite() && width > 0f && height > 0f

/** Complete foreground geometry in window coordinates, sampled at layout/draw boundaries. */
data class DisplayGeometry(val boundsPx: Rect,val insetsPx: EdgeInsets,val hingePx: Rect?,
                           val physicalDegrees: Int?,val windowDegrees: Int,val density: Float,val fontScale: Float,val geometryReady: Boolean=true)
internal fun geometryIsCurrent(expected: DisplayGeometry?,current: DisplayGeometry): Boolean = expected==current

internal fun controlRail(transform: SignTransform,insetsPx: EdgeInsets,hingePx: Rect?,railHeightPx: Float,
                         controlCount: Int,minimumTargetPx: Float): Rect? {
    val w=transform.windowBoundsPx
    val hardware=transform.windowToLogical(Rect(w.left+insetsPx.left,w.top+insetsPx.top,w.right-insetsPx.right,w.bottom-insetsPx.bottom))
    if(!hardware.valid() || !railHeightPx.isFinite() || railHeightPx<=0 || !minimumTargetPx.isFinite() || minimumTargetPx<=0 || controlCount !in 1..2) return null
    val hinge=hingePx?.let(transform::windowToLogical)
    val pane=largestUnobstructedRegion(hardware,listOfNotNull(hinge),controlCount*minimumTargetPx,max(railHeightPx,minimumTargetPx)) ?: return null
    return Rect(pane.left,pane.bottom-railHeightPx,pane.right,pane.bottom)
}
