package ing.ovenl.toast.themes

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnimationDiagnosticsTest {
    @Test fun clock_callbacks_emissions_and_actual_draws_are_separate_measurements() = runTest {
        val trace=AnimationTrace()
        val frames=Channel<Long>(Channel.UNLIMITED)
        val clock=ThemeClock { frames.receive() }
        clock.diagnostics=trace
        backgroundScope.launch { clock.frames(flowOf(true),flowOf(false)).collect {} }
        runCurrent()
        assertEquals(1L,trace.snapshot().requested)
        assertEquals(0L,trace.snapshot().received)
        assertEquals("The initial baseline is an emitted value, not a frame callback",1L,trace.snapshot().emitted)
        for(time in listOf(100_000_000L,116_000_000L,140_000_000L)) { frames.send(time);runCurrent() }
        val ticking=trace.snapshot()
        assertEquals(3L,ticking.received)
        assertEquals(2L,ticking.emitted)
        assertEquals(40_000_000L,ticking.emittedNanos)
        assertEquals(0L,ticking.draws)
        trace.draw(0L,true); trace.draw(40_000_000L,true); trace.draw(40_000_000L,true)
        assertEquals(3L,trace.snapshot().draws)
        assertEquals(1L,trace.snapshot().advancingDraws)
        assertEquals(true,trace.snapshot().hardware)
    }
    @Test fun diagnostic_snapshot_is_immutable_and_exception_records_never_include_message_content() {
        val trace=AnimationTrace()
        trace.failure(IllegalArgumentException("private message must never be captured"))
        trace.failure(IllegalStateException("second private message"))
        val snapshot=trace.snapshot()
        trace.draw(100L,false)
        assertEquals(0L,snapshot.draws)
        assertEquals("IllegalArgumentException",snapshot.failure)
        assertFalse(snapshot.toString().contains("private"))
        assertNull(snapshot.hardware)
    }
    @Test fun only_two_latest_surface_records_are_retained_and_unseen_surface_is_unknown() {
        val records=AnimationDiagnosticRecords()
        assertNull(records.snapshot(AnimationSurface.Fullscreen))
        val first=records.begin(AnimationSurface.Editor)
        first.draw(40L,true)
        val replacement=records.begin(AnimationSurface.Editor)
        assertEquals(0L,records.snapshot(AnimationSurface.Editor)!!.draws)
        first.draw(80L,true)
        assertEquals(replacement.snapshot(),records.snapshot(AnimationSurface.Editor))
    }
    @Test fun host_resume_latches_eligibility_without_needing_another_composition() {
        val trace=AnimationTrace()
        trace.host(false); trace.gate(true,true,false,false)
        assertFalse(trace.snapshot().eligibleEver)
        trace.host(true)
        assertTrue(trace.snapshot().eligibleEver)
    }
    @Test fun render_failure_latches_diagnostic_failure_before_any_recomposition() {
        val playback=ThemePlayback(diagnosticSurface=AnimationSurface.Editor)
        if(!ing.ovenl.toast.BuildConfig.DEBUG) { assertNull(playback.diagnostics); return }
        val trace=requireNotNull(playback.diagnostics)
        trace.gate(true,true,false,false)
        playback.renderingFailed()
        assertEquals(true,trace.snapshot().failed)
    }
}
