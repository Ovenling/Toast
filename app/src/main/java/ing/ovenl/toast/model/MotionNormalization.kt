package ing.ovenl.toast.model

import kotlin.math.roundToInt

/** Shared by canonical identity and future theme controls/render admission. */
object MotionNormalization {
    /** Speed is a multiplier, unlike density/intensity fractions. Quantized to 0.01. */
    fun normalizeSpeed(value: Float): Float {
        require(value.isFinite()) { "Motion speed must be finite" }
        return (value.coerceIn(.1f, 2f) * 100).roundToInt() / 100f
    }
}
