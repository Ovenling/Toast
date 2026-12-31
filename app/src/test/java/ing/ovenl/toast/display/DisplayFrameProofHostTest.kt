package ing.ovenl.toast.display

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.*
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DisplayFrameProofHostTest {
    private val geometry=DisplayGeometry(Rect(0f,0f,400f,800f),EdgeInsets(0f,80f,0f,0f),null,0,0,1f,1f)
    private val sign=SignSnapshot("00427",ThemeSnapshot(typography=Typography(maxSizeSp=48f)))
    private val target=displayFitTarget(sign,geometry)!!
    private val request=FitRequest(sign,target.viewport,1L,1f,1f,"en-US")
    private fun fit(request: FitRequest=this.request):AdmissionResult {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        return SignAdmission(ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(context))).evaluate(request)
    }
    @Test fun window_growth_with_identical_actual_mapping_retains_the_complete_proof() {
        val layout=fit().layout!!
        val source=PublishedDisplayLayout(layout,geometry)
        val expanded=geometry.copy(boundsPx=Rect(0f,0f,500f,1000f))
        val nextTarget=displayFitTarget(sign,expanded)!!
        val next=request.copy(viewport=nextTarget.viewport,revision=2L)
        assertTrue(layout.isCompatibleWith(next))
        val previousFrame=source.forTarget(request,geometry)!!
        assertTrue("Same top-left physical placement and safe complete content must survive growth before recomposition",previousFrame.permits(expanded))
        assertNotNull("The composition must retain the same original proof after observing growth",source.forTarget(next,expanded))
    }
    @Test fun all_rotation_pairs_compare_actual_mapping_not_just_the_delta_angle() {
        for(physical in listOf(0,90,180,270)) for(window in listOf(0,90,180,270)) {
            val before=geometry.copy(physicalDegrees=physical,windowDegrees=window)
            val beforeTarget=displayFitTarget(sign,before)!!
            val beforeRequest=request.copy(viewport=beforeTarget.viewport)
            val layout=fit(beforeRequest).layout!!
            val source=PublishedDisplayLayout(layout,before)
            val proof=source.forTarget(beforeRequest,before)!!
            val rotation=(physical-window+360)%360
            val grown=before.copy(boundsPx=when(rotation) {
                0 -> Rect(0f,0f,500f,1000f)
                90 -> Rect(0f,0f,400f,1000f)
                270 -> Rect(0f,0f,500f,800f)
                else -> Rect(0f,0f,500f,1000f)
            })
            assertEquals("physical=$physical window=$window",rotation!=180,proof.permits(grown))
            if(rotation!=0) {
                val moved=before.copy(boundsPx=Rect(0f,0f,500f,1000f))
                assertFalse("Equal delta angle can still move every glyph",proof.permits(moved))
            }
        }
    }
    @Test fun current_target_proof_rejects_changed_content_font_density_scale_locale_and_unsupported_target() {
        val layout=fit().layout!!
        val source=PublishedDisplayLayout(layout,geometry)
        assertNotNull(source.forTarget(request,geometry))
        val differentFont=sign.copy(theme=sign.theme.copy(typography=sign.theme.typography.copy(fontId="serif")))
        for(changed in listOf(request.copy(sign=sign.copy(message="Other")),request.copy(sign=differentFont),
            request.copy(density=2f),request.copy(fontScale=2f),request.copy(localeTags="ar"),
            request.copy(viewport=request.viewport.copy(orientationDegrees=90)),
            request.copy(viewport=SafeViewport(Rect(0f,0f,80f,80f),Rect(0f,0f,80f,80f),0)))) {
            assertNull(changed.toString(),source.forTarget(changed,geometry))
        }
    }
    @Test fun current_frame_rejects_unsafe_insets_hinges_transforms_and_missing_sensor_state() {
        val layout=fit().layout!!
        val source=PublishedDisplayLayout(layout,geometry)
        val proof=source.forTarget(request,geometry)!!
        assertTrue(proof.permits(geometry.copy(insetsPx=EdgeInsets(0f,0f,0f,0f))))
        for(changed in listOf(geometry.copy(insetsPx=EdgeInsets(0f,120f,0f,0f)),
            geometry.copy(hingePx=Rect(0f,100f,400f,150f)),geometry.copy(physicalDegrees=90),geometry.copy(windowDegrees=90),
            geometry.copy(boundsPx=Rect(0f,0f,300f,600f)),geometry.copy(density=2f),geometry.copy(fontScale=2f),
            geometry.copy(physicalDegrees=null),geometry.copy(geometryReady=false))) {
            assertFalse(changed.toString(),proof.permits(changed))
            if(changed.physicalDegrees==null || changed.boundsPx!=geometry.boundsPx || changed.windowDegrees!=geometry.windowDegrees ||
                changed.physicalDegrees!=geometry.physicalDegrees || changed.density!=geometry.density || changed.fontScale!=geometry.fontScale || !changed.geometryReady)
                assertNull(source.forTarget(request,changed))
        }
    }
    @Test fun expanded_buttonless_target_still_checks_safe_foreground_and_actual_placement() {
        val layout=fit().layout!!
        val expanded=geometry.copy(insetsPx=EdgeInsets(0f,0f,0f,0f))
        val next=request.copy(viewport=displayFitTarget(sign,expanded)!!.viewport,revision=2L)
        assertTrue(layout.isCompatibleWith(next))
        val proof=DisplayFrameProof(layout,next,expanded)
        assertTrue(proof.permits(expanded))
        assertFalse(proof.permits(expanded.copy(insetsPx=EdgeInsets(0f,0f,0f,100f))))
        assertFalse(proof.permits(expanded.copy(hingePx=Rect(0f,740f,400f,760f))))
        // Same rectangle, but a changed native transform must never inherit its old placement proof.
        assertFalse(proof.permits(expanded.copy(windowDegrees=180)))
    }
    @Test fun retained_proof_is_not_relabelled_and_obsolete_success_or_failure_cannot_replace_it() {
        val initial=fit(); val layout=initial.layout!!
        val publication=VerifiedLayoutPublication()
        publication.begin(request); assertTrue(publication.publish(initial))
        val expanded=geometry.copy(insetsPx=EdgeInsets(0f,0f,0f,0f))
        val next=request.copy(viewport=displayFitTarget(sign,expanded)!!.viewport,revision=2L)
        publication.begin(next)
        assertSame(layout,publication.visible); assertEquals(1L,publication.visible!!.revision)
        assertFalse(publication.publish(initial))
        assertFalse(publication.publish(initial.copy(layout=null,failure=FitResult.Rejected(FitFailure.UnsafeGeometry,"obsolete"))))
        assertSame(layout,publication.visible)
        val replacement=fit(next)
        assertTrue(publication.publish(replacement)); assertSame(replacement.layout,publication.visible)
    }
    @Test fun retained_sensor_proof_keeps_original_revision_and_transform_for_every_cardinal_pair() {
        for(beforeDegrees in listOf(0,90,180,270)) {
            val before=geometry.copy(physicalDegrees=beforeDegrees)
            val initial=request.copy(viewport=displayFitTarget(sign,before)!!.viewport)
            val layout=fit(initial).layout!!
            val source=PublishedDisplayLayout(layout,before)
            val initialProof=source.forRetainedSensorFrame(initial,before)!!
            for(afterDegrees in listOf(0,90,180,270)) {
                val after=before.copy(physicalDegrees=afterDegrees)
                val next=request.copy(viewport=displayFitTarget(sign,after)!!.viewport,revision=2L)
                assertTrue("Native draw before recomposition: $beforeDegrees -> $afterDegrees",initialProof.permits(after))
                val retained=source.forRetainedSensorFrame(next,after)!!
                assertSame(layout,retained.layout)
                assertEquals(1L,retained.layout.revision)
                assertEquals(beforeDegrees,retained.geometry.physicalDegrees)
                assertTrue(retained.permits(after))
            }
        }
    }
    @Test fun retained_sensor_proof_rejects_all_other_unsafe_geometry_and_input_changes() {
        val layout=fit().layout!!
        val source=PublishedDisplayLayout(layout,geometry)
        val after=geometry.copy(physicalDegrees=90)
        val next=request.copy(viewport=displayFitTarget(sign,after)!!.viewport,revision=2L)
        val retained=source.forRetainedSensorFrame(next,after)!!
        for(changed in listOf(after.copy(insetsPx=EdgeInsets(0f,120f,0f,0f)),
            after.copy(hingePx=Rect(0f,100f,400f,150f)),after.copy(windowDegrees=90),
            after.copy(boundsPx=Rect(0f,0f,300f,600f)),after.copy(density=2f),after.copy(fontScale=2f),
            after.copy(physicalDegrees=null),after.copy(geometryReady=false))) {
            assertFalse(changed.toString(),retained.permits(changed))
        }
        for(changed in listOf(next.copy(sign=sign.copy(message="Changed text")),next.copy(density=2f),
            next.copy(fontScale=2f),next.copy(localeTags="ar"),next.copy(revision=0L),
            next.copy(viewport=next.viewport.copy(orientationDegrees=180)))) {
            assertNull(changed.toString(),source.forRetainedSensorFrame(changed,after))
        }
    }

}
