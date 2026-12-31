package ing.ovenl.toast.themes

import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ThemeClockTest {
    @Test fun synchronous_host_inactivity_resets_baseline_even_before_recomposition_or_flow_delivery() = runTest {
        val source = Channel<Long>(Channel.UNLIMITED)
        val clock = ThemeClock { source.receive() }
        backgroundScope.launch { clock.frames(flowOf(true), flowOf(false)).collect() }
        runCurrent(); source.send(100_000_000); runCurrent(); source.send(140_000_000); runCurrent()
        clock.setHostActive(false)
        clock.setHostActive(true) // Intentionally conflated before collector/Compose can observe the stop.
        source.send(90_000_000_000); runCurrent()
        assertEquals(40_000_000, clock.elapsedNanos)
        source.send(90_040_000_000); runCurrent(); assertEquals(80_000_000, clock.elapsedNanos)
        clock.setHostActive(false); runCurrent()
        source.send(99_000_000_000); runCurrent(); assertEquals(80_000_000, clock.elapsedNanos)
    }
    @Test fun theme_clock_ignores_system_duration_scale() = runTest {
        val source = Channel<Long>(Channel.UNLIMITED)
        val clock = ThemeClock { source.receive() }
        val values = mutableListOf<Long>()
        val zeroDuration = object: MotionDurationScale { override val scaleFactor = 0f }
        backgroundScope.launch(zeroDuration) { clock.frames(flowOf(true), flowOf(false)).collect(values::add) }
        runCurrent(); source.send(1_000_000_000); runCurrent(); source.send(1_040_000_000); runCurrent()
        assertEquals(listOf(0L, 40_000_000L), values)
    }
    @Test fun background_lock_and_explicit_pause_stop_work_and_resume_without_adding_inactive_time() = runTest {
        val source = Channel<Long>(Channel.UNLIMITED)
        var requests = 0
        val clock = ThemeClock { requests++; source.receive() }
        val active = MutableStateFlow(false); val paused = MutableStateFlow(false)
        val values = mutableListOf<Long>()
        backgroundScope.launch { clock.frames(active, paused).collect(values::add) }
        runCurrent(); assertEquals(0, requests)
        active.value = true; runCurrent(); source.send(100_000_000); runCurrent(); source.send(140_000_000); runCurrent()
        assertEquals(40_000_000, clock.elapsedNanos)
        for (lockOrBackground in listOf(false, false)) {
            active.value = lockOrBackground; runCurrent(); val count = requests
            advanceTimeBy(60_000); runCurrent(); assertEquals(count, requests)
            active.value = true; runCurrent(); source.send(80_000_000_000); runCurrent()
            assertEquals(40_000_000, clock.elapsedNanos)
        }
        paused.value = true; runCurrent(); val count = requests
        advanceTimeBy(60_000); runCurrent(); assertEquals(count, requests)
        paused.value = false; runCurrent(); source.send(90_000_000_000); runCurrent(); source.send(90_040_000_000); runCurrent()
        assertEquals(80_000_000, clock.elapsedNanos)
    }
    @Test fun recollection_retains_time_but_new_session_starts_at_zero() = runTest {
        val source = Channel<Long>(Channel.UNLIMITED)
        val clock = ThemeClock { source.receive() }
        var job = backgroundScope.launch { clock.frames(flowOf(true), flowOf(false)).collect() }
        runCurrent(); source.send(100_000_000); runCurrent(); source.send(140_000_000); runCurrent()
        job.cancelAndJoin()
        job = backgroundScope.launch { clock.frames(flowOf(true), flowOf(false)).collect() }
        runCurrent(); source.send(90_000_000_000); runCurrent(); source.send(90_040_000_000); runCurrent()
        assertEquals(80_000_000, clock.elapsedNanos); assertEquals(0L, ThemeClock().elapsedNanos)
        job.cancelAndJoin()
    }
    @Test fun nonmonotonic_timestamps_never_rewind_and_cadence_is_bounded() = runTest {
        val source = Channel<Long>(Channel.UNLIMITED)
        val clock = ThemeClock { source.receive() }; val values = mutableListOf<Long>()
        backgroundScope.launch { clock.frames(flowOf(true), flowOf(false)).collect(values::add) }
        runCurrent()
        for (time in listOf(100L, 90L, 110L, 20_000_000L, 40_000_100L)) { source.send(time); runCurrent() }
        assertEquals(listOf(0L, 40_000_000L), values)
    }
}
