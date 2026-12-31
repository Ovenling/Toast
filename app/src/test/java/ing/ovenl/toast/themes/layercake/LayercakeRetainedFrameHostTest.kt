package ing.ovenl.toast.themes.layercake

import android.graphics.Bitmap
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Exercises ownership and first-draw presentation of already-confirmed pixels. A seeded native
 * Bitmap is intentional here; this does not pretend that Robolectric executes TextureView EGL.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LayercakeRetainedFrameHostTest {
    @get:Rule val compose=createComposeRule()
    @Test fun retained_real_frame_is_available_on_first_draw_without_async_thumbnail_delivery() {
        val theme=LayercakeCatalog.presets.first().snapshot
        val id=requireNotNull(LayercakeCatalog.id(theme))
        val bitmap=Bitmap.createBitmap(200,120,Bitmap.Config.ARGB_8888).apply { eraseColor(0xffbc3173.toInt()) }
        val key=LayercakeGpuThumbnailKey(id,theme.rendererVersion,200,120)
        LayercakeGpuRuntime.retainFrame(key,bitmap)
        val draws=mutableListOf<Boolean>()
        lateinit var view:android.view.View
        compose.setContent {
            view=LocalView.current
            LayercakeThumbnail(theme,Modifier.requiredSize(200.dp,120.dp).testTag("cached-cover"),liveContinuity=true,onReady={ draws+=it })
        }
        compose.waitForIdle()
        val bounds=compose.onNodeWithTag("cached-cover").fetchSemanticsNode().boundsInRoot
        compose.runOnIdle {
            val root=view.rootView
            val pixels=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
            try {
                root.draw(android.graphics.Canvas(pixels))
                val actual=IntArray(200*120)
                pixels.getPixels(actual,0,200,bounds.left.toInt(),bounds.top.toInt(),200,120)
                assertTrue("The first actual native draw must be entirely the exact retained frame",actual.all { it==0xffbc3173.toInt() })
            } finally { pixels.recycle() }
        }
        assertTrue("Availability must report ready once this exact frame can paint",draws.isNotEmpty() && draws.last())
        assertSame(bitmap,LayercakeGpuRuntime.retainedFrame(key,true))
        assertFalse("A consumed frame must remain owned while Compose can display it",bitmap.isRecycled)
    }

    @Test fun presentation_cache_never_substitutes_another_recipe_version_or_aspect() {
        val bitmap=Bitmap.createBitmap(96,54,Bitmap.Config.ARGB_8888)
        val key=LayercakeGpuThumbnailKey("synthwave",1,96,54)
        LayercakeGpuRuntime.retainFrame(key,bitmap)
        assertSame(bitmap,LayercakeGpuRuntime.retainedFrame(key,true))
        assertNull(LayercakeGpuRuntime.retainedFrame(key.copy(id="plasma"),true))
        assertNull(LayercakeGpuRuntime.retainedFrame(key.copy(version=2),true))
        assertNull(LayercakeGpuRuntime.retainedFrame(key.copy(width=54,height=96),true))
        assertNull("Frozen thumbnails cannot inherit a moving presentation's phase",LayercakeGpuRuntime.retainedFrame(key,false))
    }
}
