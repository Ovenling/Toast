package ing.ovenl.toast.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.text.*
import ing.ovenl.toast.themes.ThemeCatalog
import ing.ovenl.toast.ui.ToastChromeTheme
import java.io.File
import java.util.concurrent.CountDownLatch
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Real production proof paints compete with UI text; neither old nor new frame may gain stray ink. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PreviewFontTransitionHostTest {
    @get:Rule val compose=createComposeRule()
    @Test fun variable_weight_proof_transition_shows_only_complete_old_or_new_native_frame() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val native=ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(context))
        val entered=CountDownLatch(1); val release=CountDownLatch(1)
        val admission=SignAdmission(object:SignFitter {
            override fun fit(request:FitRequest):FitResult {
                if(request.sign.theme.typography.weight==537) {
                    entered.countDown(); release.await()
                    // Exercise simultaneous native UI/raster ownership across enough real paints
                    // to observe a transient race; each repetition runs the production fitter.
                    repeat(3) {native.fit(request)}
                }
                return native.fit(request)
            }
            override fun fitForAdmission(request:FitRequest)=native.fitForAdmission(request)
        })
        val original=SignSnapshot("00427",ThemeCatalog.classic)
        val changed=original.copy(theme=original.theme.copy(typography=original.theme.typography.copy(weight=537)))
        var sign by mutableStateOf(original)
        var chromeRevision by mutableIntStateOf(0)
        var result:AdmissionResult?=null
        lateinit var view:View
        val captured=mutableListOf<Bitmap>()
        fun capture():Bitmap {
            val bounds=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
            lateinit var bitmap:Bitmap
            compose.runOnIdle {
                val root=view.rootView
                bitmap=Bitmap.createBitmap(bounds.width.toInt(),bounds.height.toInt(),Bitmap.Config.ARGB_8888)
                val canvas=Canvas(bitmap)
                try {canvas.translate(-bounds.left,-bounds.top);root.draw(canvas)} finally {canvas.setBitmap(null)}
            }
            return bitmap
        }
        fun save(bitmap:Bitmap,name:String) {
            File("build/reports/customizer-refinement/transition/$name.png").apply {parentFile!!.mkdirs()}
                .outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        }
        try {
            compose.setContent {CompositionLocalProvider(LocalDensity provides Density(1f)) {
                view=LocalView.current
                ToastChromeTheme {Column(Modifier.requiredSize(393.dp,850.dp)) {
                    Text("UI chrome ${chromeRevision%2}")
                    EditorPreview(sign,true,{_,proof->result=proof},null,false,signAdmission=admission)
                    Text("Controls continue to draw ${chromeRevision%2}")
                }}
            }}
            compose.waitUntil(30_000) {compose.waitForIdle();result?.sign==original}
            assertTrue("Original proof must succeed: $result",result?.canShow==true)
            val before=capture(); captured+=before;save(before,"before-weight700")
            compose.runOnIdle {sign=changed}
            compose.waitUntil(30_000) {compose.waitForIdle();entered.count==0L}
            val pending=capture();captured+=pending;save(pending,"pending-weight537-old-frame")
            assertTrue("A pending proof must preserve the entire old frame",before.sameAs(pending))
            release.countDown()
            compose.waitUntil(30_000) {
                compose.runOnIdle {chromeRevision++}
                captured+=capture()
                compose.waitForIdle()
                result?.sign==changed
            }
            assertTrue("Changed proof must succeed: $result",result?.canShow==true)
            val after=capture();captured+=after;save(after,"ready-weight537")
            assertFalse("Current arbitrary weight must actually change native ink",before.sameAs(after))
            captured.forEachIndexed {index,frame ->
                val clean=frame.sameAs(before) || frame.sameAs(after)
                if(!clean) save(frame,"unexpected-frame-$index")
                assertTrue("Transient frame $index contains mixed or stray ink",clean)
            }
        } finally {release.countDown();captured.forEach(Bitmap::recycle)}
    }
}
