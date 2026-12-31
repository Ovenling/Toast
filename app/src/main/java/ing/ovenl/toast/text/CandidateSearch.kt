package ing.ovenl.toast.text

import kotlin.math.floor

/** Production search over actual measurements; injected ports do not prove Android shaping. */
internal object CandidateSearch {
    /**
     * Cheap, unverified proposal on the quarter-sp grid. Measurement failures guide a binary
     * search only: shaping is not monotone, so null does not prove that no fit exists, and a
     * result does not prove maximality or ink safety. Callers must verify before publishing.
     */
    fun <T : Any> candidate(ceilingSp: Float, measure: (Float) -> T?): Pair<Float, T>? {
        if (!ceilingSp.isFinite() || ceilingSp < 8f) return null
        val high = floor(ceilingSp.toDouble() * 4).coerceAtMost((Int.MAX_VALUE - 1).toDouble()).toInt()
        val ceiling = high / 4f
        measure(ceiling)?.let { return ceiling to it }

        var low = 32
        var upper = high - 1
        var proposal: Pair<Float, T>? = null
        while (low <= upper) {
            val middle = low + (upper - low) / 2
            val size = middle / 4f
            val measured = measure(size)
            if (measured != null) {
                proposal = size to measured
                low = middle + 1
            } else {
                upper = middle - 1
            }
        }
        return proposal
    }

    /**
     * Prefer a bounded binary proposal plus one final verification. An unsuccessful proposal
     * is not an impossibility proof: retain the exhaustive fallback for admissible islands and
     * ink-valid candidates. This may return a smaller verified fit than [largest].
     */
    fun <T : Any> nearLargest(ceilingSp: Float, measure: (Float) -> T?, verify: (Float, T) -> T?): Pair<Float, T>? {
        candidate(ceilingSp, measure)?.let { (size, measured) ->
            verify(size, measured)?.let { return size to it }
        }
        return largest(ceilingSp, measure, verify)
    }

    /** Prefer a readable 24 sp proof for a fixed minimum viewport, then the verified binary path.
     * A smaller selected proof conservatively warns about small type; it does not prove that no
     * larger island exists. nearLargest retains exhaustive fallback before rejecting support.
     */
    fun <T : Any> supporting(ceilingSp: Float, measure: (Float) -> T?, verify: (Float, T) -> T?): Pair<Float, T>? {
        if (!ceilingSp.isFinite() || ceilingSp < 8f) return null
        val preferred=floor(minOf(ceilingSp,24f).toDouble()*4).toFloat()/4f
        measure(preferred)?.let { candidate ->
            verify(preferred,candidate)?.let { return preferred to it }
        }
        return nearLargest(ceilingSp,measure,verify)
    }

    fun <T : Any> largest(ceilingSp: Float, measure: (Float) -> T?, verify: (Float, T) -> T?): Pair<Float, T>? {
        if (!ceilingSp.isFinite() || ceilingSp < 8f) return null
        val high = floor(ceilingSp.toDouble()*4).coerceAtMost((Int.MAX_VALUE-1).toDouble()).toInt()
        // Line-break membership and final ink proof are not monotone in size. No upper interval
        // may be discarded using a lower candidate's failure. Descend across every quarter-sp
        // candidate within the requested ceiling/floor and stop at the first verified result.
        for (step in high downTo 32) {
            val size = step/4f
            val candidate = measure(size) ?: continue
            verify(size,candidate)?.let { return size to it }
        }
        return null
    }
}

/** Call begin before dispatching work. Late success and failure cannot replace current state. */
class RevisionPublisher<T> {
    @Volatile var revision: Long = -1; private set
    @Volatile var visible: T? = null; private set
    @Synchronized fun begin(revision: Long, canRetain: (T) -> Boolean) {
        require(revision > this.revision) { "Revisions must increase" }
        this.revision = revision
        visible = visible?.takeIf(canRetain)
    }
    @Synchronized fun publish(revision: Long, value: T?): Boolean {
        if (revision != this.revision) return false
        visible = value
        return true
    }
}
