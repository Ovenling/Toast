package ing.ovenl.toast.themes.layercake

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.ui.viewinterop.AndroidView
import ing.ovenl.toast.model.ThemeSnapshot
import ing.ovenl.toast.themes.ThemeRenderer
import java.util.IdentityHashMap

/** A real TextureView is composed behind Toast's existing Canvas/text foreground and transforms. */
@Composable
fun LayercakeBackground(
    theme: ThemeSnapshot,
    timeNanos: Long,
    modifier: Modifier = Modifier,
    onReady: (Boolean) -> Unit = {},
    onFailure: (RuntimeException) -> Unit,
) {
    val failure by rememberUpdatedState(onFailure)
    // A new recipe owns a new BufferQueue. No delayed old-recipe texture callback can reveal
    // its pixels under the new recipe, while clock/text-only changes retain the live view.
    key(theme.rendererId, theme.rendererVersion) {
    var ready by remember { mutableStateOf(false) }
    var covered by remember { mutableStateOf(false) }
    // Read both state values in composition so a cached cover can wake a paused preview.
    // A read only inside SideEffect would not observe covered's availability transition.
    val drawable=ready || covered
    SideEffect { onReady(drawable) }
    Box(modifier.clipToBounds()) {
        AndroidView(
            factory = { context -> LayercakeTextureView(context) },
            modifier = Modifier.matchParentSize(),
            update = { it.update(theme, timeNanos, { ready = it }) { error -> failure(error) } },
            onRelease = { it.releaseRenderer() },
        )
        // Keep the TextureView drawable while covering its uninitialized buffer. Alpha=0 can
        // suppress draw/applyUpdate and prevent the first consumed-frame callback altogether.
        if (!ready) LayercakeThumbnail(theme, Modifier.matchParentSize(), liveContinuity=true,
            onReady={ covered=it })
    }
    }
}

/** Frozen actual GLES output, sharing a bounded bitmap cache and a single offscreen EGL worker. */
@Composable
fun LayercakeThumbnail(
    theme: ThemeSnapshot,
    modifier: Modifier = Modifier,
    liveContinuity: Boolean = false,
    onReady: (Boolean) -> Unit = {},
    onFailure: (RuntimeException) -> Unit = {},
) {
    val context = LocalContext.current.applicationContext
    var size by remember { mutableStateOf(IntSize.Zero) }
    val dimensions = layercakeGpuThumbnailSize(size.width, size.height)
    val id = LayercakeCatalog.id(theme)
    val key = if (dimensions != null && id != null) LayercakeGpuThumbnailKey(
        id, theme.rendererVersion, dimensions.first, dimensions.second,
    ) else null
    val loaded by produceState<Pair<LayercakeGpuThumbnailKey, Result<Bitmap>>?>(null, key) {
        value = null
        if (key != null) {
            val cancel = LayercakeGpuRuntime.thumbnail(context, key) { value = key to it }
            awaitDispose { cancel() }
        }
    }
    val result = loaded?.takeIf { it.first == key }?.second
    val failure by rememberUpdatedState(onFailure)
    val error = result?.exceptionOrNull()
    LaunchedEffect(key, error) {
        if (error != null) failure(error as? RuntimeException ?: IllegalStateException("Layercake thumbnail failed", error))
    }
    val background = ThemeRenderer.fallbackBackground(theme)
    val ready by rememberUpdatedState(onReady)
    val available=key?.let { LayercakeGpuRuntime.retainedFrame(it,liveContinuity) } ?: result?.getOrNull()
    // Publish matching cached/finished pixels independently of whether the platform schedules
    // another draw while a coherent old sign covers this warming surface.
    SideEffect { ready(available!=null) }
    Box(modifier.clipToBounds().background(Color(background.toInt()).copy(alpha = 1f))
        .onSizeChanged { size = it }.drawWithContent {
            drawContent()
            // Measure happens before drawing, but Compose's size state/coroutine delivery may
            // not. Read the exact-recipe, exact-aspect cache at draw time to bridge that frame.
            val dimensions=layercakeGpuThumbnailSize(this.size.width.roundToInt(),this.size.height.roundToInt())
            val drawKey=if(id!=null && dimensions!=null) LayercakeGpuThumbnailKey(id,theme.rendererVersion,
                dimensions.first,dimensions.second) else null
            val bitmap=drawKey?.let { LayercakeGpuRuntime.retainedFrame(it,liveContinuity) }
                ?: available?.takeIf { key==drawKey }
            if(bitmap!=null) drawImage(bitmap.asImageBitmap(),dstOffset=IntOffset.Zero,
                dstSize=IntSize(this.size.width.roundToInt(),this.size.height.roundToInt()))
            ready(bitmap!=null)
        })
}

/** UI-thread view state; all EGL calls and all SurfaceTexture releases are serialized elsewhere. */
private class LayercakeTextureView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    private data class Attachment(val token: Long, val window: LayercakeGpuWindow)
    private val lifecycle = LayercakeGpuLifecycle()
    private var attachment: Attachment? = null
    private val ownedTextures = IdentityHashMap<SurfaceTexture, Attachment>()
    private var recipe: Pair<String, Int>? = null
    private var revision = 0L
    private val localFailures = LayercakeGpuFailureGate()
    private var timeNanos = 0L
    private var theme: ThemeSnapshot? = null
    private var failure: (RuntimeException) -> Unit = {}
    private var readiness: (Boolean) -> Unit = {}
    private var released = false
    private var updated = false
    private var swapped = false

    init {
        isOpaque = true
        surfaceTextureListener = this
    }

    fun update(theme: ThemeSnapshot, timeNanos: Long, readiness: (Boolean) -> Unit, failure: (RuntimeException) -> Unit) {
        if (released) return
        this.failure = failure
        this.readiness = readiness
        this.theme = theme
        this.timeNanos = timeNanos
        val next = LayercakeCatalog.id(theme)?.let { it to theme.rendererVersion }
        if (recipe != next) {
            recipe = next
            revision++
            updated = false; swapped = false; readiness(false)
        }
        render(width, height)
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        if (released || ownedTextures.containsKey(texture)) return
        // If platform callbacks overlap, stop the old producer but retain its ownership record
        // until that exact texture is destroyed; a late destruction cannot release the new one.
        attachment?.let { LayercakeGpuRuntime.retire(it.window, releaseTexture = false) }
        val token = lifecycle.attach() ?: return
        updated = false; swapped = false; readiness(false)
        val window = LayercakeGpuWindow(texture,
            onFailure = { failedRevision, error ->
                if (lifecycle.accepts(token) && revision == failedRevision) failure(error)
            },
            onFrame = { renderedRevision ->
                if (lifecycle.accepts(token) && revision == renderedRevision) {
                    swapped = true
                    if (updated) readiness(true)
                }
            },
        )
        attachment = Attachment(token, window).also { ownedTextures[texture] = it }
        LayercakeGpuRuntime.attach(context, window)
        render(width, height)
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
        if (attachment?.window?.texture === texture) render(width, height)
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        if(attachment?.window?.texture === texture) queueRetainedFrame()
        val old = ownedTextures.remove(texture) ?: return true
        if (attachment === old) {
            attachment = null
            updated = false; swapped = false; readiness(false)
        }
        lifecycle.detach(old.token)
        LayercakeGpuRuntime.retire(old.window, releaseTexture = true)
        // The EGL worker releases this texture only after destroying the corresponding EGL surface.
        return false
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        val current = attachment ?: return
        if (current.window.texture !== texture || !lifecycle.accepts(current.token)) return
        updated = true
        if (swapped && current.window.renderedRevision.get() == revision) readiness(true)
    }

    private fun render(width: Int, height: Int) {
        if (released || width <= 0 || height <= 0) return
        val current = attachment ?: return
        if (!localFailures.allows(current.token, revision)) return
        val scene = recipe ?: return
        val currentTheme = theme ?: return
        val requestRevision = revision
        val error = layercakeGpuRequest {
            LayercakeGpuRuntime.frame(current.window, LayercakeGpuFrame(
                scene.first, scene.second, width, height,
                layercakeGpuSeconds(timeNanos, currentTheme.motion.enabled, currentTheme.motion.speed), requestRevision,
            ))
        }.exceptionOrNull()
        if (error != null) {
            localFailures.mark(current.token, requestRevision)
            // AndroidView.update may run during composition; defer recovery and reject stale work.
            post {
                if (!released && lifecycle.accepts(current.token) && revision == requestRevision) {
                    failure(error as RuntimeException)
                }
            }
        }
    }

    private fun queueRetainedFrame() {
        if(recipe==null) return
        val current=attachment ?: return
        if(!lifecycle.accepts(current.token) || !isAvailable || !updated || !swapped ||
            current.window.renderedRevision.get()!=revision) return
        // Queue a bounded reconstruction of the latest swapped scene. TextureView.getBitmap
        // waits for RenderThread/GPU work and must not block the UI while entering Display.
        LayercakeGpuRuntime.retainWindowFrame(current.window,revision,width,height)
    }

    fun releaseRenderer() {
        if (released) return
        queueRetainedFrame()
        released = true
        lifecycle.close()
        // TextureView still owns the texture until its destruction callback transfers ownership.
        ownedTextures.values.forEach { LayercakeGpuRuntime.retire(it.window, releaseTexture = false) }
        failure = {}
        readiness = {}
        theme = null
    }
}
