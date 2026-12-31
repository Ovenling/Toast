package ing.ovenl.toast.settings

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.display.SafeViewport
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.text.*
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
class AdmissionGeometryReuseHostTest {
    @Test fun changing_only_window_geometry_reuses_both_fixed_minimum_proofs() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val native=ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(context))
        var primary=0; var minimum=0
        val admission=SignAdmission(object:SignFitter {
            override fun fit(request:FitRequest):FitResult { primary++; return native.fit(request) }
            override fun fitForAdmission(request:FitRequest):FitResult { minimum++; return native.fitForAdmission(request) }
        })
        val sign=SignSnapshot("007",ThemeCatalog.classic)
        val rect=Rect(0f,0f,640f,360f)
        val request=FitRequest(sign,SafeViewport(rect,rect,0),1,1f,1f,"en-US")
        val initial=admission.evaluate(request)
        assertTrue(initial.canShow); assertEquals(1,primary); assertEquals(2,minimum)
        val portrait=Rect(0f,0f,360f,640f)
        assertTrue(admission.evaluate(request.copy(viewport=SafeViewport(portrait,portrait,90),revision=2)).canShow)
        assertEquals(2,primary); assertEquals("No second round of minimum-window shaping",2,minimum)
        assertTrue(admission.evaluate(request.copy(revision=3)).canShow)
        assertEquals("Returning to the current input's known local geometry needs no fit",2,primary)
        admission.evaluate(request.copy(sign=sign.copy(message="008"),revision=4))
        assertEquals(3,primary); assertEquals("New text invalidates both minimum proofs",4,minimum)
    }
    @Test fun equal_local_rectangles_can_change_orientation_without_any_new_shaping() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val native=ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(context))
        var count=0
        val admission=SignAdmission { count++; native.fit(it) }
        val rect=Rect(0f,0f,640f,360f)
        val request=FitRequest(SignSnapshot("007",ThemeCatalog.classic),SafeViewport(rect,rect,0),1,1f,1f,"en-US")
        val first=admission.evaluate(request)
        val rotated=admission.evaluate(request.copy(viewport=request.viewport.copy(orientationDegrees=180),revision=2))
        assertEquals(3,count)
        assertSame(first.layout!!.textLayout,rotated.layout!!.textLayout)
        assertEquals(180,rotated.layout.orientationDegrees)
        assertEquals(2L,rotated.layout.revision)
        admission.forget()
        admission.evaluate(request.copy(revision=3))
        assertEquals("A forgotten/blank input cannot recover historical proofs",6,count)
    }
    @Test fun retained_proofs_can_be_used_by_a_new_fitter_without_retaining_the_old_fitter() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val native=ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(context))
        val proofs=CurrentSignProofs()
        val rect=Rect(0f,0f,640f,360f)
        val request=FitRequest(SignSnapshot("007",ThemeCatalog.classic),SafeViewport(rect,rect,0),1,1f,1f,"en-US")
        val original=SignAdmission(native,proofs).evaluate(request)
        var refits=0
        val replacement=SignAdmission(SignFitter { refits++; native.fit(it) },proofs)
        val restored=replacement.evaluate(request.copy(revision=2))
        assertTrue(restored.canShow); assertEquals(0,refits)
        assertSame(original.layout!!.textLayout,restored.layout!!.textLayout)
        val invalid=replacement.evaluate(request.copy(viewport=request.viewport.copy(orientationDegrees=45),revision=3))
        assertFalse("A cache hit cannot bypass orientation validation",invalid.canShow)
    }
    @Test fun forgetting_while_fit_is_running_fences_that_workers_cache_publication() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val native=ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(context))
        val proofs=CurrentSignProofs()
        var fits=0; var forgetOnNextFit=true
        val admission=SignAdmission(SignFitter { request ->
            fits++
            if(forgetOnNextFit) { forgetOnNextFit=false; proofs.forget() }
            native.fit(request)
        },proofs)
        val rect=Rect(0f,0f,640f,360f)
        val request=FitRequest(SignSnapshot("007",ThemeCatalog.classic),SafeViewport(rect,rect,0),1,1f,1f,"en-US")
        assertTrue(admission.evaluate(request).canShow); assertEquals(3,fits)
        assertTrue(admission.evaluate(request.copy(revision=2)).canShow)
        assertEquals("The forgotten in-flight result must not repopulate retained proofs",6,fits)
    }

    @Test fun repeated_prepared_editor_targets_do_not_evict_a_warm_display_target() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val native=ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(context))
        var coldPrimary=0
        val admission=SignAdmission(object:SignFitter {
            override fun fit(request:FitRequest):FitResult { coldPrimary++; return native.fit(request) }
            override fun fitForAdmission(request:FitRequest)=native.fitForAdmission(request)
            override fun fitPrepared(request:FitRequest,candidate:SignLayoutCandidate)=native.fitPrepared(request,candidate)
        })
        val display=Rect(0f,0f,360f,640f)
        val request=FitRequest(SignSnapshot("007",ThemeCatalog.classic),SafeViewport(display,display,90),1,1f,1f,"en-US")
        assertTrue(admission.evaluate(request).canShow)
        val editor=Rect(0f,0f,640f,360f)
        repeat(5) { index ->
            val editing=request.copy(viewport=SafeViewport(editor,editor,0),revision=index+2L)
            assertTrue(admission.evaluate(editing,requireNotNull(native.prepareCandidate(editing))).canShow)
        }
        assertTrue(admission.evaluate(request.copy(revision=8)).canShow)
        assertEquals("Duplicate editor rectangles must not evict the warm display proof",1,coldPrimary)
    }

}
