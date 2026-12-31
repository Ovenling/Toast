package ing.ovenl.toast.text

import android.graphics.Bitmap
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[30,36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
class ParagraphPaintHostTest {
    private val main=Handler(Looper.getMainLooper())
    private fun onMain(block:()->Unit)=InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private fun await(latch:CountDownLatch)=assertTrue("Paint checkpoint timed out",latch.await(10,TimeUnit.SECONDS))
    private fun layout(text:String):TextLayoutResult {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        return TextMeasurer(createFontFamilyResolver(context),Density(1f),LayoutDirection.Ltr,cacheSize=0)
            .measure(AnnotatedString(text),TextStyle(fontSize=28.sp),constraints=Constraints(maxWidth=220))
    }
    private fun bitmap()=Bitmap.createBitmap(280,220,Bitmap.Config.ARGB_8888)
    private fun paint(canvas:android.graphics.Canvas,layout:TextLayoutResult,proof:Boolean) {
        CanvasDrawScope().draw(Density(1f),LayoutDirection.Ltr,Canvas(canvas),Size(280f,220f)) {
            if(proof) paintSignText(layout,Offset(8f,8f),TextEffects(0f,0f),Color.White,Color.White,Color.White)
            // Deliberately bypass Toast's painter, just as Material Text and native editing do.
            else drawText(layout,color=Color.Red,topLeft=Offset(8f,8f))
        }
    }
    private fun pixels(bitmap:Bitmap)=IntArray(bitmap.width*bitmap.height).also {
        bitmap.getPixels(it,0,bitmap.width,0,0,bitmap.width,bitmap.height)
    }

    @Test fun background_proof_cannot_redirect_an_unrelated_ui_paragraph_to_either_canvas() =
        assertConcurrentPaintsStayIsolated(sharedParagraph=false)

    @Test fun background_proof_and_ui_copy_of_the_same_paragraph_keep_their_own_ink() =
        assertConcurrentPaintsStayIsolated(sharedParagraph=true)

    private fun assertConcurrentPaintsStayIsolated(sharedParagraph:Boolean) {
        lateinit var proof:TextLayoutResult
        lateinit var ui:TextLayoutResult
        onMain {
            proof=layout("00427 proof text wraps across several separate lines")
            ui=if(sharedParagraph) proof.copy() else layout("UI controls")
            assertTrue("Must pause before further lines are painted",proof.lineCount>=3)
            if(sharedParagraph) assertSame(proof.multiParagraph,ui.multiParagraph)
            else assertNotSame(proof.multiParagraph,ui.multiParagraph)
        }
        val proofExpected=bitmap(); val uiExpected=bitmap()
        val proofActual=bitmap(); val uiActual=bitmap()
        val entered=CountDownLatch(1); val release=CountDownLatch(1); val uiDone=CountDownLatch(1)
        val actualPaintThread=AtomicReference<Thread>()
        val failure=AtomicReference<Throwable>()
        val canvas=PausingCanvas(proofActual) {
            actualPaintThread.set(Thread.currentThread())
            entered.countDown()
            await(release)
        }
        val worker=Thread {
            try { paint(canvas,proof,true) } catch(error:Throwable) { failure.set(error) }
        }
        try {
            onMain {
                paint(android.graphics.Canvas(proofExpected),proof,true)
                paint(android.graphics.Canvas(uiExpected),ui,false)
            }
            worker.start()
            await(entered)
            main.post {
                try { paint(android.graphics.Canvas(uiActual),ui,false) }
                catch(error:Throwable) { failure.set(error) }
                finally { uiDone.countDown() }
            }
            // Force the unsafe old worker interleaving. A Main-owned paint instead completes
            // before the queued UI draw, so there is no nested draw or scheduling assumption.
            if(actualPaintThread.get()!=Looper.getMainLooper().thread) await(uiDone)
            release.countDown()
            worker.join(10_000)
            await(uiDone)
            assertFalse("Proof worker must finish",worker.isAlive)
            failure.get()?.let { throw AssertionError("Native painting failed",it) }
            assertArrayEquals("Proof ink leaked into the unrelated UI canvas",pixels(uiExpected),pixels(uiActual))
            assertArrayEquals("Proof canvas lost lines to a concurrent UI draw",pixels(proofExpected),pixels(proofActual))
            assertSame("Compose's static Android text canvas must only be used on Main",Looper.getMainLooper().thread,actualPaintThread.get())
        } finally {
            release.countDown()
            worker.join(10_000)
            onMain { }
            listOf(proofExpected,uiExpected,proofActual,uiActual).forEach(Bitmap::recycle)
        }
    }

    private class PausingCanvas(bitmap:Bitmap,private val firstDraw:()->Unit):android.graphics.Canvas(bitmap) {
        private var paused=false
        private fun pauseOnce() { if(!paused) { paused=true; firstDraw() } }
        override fun drawTextRun(text:CharArray,index:Int,count:Int,contextIndex:Int,contextCount:Int,
                                 x:Float,y:Float,isRtl:Boolean,paint:Paint) {
            pauseOnce(); super.drawTextRun(text,index,count,contextIndex,contextCount,x,y,isRtl,paint)
        }
        override fun drawTextRun(text:CharSequence,start:Int,end:Int,contextStart:Int,contextEnd:Int,
                                 x:Float,y:Float,isRtl:Boolean,paint:Paint) {
            pauseOnce(); super.drawTextRun(text,start,end,contextStart,contextEnd,x,y,isRtl,paint)
        }
        override fun drawTextRun(text:android.graphics.text.MeasuredText,start:Int,end:Int,contextStart:Int,contextEnd:Int,
                                 x:Float,y:Float,isRtl:Boolean,paint:Paint) {
            pauseOnce(); super.drawTextRun(text,start,end,contextStart,contextEnd,x,y,isRtl,paint)
        }
        override fun drawText(text:String,start:Int,end:Int,x:Float,y:Float,paint:Paint) {
            pauseOnce(); super.drawText(text,start,end,x,y,paint)
        }
        override fun drawText(text:CharSequence,start:Int,end:Int,x:Float,y:Float,paint:Paint) {
            pauseOnce(); super.drawText(text,start,end,x,y,paint)
        }
        override fun drawText(text:String,x:Float,y:Float,paint:Paint) {
            pauseOnce(); super.drawText(text,x,y,paint)
        }
        override fun drawText(text:CharArray,index:Int,count:Int,x:Float,y:Float,paint:Paint) {
            pauseOnce(); super.drawText(text,index,count,x,y,paint)
        }
    }
}
