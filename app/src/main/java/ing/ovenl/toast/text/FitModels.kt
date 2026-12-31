package ing.ovenl.toast.text

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import ing.ovenl.toast.display.SafeViewport
import ing.ovenl.toast.model.LayoutPreferences
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.model.Typography

fun interface SignFitter {
    fun fit(request: FitRequest): FitResult
    /** Fixed minimum envelopes need a complete readable proof, not their largest possible font. */
    fun fitForAdmission(request: FitRequest): FitResult = fit(request)
    /** Verify the exact editor proposal when supported; other fitters can safely refit instead. */
    fun fitPrepared(request: FitRequest,candidate: SignLayoutCandidate): FitResult = fit(request)
}
data class FitRequest(val sign: SignSnapshot,val viewport: SafeViewport,val revision: Long,val fontScale: Float,val density: Float,val localeTags: String)
enum class FitFailure { TooSmallViewport, BelowMinimumSize, UnsupportedGlyph, FontUnavailable, UnsafeGeometry }
sealed interface FitResult {
    data class Fits(val layout: VerifiedLayout): FitResult
    data class Rejected(val reason: FitFailure,val detail: String): FitResult
}

/** Complete metric proposal, deliberately NOT a raster proof and never a Display authority. */
class SignLayoutCandidate internal constructor(
    internal val request:FitRequest,
    val textLayout:TextLayoutResult,
    val fontSizeSp:Float,
    displayToOriginal:IntArray,
    internal val fontKey:String,
    val originPx:Offset,
    internal val effects:TextEffects,
    internal val density:Density,
    internal val layoutDirection:LayoutDirection,
) {
    private val offsets=displayToOriginal.copyOf()
    val displayToOriginal:IntArray get()=offsets.copyOf()
    internal fun matches(target:FitRequest):Boolean =
        request.sign.message==target.sign.message && request.sign.theme.typography==target.sign.theme.typography &&
            request.sign.theme.layout==target.sign.theme.layout && request.viewport==target.viewport &&
            request.fontScale==target.fontScale && request.density==target.density && request.localeTags==target.localeTags
}

/** Transient Android render data. Never serialize it or replace a layout's original text. */
class VerifiedLayout internal constructor(
    val revision: Long,
    val textLayout: TextLayoutResult,
    val fontSizeSp: Float,
    val inkBoundsPx: Rect,
    val originalText: String,
    displayToOriginal: IntArray,
    val safeRectPx: Rect,
    val fontKey: String,
    val originPx: Offset,
    val textRectPx: Rect,
    val effects: TextEffects,
    val density: Density,
    val layoutDirection: LayoutDirection,
    internal val typography: Typography,
    internal val preferences: LayoutPreferences,
    internal val localeTags: String,
    internal val orientationDegrees: Int,
) {
    private val offsets=displayToOriginal.copyOf()
    val displayToOriginal: IntArray get()=offsets.copyOf()
    val warnsSmallType: Boolean get()=fontSizeSp<24f
    fun matches(sign: SignSnapshot): Boolean = originalText==sign.message && typography==sign.theme.typography && preferences==sign.theme.layout && FontResolver.isCurrentKey(fontKey,typography)
    internal fun atRevision(revision: Long,orientationDegrees: Int=this.orientationDegrees)=VerifiedLayout(revision,textLayout,fontSizeSp,inkBoundsPx,originalText,offsets,safeRectPx,fontKey,originPx,textRectPx,effects,density,layoutDirection,typography,preferences,localeTags,orientationDegrees)
}

data class TextEffects(val outlinePx: Float,val shadowRadiusPx: Float) {
    /** Conservative shadow allowance; the raster verifier still establishes actual containment. */
    val outsetPx: Float get()=outlinePx+shadowRadiusPx*3f
}
fun effectAllowancePx(preferences: LayoutPreferences,density: Float): Float =
    (preferences.borderWidthDp+preferences.outlineWidthDp+preferences.shadowRadiusDp*3)*density
