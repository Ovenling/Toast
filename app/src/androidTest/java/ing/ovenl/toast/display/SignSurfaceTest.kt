package ing.ovenl.toast.display

import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import java.io.File
import androidx.compose.ui.unit.*
import androidx.test.platform.app.InstrumentationRegistry
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SignSurfaceTest {
    @get:Rule val compose=createComposeRule()
    @Test fun effects_and_italic_ink_stay_inside_safe_rect() {
        lateinit var measurer: TextMeasurer
        compose.setContent { measurer=rememberTextMeasurer(cacheSize=0) }
        compose.waitForIdle()
        val text=measurer.measure("fÁj A\u0308",TextStyle(fontFamily=FontFamily.Serif,fontStyle=FontStyle.Italic,fontSize=40.sp),constraints=Constraints(maxWidth=250,maxHeight=150),density=Density(1f,1f),skipCache=true)
        val result=InkBoundsVerifier().verify(text,androidx.compose.ui.geometry.Offset(30.25f,30.75f),Rect(0f,0f,320f,220f),TextEffects(2f,3f),Density(1f,1f),LayoutDirection.Ltr)
        assertNotNull(result)
        assertTrue(Rect(0f,0f,320f,220f).encloses(result!!.boundsPx))
    }
    @Test fun surface_exposes_original_accessible_text_and_uses_verified_layout() {
        lateinit var measurer: TextMeasurer
        lateinit var density: Density
        var size=IntSize.Zero
        var verified by mutableStateOf<VerifiedLayout?>(null)
        val sign=SignSnapshot("007\tCafe\u0301\n",ThemeSnapshot())
        compose.setContent {
            measurer=rememberTextMeasurer(cacheSize=0)
            density=LocalDensity.current
            Box(Modifier.fillMaxSize().onSizeChanged { size=it }) {
                verified?.let { SignSurface(sign,it,0,Modifier.fillMaxSize().testTag("surface")) }
            }
        }
        compose.waitForIdle()
        val rect=Rect(0f,0f,size.width.toFloat(),size.height.toFloat())
        val fitter=ComposeSignFitter(measurer,FontResolver(InstrumentationRegistry.getInstrumentation().targetContext))
        val fit=fitter.fit(FitRequest(sign,SafeViewport(rect,rect,0),1,density.fontScale,density.density,"en-US")) as FitResult.Fits
        compose.runOnIdle { verified=fit.layout }
        compose.onNodeWithContentDescription(sign.message).assertExists()
        val bitmap=compose.onNodeWithTag("surface").captureToImage().asAndroidBitmap()
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val file=File(context.getExternalFilesDir(null),"fit-corpus/surface-api-${android.os.Build.VERSION.SDK_INT}.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
    }
    @Test fun newer_revision_wins() {
        val publisher=RevisionPublisher<String>()
        publisher.begin(7) { false }; publisher.begin(8) { false }
        assertTrue(publisher.publish(8,"verified eight"))
        assertFalse(publisher.publish(7,"late seven"))
        assertEquals("verified eight",publisher.visible)
    }
}
