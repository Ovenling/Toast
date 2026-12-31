package ing.ovenl.toast.display

import org.junit.Assert.*
import org.junit.Test

class SensorOrientationLifecycleTest {
    @Test fun active_cardinal_is_committed_in_the_same_callback() {
        val sensor=SensorOrientationLifecycle()
        sensor.setActive(true); sensor.reading(270)
        assertEquals(90,sensor.orientation)
        sensor.reading(180)
        assertEquals(180,sensor.orientation)
    }
    @Test fun pause_and_resume_retain_an_already_accepted_reading_without_another_callback() {
        val sensor=SensorOrientationLifecycle()
        sensor.setActive(true); sensor.reading(0)
        assertEquals(0,sensor.orientation)
        sensor.setActive(false); sensor.setActive(true)
        // AOSP may suppress an unchanged raw reading after enable.
        assertEquals(0,sensor.orientation)
    }
    @Test fun inactive_readings_never_change_or_seed_orientation_on_resume() {
        val sensor=SensorOrientationLifecycle(180)
        sensor.reading(0)
        assertEquals(180,sensor.orientation)
        sensor.setActive(true)
        assertEquals(180,sensor.orientation)
        sensor.setActive(false); sensor.reading(270); sensor.setActive(true)
        assertEquals(180,sensor.orientation)
    }
    @Test fun fresh_inactive_reading_does_not_create_an_orientation() {
        val sensor=SensorOrientationLifecycle()
        sensor.reading(0); sensor.setActive(true)
        assertNull(sensor.orientation)
    }
    @Test fun first_new_callback_after_resume_is_accepted_immediately() {
        val sensor=SensorOrientationLifecycle(0)
        sensor.setActive(true); sensor.setActive(false); sensor.setActive(true)
        sensor.reading(90)
        assertEquals(270,sensor.orientation)
    }
    @Test fun replacement_keeps_accepted_cardinal_through_flat_unknown_and_diagonal_input() {
        val old=SensorOrientationLifecycle(); old.setActive(true); old.reading(270)
        val replacement=SensorOrientationLifecycle(old.orientation)
        replacement.setActive(true)
        for (raw in listOf(-1,45,135,225,315)) {
            replacement.reading(raw)
            assertEquals(90,replacement.orientation)
        }
        replacement.reading(0)
        assertEquals(0,replacement.orientation)
    }
    @Test fun repeated_activation_does_not_reset_the_accepted_orientation() {
        val sensor=SensorOrientationLifecycle(90)
        sensor.setActive(true); sensor.setActive(true)
        assertTrue(sensor.active); assertEquals(90,sensor.orientation)
        sensor.setActive(false); sensor.setActive(false)
        assertFalse(sensor.active); assertEquals(90,sensor.orientation)
    }
    @Test fun accepted_orientation_is_retained_only_for_the_same_live_session_and_display_context() {
        val memory=SessionOrientationMemory(); val first=OrientationContext(1,0)
        assertNull(memory.bind(first)); assertTrue(memory.record(first,270))
        assertEquals(270,memory.bind(first)) // Replacement Activity for this live session.
        assertNull(memory.bind(OrientationContext(1,2))) // Different native display context.
        assertFalse(memory.record(first,90)) // An old context cannot publish into the replacement.
        assertNull(memory.bind(OrientationContext(2,2))) // A different sign session starts fresh.
        assertNull(memory.bind(null)) // Ordinary route/disposal clears context.
        assertNull(SessionOrientationMemory().bind(first)) // Fresh process has no persisted reading.
    }
}
