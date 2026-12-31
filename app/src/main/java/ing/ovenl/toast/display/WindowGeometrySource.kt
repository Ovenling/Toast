package ing.ovenl.toast.display

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.RoundedCorner
import android.view.WindowInsets
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Rect
import kotlin.math.max

/** App-owned window boundary: record unconsumed safety geometry before child layout/insets dispatch. */
internal class GeometryObservingFrame(context: Context): FrameLayout(context) {
    private var geometry: WindowGeometrySource?=null
    constructor(context: Context,geometry: WindowGeometrySource): this(context) { this.geometry=geometry }
    override fun dispatchApplyWindowInsets(insets: WindowInsets): WindowInsets {
        geometry?.updateInsets(insets)
        return super.dispatchApplyWindowInsets(insets) // Preserve normal Compose/native inset delivery.
    }
}

/** Reads in layout/draw observe these states directly, without waiting for a composition or Flow. */
internal class WindowGeometrySource(private val activity: Activity) {
    private data class InsetsState(val insets: EdgeInsets,val ready: Boolean)
    private var insetState by mutableStateOf(InsetsState(EdgeInsets(0f,0f,0f,0f),false))
    private var hingeReady by mutableStateOf(false)
    private var hinge by mutableStateOf<Rect?>(null)
    private var physical by mutableStateOf<Int?>(null)
    private var rotation by mutableIntStateOf((activity.display?.rotation ?: 0)*90)
    fun updateInsets(insets: WindowInsets) {
        insetState=InsetsState(maximumWindowInsetsPx(insets),true)
        Snapshot.sendApplyNotifications() // Invalidate current-frame measure/placement/draw observers.
    }
    fun awaitHinge() { hingeReady=false; Snapshot.sendApplyNotifications() }
    fun updateHinge(value: Rect?) { hinge=value; hingeReady=true; Snapshot.sendApplyNotifications() }
    fun updatePhysical(value: Int?) { physical=value; Snapshot.sendApplyNotifications() }
    fun updateRotation(value: Int) { rotation=value; Snapshot.sendApplyNotifications() }
    fun read(bounds: Rect): DisplayGeometry {
        val inset=insetState
        @Suppress("UNUSED_VARIABLE") val observedRotation=rotation
        return DisplayGeometry(bounds,inset.insets.reserve(maximumWindowInsetsPx(activity.window.decorView.rootWindowInsets)),hinge,physical,(activity.display?.rotation ?: 0)*90,
            activity.resources.displayMetrics.density,activity.resources.configuration.fontScale,inset.ready && hingeReady)
    }
}

/** Bars are reserved even while hidden; rounded corners have their own observed inset delivery. */
internal fun maximumWindowInsetsPx(insets: WindowInsets?): EdgeInsets {
    if(insets==null) return EdgeInsets(0f,0f,0f,0f)
    val hardware=insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
    val waterfall=insets.displayCutout?.waterfallInsets
    var result=EdgeInsets(hardware.left.toFloat(),hardware.top.toFloat(),hardware.right.toFloat(),hardware.bottom.toFloat())
    waterfall?.let { result=result.reserve(EdgeInsets(it.left.toFloat(),it.top.toFloat(),it.right.toFloat(),it.bottom.toFloat())) }
    if(Build.VERSION.SDK_INT>=31) {
        fun radius(position: Int)=insets.getRoundedCorner(position)?.radius?.toFloat() ?: 0f
        val tl=radius(RoundedCorner.POSITION_TOP_LEFT); val tr=radius(RoundedCorner.POSITION_TOP_RIGHT)
        val bl=radius(RoundedCorner.POSITION_BOTTOM_LEFT); val br=radius(RoundedCorner.POSITION_BOTTOM_RIGHT)
        result=result.reserve(EdgeInsets(max(tl,bl),max(tl,tr),max(tr,br),max(bl,br)))
    }
    return result
}
