package ing.ovenl.toast.themes

import androidx.compose.runtime.*
import ing.ovenl.toast.model.ThemeSnapshot
import ing.ovenl.toast.BuildConfig

/** Retained with the existing in-memory Editor/Display owner, never persisted or SavedState-backed. */
class ThemePlayback(clock: ThemeClock = ThemeClock(), private val diagnosticSurface: AnimationSurface? = null) {
    internal var diagnostics: AnimationTrace? = newDiagnostic()
        private set
    private fun newDiagnostic() = diagnosticSurface?.takeIf { BuildConfig.DEBUG }?.let(animationDiagnostics::begin)
    var clock by mutableStateOf(clock)
        private set
    var failed by mutableStateOf(false)
        private set
    private var hostActive = true
    init { this.clock.diagnostics = diagnostics; diagnostics?.host(true) }
    fun setHostActive(active: Boolean) { hostActive = active; diagnostics?.host(active); clock.setHostActive(active && !failed) }
    fun renderingFailed() { diagnostics?.stoppedByFailure(); failed = true; clock.setHostActive(false) }
    /** Explicit Retry or a new/restored appearance starts its deterministic initial composition. */
    fun retry() {
        diagnostics = newDiagnostic().also { it?.host(hostActive) }
        clock = ThemeClock().also { it.diagnostics = diagnostics; it.setHostActive(hostActive) }; failed = false
    }
}

/** active is the actual resumed/unlocked/visible destination, not a power or motion preference. */
@Composable
fun rememberThemeTime(playback: ThemePlayback, theme: ThemeSnapshot, active: Boolean, paused: Boolean = false): State<Long> {
    val running by rememberUpdatedState(active && theme.motion.enabled && !playback.failed)
    val pause by rememberUpdatedState(paused)
    SideEffect { playback.diagnostics?.gate(active, theme.motion.enabled, paused, playback.failed) }
    val clock = playback.clock
    val time = remember(clock) { mutableLongStateOf(clock.elapsedNanos) }
    LaunchedEffect(clock) {
        clock.frames(snapshotFlow { running }, snapshotFlow { pause }).collect { time.longValue = it }
    }
    return time
}
