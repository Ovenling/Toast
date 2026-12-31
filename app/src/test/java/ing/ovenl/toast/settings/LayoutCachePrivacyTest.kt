package ing.ovenl.toast.settings

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.*
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.display.SafeViewport
import ing.ovenl.toast.text.*
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.themes.ThemeCatalog
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LayoutCachePrivacyTest {
    @Test fun multiple_fit_owners_retain_no_historical_message_layouts() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val fitters=List(2) { ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(context)) }
        val rect=Rect(0f,0f,300f,500f)
        val old=SignSnapshot("Removed history only",ThemeCatalog.classic)
        val current=old.copy(message="Current draft")
        for(fitter in fitters) {
            assertTrue(fitter.fit(FitRequest(old,SafeViewport(rect,rect,0),1,1f,1f,"en-US")) is FitResult.Fits)
            val result=fitter.fit(FitRequest(current,SafeViewport(rect,rect,0),2,1f,1f,"en-US")) as FitResult.Fits
            assertEquals(current.message,result.layout.originalText)
            assertEquals("Fitter must not own an old-message layout cache",0,fitter.cachedLayoutCount)
        }
    }
}
