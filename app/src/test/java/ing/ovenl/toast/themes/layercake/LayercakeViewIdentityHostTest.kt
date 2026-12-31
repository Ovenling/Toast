package ing.ovenl.toast.themes.layercake

import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Tests real AndroidView ownership, not GPU pixels or an emulated successful EGL result. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[30,36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LayercakeViewIdentityHostTest {
    @get:Rule val compose=createComposeRule()
    private fun textures(view: View): List<TextureView> = when(view) {
        is TextureView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { textures(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test fun recipe_switch_gets_a_fresh_buffer_queue_but_time_and_text_keep_the_live_view() {
        var theme by mutableStateOf(LayercakeCatalog.presets.first().snapshot)
        var time by mutableLongStateOf(0L)
        lateinit var root: View
        compose.setContent {
            root=LocalView.current
            LayercakeBackground(theme,time,Modifier.requiredSize(200.dp,120.dp),onFailure={})
        }
        fun current(): TextureView {
            lateinit var result: TextureView
            compose.runOnIdle { result=textures(root.rootView).single() }
            return result
        }
        val first=current()
        compose.runOnIdle { time=1_000_000_000L; theme=theme.copy(textColor=0xFFABCDEF) }
        assertSame("Frame and foreground changes must preserve a live surface",first,current())
        compose.runOnIdle { theme=LayercakeCatalog.presets[1].snapshot }
        val second=current()
        assertNotSame("An old recipe's queued buffers must never inhabit the new recipe's view",first,second)
        compose.runOnIdle { theme=LayercakeCatalog.presets.first().snapshot }
        assertNotSame("Returning to a recipe must not resurrect its retired buffer queue",first,current())
        assertNotSame(second,current())
    }
}
