package ing.ovenl.toast.display

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test

class RotationTransformTest {
    @Test fun rotation_fallback_does_not_double_rotate() {
        for(physical in listOf(0,90,180,270)) for(window in listOf(0,90,180,270)) {
            val transform=rotationTransform(physical,window,Rect(10f,20f,410f,820f))
            assertEquals("physical=$physical window=$window",physical,(window+transform.rotationDegrees)%360)
            val swap=(physical-window+360)%180!=0
            assertEquals(Rect(0f,0f,if(swap) 800f else 400f,if(swap) 400f else 800f),transform.logicalBoundsPx)
            assertEquals(Rect(10f,20f,410f,820f),transform.logicalToWindow(transform.logicalBoundsPx))
        }
    }
    @Test fun hardware_hinge_and_control_rectangles_round_trip_for_all_rotations() {
        val hardware=Rect(30f,60f,390f,780f)
        val hinge=Rect(200f,20f,220f,820f)
        val rail=Rect(10f,740f,410f,820f)
        for(physical in listOf(0,90,180,270)) for(window in listOf(0,90,180,270)) {
            val transform=rotationTransform(physical,window,Rect(10f,20f,410f,820f))
            for(rect in listOf(hardware,hinge,rail)) assertEquals(rect,transform.logicalToWindow(transform.windowToLogical(rect)))
        }
    }
    @Test fun inverse_quarter_turn_maps_hardware_edges_and_hinge() {
        val transform=rotationTransform(90,0,Rect(0f,0f,400f,800f))
        assertEquals(Rect(20f,30f,760f,390f),transform.windowToLogical(Rect(10f,20f,370f,760f)))
        assertEquals(Rect(0f,180f,800f,200f),transform.windowToLogical(Rect(200f,0f,220f,800f)))
    }
    @Test fun fallback_refits_against_transformed_hardware_hinge_and_hidden_rail() {
        val transform=rotationTransform(90,0,Rect(0f,0f,400f,800f))
        val rail=Rect(0f,336f,800f,400f)
        val result=SafeAreaPolicy.resolveTransformed(transform,EdgeInsets(10f,20f,30f,40f),
            Rect(200f,0f,220f,800f),transform.logicalToWindow(rail),16f,4f,90)
        assertNotNull(result)
        result!!
        // Logical hardware is (20,30)-(760,390); hinge is (0,180)-(800,200).
        // Rail always excludes (0,336)-(800,400); upper region is the largest.
        assertEquals(Rect(36f,46f,744f,164f),result.inkLimitRectPx)
        assertEquals(Rect(40f,50f,740f,160f),result.textRectPx)
        assertEquals(90,result.orientationDegrees)
    }
    @Test fun transformed_invalid_insets_fail_closed() {
        val transform=rotationTransform(270,90,Rect(0f,0f,400f,800f))
        assertNull(SafeAreaPolicy.resolveTransformed(transform,EdgeInsets(Float.NaN,0f,0f,0f),null,Rect.Zero,0f,0f,270))
    }
    @Test fun changed_actual_bounds_hide_the_previous_surface_until_refit() {
        val transform=rotationTransform(90,0,Rect(0f,0f,400f,800f))
        assertTrue(transform.matchesWindowSize(400,800))
        assertFalse(transform.matchesWindowSize(800,400))
        assertFalse(transform.matchesWindowSize(399,800))
    }
    @Test fun odd_sized_windows_preserve_the_half_pixel_center_during_quarter_turns() {
        for(physical in listOf(90,270)) {
            val transform=rotationTransform(physical,0,Rect(10f,20f,411f,820f))
            assertEquals(Offset(-199.5f,199.5f),transform.logicalPlacementPx)
            assertEquals(Rect(10f,20f,411f,820f),transform.logicalToWindow(transform.logicalBoundsPx))
        }
        assertEquals(Offset.Zero,rotationTransform(180,0,Rect(0f,0f,401f,800f)).logicalPlacementPx)
    }
    @Test fun same_size_geometry_changes_between_composition_and_placement_hide_old_foreground() {
        val before=DisplayGeometry(Rect(0f,0f,1200f,1000f),EdgeInsets(0f,0f,0f,0f),null,0,0,1f,1f)
        assertTrue(geometryIsCurrent(before,before.copy()))
        for(after in listOf(before.copy(insetsPx=EdgeInsets(0f,0f,200f,0f)),
            before.copy(insetsPx=EdgeInsets(20f,20f,20f,20f)), // Latest rounded-corner exclusion.
            before.copy(hingePx=Rect(550f,0f,650f,1000f)),before.copy(physicalDegrees=90),
            before.copy(windowDegrees=90),before.copy(density=2f),before.copy(fontScale=2f),before.copy(geometryReady=false))) {
            assertFalse("composition=$before placement=$after",geometryIsCurrent(before,after))
        }
    }
    @Test fun single_edit_and_edit_pause_targets_are_hinge_safe_in_every_fallback_quarter_turn() {
        val bounds=Rect(0f,0f,1200f,1000f)
        val hinge=Rect(550f,0f,650f,1000f)
        for(physical in listOf(0,90,180,270)) for(window in listOf(0,90,180,270)) for(count in listOf(1,2)) {
            val transform=rotationTransform(physical,window,bounds)
            val rail=controlRail(transform,EdgeInsets(0f,0f,0f,0f),hinge,72f,count,48f)
            assertNotNull(rail); rail!!
            assertTrue(transform.logicalBoundsPx.encloses(rail))
            assertFalse("physical=$physical window=$window count=$count rail=$rail",transform.logicalToWindow(rail).overlaps(hinge))
            assertTrue(rail.width/count>=48f && rail.height>=48f)
            for(index in 0 until count) {
                val target=Rect(rail.left+rail.width*index/count,rail.top,rail.left+rail.width*(index+1)/count,rail.bottom)
                assertFalse(transform.logicalToWindow(target).overlaps(hinge))
            }
            val viewport=SafeAreaPolicy.resolveTransformed(transform,EdgeInsets(0f,0f,0f,0f),hinge,
                transform.logicalToWindow(rail),16f,0f,physical)!!
            assertFalse(viewport.inkLimitRectPx.overlaps(rail))
        }
    }
    @Test fun invalid_rotation_or_geometry_is_rejected() {
        for(action in listOf<() -> Unit>(
            {rotationTransform(1,0,Rect(0f,0f,10f,20f))},
            {rotationTransform(0,45,Rect(0f,0f,10f,20f))},
            {rotationTransform(0,0,Rect.Zero)},
        )) assertThrows(IllegalArgumentException::class.java,action)
    }
}
