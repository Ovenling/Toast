package ing.ovenl.toast.display

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.*
import org.junit.Test

class SafeAreaPolicyTest {
    private val zero = EdgeInsets(0f, 0f, 0f, 0f)
    @Test fun occluding_hinge_selects_largest_contiguous_region() {
        val result = SafeAreaPolicy.resolve(Rect(0f, 0f, 1000f, 600f), zero,
            Rect(400f, 0f, 420f, 600f), Rect.Zero, 0f, 0f, 0)
        assertEquals(Rect(420f, 0f, 1000f, 600f), result?.textRectPx)
    }
    @Test fun ties_choose_reading_order_origin() {
        val result = SafeAreaPolicy.resolve(Rect(0f, 0f, 1000f, 600f), zero,
            Rect(490f, 0f, 510f, 600f), Rect.Zero, 0f, 0f, 0)
        assertEquals(Rect(0f, 0f, 490f, 600f), result?.textRectPx)
    }
    @Test fun zero_padding_retains_hardware_safety_and_hidden_rail() {
        val result = SafeAreaPolicy.resolve(Rect(0f, 0f, 400f, 700f), EdgeInsets(10f, 20f, 30f, 40f),
            null, Rect(0f, 600f, 400f, 700f), 0f, 0f, 0)
        assertEquals(Rect(10f, 20f, 370f, 600f), result?.textRectPx)
    }
    @Test fun effects_are_subtracted_exactly_once() {
        val result = SafeAreaPolicy.resolve(Rect(0f, 0f, 300f, 220f), zero, null, Rect.Zero, 10f, 5f, 90)!!
        assertEquals(Rect(10f, 10f, 290f, 210f), result.inkLimitRectPx)
        assertEquals(Rect(15f, 15f, 285f, 205f), result.textRectPx)
        assertEquals(90, result.orientationDegrees)
    }
    @Test fun bar_reveal_does_not_shrink_reserved_foreground() {
        val maximum = EdgeInsets(0f, 24f, 0f, 48f)
        val hidden = zero.reserve(maximum)
        val revealed = maximum.reserve(maximum)
        assertEquals(maximum, hidden)
        assertEquals(SafeAreaPolicy.resolve(Rect(0f,0f,400f,700f), hidden, null, Rect.Zero,16f,0f,0),
            SafeAreaPolicy.resolve(Rect(0f,0f,400f,700f), revealed,null,Rect.Zero,16f,0f,0))
    }
    @Test fun invalid_or_consumed_geometry_is_rejected() {
        assertNull(SafeAreaPolicy.resolve(Rect(0f,0f,20f,20f),zero,null,Rect.Zero,10f,0f,0))
        assertNull(SafeAreaPolicy.resolve(Rect(0f,0f,300f,200f),zero,null,Rect.Zero,-1f,0f,0))
        assertNull(SafeAreaPolicy.resolve(Rect(0f,0f,Float.NaN,200f),zero,null,Rect.Zero,0f,0f,0))
        assertNull(SafeAreaPolicy.resolve(Rect(0f,0f,300f,200f),zero,null,Rect.Zero,0f,0f,45))
    }
}
