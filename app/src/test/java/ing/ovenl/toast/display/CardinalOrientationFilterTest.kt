package ing.ovenl.toast.display

import org.junit.Assert.*
import org.junit.Test

class CardinalOrientationFilterTest {
    @Test fun first_cardinal_is_accepted_on_the_first_reading() {
        for ((raw,expected) in listOf(0 to 0,90 to 270,180 to 180,270 to 90)) {
            assertEquals("raw=$raw",expected,CardinalOrientationFilter().reading(raw))
        }
    }
    @Test fun each_new_cardinal_is_accepted_without_waiting_or_a_second_callback() {
        val sensor=CardinalOrientationFilter(initialOrientation=0)
        for ((raw,expected) in listOf(90 to 270,180 to 180,270 to 90,0 to 0)) {
            assertEquals("raw=$raw",expected,sensor.reading(raw))
        }
    }
    @Test fun cardinal_cones_keep_the_existing_inclusive_thirty_degree_boundary() {
        for ((center,expected) in listOf(0 to 0,90 to 270,180 to 180,270 to 90)) {
            for (delta in -30..30) {
                val raw=(center+delta+360)%360
                assertEquals("raw=$raw",expected,CardinalOrientationFilter().reading(raw))
            }
        }
    }
    @Test fun diagonal_readings_never_replace_a_retained_cardinal() {
        for (initial in listOf(0,90,180,270)) {
            val sensor=CardinalOrientationFilter(initialOrientation=initial)
            for (raw in (31..59)+(121..149)+(211..239)+(301..329)) {
                assertEquals("initial=$initial raw=$raw",initial,sensor.reading(raw))
            }
        }
    }
    @Test fun flat_unknown_and_invalid_readings_retain_the_last_cardinal() {
        val sensor=CardinalOrientationFilter(initialOrientation=90)
        for (raw in listOf(-1,-90,360,720,Int.MIN_VALUE,Int.MAX_VALUE)) {
            assertEquals(90,sensor.reading(raw))
        }
    }
    @Test fun fresh_sensor_remains_unknown_for_flat_or_diagonal_input() {
        val sensor=CardinalOrientationFilter()
        for (raw in listOf(-1,45,135,225,315)) assertNull(sensor.reading(raw))
    }
    @Test fun wraparound_is_portrait_without_a_stability_interval() {
        val sensor=CardinalOrientationFilter(initialOrientation=180)
        for (raw in listOf(330,359,0,1,30)) assertEquals(0,sensor.reading(raw))
    }
    @Test fun non_cardinal_seed_is_rejected() {
        for (seed in listOf(-1,1,45,360)) {
            assertThrows(IllegalArgumentException::class.java) { CardinalOrientationFilter(initialOrientation=seed) }
        }
    }
}
