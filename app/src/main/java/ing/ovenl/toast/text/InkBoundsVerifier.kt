package ing.ovenl.toast.text

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import ing.ovenl.toast.display.encloses
import kotlin.math.floor

/** Shared text/effect painter: the offscreen proof and on-screen surface draw the same layout. */
internal fun DrawScope.paintSignText(layout: TextLayoutResult,origin: Offset,effects: TextEffects,
                                    textColor: Color,outlineColor: Color,shadowColor: Color) {
    // Main also owns Compose's process-wide Android text canvas, used by unrelated UI text.
    paintParagraphOnMain {
        if(effects.shadowRadiusPx>0f) drawText(layout,color=textColor,topLeft=origin,
            shadow=Shadow(shadowColor,Offset.Zero,effects.shadowRadiusPx),drawStyle=Fill)
        if(effects.outlinePx>0f) drawText(layout,color=outlineColor,topLeft=origin,
            shadow=Shadow.None,drawStyle=Stroke(width=effects.outlinePx*2f))
        drawText(layout,color=textColor,topLeft=origin,shadow=Shadow.None,drawStyle=Fill)
    }
}

class InkBoundsVerifier {
    data class Evidence(val boundsPx: Rect)
    fun verify(layout: TextLayoutResult,origin: Offset,inkLimit: Rect,effects: TextEffects,density: Density,direction: LayoutDirection): Evidence? {
        val wholeOrigin=Offset(floor(origin.x),floor(origin.y))
        val phase=origin-wholeOrigin
        val plan=probePlan(layout,effects,density,tiled=true) ?: return null
        // Cover EVERY pixel of the unchanged virtual overscan rectangle in bounded horizontal
        // strips. No sampling, scaling or monotonicity assumption. Only the outer proof edge
        // matters; a strip seam is not an ink boundary. Integer translation preserves pixel phase.
        val scan=try { RasterAlphaScanner(plan.width,plan.height) }
            catch (_: OutOfMemoryError) { return null }
        for(stripTop in 0 until plan.height step 256) {
            if(Thread.currentThread().isInterrupted) throw java.util.concurrent.CancellationException("Obsolete raster proof")
            val stripHeight=minOf(256,plan.height-stripTop)
            val bitmap=rasterBitmap(plan.width,stripHeight) { target ->
                withRasterCanvas(target) { canvas -> CanvasDrawScope().draw(density,direction,Canvas(canvas),Size(plan.width.toFloat(),stripHeight.toFloat())) {
                    paintSignText(layout,Offset(plan.guard.toFloat(),plan.guard.toFloat()-stripTop)+phase,effects,Color.White,Color.White,Color.White)
                } }
            } ?: return null
            try {
                scan.scanStrip(stripTop,bitmap.height) { pixels,firstRow,rows ->
                    bitmap.getPixels(pixels,0,bitmap.width,0,firstRow,bitmap.width,rows)
                }
            } finally { bitmap.recycle() }
        }
        val left=scan.left; val top=scan.top; val right=scan.right; val bottom=scan.bottom
        if(right<0 || left==0 || top==0 || right==plan.width-1 || bottom==plan.height-1) return null
        val bounds=Rect(wholeOrigin.x+left-plan.guard,wholeOrigin.y+top-plan.guard,
            wholeOrigin.x+right+1-plan.guard,wholeOrigin.y+bottom+1-plan.guard)
        return if(inkLimit.encloses(bounds)) Evidence(bounds) else null
    }
    private fun probePlan(layout: TextLayoutResult,effects: TextEffects,density: Density,tiled: Boolean): RasterProbePlan? {
        if(!effects.outlinePx.isFinite() || !effects.shadowRadiusPx.isFinite() || effects.outlinePx<0 || effects.shadowRadiusPx<0) return null
        val fontPx=with(density) { layout.layoutInput.style.fontSize.toPx() }
        val text=layout.layoutInput.text.text
        var start=0
        var maximumScalars=1
        for(end in AndroidTextBoundaries().graphemeEnds(text)) {
            maximumScalars=maxOf(maximumScalars,text.codePointCount(start,end))
            start=end
        }
        return if(tiled) RasterProbePlan.tiled(layout.size.width,layout.size.height,fontPx,effects.outsetPx,maximumScalars)
            else RasterProbePlan.create(layout.size.width,layout.size.height,fontPx,effects.outsetPx,maximumScalars)
    }
    internal fun rasterize(layout: TextLayoutResult,effects: TextEffects,density: Density,direction: LayoutDirection,phase: Offset=Offset.Zero): Pair<Bitmap,Int>? {
        val plan=probePlan(layout,effects,density,tiled=false) ?: return null
        val guard=plan.guard
        val width=plan.width
        val height=plan.height
        val bitmap=rasterBitmap(width,height) { target ->
        withRasterCanvas(target) { canvas -> CanvasDrawScope().draw(density,direction,Canvas(canvas),Size(width.toFloat(),height.toFloat())) {
            paintSignText(layout,Offset(guard.toFloat(),guard.toFloat())+phase,effects,Color.White,Color.White,Color.White)
        } }
        } ?: return null
        return bitmap to guard
    }
}
