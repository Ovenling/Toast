package ing.ovenl.toast.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.*
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.ui.ToastChrome
import ing.ovenl.toast.ui.ToastChromeTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToastChromeHostTest {
    @get:Rule val compose=createComposeRule()
    @Test fun selected_material_control_uses_pale_lime_without_default_purple_roles() {
        lateinit var view:android.view.View
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            view=LocalView.current
            ToastChromeTheme { FilterChip(true,{},label={Text("Selected")},modifier=Modifier.testTag("selected-chip")) }
        } }
        val bounds=compose.onNodeWithTag("selected-chip").fetchSemanticsNode().boundsInRoot
        compose.runOnIdle {
            val root=view.rootView
            val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            try { assertEquals(ToastChrome.Primary.toArgb(),bitmap.getPixel((bounds.left+5).toInt(),bounds.center.y.toInt())) }
            finally { bitmap.recycle() }
        }
    }
}
