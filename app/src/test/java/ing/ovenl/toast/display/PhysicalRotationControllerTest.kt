package ing.ovenl.toast.display

import org.junit.Assert.*
import org.junit.Test

class PhysicalRotationControllerTest {
    @Test fun cardinals_publish_synchronously_without_a_timer_or_second_sample() {
        val input=FakeInput(); val accepted=mutableListOf<Int>()
        PhysicalRotationController(input,null,{ accepted.add(it) }).use { controller ->
            controller.setActive(true)
            input.sample(270)
            assertEquals(90,controller.orientation.value)
            assertEquals(listOf(90),accepted)
            input.sample(180)
            assertEquals(180,controller.orientation.value)
            assertEquals(listOf(90,180),accepted)
        }
    }
    @Test fun pause_and_resume_keep_orientation_when_aosp_suppresses_an_unchanged_sample() {
        val input=FakeInput(); val accepted=mutableListOf<Int>()
        PhysicalRotationController(input,null,{ accepted.add(it) }).use { controller ->
            controller.setActive(true); input.sample(0)
            assertEquals(0,controller.orientation.value)
            controller.setActive(false); controller.setActive(true); input.sample(0)
            assertEquals(0,controller.orientation.value)
            assertEquals(listOf(0),accepted)
            input.sample(90)
            assertEquals(270,controller.orientation.value)
            assertEquals(listOf(0,270),accepted)
        }
    }
    @Test fun seeded_orientation_survives_flat_diagonal_and_same_cardinal_input_without_republishing() {
        val input=FakeInput(); val accepted=mutableListOf<Int>()
        PhysicalRotationController(input,90,{ accepted.add(it) }).use { controller ->
            controller.setActive(true)
            input.onReading(-1)
            for (raw in listOf(45,135,225,315,270,269)) input.sample(raw)
            assertEquals(90,controller.orientation.value)
            assertTrue(accepted.isEmpty())
        }
    }
    @Test fun late_input_while_inactive_cannot_change_retained_orientation() {
        val input=FakeInput(); val accepted=mutableListOf<Int>()
        PhysicalRotationController(input,90,{ accepted.add(it) }).use { controller ->
            input.onReading(0)
            controller.setActive(true); controller.setActive(false)
            input.onReading(180)
            assertFalse(input.enabled)
            assertEquals(90,controller.orientation.value)
            assertTrue(accepted.isEmpty())
        }
    }
    @Test fun close_is_idempotent_and_late_input_cannot_publish_or_reenable() {
        val input=FakeInput(); val accepted=mutableListOf<Int>()
        val controller=PhysicalRotationController(input,90,{ accepted.add(it) })
        controller.setActive(true); controller.close(); controller.close()
        input.onReading(0); controller.setActive(true)
        assertFalse(input.enabled)
        assertEquals(1,input.closeCount)
        assertEquals(90,controller.orientation.value)
        assertTrue(accepted.isEmpty())
    }
    @Test fun unavailable_input_is_never_enabled_and_ignores_incoming_samples() {
        val input=FakeInput(available=false)
        PhysicalRotationController(input,null,{}).use { controller ->
            controller.setActive(true); input.onReading(0)
            assertFalse(controller.isAvailable)
            assertFalse(input.enabled)
            assertNull(controller.orientation.value)
        }
    }
    @Test fun a_synchronous_enable_callback_sees_the_active_lifecycle() {
        val input=FakeInput(sampleOnEnable=270)
        PhysicalRotationController(input,null,{}).use { controller ->
            controller.setActive(true)
            assertEquals(90,controller.orientation.value)
        }
    }

    /** AOSP suppresses unchanged integer readings even after the listener is enabled again. */
    private class FakeInput(override val available: Boolean=true,private val sampleOnEnable: Int?=null): OrientationInput {
        override var onReading: (Int) -> Unit={}
        var enabled=false
        var closeCount=0
        private var cached=-1
        override fun setActive(value: Boolean) {
            enabled=value
            if(value) sampleOnEnable?.let(::sample)
        }
        fun sample(raw: Int) {
            if(enabled && raw!=cached) { cached=raw; onReading(raw) }
        }
        override fun close() { enabled=false; closeCount++ }
    }
}
