package ing.ovenl.toast.history

import ing.ovenl.toast.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

/** Production ViewModel schedules from independent review I1, including the exact failed-row Retry. */
@OptIn(ExperimentalCoroutinesApi::class)
class HistoryDeleteOwnershipTest {
    private class Rows: HistoryRepository {
        val backing = HistoryTestRepository(listOf(historyEntry("a", "Ada"), historyEntry("b", "Taxi")))
        val receipts = mutableMapOf<String, CompletableDeferred<Unit>>()
        val failureGates = mutableMapOf<String, CompletableDeferred<Unit>>()
        val failures = mutableMapOf<String, StorageError>()
        val deleteIds = mutableListOf<String>()
        override fun observe(query: String) = backing.observe(query)
        override suspend fun generation() = backing.generation()
        override suspend fun show(sign: ing.ovenl.toast.model.SignSnapshot, expectedGeneration: Long, now: Long) = backing.show(sign, expectedGeneration, now)
        override suspend fun delete(id: String, now: Long, undoMillis: Long): UndoToken? {
            deleteIds += id
            failureGates[id]?.await()
            failures[id]?.let { throw StorageException(it) }
            val receipt = backing.delete(id, now, undoMillis)
            receipts[id]?.await()
            return receipt
        }
        override suspend fun undo(token: UndoToken, now: Long) = backing.undo(token, now)
        override suspend fun clear() = backing.clear()
        override suspend fun purgeExpired(now: Long) = backing.purgeExpired(now)
    }
    private fun TestScope.vm(repository: Rows, timeout: (Long) -> Long = { it }) =
        HistoryViewModel(repository, {}, backgroundScope, { testScheduler.currentTime + 100 }, timeout)

    @Test fun failed_newer_request_preserves_older_successful_receipt_and_retry_targets_the_failed_row() = runTest {
        val h = Rows(); val receipt = CompletableDeferred<Unit>(); h.receipts["a"] = receipt; h.failures["b"] = StorageError.WriteFailure
        val vm = vm(h); runCurrent(); vm.delete("a"); runCurrent(); vm.delete("b"); runCurrent()
        assertEquals(StorageError.WriteFailure, vm.state.value.error)
        receipt.complete(Unit); runCurrent()
        assertEquals("a", vm.state.value.undoToken?.entryId)
        assertEquals("Successful A must not erase B's recoverable failure", StorageError.WriteFailure, vm.state.value.error)
        assertTrue(h.backing.tombstones.containsKey("a")); assertTrue(h.backing.active.value.any { it.id == "b" })
        vm.retry(); runCurrent()
        assertEquals(listOf("a", "b", "b"), h.deleteIds); assertEquals("a", vm.state.value.undoToken?.entryId)
        assertEquals(StorageError.WriteFailure, vm.state.value.error)
        h.failures.remove("b"); vm.retry(); runCurrent()
        assertEquals(listOf("a", "b", "b", "b"), h.deleteIds); assertEquals("b", vm.state.value.undoToken?.entryId)
    }
    @Test fun older_failure_remains_reportable_without_replacing_newer_token_even_after_its_optional_refresh() = runTest {
        val h = Rows(); val failure = CompletableDeferred<Unit>(); h.failureGates["a"] = failure; h.failures["a"] = StorageError.WriteFailure
        val vm = vm(h); runCurrent(); vm.delete("a"); runCurrent()
        val refresh = CompletableDeferred<Unit>(); h.backing.pointReadGate = refresh
        vm.delete("b"); runCurrent(); assertEquals("b", vm.state.value.undoToken?.entryId)
        failure.complete(Unit); runCurrent()
        assertEquals(StorageError.WriteFailure, vm.state.value.error); assertEquals("b", vm.state.value.undoToken?.entryId)
        refresh.complete(Unit); runCurrent()
        assertEquals(StorageError.WriteFailure, vm.state.value.error)
        vm.retry(); runCurrent(); assertEquals(listOf("a", "b", "a"), h.deleteIds)
        assertEquals("b", vm.state.value.undoToken?.entryId); assertEquals(StorageError.WriteFailure, vm.state.value.error)
        h.failures.remove("a"); vm.retry(); runCurrent()
        assertEquals(listOf("a", "b", "a", "a"), h.deleteIds); assertEquals("a", vm.state.value.undoToken?.entryId)
    }
    @Test fun an_older_failure_after_explicit_clear_is_ignored_in_the_new_generation() = runTest {
        val h = Rows(); val failure = CompletableDeferred<Unit>(); h.failureGates["a"] = failure; h.failures["a"] = StorageError.WriteFailure
        val vm = vm(h); runCurrent(); vm.delete("a"); runCurrent(); vm.delete("b"); runCurrent()
        vm.requestClear(); vm.confirmClear(); runCurrent(); failure.complete(Unit); runCurrent()
        assertNull(vm.state.value.error); assertNull(vm.state.value.undoToken); assertEquals(HistoryNotice.Cleared, vm.state.value.notice)
        assertEquals(1, h.backing.clearCalls); assertTrue(h.backing.active.value.isEmpty())
    }
    @Test fun a_failed_newer_request_does_not_restart_the_older_valid_token_countdown() = runTest {
        val h = Rows(); val vm = vm(h); runCurrent(); vm.delete("a"); runCurrent()
        val deadline = vm.state.value.undoToken!!.expiresAt
        advanceTimeBy(2_000); runCurrent(); h.failures["b"] = StorageError.WriteFailure; vm.delete("b"); runCurrent()
        assertEquals("a", vm.state.value.undoToken?.entryId); assertEquals(deadline, vm.state.value.undoToken?.expiresAt)
        advanceTimeBy(999); runCurrent(); assertNotNull(vm.state.value.undoToken)
        advanceTimeBy(1); runCurrent(); assertNull(vm.state.value.undoToken)
    }
    @Test fun expired_newer_receipt_does_not_consume_an_older_still_valid_token() = runTest {
        val h = Rows(); var request = 0
        val vm = vm(h) { if (++request == 1) 24_000 else 8_000 }; runCurrent(); vm.delete("a"); runCurrent()
        val oldToken = vm.state.value.undoToken!!
        val late = CompletableDeferred<Unit>(); h.receipts["b"] = late; vm.delete("b"); runCurrent()
        advanceTimeBy(8_000); runCurrent(); late.complete(Unit); runCurrent()
        assertEquals(oldToken, vm.state.value.undoToken)
    }
}
