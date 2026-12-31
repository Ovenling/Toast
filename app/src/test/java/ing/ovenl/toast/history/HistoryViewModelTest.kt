package ing.ovenl.toast.history

import ing.ovenl.toast.data.*
import ing.ovenl.toast.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModelTest {
    private fun TestScope.vm(repository: HistoryTestRepository, restored: MutableList<HistoryEntry> = mutableListOf(), timeout: (Long) -> Long = { it }) =
        HistoryViewModel(repository, restored::add, backgroundScope, { testScheduler.currentTime + 100 }, timeout)
    @Test fun clear_requires_modal_each_time() = runTest {
        val h = HistoryTestRepository(listOf(historyEntry("1", "Ada"))); val vm = vm(h); runCurrent()
        vm.confirmClear(); runCurrent(); assertEquals(0, h.clearCalls)
        vm.requestClear(); assertTrue(vm.state.value.clearDialogVisible); assertEquals(0, h.clearCalls)
        vm.confirmClear(); runCurrent(); assertEquals(1, h.clearCalls)
        assertFalse(vm.state.value.clearDialogVisible); assertEquals(HistoryNotice.Cleared, vm.state.value.notice)
        h.active.value = listOf(historyEntry("2", "Taxi")); runCurrent()
        vm.confirmClear(); runCurrent(); assertEquals(1, h.clearCalls)
        vm.requestClear(); assertTrue(vm.state.value.clearDialogVisible); vm.confirmClear(); runCurrent()
        assertEquals(2, h.clearCalls)
    }
    @Test fun cancel_dismiss_and_back_change_nothing() = runTest {
        val original = listOf(historyEntry("1", "Ada")); val h = HistoryTestRepository(original); val vm = vm(h); runCurrent()
        repeat(3) { vm.requestClear(); assertTrue(vm.state.value.clearDialogVisible); vm.cancelClear(); runCurrent(); assertFalse(vm.state.value.clearDialogVisible) }
        assertEquals(0, h.clearCalls); assertEquals(original, h.active.value); assertEquals(0L, h.currentGeneration)
    }
    @Test fun confirmation_uses_transaction_boundary_count() = runTest {
        val h = HistoryTestRepository(listOf(historyEntry("1", "Ada"), historyEntry("2", "Taxi")))
        h.clearGate = CompletableDeferred(); val vm = vm(h); runCurrent(); vm.search("Ada")
        assertEquals(1, vm.state.value.entries.size); assertEquals(2, vm.state.value.clearCount)
        vm.requestClear(); h.active.value += historyEntry("3", "Arrivals"); runCurrent()
        assertEquals(3, vm.state.value.clearCount); vm.confirmClear(); vm.confirmClear(); runCurrent()
        assertEquals(1, h.clearCalls); assertTrue(vm.state.value.clearInFlight)
        assertEquals(1, vm.state.value.entries.size)
        h.active.value += historyEntry("4", "Ada again"); runCurrent(); assertEquals(4, vm.state.value.clearCount)
        h.clearGate!!.complete(Unit); runCurrent()
        assertEquals(0, vm.state.value.clearCount); assertTrue(h.active.value.isEmpty()); assertFalse(vm.state.value.clearInFlight)
        assertEquals(HistoryWrite.CancelledByClear, h.show(SignSnapshot("old Show", ThemeSnapshot()), 0, 20))
    }
    @Test fun clear_failure_keeps_retry_and_cancel() = runTest {
        val original = listOf(historyEntry("1", "Ada")); val h = HistoryTestRepository(original); h.clearError = StorageError.Full
        val vm = vm(h); runCurrent(); vm.requestClear(); vm.confirmClear(); runCurrent()
        assertTrue(vm.state.value.clearDialogVisible); assertFalse(vm.state.value.clearInFlight)
        assertEquals(StorageError.Full, vm.state.value.error); assertEquals(original, vm.state.value.entries)
        h.clearError = null; vm.confirmClear(); runCurrent(); assertEquals(2, h.clearCalls)
        assertEquals(HistoryNotice.Cleared, vm.state.value.notice)
        h.active.value = original; runCurrent(); h.clearError = StorageError.WriteFailure
        vm.requestClear(); vm.confirmClear(); runCurrent(); vm.cancelClear()
        assertFalse(vm.state.value.clearDialogVisible); assertEquals(original, h.active.value)
    }
    @Test fun empty_and_nonempty_search_are_local_newest_first_and_count_is_unfiltered() = runTest {
        val h = HistoryTestRepository(listOf(historyEntry("old", "Ada", 1), historyEntry("new", "TAXI", 8), historyEntry("middle", "Ada pickup", 3)))
        val vm = vm(h); runCurrent()
        assertEquals(listOf("new", "middle", "old"), vm.state.value.entries.map { it.id }); assertFalse(vm.state.value.loading)
        vm.search("aDa"); assertEquals(listOf("middle", "old"), vm.state.value.entries.map { it.id }); assertEquals(3, vm.state.value.clearCount)
        vm.search("missing"); assertTrue(vm.state.value.entries.isEmpty()); assertEquals(3, vm.state.value.clearCount)
        vm.requestClear(); assertTrue(vm.state.value.clearDialogVisible)
        vm.cancelClear(); h.active.value = emptyList(); runCurrent(); vm.requestClear(); assertFalse(vm.state.value.clearDialogVisible)
    }
    @Test fun restore_delivers_complete_frozen_snapshot_without_writes_or_recency_change() = runTest {
        val theme = ThemeSnapshot(seed = 427, layout = LayoutPreferences(paddingDp = 29), motion = MotionSpec(enabled = true))
        val entry = historyEntry("1", " 00427\n\n👩🏽‍🚀 ", 99, theme); val h = HistoryTestRepository(listOf(entry)); val restored = mutableListOf<HistoryEntry>()
        val vm = vm(h, restored); runCurrent(); vm.restore("1"); vm.restore("missing"); runCurrent()
        assertEquals(listOf(entry), restored); assertEquals(listOf(entry), h.active.value); assertEquals(0, h.showCalls)
    }
    @Test fun deletion_uses_actual_accessible_timeout_and_undo_restores_exact_record() = runTest {
        val entry = historyEntry("1", " 00427\n "); val h = HistoryTestRepository(listOf(entry)); var base = 0L
        val vm = vm(h, timeout = { base = it; 24_000 }); runCurrent(); vm.delete("1"); vm.delete("1"); runCurrent()
        assertEquals(3_000L, base); assertEquals(24_000L, h.undoMillis); assertEquals(1, h.deleteCalls)
        assertTrue(vm.state.value.entries.isEmpty()); assertNotNull(vm.state.value.undoToken); assertEquals(HistoryNotice.Deleted, vm.state.value.notice)
        vm.undo(); vm.undo(); runCurrent(); assertEquals(1, h.undoCalls)
        assertEquals(listOf(entry), vm.state.value.entries); assertNull(vm.state.value.undoToken)
    }
    @Test fun undo_expires_at_actual_timeout_and_purges_without_background_service() = runTest {
        val h = HistoryTestRepository(listOf(historyEntry("1", "Ada"))); val vm = vm(h); runCurrent(); vm.delete("1"); runCurrent()
        advanceTimeBy(2_999); runCurrent(); assertNotNull(vm.state.value.undoToken)
        advanceTimeBy(1); runCurrent(); assertNull(vm.state.value.undoToken); assertNull(vm.state.value.notice)
        vm.undo(); runCurrent(); assertEquals(0, h.undoCalls); assertTrue(h.purgeCalls >= 2)
    }
    @Test fun timely_undo_is_not_purged_while_its_transaction_waits_past_expiry() = runTest {
        val row = historyEntry("1", "Keep exact row"); val backing = HistoryTestRepository(listOf(row))
        val gate = CompletableDeferred<Unit>()
        val repository = object: HistoryRepository by backing {
            override suspend fun undo(token: UndoToken, now: Long): UndoResult {
                gate.await()
                return backing.undo(token, now)
            }
            override suspend fun purgeExpired(now: Long) {
                if (now >= 3_100) backing.tombstones.clear()
            }
        }
        val vm = HistoryViewModel(repository, {}, backgroundScope, { testScheduler.currentTime + 100 })
        runCurrent(); vm.delete("1"); runCurrent(); advanceTimeBy(2_999); vm.undo(); runCurrent()
        advanceTimeBy(2); runCurrent(); assertTrue(vm.state.value.undoInFlight)
        gate.complete(Unit); runCurrent()
        assertEquals(listOf(row), vm.state.value.entries); assertNull(vm.state.value.undoToken)
    }
    @Test fun timely_undo_keeps_click_time_when_coroutine_dispatch_is_delayed() = runTest {
        val row = historyEntry("1", "Clicked in time"); val repository = HistoryTestRepository(listOf(row))
        val base = StandardTestDispatcher(testScheduler)
        var paused = false
        val queued = mutableListOf<Runnable>()
        val dispatcher = object: CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                if (paused) queued += block else base.dispatch(context, block)
            }
        }
        val scope = CoroutineScope(backgroundScope.coroutineContext + dispatcher)
        val vm = HistoryViewModel(repository, {}, scope, { testScheduler.currentTime + 100 })
        runCurrent(); vm.delete("1"); runCurrent(); advanceTimeBy(2_999)
        paused = true; vm.undo(); advanceTimeBy(10)
        assertEquals(0, repository.undoCalls)
        paused = false
        queued.toList().forEach { base.dispatch(scope.coroutineContext, it) }; queued.clear(); runCurrent()
        assertEquals(listOf(row), vm.state.value.entries); assertNull(vm.state.value.undoToken)
    }
    @Test fun new_show_during_pending_delete_keeps_undo_harmless() = runTest {
        val row = historyEntry("1", "Ada"); val h = HistoryTestRepository(listOf(row)); h.deleteReturnGate = CompletableDeferred()
        val vm = vm(h); runCurrent(); vm.delete("1"); runCurrent(); assertEquals(1, h.deleteCalls); assertTrue(vm.state.value.entries.isEmpty())
        h.show(row.sign, 0, 200); runCurrent(); h.deleteReturnGate!!.complete(Unit); runCurrent()
        vm.undo(); runCurrent(); assertEquals(1, h.active.value.single().useCount - row.useCount)
        assertEquals(200L, h.active.value.single().lastShownAt); assertNull(vm.state.value.undoToken)
    }
    @Test fun delete_failure_retains_row_and_retry_works() = runTest {
        val row = historyEntry("1", "Ada"); val h = HistoryTestRepository(listOf(row)); h.deleteError = StorageError.WriteFailure
        val vm = vm(h); runCurrent(); vm.delete("1"); runCurrent()
        assertEquals(listOf(row), vm.state.value.entries); assertEquals(StorageError.WriteFailure, vm.state.value.error); assertNull(vm.state.value.undoToken)
        h.deleteError = null; vm.retry(); runCurrent(); assertTrue(vm.state.value.entries.isEmpty()); assertNotNull(vm.state.value.undoToken)
    }
    @Test fun stale_delete_return_after_clear_cannot_publish_undo_or_old_notice() = runTest {
        val h = HistoryTestRepository(listOf(historyEntry("1", "Ada"), historyEntry("2", "Taxi"))); h.deleteReturnGate = CompletableDeferred()
        val vm = vm(h); runCurrent(); vm.delete("1"); runCurrent(); vm.requestClear(); vm.confirmClear(); runCurrent()
        h.deleteReturnGate!!.complete(Unit); runCurrent(); vm.undo(); runCurrent()
        assertNull(vm.state.value.undoToken); assertEquals(HistoryNotice.Cleared, vm.state.value.notice); assertTrue(h.active.value.isEmpty()); assertEquals(0, h.undoCalls)
    }
    @Test fun stale_undo_return_after_clear_cannot_publish_success() = runTest {
        val h = HistoryTestRepository(listOf(historyEntry("1", "Ada"))); val vm = vm(h); runCurrent(); vm.delete("1"); runCurrent()
        h.undoReturnGate = CompletableDeferred(); vm.undo(); runCurrent(); vm.requestClear(); vm.confirmClear(); runCurrent()
        h.undoReturnGate!!.complete(Unit); runCurrent()
        assertEquals(HistoryNotice.Cleared, vm.state.value.notice); assertTrue(vm.state.value.entries.isEmpty()); assertNull(vm.state.value.undoToken)
    }
    @Test fun stale_token_after_external_clear_is_rejected_by_generation() = runTest {
        val h = HistoryTestRepository(listOf(historyEntry("1", "Ada"))); val vm = vm(h); runCurrent(); vm.delete("1"); runCurrent()
        h.clear(); runCurrent(); vm.undo(); runCurrent(); assertTrue(h.active.value.isEmpty()); assertNull(vm.state.value.undoToken)
        assertEquals(HistoryNotice.UndoUnavailable, vm.state.value.notice)
    }
    @Test fun read_failure_is_not_empty_success_and_retry_reconnects_observation() = runTest {
        val h = HistoryTestRepository(listOf(historyEntry("1", "Ada"))); h.readError = StorageError.ReadFailure
        val vm = vm(h); runCurrent(); assertEquals(StorageError.ReadFailure, vm.state.value.error); assertFalse(vm.state.value.loading)
        h.readError = null; vm.retry(); runCurrent(); assertEquals(1, vm.state.value.clearCount); assertNull(vm.state.value.error)
    }
    @Test fun clear_in_flight_excludes_cancel_delete_restore_and_duplicate_confirm() = runTest {
        val h = HistoryTestRepository(listOf(historyEntry("1", "Ada"))); h.clearGate = CompletableDeferred(); val restored = mutableListOf<HistoryEntry>()
        val vm = vm(h, restored); runCurrent(); vm.requestClear(); vm.confirmClear()
        vm.cancelClear(); vm.confirmClear(); vm.delete("1"); vm.restore("1"); vm.undo(); runCurrent()
        assertTrue(vm.state.value.clearDialogVisible); assertEquals(1, h.clearCalls); assertEquals(0, h.deleteCalls); assertTrue(restored.isEmpty())
        h.clearGate!!.complete(Unit); runCurrent()
    }
    @Test fun pending_undo_excludes_new_delete_and_preserves_the_latest_token() = runTest {
        val h = HistoryTestRepository(listOf(historyEntry("1", "Ada"), historyEntry("2", "Taxi")))
        val vm = vm(h); runCurrent(); vm.delete("1"); runCurrent()
        h.undoReturnGate = CompletableDeferred(); vm.undo(); runCurrent(); vm.delete("2"); runCurrent()
        assertEquals("Do not replace a token whose Undo is still in flight", 1, h.deleteCalls)
        h.undoReturnGate!!.complete(Unit); runCurrent(); vm.delete("2"); runCurrent()
        assertEquals("2", vm.state.value.undoToken?.entryId)
    }
    @Test fun pending_delete_excludes_old_undo_until_its_new_token_is_published() = runTest {
        val h = HistoryTestRepository(listOf(historyEntry("1", "Ada"), historyEntry("2", "Taxi")))
        val vm = vm(h); runCurrent(); vm.delete("1"); runCurrent()
        h.deleteReturnGate = CompletableDeferred(); vm.delete("2"); runCurrent(); vm.undo(); runCurrent()
        assertEquals(0, h.undoCalls)
        h.deleteReturnGate!!.complete(Unit); runCurrent(); assertEquals("2", vm.state.value.undoToken?.entryId)
        vm.undo(); runCurrent(); assertTrue(h.active.value.any { it.id == "2" })
    }
    @Test fun cancel_clear_does_not_lose_a_failed_read_retry() = runTest {
        val h = HistoryTestRepository(listOf(historyEntry("1", "Ada"))); val vm = vm(h); runCurrent()
        h.readError = StorageError.ReadFailure
        h.active.value += historyEntry("2", "Taxi"); runCurrent()
        assertEquals(StorageError.ReadFailure, vm.state.value.error)
        vm.requestClear(); vm.cancelClear()
        assertEquals(StorageError.ReadFailure, vm.state.value.error)
        h.readError = null; vm.retry(); runCurrent(); assertNull(vm.state.value.error)
    }

    @Test fun post_delete_refresh_failure_retries_the_committed_token_without_deleting_again() = runTest {
        val h = HistoryTestRepository(listOf(historyEntry("1", "Ada"))); h.deleteReturnGate = CompletableDeferred()
        val vm = vm(h); runCurrent(); vm.delete("1"); runCurrent(); assertEquals(0, vm.state.value.clearCount)
        h.readError = StorageError.ReadFailure; h.deleteReturnGate!!.complete(Unit); runCurrent()
        assertEquals(StorageError.ReadFailure, vm.state.value.error); assertEquals(1, h.deleteCalls)
        assertNotNull("A successful deletion receipt stays undoable while an unrelated list read fails", vm.state.value.undoToken)
        h.readError = null; vm.retry(); runCurrent()
        assertNotNull("A refresh failure must not discard the committed deletion's recoverable token", vm.state.value.undoToken)
        assertEquals(1, h.deleteCalls); vm.undo(); runCurrent(); assertEquals(1, h.active.value.size)
    }

    @Test fun delayed_delete_publication_uses_only_the_original_token_remaining_interval() = runTest {
        val h = HistoryTestRepository(listOf(historyEntry("1", "Ada"))); val gate = CompletableDeferred<Unit>(); h.deleteReturnGate = gate
        val vm = vm(h); runCurrent(); vm.delete("1"); runCurrent()
        advanceTimeBy(1_000); runCurrent(); gate.complete(Unit); runCurrent()
        assertEquals(3_100L, vm.state.value.undoToken?.expiresAt)
        advanceTimeBy(1_999); runCurrent(); assertNotNull(vm.state.value.undoToken)
        advanceTimeBy(1); runCurrent(); assertNull(vm.state.value.undoToken)
        assertNull(vm.state.value.notice)
    }
    @Test fun publication_after_the_repository_deadline_never_exposes_an_expired_undo() = runTest {
        val h = HistoryTestRepository(listOf(historyEntry("1", "Ada"))); val gate = CompletableDeferred<Unit>(); h.deleteReturnGate = gate
        val vm = vm(h); runCurrent(); vm.delete("1"); runCurrent()
        advanceTimeBy(3_000); runCurrent(); gate.complete(Unit); runCurrent()
        assertNull(vm.state.value.undoToken); assertNull(vm.state.value.notice)
        vm.undo(); runCurrent(); assertEquals(0, h.undoCalls)
    }
    @Test fun older_delayed_delete_return_cannot_erase_a_newer_valid_undo_token() = runTest {
        val h = HistoryTestRepository(listOf(historyEntry("1", "Ada"), historyEntry("2", "Taxi")))
        val oldReturn = CompletableDeferred<Unit>(); h.deleteReturnGate = oldReturn
        val vm = vm(h); runCurrent(); vm.delete("1"); runCurrent()
        advanceTimeBy(1_000); runCurrent(); h.deleteReturnGate = null; vm.delete("2"); runCurrent()
        assertEquals("2", vm.state.value.undoToken?.entryId)
        advanceTimeBy(2_000); runCurrent(); oldReturn.complete(Unit); runCurrent()
        assertEquals("An older expiry must not erase the newer deletion's remaining second", "2", vm.state.value.undoToken?.entryId)
        advanceTimeBy(999); runCurrent(); assertNotNull(vm.state.value.undoToken)
        advanceTimeBy(1); runCurrent(); assertNull(vm.state.value.undoToken)
    }

    @Test fun successful_delete_receipt_allows_undo_without_waiting_for_a_slow_fresh_list() = runTest {
        val h = HistoryTestRepository(listOf(historyEntry("1", "Ada"))); val vm = vm(h); runCurrent()
        val refresh = CompletableDeferred<Unit>(); h.pointReadGate = refresh; vm.delete("1"); runCurrent()
        assertNotNull(vm.state.value.undoToken); vm.undo(); runCurrent()
        assertEquals("Undo relies on the committed receipt, not completion of a whole-list refresh", 1, h.undoCalls)
        assertEquals(HistoryNotice.DeletionUndone, vm.state.value.notice)
        refresh.complete(Unit); runCurrent(); assertEquals(HistoryNotice.DeletionUndone, vm.state.value.notice)
    }

}
