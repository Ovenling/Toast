package ing.ovenl.toast.display

import androidx.compose.ui.geometry.Rect
import ing.ovenl.toast.text.FitRequest
import ing.ovenl.toast.text.VerifiedLayout
import ing.ovenl.toast.text.isCompatibleWith

/** Original raster proof plus the transform that actually placed it. No revision is rewritten. */
internal data class PublishedDisplayLayout(val layout: VerifiedLayout,val measuredGeometry: DisplayGeometry) {
    /** A new sensor target need not move an already proved frame. Keep its original affine
     * placement until the replacement is admitted, but recheck all live native obstacles. */
    fun forRetainedSensorFrame(request: FitRequest,geometry: DisplayGeometry): DisplayFrameProof? {
        if(geometry.physicalDegrees !in listOf(0,90,180,270) ||
            displayFitTarget(request.sign,geometry)?.viewport!=request.viewport) return null
        val placement=geometry.copy(physicalDegrees=measuredGeometry.physicalDegrees)
        val target=displayFitTarget(request.sign,placement) ?: return null
        return forTarget(request.copy(viewport=target.viewport),placement)?.copy(retainSensorPlacement=true)
    }
    fun forTarget(request: FitRequest,geometry: DisplayGeometry): DisplayFrameProof? {
        if(!samePlacement(measuredGeometry,geometry) || layout.revision>request.revision || !layout.isCompatibleWith(request)) return null
        val target=displayFitTarget(request.sign,geometry) ?: return null
        return if(target.viewport==request.viewport) DisplayFrameProof(layout,request,geometry) else null
    }
}

/** A proof for exactly the composed foreground, rechecked at placement AND draw. */
internal data class DisplayFrameProof(val layout: VerifiedLayout,val request: FitRequest,
                                     val geometry: DisplayGeometry,val retainSensorPlacement: Boolean=false) {
    fun permits(current: DisplayGeometry): Boolean {
        if(current.physicalDegrees !in listOf(0,90,180,270)) return false
        // Only the desired sensor orientation may differ. Native window movement, bounds,
        // density, safe insets and hinges must still prove this exact old placement safe.
        val placement=if(retainSensorPlacement) current.copy(physicalDegrees=geometry.physicalDegrees) else current
        if(!samePlacement(geometry,placement)) return false
        val target=displayFitTarget(request.sign,placement) ?: return false
        // The target retains maximum hardware insets and a contiguous hinge-free safe area.
        return layout.isCompatibleWith(request.copy(viewport=target.viewport))
    }
}

/** Compare the actual affine placement, including the pivot/translation effect of changed bounds.
 * Equal rotation angles alone are insufficient: e.g. growing a 180-degree window moves every glyph. */
private fun samePlacement(before: DisplayGeometry,after: DisplayGeometry): Boolean {
    if(!before.geometryReady || !after.geometryReady || before.physicalDegrees==null ||
        before.physicalDegrees!=after.physicalDegrees || before.windowDegrees!=after.windowDegrees ||
        before.density!=after.density || before.fontScale!=after.fontScale || !before.boundsPx.valid() || !after.boundsPx.valid()) return false
    val old=rotationTransform(before.physicalDegrees,before.windowDegrees,before.boundsPx)
    val current=rotationTransform(after.physicalDegrees!!,after.windowDegrees,after.boundsPx)
    val unit=Rect(0f,0f,1f,1f)
    return old.rotationDegrees==current.rotationDegrees && old.logicalToWindow(unit)==current.logicalToWindow(unit)
}
