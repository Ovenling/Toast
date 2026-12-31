package ing.ovenl.toast.themes.layercake

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Trace
import android.view.Surface
import androidx.compose.runtime.mutableLongStateOf
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** GLES returns bottom-up RGBA bytes. Read ABGR words, then swap red and blue
 * in the one staging array. Negative stride flips rows during the bitmap copy. */
internal fun layercakeReadbackBitmap(bytes: ByteBuffer, width: Int, height: Int): Bitmap {
    require(width > 0 && height > 0 && width.toLong() * height * 4 == bytes.capacity().toLong())
    val pixels = IntArray(width * height)
    bytes.rewind()
    bytes.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(pixels)
    for (index in pixels.indices) {
        val abgr = pixels[index]
        pixels[index] = (abgr and 0xff00ff00.toInt()) or
            ((abgr and 255) shl 16) or ((abgr ushr 16) and 255)
    }
    return Bitmap.createBitmap(pixels, (height - 1) * width, -width, width, height, Bitmap.Config.ARGB_8888)
}

internal data class LayercakeGpuFrame(
    val id: String, val version: Int, val width: Int, val height: Int,
    val seconds: Float, val revision: Long,
) {
    fun canRetain(revision: Long, width: Int, height: Int): Boolean =
        this.revision == revision && this.width == width && this.height == height
}
// Trimming before the first preview must not start the EGL thread.
internal object PreviewBitmaps {
    val cache = LayercakeGpuCache<LayercakeGpuThumbnailKey, Bitmap>(12L * 1024 * 1024) {
        it.allocationByteCount.toLong()
    }
    // Only backgrounds, never message pixels. Navigation snapshots have a separate small budget;
    // eviction only drops references because an Image may still be displaying the bitmap.
    val presentations = LayercakeGpuCache<LayercakeGpuThumbnailKey, Bitmap>(2L * 1024 * 1024) {
        it.allocationByteCount.toLong()
    }

    fun clear() {
        cache.clear()
        presentations.clear()
    }
}

internal data class LayercakeGpuThumbnailKey(val id: String, val version: Int, val width: Int, val height: Int)

/** A surface's texture stays owned by this lease until EGL has stopped using it. */
internal class LayercakeGpuWindow(
    val texture: SurfaceTexture,
    val onFailure: (Long, RuntimeException) -> Unit,
    val onFrame: (Long) -> Unit,
) {
    val mailbox = LayercakeGpuMailbox<LayercakeGpuFrame>()
    val retired = AtomicBoolean(false)
    val textureReleased = AtomicBoolean(false)
    val revision = AtomicLong(0)
    val renderedRevision = AtomicLong(-1)
    val lastFrame = AtomicReference<LayercakeGpuFrame?>(null)
    val retentionRequested = AtomicBoolean(false)
    val failedRevision = AtomicLong(-1)
    // The EGL worker is the only reader/writer of the following two fields.
    var eglSurface: EGLSurface? = null
    var surface: Surface? = null
}

/**
 * Exactly one worker and at most one EGL context for the entire process, shared by live surfaces
 * and offscreen thumbnails. No Choreographer, delay loop, clock, or frame timer lives here.
 * EGL resources are torn down when the last live view and outstanding thumbnail leave.
 */
internal object LayercakeGpuRuntime {
    private val thread = HandlerThread("Toast-Layercake").apply { start() }
    private val worker = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val cache = PreviewBitmaps.cache
    private val presentations = PreviewBitmaps.presentations
    private val presentationRevision=mutableLongStateOf(0L)
    internal fun retainedFrame(key: LayercakeGpuThumbnailKey, live: Boolean): Bitmap? {
        // Observed by a cover's draw. If disposal captures after its first draw, the published
        // exact-recipe pixels must invalidate that draw rather than await an unrelated update.
        if(live) presentationRevision.longValue
        return (if(live) presentations[key] else null) ?: cache[key]
    }
    internal fun retainFrame(key: LayercakeGpuThumbnailKey, bitmap: Bitmap) {
        presentations.put(key,bitmap)
        presentationRevision.longValue++
    }

    private val pending = LayercakeGpuQueue<LayercakeGpuThumbnailKey, ThumbnailJob>(32)
    private val thumbnailLock = Any()
    private var thumbnailScheduled = false
    private var egl: Egl? = null
    private val captures = LayercakeGpuCaptures()
    private val windows = mutableSetOf<LayercakeGpuWindow>()
    private var application: Context? = null

    private class Subscription(val callback: (Result<Bitmap>) -> Unit) {
        val cancelled = AtomicBoolean(false)
    }
    private class ThumbnailJob(val subscribers: MutableList<Subscription> = mutableListOf())

    fun attach(context: Context, window: LayercakeGpuWindow) {
        val app = context.applicationContext
        worker.post { application = app; if (!window.retired.get()) windows.add(window) }
    }

    fun frame(window: LayercakeGpuWindow, frame: LayercakeGpuFrame) {
        if (window.retired.get() || window.failedRevision.get() == frame.revision) return
        window.revision.set(frame.revision)
        if (window.mailbox.offer(frame)) worker.post { drain(window) }
    }

    /** Retain a bounded reconstruction of the last swapped frame, never a UI-thread GPU copy.
     * Source logical resolution preserves scene geometry; filtering uses the reduced raster footprint.
     * This is an approximate continuity bridge, not a pixel-exact screenshot: TextureView callbacks
     * have no frame ID and reconstruction at a smaller viewport changes the sampling footprint.
     */
    fun retainWindowFrame(window: LayercakeGpuWindow, revision: Long, width: Int, height: Int) {
        val frame = window.lastFrame.get()?.takeIf { it.canRetain(revision, width, height) } ?: return
        if (!window.retentionRequested.compareAndSet(false, true)) return
        // Reserve before retire marks the window inactive. A concurrently finishing drain must
        // not tear down its warm EGL context before this queued one-off snapshot uses it.
        captures.begin()
        if (!worker.post {
            try {
                val state = egl
                if (state != null) {
                    val bitmap = traced("Layercake/snapshot") { renderSnapshot(state, frame) }
                    val key = LayercakeGpuThumbnailKey(frame.id, frame.version, bitmap.width, bitmap.height)
                    main.post { retainFrame(key, bitmap) }
                }
            } catch (_: Exception) {
                // Continuity is best-effort; the exact-recipe frozen thumbnail remains usable.
                resetEgl()
            } catch (_: LinkageError) {
                resetEgl()
            } finally {
                captures.end()
                releaseIfIdle()
            }
        }) captures.end()
    }

    /** Returning false from TextureView destruction transfers texture release to this worker. */
    fun retire(window: LayercakeGpuWindow, releaseTexture: Boolean) {
        window.retired.set(true)
        window.mailbox.close()
        worker.post {
            releaseWindow(window)
            windows.remove(window)
            if (releaseTexture && window.textureReleased.compareAndSet(false, true)) window.texture.release()
            releaseIfIdle()
        }
    }

    fun thumbnail(context: Context, key: LayercakeGpuThumbnailKey, callback: (Result<Bitmap>) -> Unit): () -> Unit {
        val subscription = Subscription(callback)
        val cached = cache[key]
        if (cached != null) {
            deliver(subscription, Result.success(cached))
            return { subscription.cancelled.set(true) }
        }
        var start = false
        var admitted = true
        synchronized(thumbnailLock) {
            val job = pending[key] ?: ThumbnailJob()
            job.subscribers.add(subscription)
            admitted = pending.put(key, job)
            if (admitted && !thumbnailScheduled) { thumbnailScheduled = true; start = true }
        }
        if (!admitted) deliver(subscription, Result.failure(IllegalStateException("Layercake thumbnail queue is full")))
        if (start) {
            val app = context.applicationContext
            worker.post { application = app; drainThumbnail() }
        }
        return {
            subscription.cancelled.set(true)
            synchronized(thumbnailLock) {
                pending[key]?.let { job ->
                    job.subscribers.removeAll { it.cancelled.get() }
                    if (job.subscribers.isEmpty()) pending.remove(key)
                }
            }
        }
    }

    private fun deliver(subscription: Subscription, result: Result<Bitmap>) {
        main.post { if (!subscription.cancelled.get()) subscription.callback(result) }
    }

    private fun drain(window: LayercakeGpuWindow) {
        val frame = window.mailbox.take()
        if (frame != null && !window.retired.get() && window.revision.get() == frame.revision &&
            window.failedRevision.get() != frame.revision) {
            try {
                val state = context()
                if (window.eglSurface == null) {
                    val surface = Surface(window.texture)
                    window.surface = surface
                    window.eglSurface = EGL14.eglCreateWindowSurface(state.display, state.config, surface,
                        intArrayOf(EGL14.EGL_NONE), 0)
                    state.checkSurface(window.eglSurface!!, "create window")
                }
                state.makeCurrent(window.eglSurface!!)
                state.draw(application!!, frame)
                if (!EGL14.eglSwapBuffers(state.display, window.eglSurface!!)) state.fail("swap window")
                window.lastFrame.set(frame)
                if (window.renderedRevision.getAndSet(frame.revision) != frame.revision) {
                    main.post {
                        if (!window.retired.get() && window.revision.get() == frame.revision) window.onFrame(frame.revision)
                    }
                }
            } catch (failure: Exception) {
                fail(window, frame, layercakeGpuFailure("frame", failure))
            } catch (failure: LinkageError) {
                // Unavailable platform GL (including host tests) is an explicit failure, never a fake frame.
                fail(window, frame, IllegalStateException("Layercake GPU is unavailable", failure))
            }
        }
        if (window.mailbox.complete()) worker.post { drain(window) }
        releaseIfIdle()
    }

    private fun fail(window: LayercakeGpuWindow, frame: LayercakeGpuFrame, failure: RuntimeException) {
        window.failedRevision.set(frame.revision)
        resetEgl()
        main.post {
            if (!window.retired.get() && window.revision.get() == frame.revision) window.onFailure(frame.revision, failure)
        }
    }

    private fun drainThumbnail() {
        val work = synchronized(thumbnailLock) { pending.take() }
        if (work != null) {
            val (key, job) = work
            if (job.subscribers.any { !it.cancelled.get() }) {
                val result = try {
                    Result.success(cache[key] ?: renderThumbnail(key).also { cache.put(key, it) })
                } catch (failure: Exception) {
                    resetEgl(); Result.failure(layercakeGpuFailure("thumbnail", failure))
                } catch (failure: LinkageError) {
                    resetEgl(); Result.failure(IllegalStateException("Layercake GPU is unavailable", failure))
                }
                job.subscribers.forEach { deliver(it, result) }
            }
        }
        val more = synchronized(thumbnailLock) {
            (pending.size > 0).also { if (!it) thumbnailScheduled = false }
        }
        if (more) worker.post { drainThumbnail() }
        releaseIfIdle()
    }

    private fun renderThumbnail(key: LayercakeGpuThumbnailKey): Bitmap {
        val state = context()
        val surface = state.pbuffer(key.width, key.height)
        try {
            state.makeCurrent(surface)
            state.draw(application!!, LayercakeGpuFrame(key.id, key.version, key.width, key.height, 0f, 0))
            return readBitmap(state, key.width, key.height)
        } finally {
            EGL14.eglMakeCurrent(state.display, state.root, state.root, state.context)
            EGL14.eglDestroySurface(state.display, surface)
        }
    }

    private fun renderSnapshot(state: Egl, frame: LayercakeGpuFrame): Bitmap {
        val dimensions = requireNotNull(layercakeGpuThumbnailSize(frame.width, frame.height))
        val surface = state.pbuffer(dimensions.first, dimensions.second)
        try {
            state.makeCurrent(surface)
            state.draw(application!!, frame, dimensions.first, dimensions.second)
            return readBitmap(state, dimensions.first, dimensions.second)
        } finally {
            EGL14.eglMakeCurrent(state.display, state.root, state.root, state.context)
            EGL14.eglDestroySurface(state.display, surface)
        }
    }

    private fun readBitmap(state: Egl, width: Int, height: Int): Bitmap {
        val bytes = ByteBuffer.allocateDirect(width * height * 4)
        GLES30.glReadPixels(0, 0, width, height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, bytes)
        state.checkGl("read snapshot")
        return layercakeReadbackBitmap(bytes, width, height)
    }

    private inline fun <T> traced(section: String, block: () -> T): T {
        Trace.beginSection(section)
        try { return block() } finally { Trace.endSection() }
    }

    private fun context(): Egl = egl ?: traced("Layercake/EGL startup") { Egl() }.also { egl = it }

    private fun releaseWindow(window: LayercakeGpuWindow) {
        egl?.let { state ->
            if (window.eglSurface != null) {
                EGL14.eglMakeCurrent(state.display, state.root, state.root, state.context)
                EGL14.eglDestroySurface(state.display, window.eglSurface)
            }
        }
        window.eglSurface = null
        window.surface?.release(); window.surface = null
    }

    private fun resetEgl() {
        windows.forEach(::releaseWindow)
        egl?.close()
        egl = null
    }

    private fun releaseIfIdle() {
        val live = windows.any { !it.retired.get() && it.failedRevision.get() != it.revision.get() }
        val thumbnails = synchronized(thumbnailLock) { thumbnailScheduled }
        if (!live && !thumbnails && !captures.pending) resetEgl()
    }

    private class Egl {
        var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
            private set
        lateinit var config: EGLConfig
            private set
        var context: EGLContext = EGL14.EGL_NO_CONTEXT
            private set
        var root: EGLSurface = EGL14.EGL_NO_SURFACE
            private set
        private val programs = mutableMapOf<Pair<String, Int>, Program>()

        init {
            try {
                display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                if (display == EGL14.EGL_NO_DISPLAY) fail("get display")
                val version = IntArray(2)
                if (!EGL14.eglInitialize(display, version, 0, version, 1)) fail("initialize")
                val configs = arrayOfNulls<EGLConfig>(1)
                val count = IntArray(1)
                val attributes = intArrayOf(
                    EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_DEPTH_SIZE, 0, EGL14.EGL_STENCIL_SIZE, 0,
                    EGL14.EGL_RENDERABLE_TYPE, 0x40, // EGL_OPENGL_ES3_BIT_KHR
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE,
                )
                if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) || count[0] == 0) fail("choose GLES3 config")
                config = configs[0] ?: throw IllegalStateException("Layercake has no EGL config")
                context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
                    intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
                if (context == EGL14.EGL_NO_CONTEXT) fail("create GLES3 context")
                root = pbuffer(1, 1)
                makeCurrent(root)
                check(GLES30.glGetString(GLES30.GL_VERSION)?.contains("OpenGL ES 3") == true) { "Layercake requires OpenGL ES 3" }
            } catch (failure: RuntimeException) { close(); throw failure }
        }

        fun fail(operation: String): Nothing = throw IllegalStateException("Layercake EGL $operation failed (0x${EGL14.eglGetError().toString(16)})")
        fun checkSurface(surface: EGLSurface, operation: String) { if (surface == EGL14.EGL_NO_SURFACE) fail(operation) }
        fun makeCurrent(surface: EGLSurface) {
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) fail("make current")
        }
        fun pbuffer(width: Int, height: Int): EGLSurface = EGL14.eglCreatePbufferSurface(display, config,
            intArrayOf(EGL14.EGL_WIDTH, width, EGL14.EGL_HEIGHT, height, EGL14.EGL_NONE), 0).also { checkSurface(it, "create pbuffer") }

        fun draw(application: Context, frame: LayercakeGpuFrame,
            viewportWidth: Int = frame.width, viewportHeight: Int = frame.height) {
            require(frame.version == 1 && frame.width > 0 && frame.height > 0)
            val program = programs.getOrPut(frame.id to frame.version) {
                traced("Layercake/compile ${frame.id}") {
                    Program(LayercakeShaders.fragment(application, frame.id), LayercakeShaders.uniforms(frame.id))
                }
            }
            GLES30.glViewport(0, 0, viewportWidth, viewportHeight)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glDisable(GLES30.GL_DITHER)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
            GLES30.glUseProgram(program.id)
            program.scalar("u_qt_Opacity", 1f)
            program.scalar("u_layercake_time", frame.seconds)
            program.vector2("u_layercake_resolution", frame.width.toFloat(), frame.height.toFloat())
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
            checkGl("draw ${frame.id}")
        }

        fun checkGl(operation: String) {
            val error = GLES30.glGetError()
            check(error == GLES30.GL_NO_ERROR) { "Layercake GLES $operation failed (0x${error.toString(16)})" }
        }

        fun close() {
            if (display == EGL14.EGL_NO_DISPLAY) return
            if (context != EGL14.EGL_NO_CONTEXT && root != EGL14.EGL_NO_SURFACE &&
                EGL14.eglMakeCurrent(display, root, root, context)) programs.values.forEach { GLES30.glDeleteProgram(it.id) }
            programs.clear()
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (root != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, root)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
            EGL14.eglReleaseThread()
            root = EGL14.EGL_NO_SURFACE; context = EGL14.EGL_NO_CONTEXT; display = EGL14.EGL_NO_DISPLAY
        }
    }

    private class Program(fragment: String, defaults: Map<String, FloatArray>) {
        val id: Int
        private val locations = mutableMapOf<String, Int>()
        init {
            val vertex = compile(GLES30.GL_VERTEX_SHADER, VERTEX)
            var pixel = 0
            var program = 0
            try {
                pixel = compile(GLES30.GL_FRAGMENT_SHADER, fragment)
                program = GLES30.glCreateProgram()
                check(program != 0) { "Layercake cannot allocate a GLES program" }
                GLES30.glAttachShader(program, vertex); GLES30.glAttachShader(program, pixel)
                GLES30.glLinkProgram(program)
                val status = IntArray(1)
                GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
                check(status[0] != 0) { "Layercake program link: ${GLES30.glGetProgramInfoLog(program).take(4096)}" }
                id = program
                GLES30.glUseProgram(id)
                // Default uniforms and their original float precision are immutable per recipe.
                defaults.forEach { (name, values) -> uniform("u_$name", values) }
            } catch (failure: RuntimeException) {
                if (program != 0) GLES30.glDeleteProgram(program)
                throw failure
            } finally {
                GLES30.glDeleteShader(vertex)
                if (pixel != 0) GLES30.glDeleteShader(pixel)
            }
        }
        fun scalar(name: String, value: Float) {
            val location = locations.getOrPut(name) { GLES30.glGetUniformLocation(id, name) }
            if (location >= 0) GLES30.glUniform1f(location, value)
        }
        fun vector2(name: String, x: Float, y: Float) {
            val location = locations.getOrPut(name) { GLES30.glGetUniformLocation(id, name) }
            if (location >= 0) GLES30.glUniform2f(location, x, y)
        }
        private fun uniform(name: String, values: FloatArray) {
            val location = locations.getOrPut(name) { GLES30.glGetUniformLocation(id, name) }
            if (location < 0) return // The original program may legitimately optimize an unused default away.
            when (values.size) {
                1 -> GLES30.glUniform1fv(location, 1, values, 0)
                2 -> GLES30.glUniform2fv(location, 1, values, 0)
                3 -> GLES30.glUniform3fv(location, 1, values, 0)
                4 -> GLES30.glUniform4fv(location, 1, values, 0)
                else -> error("Unsupported Layercake uniform $name")
            }
        }
        private fun compile(type: Int, source: String): Int {
            val shader = GLES30.glCreateShader(type)
            check(shader != 0) { "Layercake cannot allocate a GLES shader" }
            GLES30.glShaderSource(shader, source); GLES30.glCompileShader(shader)
            val status = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                val log = GLES30.glGetShaderInfoLog(shader)
                GLES30.glDeleteShader(shader)
                error("Layercake shader compile: ${log.take(4096)}")
            }
            return shader
        }
    }

    // Qt ShaderEffect uses a normalized top-left UV origin. Do not stretch geometry in fragment code.
    private const val VERTEX = """#version 300 es
precision highp float;
out vec2 v_uv;
void main() {
    vec2 corner = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    v_uv = vec2(corner.x, 1.0 - corner.y);
    gl_Position = vec4(corner * 2.0 - 1.0, 0.0, 1.0);
}
"""
}
