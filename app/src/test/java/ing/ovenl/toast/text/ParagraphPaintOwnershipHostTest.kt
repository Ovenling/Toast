package ing.ovenl.toast.text

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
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
class ParagraphPaintOwnershipHostTest {
    private val main=Handler(Looper.getMainLooper())
    private fun onMain(block:()->Unit)=InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private fun await(latch:CountDownLatch)=assertTrue("Ownership checkpoint timed out",latch.await(10,TimeUnit.SECONDS))
    private fun join(worker:Thread) { worker.join(10_000); assertFalse("Worker must finish",worker.isAlive) }
    private fun awaitWaiting(worker:Thread) {
        val deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10)
        while(worker.isAlive && worker.state!=Thread.State.WAITING && System.nanoTime()<deadline) Thread.yield()
        assertEquals("Worker should be waiting for Main",Thread.State.WAITING,worker.state)
    }

    @Test fun main_caller_paints_inline_without_posting_or_waiting() {
        onMain {
            var painted=false
            paintParagraphOnMain {
                assertSame(Looper.getMainLooper(),Looper.myLooper())
                painted=true
            }
            assertTrue(painted)
        }
    }

    @Test fun already_interrupted_worker_never_posts_or_paints_and_retains_interrupt() {
        val draws=AtomicInteger()
        val failure=AtomicReference<Throwable>()
        val interrupted=AtomicReference<Boolean>()
        val worker=Thread {
            Thread.currentThread().interrupt()
            try { paintParagraphOnMain { draws.incrementAndGet() } }
            catch(error:Throwable) { failure.set(error) }
            finally { interrupted.set(Thread.currentThread().isInterrupted) }
        }
        worker.start();join(worker);onMain { }
        assertTrue(failure.get() is CancellationException)
        assertEquals(true,interrupted.get())
        assertEquals(0,draws.get())
    }

    @Test fun queued_cancellation_recycles_once_and_cannot_paint_after_main_resumes() {
        val mainEntered=CountDownLatch(1);val releaseMain=CountDownLatch(1)
        val bitmap=AtomicReference<Bitmap>()
        val draws=AtomicInteger()
        val failure=AtomicReference<Throwable>()
        main.post { mainEntered.countDown();await(releaseMain) }
        await(mainEntered)
        val worker=Thread {
            try { rasterBitmap(12,12) { owned ->
                bitmap.set(owned)
                paintParagraphOnMain {
                    draws.incrementAndGet()
                    owned.eraseColor(android.graphics.Color.WHITE)
                }
            } }
            catch(error:Throwable) {failure.set(error)}
        }
        try {
            worker.start();awaitWaiting(worker);worker.interrupt();join(worker)
            assertTrue(failure.get() is CancellationException)
            assertTrue("Queued cancellation must release its allocation",bitmap.get().isRecycled)
            assertEquals(0,draws.get())
        } finally { releaseMain.countDown();join(worker);onMain { } }
        assertEquals("The cancelled queued runnable must never access the recycled bitmap",0,draws.get())
    }

    @Test fun running_cancellation_cannot_release_bitmap_until_main_paint_has_exited() {
        val entered=CountDownLatch(1);val release=CountDownLatch(1);val workerDone=CountDownLatch(1)
        val bitmap=AtomicReference<Bitmap>()
        val failure=AtomicReference<Throwable>()
        val worker=Thread {
            try { rasterBitmap(12,12) { owned ->
                bitmap.set(owned)
                paintParagraphOnMain {
                    assertSame(Looper.getMainLooper(),Looper.myLooper())
                    entered.countDown();await(release)
                    assertFalse("Main still owns the target",owned.isRecycled)
                    owned.eraseColor(android.graphics.Color.WHITE)
                }
            } }
            catch(error:Throwable) {failure.set(error)}
            finally {workerDone.countDown()}
        }
        try {
            worker.start();await(entered);worker.interrupt()
            assertFalse("Cancellation must wait through an already started paint",workerDone.await(100,TimeUnit.MILLISECONDS))
            assertFalse(bitmap.get().isRecycled)
        } finally {release.countDown();join(worker);onMain { }}
        assertTrue(failure.get() is CancellationException)
        assertTrue(bitmap.get().isRecycled)
    }

    @Test fun native_paint_failure_reaches_worker_unchanged_after_its_bitmap_is_recycled() {
        val bitmap=AtomicReference<Bitmap>()
        val actual=AtomicReference<Throwable>()
        val expected=IllegalStateException("synthetic native paint failure")
        val worker=Thread {
            try {rasterBitmap(12,12) { owned ->
                bitmap.set(owned)
                paintParagraphOnMain {throw expected}
            }} catch(error:Throwable) {actual.set(error)}
        }
        worker.start();join(worker)
        assertSame(expected,actual.get())
        assertTrue(bitmap.get().isRecycled)
    }

    @Test fun main_paint_memory_denial_still_fails_closed_and_recycles_the_allocation() {
        val bitmap=AtomicReference<Bitmap>()
        val result=AtomicReference<Bitmap>()
        val failure=AtomicReference<Throwable>()
        val worker=Thread {
            try { result.set(rasterBitmap(12,12) { owned ->
                bitmap.set(owned)
                paintParagraphOnMain {throw OutOfMemoryError("synthetic native allocation")}
            }) } catch(error:Throwable) {failure.set(error)}
        }
        worker.start();join(worker)
        assertNull(failure.get());assertNull(result.get())
        assertTrue(bitmap.get().isRecycled)
    }
}
