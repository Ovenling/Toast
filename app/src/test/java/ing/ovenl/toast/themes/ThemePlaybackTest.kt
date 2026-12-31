package ing.ovenl.toast.themes

import org.junit.Assert.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ThemePlaybackTest {
    @Test fun renderer_failure_stops_clock_without_waiting_for_recomposition() = runTest {
        val source = Channel<Long>(Channel.UNLIMITED)
        val playback = ThemePlayback(ThemeClock { source.receive() })
        backgroundScope.launch { playback.clock.frames(flowOf(true),flowOf(false)).collect() }
        runCurrent(); source.send(100_000_000); runCurrent(); source.send(140_000_000); runCurrent()
        playback.renderingFailed(); runCurrent()
        source.send(90_000_000_000); runCurrent()
        assertEquals(40_000_000,playback.clock.elapsedNanos)
        playback.setHostActive(true); runCurrent()
        source.send(90_040_000_000); runCurrent()
        assertEquals(40_000_000,playback.clock.elapsedNanos)
    }

    @Test fun genuine_failure_is_explicit_until_retry_and_retry_has_intentional_initial_time() {
        val playback = ThemePlayback()
        val previous = playback.clock
        playback.renderingFailed()
        assertTrue(playback.failed)
        playback.retry()
        assertFalse(playback.failed)
        assertNotSame(previous, playback.clock)
        assertEquals(0L, playback.clock.elapsedNanos)
    }
}
