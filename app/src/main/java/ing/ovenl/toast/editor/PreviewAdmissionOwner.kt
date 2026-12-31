package ing.ovenl.toast.editor

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.display.DisplayGeometry
import ing.ovenl.toast.display.EdgeInsets
import ing.ovenl.toast.text.SignAdmission

/** The route root owns current-input proofs; a preview never retains an Activity or old drafts. */
internal val LocalPreviewAdmission = staticCompositionLocalOf<SignAdmission?> { null }

/** Canonical pixels shared by admission, native input and the presented background. */
internal data class PreviewViewport(val widthPx:Int,val heightPx:Int,val bottomInsetPx:Int=0) {
    fun geometry(density:Density)=DisplayGeometry(Rect(0f,0f,widthPx.toFloat(),heightPx.toFloat()),
        EdgeInsets(0f,0f,0f,bottomInsetPx.toFloat()),null,0,0,density.density,density.fontScale)
}
internal fun canonicalPreviewViewport(landscape:Boolean,density:Density)=with(density) {
    PreviewViewport((if(landscape) 640.dp else 360.dp).roundToPx(),(if(landscape) 360.dp else 640.dp).roundToPx())
}

/** A single complete, current-message preview across route replacements. This is not admission
 * for a new theme, and never survives an incompatible text or display context.
 */
internal class PreviewFrames {
    private data class Frame(val result:ing.ovenl.toast.text.AdmissionResult,val viewport:PreviewViewport,
        val density:Float,val fontScale:Float,val locales:String)
    private var frame:Frame?=null
    fun read(sign:ing.ovenl.toast.model.SignSnapshot,landscape:Boolean,density:androidx.compose.ui.unit.Density,
             locales:String,viewport:PreviewViewport=canonicalPreviewViewport(landscape,density)):ing.ovenl.toast.text.AdmissionResult? = frame?.takeIf {
        it.result.sign.message==sign.message && it.viewport==viewport && it.density==density.density &&
            it.fontScale==density.fontScale && it.locales==locales && it.result.layout?.matches(it.result.sign)==true
    }?.result
    fun retain(result:ing.ovenl.toast.text.AdmissionResult,landscape:Boolean,density:androidx.compose.ui.unit.Density,locales:String,viewport:PreviewViewport=canonicalPreviewViewport(landscape,density)) {
        if(result.canShow && result.layout?.matches(result.sign)==true) frame=Frame(result,viewport,density.density,density.fontScale,locales)
    }
    fun retainOnlyMessage(message:String) {
        if(frame?.result?.sign?.message!=message) frame=null
    }
    fun forget() { frame=null }
}
internal val LocalPreviewFrames = staticCompositionLocalOf<PreviewFrames?> { null }
