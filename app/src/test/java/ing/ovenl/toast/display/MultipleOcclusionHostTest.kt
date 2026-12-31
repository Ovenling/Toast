package ing.ovenl.toast.display

import androidx.compose.ui.geometry.Rect
import androidx.window.layout.FoldingFeature
import ing.ovenl.toast.fullOcclusionBounds
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
class MultipleOcclusionHostTest {
    private fun fold(left:Int,right:Int)=object:FoldingFeature {
        override val bounds=android.graphics.Rect(left,0,right,800)
        override val occlusionType=FoldingFeature.OcclusionType.FULL
        override val orientation=FoldingFeature.Orientation.VERTICAL
        override val state=FoldingFeature.State.FLAT
        override val isSeparating=true
    }
    @Test fun crossing_occlusion_envelope_fails_closed_in_every_rotation() {
        val vertical=fold(480,520)
        val horizontal=object:FoldingFeature by vertical {
            override val bounds=android.graphics.Rect(0,380,1000,420)
            override val orientation=FoldingFeature.Orientation.HORIZONTAL
        }
        val blocked=fullOcclusionBounds(listOf(vertical,horizontal))!!
        assertEquals(Rect(0f,0f,1000f,800f),blocked)
        for(degrees in listOf(0,90,180,270)) {
            val transform=rotationTransform(degrees,0,Rect(0f,0f,1000f,800f))
            assertNull(controlRail(transform,EdgeInsets(0f,0f,0f,0f),blocked,56f,2,48f))
            assertNull(SafeAreaPolicy.resolveTransformed(transform,EdgeInsets(0f,0f,0f,0f),blocked,Rect.Zero,16f,0f,degrees))
        }
    }
    @Test fun every_reported_full_occlusion_is_reserved_in_both_display_and_control_regions() {
        val features=listOf(fold(200,240),fold(600,650))
        val blocked=fullOcclusionBounds(features)!!
        val transform=rotationTransform(0,0,Rect(0f,0f,1000f,800f))
        val rail=controlRail(transform,EdgeInsets(0f,0f,0f,0f),blocked,56f,2,48f)!!
        val viewport=SafeAreaPolicy.resolve(transform.windowBoundsPx,EdgeInsets(0f,0f,0f,0f),blocked,rail,16f,0f,0)!!
        for(f in features) {
            val obstruction=Rect(f.bounds.left.toFloat(),0f,f.bounds.right.toFloat(),800f)
            assertFalse("Text ignores ${f.bounds}",viewport.inkLimitRectPx.overlaps(obstruction))
            assertFalse("Controls ignore ${f.bounds}",rail.overlaps(obstruction))
        }
        assertEquals(fullOcclusionBounds(features),fullOcclusionBounds(features.reversed()))
    }
}
