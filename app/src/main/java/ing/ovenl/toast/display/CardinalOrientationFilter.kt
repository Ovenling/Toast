package ing.ovenl.toast.display

import kotlin.math.abs

/** Ignore flat/unknown and diagonal input; accept a cardinal on the first valid reading. */
internal class CardinalOrientationFilter(initialOrientation: Int?=null) {
    init { require(initialOrientation==null || initialOrientation in listOf(0,90,180,270)) }
    var orientation: Int?=initialOrientation
        private set
    fun reading(rawDegrees: Int): Int? {
        if(rawDegrees !in 0..359) return orientation
        val rounded=((rawDegrees+45)/90*90)%360
        val distance=minOf(abs(rawDegrees-rounded),360-abs(rawDegrees-rounded))
        if(distance>30) return orientation
        // OrientationEventListener increases opposite to Surface.ROTATION_*.
        orientation=(360-rounded)%360
        return orientation
    }
}
