package ing.ovenl.toast.display

/** Accept active cardinal input immediately and retain it through pause and resume. */
internal class SensorOrientationLifecycle(initialOrientation: Int?=null) {
    private val filter=CardinalOrientationFilter(initialOrientation)
    var active=false
        private set
    val orientation: Int? get()=filter.orientation
    fun setActive(value: Boolean) { active=value }
    fun reading(rawDegrees: Int) {
        if(active) filter.reading(rawDegrees)
    }
}

internal data class OrientationContext(val sessionId: Long,val displayId: Int)
/** Only accepted cardinals for the same live session/native display survive Activity recreation. */
internal class SessionOrientationMemory {
    private var context: OrientationContext?=null
    private var degrees: Int?=null
    fun bind(context: OrientationContext?): Int? {
        if(this.context!=context) { this.context=context; degrees=null }
        return degrees
    }
    fun record(context: OrientationContext,degrees: Int): Boolean {
        require(degrees in listOf(0,90,180,270))
        if(this.context!=context) return false
        this.degrees=degrees
        return true
    }
}
