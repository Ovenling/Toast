package ing.ovenl.toast.themes

/** Temporary debug-build diagnostics. Plain counters cannot schedule Compose work. No message,
 * recipe, exception message, persistent storage, or network data is captured. Two latest surfaces
 * only; the readout takes an immutable snapshot on a different screen after testing them.
 */
enum class AnimationSurface { Editor, Fullscreen }

data class AnimationDiagnosticSnapshot(
    val requested:Long=0,val received:Long=0,val emitted:Long=0,val emittedNanos:Long=0,
    val draws:Long=0,val advancingDraws:Long=0,val drawNanos:Long?=null,val hardware:Boolean?=null,
    val failure:String?=null,val hostActive:Boolean?=null,val active:Boolean?=null,
    val enabled:Boolean?=null,val paused:Boolean?=null,val failed:Boolean?=null,val eligibleEver:Boolean=false,
)

class AnimationTrace {
    private var value=AnimationDiagnosticSnapshot()
    @Synchronized fun requested() { value=value.copy(requested=value.requested+1) }
    @Synchronized fun received() { value=value.copy(received=value.received+1) }
    @Synchronized fun emitted(time:Long) { value=value.copy(emitted=value.emitted+1,emittedNanos=time) }
    @Synchronized fun draw(time:Long,hardware:Boolean) { value=value.copy(draws=value.draws+1,
        advancingDraws=value.advancingDraws+if(value.drawNanos!=null && time>value.drawNanos!!) 1 else 0,
        drawNanos=time,hardware=hardware) }
    @Synchronized fun failure(error:RuntimeException) {
        if(value.failure==null) value=value.copy(failure=error.javaClass.simpleName.take(80))
    }
    @Synchronized fun host(active:Boolean) { value=value.copy(hostActive=active,
        eligibleEver=value.eligibleEver || (active && value.active==true && value.enabled==true && value.paused==false && value.failed==false)) }
    @Synchronized fun stoppedByFailure() { value=value.copy(failed=true) }
    @Synchronized fun gate(active:Boolean,enabled:Boolean,paused:Boolean,failed:Boolean) {
        value=value.copy(active=active,enabled=enabled,paused=paused,failed=failed,
            eligibleEver=value.eligibleEver || (active && enabled && !paused && !failed && value.hostActive!=false))
    }
    @Synchronized fun snapshot():AnimationDiagnosticSnapshot=value
}

class AnimationDiagnosticRecords {
    private val records=mutableMapOf<AnimationSurface,AnimationTrace>()
    @Synchronized fun begin(surface:AnimationSurface)=AnimationTrace().also { records[surface]=it }
    @Synchronized fun snapshot(surface:AnimationSurface)=records[surface]?.snapshot()
}

internal val animationDiagnostics=AnimationDiagnosticRecords()
