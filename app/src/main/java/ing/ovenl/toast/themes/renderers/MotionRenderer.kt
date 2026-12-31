package ing.ovenl.toast.themes.renderers

import androidx.compose.ui.geometry.Offset
import ing.ovenl.toast.model.MotionSpec
import ing.ovenl.toast.model.MotionNormalization
import kotlin.math.*

/** Fixed integer hash, independent of Random implementation, screen size and iteration timing. */
internal object SeededGeometry {
    fun unit(seed: Long, index: Int, lane: Int = 0): Float {
        var value = seed + (index.toLong() * 3 + lane + 1) * -7046029254386353131L
        value = (value xor (value ushr 30)) * -4658895280553007687L
        value = (value xor (value ushr 27)) * -7723592293110705685L
        value = value xor (value ushr 31)
        return (value ushr 40).toFloat() / 16_777_216f
    }
    fun point(seed: Long, index: Int) = Offset(unit(seed, index, 0), unit(seed, index, 1))
}

/** Gentle constant translation, never flashing, alpha pulsing or moving any foreground coordinate. */
internal object MotionRenderer {
    /** Normalized viewport distance per second at speed=intensity=1. Layer identity, not
     * preset identity, keeps mixed/custom appearances on the same physical motion scale. */
    private fun travelRate(kind: String): Double = when(kind) {
        "snow" -> .15 // Default .4 speed × .5 intensity: 3% height/second.
        "confetti" -> .16 // Default .5 × .5: 4% height/second.
        "lights" -> .08
        "bubble" -> .12
        else -> .10 // Stars and custom motif families.
    }
    /** Seconds per full cycle at speed=intensity=1; defaults .5 × .5 give 45/30/24 s. */
    private fun baseCycleSeconds(kind: String): Double = when(kind) {
        "mist" -> 11.25
        "aurora" -> 7.5
        "gradient" -> 6.0
        else -> 9.0
    }
    fun travel(motion: MotionSpec, timeNanos: Long, index: Int = 0, kind: String = "generic", period: Offset = Offset(1f, 1f)): Offset {
        if (!motion.enabled || timeNanos <= 0L) return Offset.Zero
        require(motion.intensity.isFinite() && motion.directionDegrees.isFinite())
        val speed = MotionNormalization.normalizeSpeed(motion.speed)
        // Double precision retains phase over long sessions; phase never depends on wall-clock time.
        val distance = timeNanos.toDouble() / 1_000_000_000.0 * travelRate(kind) * speed * motion.intensity.coerceIn(0f, 1f) * (1.0 + index % 7 * .035)
        val angle = Math.toRadians(motion.directionDegrees.toDouble() % 360)
        // Match the offscreen particle interval rather than resetting at one visible viewport.
        // Reduce in Double before converting so long sessions retain subpixel motion.
        return Offset((distance * cos(angle) % period.x.toDouble()).toFloat(), (distance * sin(angle) % period.y.toDouble()).toFloat())
    }
    /** Whole-field motion oscillates continuously; particle wrapping must never jump a gradient/path field. */
    fun ambientTravel(motion: MotionSpec, timeNanos: Long, kind: String = "generic"): Offset {
        if (!motion.enabled) return Offset.Zero
        require(motion.directionDegrees.isFinite())
        val distance = sin(phase(motion,timeNanos,kind)) * .2f * motion.intensity.coerceIn(0f,1f)
        val angle = Math.toRadians(motion.directionDegrees.toDouble() % 360)
        return Offset(cos(angle).toFloat(),sin(angle).toFloat()) * distance
    }
    fun phase(motion: MotionSpec, timeNanos: Long, kind: String = "generic"): Float {
        if (!motion.enabled) return 0f
        require(motion.intensity.isFinite())
        return ((timeNanos.coerceAtLeast(0).toDouble() / 1_000_000_000 * (2 * PI / baseCycleSeconds(kind)) * MotionNormalization.normalizeSpeed(motion.speed) * motion.intensity.coerceIn(0f, 1f)) % (2 * PI)).toFloat()
    }
    fun count(requested: Int, motion: MotionSpec): Int {
        require(motion.density.isFinite())
        return if (motion.enabled) ceil(requested.coerceAtLeast(0) * motion.density.coerceIn(0f, 1f)).toInt() else requested.coerceAtLeast(0)
    }
    fun wrap(value: Float, padding: Float = 0f): Float {
        val period=1f+2f*padding
        return (((value+padding)%period)+period)%period-padding
    }
}

/** A whole frame, not each layer, owns these caps. No work scales with untrusted counts. */
internal class RenderBudget {
    private var motifs = 64
    private var particles = 80
    fun motifs(request: Int, moving: Boolean): Int {
        val allowed = request.coerceIn(0, if (moving) minOf(motifs, particles) else motifs)
        motifs -= allowed
        if (moving) particles -= allowed
        return allowed
    }
    fun pattern(request: Int, moving: Boolean): Int {
        val allowed = request.coerceIn(0, if (moving) particles else 128)
        if (moving) particles -= allowed
        return allowed
    }
}
