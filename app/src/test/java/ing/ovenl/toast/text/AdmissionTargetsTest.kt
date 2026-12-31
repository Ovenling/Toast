package ing.ovenl.toast.text

import androidx.compose.ui.geometry.Rect
import ing.ovenl.toast.display.SafeViewport
import ing.ovenl.toast.model.*
import org.junit.Assert.*
import org.junit.Test

class AdmissionTargetsTest {
    @Test fun both_minimum_text_rectangles_preserve_density_scale_revision_and_effects() {
        val sign=SignSnapshot("007",ThemeSnapshot(layout=LayoutPreferences(outlineWidthDp=2,shadowRadiusDp=3,borderWidthDp=1)))
        val request=FitRequest(sign,SafeViewport(Rect(100f,100f,900f,700f),Rect(0f,0f,1000f,800f),270),8,2f,2f,"ar,en")
        val targets=admissionTargets(request)
        assertEquals(3,targets.size)
        assertEquals(request,targets.first())
        assertEquals(Rect(24f,24f,424f,264f),targets[1].viewport.textRectPx)
        assertEquals(Rect(0f,0f,448f,288f),targets[1].viewport.inkLimitRectPx)
        assertEquals(Rect(24f,24f,264f,424f),targets[2].viewport.textRectPx)
        assertTrue(targets.all { it.sign==sign && it.revision==8L && it.density==2f && it.fontScale==2f && it.localeTags=="ar,en" })
    }
    @Test fun minimum_envelope_is_evaluated_after_effects_in_dp() {
        assertTrue(supportsMinimum(Rect(0f,0f,400f,240f),2f))
        assertTrue(supportsMinimum(Rect(0f,0f,240f,400f),2f))
        assertFalse(supportsMinimum(Rect(0f,0f,399f,240f),2f))
        assertFalse(supportsMinimum(Rect(0f,0f,200f,120f),2f))
    }
}
