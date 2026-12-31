package ing.ovenl.toast.themes.layercake

import ing.ovenl.toast.model.MotionNormalization
import kotlin.math.roundToInt
import java.util.concurrent.atomic.AtomicInteger

/** At most one queued drain per live view; pending external-clock values replace each other. */
internal class LayercakeGpuMailbox<T> {
    private var pending: T? = null
    private var scheduled = false
    private var closed = false
    @Synchronized fun offer(value: T): Boolean {
        if (closed) return false
        pending = value
        val needsDrain = !scheduled
        scheduled = true
        return needsDrain
    }
    @Synchronized fun take(): T? = pending.also { pending = null }
    @Synchronized fun complete(): Boolean {
        val again = !closed && pending != null
        if (!again) scheduled = false
        return again
    }
    @Synchronized fun close() { closed = true; pending = null }
}

/** Old destruction/error callbacks cannot invalidate a new attachment. */
internal class LayercakeGpuLifecycle {
    private var serial = 0L
    private var current: Long? = null
    private var closed = false
    @Synchronized fun attach(): Long? = if (closed) null else (++serial).also { current = it }
    @Synchronized fun accepts(token: Long): Boolean = !closed && current == token
    @Synchronized fun detach(token: Long): Boolean {
        if (current != token) return false
        current = null
        return true
    }
    @Synchronized fun close() { closed = true; current = null }
}

/** Eviction drops a reference; it must not recycle a bitmap still mounted in a Compose Image. */
internal class LayercakeGpuCache<K, V>(private val budget: Long, private val bytes: (V) -> Long) {
    private val entries = LinkedHashMap<K, V>(16, .75f, true)
    var byteCount: Long = 0
        private set
    val size: Int @Synchronized get() = entries.size
    @Synchronized operator fun get(key: K): V? = entries[key]
    @Synchronized fun put(key: K, value: V) {
        val count = bytes(value)
        if (count < 0 || count > budget) return
        entries.remove(key)?.let { byteCount -= bytes(it) }
        entries[key] = value
        byteCount += count
        val iterator = entries.entries.iterator()
        while (byteCount > budget && iterator.hasNext()) {
            byteCount -= bytes(iterator.next().value)
            iterator.remove()
        }
    }
    @Synchronized fun clear() { entries.clear(); byteCount = 0 }
}

/** Distinct offscreen requests are bounded and FIFO; duplicate keys share an existing slot. */
internal class LayercakeGpuQueue<K, V>(private val capacity: Int) {
    private val entries = LinkedHashMap<K, V>()
    val size: Int @Synchronized get() = entries.size
    @Synchronized operator fun get(key: K): V? = entries[key]
    @Synchronized fun put(key: K, value: V): Boolean {
        if (!entries.containsKey(key) && entries.size >= capacity) return false
        entries[key] = value
        return true
    }
    @Synchronized fun remove(key: K): V? = entries.remove(key)
    @Synchronized fun take(): Pair<K, V>? {
        val first = entries.entries.firstOrNull() ?: return null
        val result = first.key to first.value
        entries.remove(first.key)
        return result
    }
}

internal fun layercakeGpuThumbnailSize(width: Int, height: Int): Pair<Int, Int>? {
    if (width <= 0 || height <= 0) return null
    val scale = minOf(1.0, 384.0 / maxOf(width, height))
    return maxOf(1, (width * scale).roundToInt()) to maxOf(1, (height * scale).roundToInt())
}

internal fun layercakeGpuSeconds(timeNanos: Long, enabled: Boolean, speed: Float): Float =
    if (!enabled) 0f else (timeNanos.coerceAtLeast(0).toDouble() / 1_000_000_000.0 * MotionNormalization.normalizeSpeed(speed)).toFloat()

/** Checked I/O failures (for example asset reads) belong in the same explicit UI recovery path. */
internal fun layercakeGpuFailure(operation: String, failure: Exception): RuntimeException =
    failure as? RuntimeException ?: IllegalStateException("Layercake $operation failed", failure)

/** Request validation must reach recovery, while VM errors remain fatal rather than fake success. */
internal inline fun <T> layercakeGpuRequest(build: () -> T): Result<T> =
    try { Result.success(build()) } catch (failure: RuntimeException) { Result.failure(failure) }

/** A dropped error from a retired attachment cannot suppress recovery for its replacement. */
internal class LayercakeGpuFailureGate {
    private var failed: Pair<Long,Long>? = null
    fun allows(attachment: Long, revision: Long): Boolean = failed != (attachment to revision)
    fun mark(attachment: Long, revision: Long) { failed = attachment to revision }
}

/** Reservations include queued work, so a retiring view cannot destroy its snapshot's context. */
internal class LayercakeGpuCaptures {
    private val count = AtomicInteger(0)
    val pending: Boolean get() = count.get() > 0
    fun begin() { count.incrementAndGet() }
    fun end() { check(count.getAndDecrement() > 0) { "Unbalanced Layercake capture" } }
}
