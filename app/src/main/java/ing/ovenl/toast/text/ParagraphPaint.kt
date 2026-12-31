package ing.ovenl.toast.text

import android.os.Handler
import android.os.Looper
import android.os.Trace
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

private val paragraphPaintHandler by lazy { Handler(Looper.getMainLooper()) }

/**
 * Compose 1.9's Android TextLayout shares a process-wide mutable TextAndroidCanvas, including
 * Material Text and editable text. A paragraph lock cannot protect a different layout or UI text.
 * Only the synchronous paint group belongs on Main; layout selection and pixel scans stay with
 * the caller. Never hold a paragraph monitor while waiting for Main.
 *
 * The caller owns its raster bitmap. Cancellation can skip a queued paint, but once painting
 * starts we must wait for it to finish before returning, throwing, detaching or recycling.
 */
internal fun paintParagraphOnMain(paint:()->Unit) {
    if(Looper.myLooper()==Looper.getMainLooper()) {
        tracedParagraphPaint(paint)
        return
    }
    if(Thread.currentThread().isInterrupted) throw CancellationException("Obsolete paragraph paint")
    val task=ParagraphPaintTask(paint)
    val handler=paragraphPaintHandler
    check(handler.post(task)) { "Main looper rejected paragraph paint" }
    var interrupted=false
    while(true) {
        try {
            task.finished.await()
            break
        } catch(_:InterruptedException) {
            interrupted=true
            if(task.cancelBeforeStart()) {
                handler.removeCallbacks(task)
                break
            }
            // Already running: retain bitmap ownership until Main has left the paint group.
        }
    }
    if(interrupted || Thread.currentThread().isInterrupted) {
        Thread.currentThread().interrupt()
        throw CancellationException("Obsolete paragraph paint")
    }
    task.failure?.let { throw it }
}

private class ParagraphPaintTask(private val paint:()->Unit):Runnable {
    private enum class State { Pending, Running, Cancelled }
    private val state=AtomicReference(State.Pending)
    val finished=CountDownLatch(1)
    var failure:Throwable?=null
        private set
    fun cancelBeforeStart()=state.compareAndSet(State.Pending,State.Cancelled)
    override fun run() {
        if(!state.compareAndSet(State.Pending,State.Running)) return
        try { tracedParagraphPaint(paint) }
        catch(error:Throwable) { failure=error }
        finally { finished.countDown() }
    }
}

/** No text or font identity enters the trace; separates a cold raster proof from GPU startup. */
private inline fun tracedParagraphPaint(paint:()->Unit) {
    Trace.beginSection("Toast/paragraph proof paint")
    try { paint() } finally { Trace.endSection() }
}
