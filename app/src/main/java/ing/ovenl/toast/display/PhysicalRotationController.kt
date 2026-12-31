package ing.ovenl.toast.display

import android.content.Context
import android.view.OrientationEventListener
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Coordinates are local to the logical surface; physical obstacles remain window-local at input. */
data class SignTransform(val rotationDegrees: Int, val logicalBoundsPx: Rect, val windowBoundsPx: Rect) {
    val logicalPlacementPx: Offset get()=Offset((windowBoundsPx.width-logicalBoundsPx.width)/2f,
        (windowBoundsPx.height-logicalBoundsPx.height)/2f)
    fun matchesWindowSize(width: Int,height: Int): Boolean =
        windowBoundsPx.width==width.toFloat() && windowBoundsPx.height==height.toFloat()
    fun windowToLogical(rect: Rect): Rect = mapRect(rect) { point ->
        val x=point.x-windowBoundsPx.left; val y=point.y-windowBoundsPx.top
        when(rotationDegrees) {
            90 -> Offset(y,windowBoundsPx.width-x)
            180 -> Offset(windowBoundsPx.width-x,windowBoundsPx.height-y)
            270 -> Offset(windowBoundsPx.height-y,x)
            else -> Offset(x,y)
        }
    }
    fun logicalToWindow(rect: Rect): Rect = mapRect(rect) { point ->
        val local=when(rotationDegrees) {
            90 -> Offset(windowBoundsPx.width-point.y,point.x)
            180 -> Offset(windowBoundsPx.width-point.x,windowBoundsPx.height-point.y)
            270 -> Offset(point.y,windowBoundsPx.height-point.x)
            else -> point
        }
        local+windowBoundsPx.topLeft
    }
    private fun mapRect(rect: Rect, map: (Offset) -> Offset): Rect {
        val points=listOf(rect.topLeft,rect.topRight,rect.bottomLeft,rect.bottomRight).map(map)
        return Rect(points.minOf { it.x },points.minOf { it.y },points.maxOf { it.x },points.maxOf { it.y })
    }
}

/** Android window rotation and sensor output use the same native-display quarter-turn convention. */
fun rotationTransform(physicalDegrees: Int, windowDegrees: Int, boundsPx: Rect): SignTransform {
    require(physicalDegrees in listOf(0,90,180,270) && windowDegrees in listOf(0,90,180,270) && boundsPx.valid())
    val rotation=(physicalDegrees-windowDegrees+360)%360
    val swap=rotation==90 || rotation==270
    return SignTransform(rotation,Rect(0f,0f,if(swap) boundsPx.height else boundsPx.width,if(swap) boundsPx.width else boundsPx.height),boundsPx)
}

/** A narrow sensor boundary makes controller lifecycle behavior executable on the host. */
internal interface OrientationInput: AutoCloseable {
    val available: Boolean
    var onReading: (Int) -> Unit
    fun setActive(value: Boolean)
}
/** Permission-free orientation sensing, active only during a resumed, interactive Display. */
class PhysicalRotationController internal constructor(private val input: OrientationInput,
                                                     initialOrientation: Int?,private val onAccepted: (Int) -> Unit): AutoCloseable {
    @JvmOverloads constructor(context: Context,initialOrientation: Int?=null,onAccepted: (Int) -> Unit={}):
        this(AndroidOrientationInput(context),initialOrientation,onAccepted)
    private val lifecycle=SensorOrientationLifecycle(initialOrientation)
    private val output=MutableStateFlow(lifecycle.orientation)
    val orientation: StateFlow<Int?> = output.asStateFlow()
    private var closed=false
    init {
        input.onReading={ raw ->
            if(!closed) { lifecycle.reading(raw); publish() }
        }
    }
    val isAvailable: Boolean get()=input.available
    fun setActive(active: Boolean) {
        val next=active && isAvailable
        if(closed || lifecycle.active==next) return
        lifecycle.setActive(next)
        input.setActive(next)
    }
    private fun publish() {
        val next=lifecycle.orientation
        if(output.value!=next) { output.value=next; next?.let(onAccepted) }
    }
    override fun close() {
        if(closed) return
        closed=true; lifecycle.setActive(false)
        input.close()
    }
}

private class AndroidOrientationInput(context: Context): OrientationInput {
    override var onReading: (Int) -> Unit={}
    private val listener=object: OrientationEventListener(context.applicationContext) {
        override fun onOrientationChanged(orientation: Int) { onReading(orientation) }
    }
    override val available: Boolean get()=listener.canDetectOrientation()
    override fun setActive(value: Boolean) { if(value) listener.enable() else listener.disable() }
    override fun close() { listener.disable() }
}
