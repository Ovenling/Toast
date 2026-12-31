package ing.ovenl.toast.text

import kotlin.math.ceil
import kotlin.math.max

/** A proof buffer is never cropped or scaled to fit the memory budget. */
internal data class RasterProbePlan(val width: Int,val height: Int,val guard: Int) {
    companion object {
        fun create(width: Int,height: Int,fontPx: Float,effectOutsetPx: Float,maximumClusterScalars: Int): RasterProbePlan? =
            plan(width,height,fontPx,effectOutsetPx,maximumClusterScalars,8_388_608)
        fun tiled(width: Int,height: Int,fontPx: Float,effectOutsetPx: Float,maximumClusterScalars: Int): RasterProbePlan? =
            plan(width,height,fontPx,effectOutsetPx,maximumClusterScalars,67_108_864)
        private fun plan(width: Int,height: Int,fontPx: Float,effectOutsetPx: Float,maximumClusterScalars: Int,pixelBudget: Long): RasterProbePlan? {
            if(width<=0 || height<=0 || !fontPx.isFinite() || fontPx<=0 || !effectOutsetPx.isFinite() || effectOutsetPx<0 || maximumClusterScalars !in 1..64) return null
            // Generous per-scalar allowance for stacked marks. Touching the resulting edge is
            // independently rejected by the raster scan; device font review remains required.
            val requestedGuard=ceil(max(64.0,fontPx.toDouble()*4*maximumClusterScalars+effectOutsetPx+4))
            if(requestedGuard>4096) return null
            val guard=requestedGuard.toInt()
            val totalWidth=width.toLong()+2L*guard
            val totalHeight=height.toLong()+2L*guard
            if(totalWidth !in 1..8192 || totalHeight !in 1..8192 || totalWidth*totalHeight>pixelBudget) return null
            return RasterProbePlan(totalWidth.toInt(),totalHeight.toInt(),guard)
        }
    }
}
