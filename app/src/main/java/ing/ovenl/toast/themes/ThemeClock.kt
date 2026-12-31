package ing.ovenl.toast.themes

import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.channelFlow

/** One in-memory session, one collector. No duration-scale, accessibility or power preferences.
 * Cancelling collection detaches frame callbacks; a replacement collector starts a new delta baseline.
 * The owning retained session survives rotation. Nothing here is serialized or SavedState-backed.
 */
class ThemeClock(private val nextFrame: suspend () -> Long = { withFrameNanos { it } }) {
    internal var diagnostics: AnimationTrace? = null
    var elapsedNanos: Long = 0L
        private set
    private val hostActive = MutableStateFlow(true)
    private var hostEpoch = 0L
    /** Main-thread lifecycle signal, delivered before Compose can pause its own recomposition.
     * The epoch also handles a stop/resume pair conflated by Flow while the host was suspended.
     */
    fun setHostActive(active: Boolean) {
        if (hostActive.value != active) { hostEpoch++; hostActive.value = active }
    }
    fun frames(active: Flow<Boolean>, paused: Flow<Boolean>): Flow<Long> = channelFlow {
        send(elapsedNanos)
        diagnostics?.emitted(elapsedNanos)
        combine(active, paused, hostActive) { visible, pause, host -> visible && !pause && host }.distinctUntilChanged().collectLatest { running ->
            if (running) {
                var previous: Long? = null
                var emitted = elapsedNanos
                var epoch = hostEpoch
                while (true) {
                    diagnostics?.requested()
                    val now = nextFrame()
                    diagnostics?.received()
                    if (epoch != hostEpoch || !hostActive.value) { previous = null; epoch = hostEpoch }
                    if (!hostActive.value) continue
                    val before = previous
                    if (before == null) previous = now
                    else if (now > before) {
                        val delta = now - before
                        elapsedNanos = if (Long.MAX_VALUE - elapsedNanos < delta) Long.MAX_VALUE else elapsedNanos + delta
                        previous = now
                        // Draw at no more than 30Hz, while accumulating true monotonic frame time.
                        if (elapsedNanos - emitted >= 33_333_333L) {
                            send(elapsedNanos)
                            diagnostics?.emitted(elapsedNanos)
                            emitted = elapsedNanos
                        }
                    }
                }
            }
        }
    }
}
