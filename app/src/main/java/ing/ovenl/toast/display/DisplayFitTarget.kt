package ing.ovenl.toast.display

import androidx.compose.ui.geometry.Rect
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.text.effectAllowancePx

internal data class DisplayFitTarget(val transform: SignTransform,val viewport: SafeViewport)
/** One target policy for preview, final preflight, and every Display refit. */
internal fun displayFitTarget(sign: SignSnapshot,geometry: DisplayGeometry): DisplayFitTarget? {
    if(!geometry.geometryReady || !geometry.boundsPx.valid()) return null
    val degrees=geometry.physicalDegrees ?: return null
    val transform=rotationTransform(degrees,geometry.windowDegrees,geometry.boundsPx)
    // Display exits through gestures, Back/Escape and semantics; no visible controls occupy a rail.
    // Keep the same hardware/hinge policy for Display and both native and read-only previews.
    val viewport=SafeAreaPolicy.resolveTransformed(transform,geometry.insetsPx,geometry.hingePx,Rect.Zero,
        sign.theme.layout.paddingDp*geometry.density,effectAllowancePx(sign.theme.layout,geometry.density),degrees) ?: return null
    return DisplayFitTarget(transform,viewport)
}
