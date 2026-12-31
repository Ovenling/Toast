package ing.ovenl.toast.text

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.display.SafeViewport
import ing.ovenl.toast.display.encloses
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.themes.ThemeCatalog
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BinaryPreparedFitHostTest {
    private fun fitter():ComposeSignFitter {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        return ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(context))
    }
    private fun request(text:String,revision:Long=1):FitRequest {
        val rect=Rect(16f,16f,624f,344f)
        return FitRequest(SignSnapshot(text,ThemeCatalog.classic),SafeViewport(rect,rect,0),revision,1f,1f,"en-US")
    }
    @Test fun successful_proof_retains_the_exact_prepared_native_layout_and_offsets() {
        val fitter=fitter()
        for(text in listOf("00427", "Ada Lovelace", " 007\tAda ", "مرحبا 007")) {
            val request=request(text)
            val candidate=requireNotNull(fitter.prepareCandidate(request)) { text }
            val result=fitter.fitPrepared(request,candidate)
            assertTrue("$text: $result",result is FitResult.Fits)
            val proof=(result as FitResult.Fits).layout
            assertSame("Proof must not select or reshape another candidate",candidate.textLayout,proof.textLayout)
            assertEquals(candidate.originPx,proof.originPx)
            assertEquals(candidate.fontSizeSp,proof.fontSizeSp,0f)
            assertArrayEquals(candidate.displayToOriginal,proof.displayToOriginal)
            assertTrue(proof.safeRectPx.encloses(proof.inkBoundsPx))
            assertEquals(text,proof.originalText)
        }
    }
    @Test fun a_prepared_layout_cannot_authorize_changed_text_or_context() {
        val fitter=fitter()
        val old=request("007")
        val candidate=requireNotNull(fitter.prepareCandidate(old))
        val next=request("009 Ada",2)
        val result=fitter.fitPrepared(next,candidate)
        assertTrue(result.toString(),result is FitResult.Fits)
        val proof=(result as FitResult.Fits).layout
        assertEquals(next.sign.message,proof.originalText)
        assertEquals(2L,proof.revision)
        assertNotSame(candidate.textLayout,proof.textLayout)
    }
    @Test fun metric_proposal_does_not_authorize_unverified_emoji_tag_coverage() {
        val fitter=fitter()
        // The UI may shape the base flag, but coverage of an entire tag sequence is required.
        val request=request("\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC65\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F")
        val candidate=requireNotNull(fitter.prepareCandidate(request))
        val result=fitter.fitPrepared(request,candidate)
        assertTrue(result.toString(),result is FitResult.Rejected)
        assertEquals(FitFailure.UnsupportedGlyph,(result as FitResult.Rejected).reason)
    }
    @Test fun unsafe_geometry_cannot_produce_a_prepared_candidate() {
        val fitter=fitter()
        assertNull(fitter.prepareCandidate(request("007").copy(viewport=SafeViewport(Rect.Zero,Rect.Zero,0))))
        assertNull(fitter.prepareCandidate(request("007").copy(fontScale=0f)))
    }
    // Concurrent same-paragraph and unrelated UI painting are exercised with real native
    // pixels and Main-thread affinity in ParagraphPaintHostTest.

}
