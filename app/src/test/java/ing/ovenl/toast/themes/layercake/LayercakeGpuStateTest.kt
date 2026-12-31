package ing.ovenl.toast.themes.layercake

import org.junit.Assert.*
import org.junit.Test

/** Pure scheduling/resource-policy tests. These make no claim about a stubbed Android GPU. */
class LayercakeGpuStateTest {
    @Test fun dropped_local_failure_from_an_old_attachment_does_not_suppress_new_attachment_recovery() {
        val lifecycle=LayercakeGpuLifecycle()
        val failures=LayercakeGpuFailureGate()
        val old=lifecycle.attach()!!
        failures.mark(old,3L)
        assertFalse(failures.allows(old,3L))
        lifecycle.detach(old)
        val replacement=lifecycle.attach()!!
        assertFalse("Queued old callback is stale",lifecycle.accepts(old))
        assertTrue("New attachment must attempt and report its own error",failures.allows(replacement,3L))
        failures.mark(replacement,3L)
        assertFalse(failures.allows(replacement,3L))
        assertTrue(failures.allows(replacement,4L))
    }

    @Test fun queued_retirement_captures_keep_egl_alive_until_every_capture_finishes() {
        val captures=LayercakeGpuCaptures()
        assertFalse(captures.pending)
        captures.begin(); captures.begin()
        assertTrue("Retiring the last window must not reset a pending capture context", captures.pending)
        captures.end()
        assertTrue("One finished capture must not release another queued capture", captures.pending)
        captures.end()
        assertFalse(captures.pending)
    }

    @Test fun capture_requests_match_recipe_revision_and_original_surface_size() {
        val frame=LayercakeGpuFrame("synthwave",1,1080,1920,4.5f,7)
        assertTrue(frame.canRetain(7,1080,1920))
        assertFalse(frame.canRetain(8,1080,1920))
        assertFalse(frame.canRetain(7,1920,1080))
        assertFalse(frame.canRetain(7,1080,1919))
    }

    @Test fun pending_frames_are_conflated_and_only_one_drain_is_scheduled() {
        val mailbox = LayercakeGpuMailbox<Int>()
        assertTrue(mailbox.offer(1))
        assertFalse(mailbox.offer(2))
        assertFalse(mailbox.offer(3))
        assertEquals(3, mailbox.take())
        assertFalse(mailbox.complete())
        assertTrue(mailbox.offer(4))
        assertEquals(4, mailbox.take())
    }

    @Test fun request_arriving_during_render_gets_one_followup_drain() {
        val mailbox = LayercakeGpuMailbox<Int>()
        mailbox.offer(1)
        assertEquals(1, mailbox.take())
        assertFalse(mailbox.offer(2))
        assertFalse(mailbox.offer(3))
        assertTrue(mailbox.complete())
        assertEquals(3, mailbox.take())
        assertFalse(mailbox.complete())
    }

    @Test fun close_cancels_pending_work_and_rejects_future_frames() {
        val mailbox = LayercakeGpuMailbox<Int>()
        mailbox.offer(1)
        mailbox.close()
        assertNull(mailbox.take())
        assertFalse(mailbox.offer(2))
        assertFalse(mailbox.complete())
    }

    @Test fun retired_surface_cannot_accept_frames_or_retire_a_new_attachment() {
        val lifecycle = LayercakeGpuLifecycle()
        val old = lifecycle.attach()!!
        assertTrue(lifecycle.accepts(old))
        assertTrue(lifecycle.detach(old))
        assertFalse(lifecycle.accepts(old))
        val fresh = lifecycle.attach()!!
        assertNotEquals(old, fresh)
        assertFalse(lifecycle.detach(old))
        assertTrue(lifecycle.accepts(fresh))
        lifecycle.close()
        assertFalse(lifecycle.accepts(fresh))
        assertNull(lifecycle.attach())
    }

    @Test fun removal_and_texture_destruction_allow_only_the_first_retirement_capture() {
        for(releaseFirst in listOf(true,false)) {
            val lifecycle=LayercakeGpuLifecycle()
            val token=lifecycle.attach()!!
            var captures=0
            fun captureBeforeRetirement() { if(lifecycle.accepts(token)) captures++ }
            captureBeforeRetirement()
            if(releaseFirst) lifecycle.close() else lifecycle.detach(token)
            captureBeforeRetirement()
            // The second callback and any duplicate callback are already fenced.
            lifecycle.close();lifecycle.detach(token)
            captureBeforeRetirement()
            assertEquals("One eligible readback with releaseFirst=$releaseFirst",1,captures)
        }
    }

    @Test fun cache_enforces_byte_budget_and_evicts_least_recently_used() {
        val cache = LayercakeGpuCache<String, String>(10) { it.length.toLong() }
        cache.put("a", "1234")
        cache.put("b", "1234")
        assertEquals("1234", cache["a"])
        cache.put("c", "1234")
        assertNull(cache["b"])
        assertEquals(8L, cache.byteCount)
        assertEquals(2, cache.size)
        cache.put("a", "123456789")
        assertNull(cache["c"])
        assertEquals(9L, cache.byteCount)
    }

    @Test fun oversized_bitmap_is_not_cached_or_allowed_to_evict_useful_entries() {
        val cache = LayercakeGpuCache<String, String>(4) { it.length.toLong() }
        cache.put("a", "1234")
        cache.put("large", "12345")
        assertNull(cache["large"])
        assertEquals("1234", cache["a"])
        assertEquals(4L, cache.byteCount)
        cache.clear()
        assertEquals(0L, cache.byteCount)
    }

    @Test fun thumbnail_resolution_is_bounded_and_preserves_orientation_and_aspect() {
        assertEquals(384 to 192, layercakeGpuThumbnailSize(2000, 1000))
        assertEquals(96 to 384, layercakeGpuThumbnailSize(500, 2000))
        assertEquals(33 to 17, layercakeGpuThumbnailSize(33, 17))
        assertEquals(1 to 384, layercakeGpuThumbnailSize(1, 8000))
        assertNull(layercakeGpuThumbnailSize(0, 40))
    }

    @Test fun distinct_thumbnail_jobs_are_bounded_and_duplicates_replace_without_growing_queue() {
        val queue = LayercakeGpuQueue<String, Int>(2)
        assertTrue(queue.put("a", 1))
        assertTrue(queue.put("b", 2))
        assertTrue(queue.put("a", 3))
        assertFalse(queue.put("c", 4))
        assertEquals("a" to 3, queue.take())
        assertTrue(queue.put("c", 4))
        assertEquals("b" to 2, queue.take())
        assertEquals("c" to 4, queue.take())
        assertNull(queue.take())
    }

    @Test fun frame_time_uses_only_external_clock_and_normalized_speed() {
        assertEquals(3f, layercakeGpuSeconds(2_000_000_000L, true, 1.5f), 0f)
        assertEquals(0f, layercakeGpuSeconds(2_000_000_000L, false, 1.5f), 0f)
        assertEquals(0f, layercakeGpuSeconds(-1, true, 1f), 0f)
        assertEquals(4f, layercakeGpuSeconds(2_000_000_000L, true, 10f), 0f)
    }

    @Test fun checked_asset_errors_are_reportable_without_swallowing_the_original_cause() {
        val io = java.io.IOException("missing shader")
        assertSame(io, layercakeGpuFailure("frame", io).cause)
        val runtime = IllegalStateException("bad context")
        assertSame(runtime, layercakeGpuFailure("frame", runtime))
    }

    @Test fun malformed_motion_becomes_a_failed_request_instead_of_escaping_to_the_ui() {
        val result = layercakeGpuRequest { layercakeGpuSeconds(1_000_000_000, true, Float.NaN) }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        assertEquals(1f, layercakeGpuRequest { layercakeGpuSeconds(1_000_000_000, true, 1f) }.getOrThrow(), 0f)
    }

    @Test fun request_recovery_does_not_swallow_virtual_machine_errors() {
        assertThrows(OutOfMemoryError::class.java) {
            layercakeGpuRequest<Unit> { throw OutOfMemoryError("test sentinel") }
        }
    }
}
