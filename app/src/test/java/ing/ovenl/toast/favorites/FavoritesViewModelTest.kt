package ing.ovenl.toast.favorites

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import ing.ovenl.toast.data.*
import ing.ovenl.toast.editor.EditorState
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.*
import ing.ovenl.toast.text.TextBoundaries
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FavoritesViewModelTest {
    private val boundaries = TextBoundaries { value -> value.indices.map { it + 1 }.toIntArray() }
    private fun TestScope.vm(repo: FavoritesTestRepository, restored: MutableList<FavoriteEntry> = mutableListOf()) =
        FavoritesViewModel(repo, restored::add, boundaries, backgroundScope) { testScheduler.currentTime + 100 }
    private fun editor(sign: SignSnapshot) = EditorState(Draft("draft", sign.message, sign.theme, false, 0),
        InputPolicy().validate(sign.message, false, boundaries), hydrated = true)

    @Test fun editor_save_freezes_complete_snapshot_without_show_or_history() = runTest {
        val repo = FavoritesTestRepository(); val vm = vm(repo); runCurrent()
        val original = SignSnapshot(" 00427\n\nMeet here ", ThemeSnapshot(seed = 934, motion = MotionSpec(enabled = true), typography = Typography(weight = 300)))
        val state = editor(original).copy(value = TextFieldValue(original.message, TextRange(3, 5)))
        vm.saveEditor(state); runCurrent()
        assertEquals(original, repo.rows.value.single().sign)
        assertEquals(100L, repo.rows.value.single().createdAt)
        assertTrue(original in vm.state.value.savedSigns)
        assertEquals(TextRange(3, 5), state.value.selection)
        assertFalse(state.draft.saveToHistory)
    }
    @Test fun repeated_or_inflight_save_is_idempotent_while_edited_message_theme_and_seed_are_distinct() = runTest {
        val repo = FavoritesTestRepository(); val vm = vm(repo); runCurrent()
        val sign = SignSnapshot("Meet here", ThemeSnapshot(seed = 3))
        repo.addGate = CompletableDeferred(); vm.save(sign); vm.save(sign); runCurrent()
        assertEquals(setOf(sign), vm.state.value.savingSigns); assertEquals(1, repo.addCalls)
        repo.addGate!!.complete(Unit); runCurrent(); vm.save(sign); runCurrent(); assertEquals(1, repo.addCalls)
        vm.save(sign.copy(message = "Meet there")); vm.save(sign.copy(theme = sign.theme.copy(seed = 4))); runCurrent()
        assertEquals(3, repo.rows.value.size)
    }
    @Test fun invalid_blank_unhydrated_and_composing_editor_candidates_are_not_saved() = runTest {
        val repo = FavoritesTestRepository(); val vm = vm(repo); runCurrent()
        val sign = SignSnapshot("Meet here", ThemeSnapshot())
        vm.saveEditor(editor(sign).copy(hydrated = false))
        vm.saveEditor(editor(sign).copy(showInFlight = true))
        vm.saveEditor(editor(sign).copy(readRecoveryError = StorageError.ReadFailure))
        vm.saveEditor(editor(sign).copy(value = TextFieldValue("Café", TextRange(5), TextRange(3, 5)), inputDecision = InputDecision.Composing))
        vm.saveEditor(editor(sign.copy(message = " \n\t ")))
        vm.saveEditor(editor(sign.copy(message = "bad\u0001")))
        runCurrent(); assertTrue(repo.rows.value.isEmpty()); assertEquals(0, repo.addCalls)
    }
    @Test fun failed_save_keeps_original_retry_without_false_saved_state() = runTest {
        val repo = FavoritesTestRepository(); val vm = vm(repo); runCurrent()
        val sign = SignSnapshot("Meet here", ThemeSnapshot(seed = 22))
        repo.addError = StorageError.Full; vm.save(sign); runCurrent()
        assertEquals(StorageError.Full, vm.state.value.saveError); assertTrue(vm.state.value.savedSigns.isEmpty())
        assertTrue(vm.state.value.savingSigns.isEmpty()); assertTrue(repo.rows.value.isEmpty())
        repo.addError = null; vm.retrySave(); runCurrent()
        assertNull(vm.state.value.saveError); assertEquals(sign, repo.rows.value.single().sign)
    }
    @Test fun retry_saves_the_failed_snapshot_after_the_editor_changes_and_saves_another_sign() = runTest {
        val repo = FavoritesTestRepository(); val vm = vm(repo); runCurrent()
        val original = SignSnapshot("Original message", ThemeSnapshot(seed = 123))
        val edited = original.copy(message = "New message", theme = original.theme.copy(seed = 987))
        repo.addError = StorageError.Full; vm.saveEditor(editor(original)); runCurrent()
        repo.addError = null; vm.saveEditor(editor(edited)); runCurrent()
        assertEquals(StorageError.Full, vm.state.value.saveError)
        assertEquals(listOf(edited), repo.rows.value.map { it.sign })
        vm.retrySave(); runCurrent()
        assertEquals(setOf(original, edited), repo.rows.value.map { it.sign }.toSet())
        assertNull(vm.state.value.saveError)
    }
    @Test fun older_success_does_not_clear_a_newer_failed_save_or_its_retry_snapshot() = runTest {
        val repo = FavoritesTestRepository(); val vm = vm(repo); runCurrent()
        val first = SignSnapshot("First", ThemeSnapshot(seed = 1))
        val second = SignSnapshot("Second", ThemeSnapshot(seed = 2))
        val gate = CompletableDeferred<Unit>(); repo.addGate = gate
        vm.save(first); runCurrent()
        repo.addGate = null; repo.addError = StorageError.Full; vm.save(second); runCurrent()
        repo.addError = null; gate.complete(Unit); runCurrent()
        assertEquals(setOf(first), vm.state.value.savedSigns)
        assertEquals(StorageError.Full, vm.state.value.saveError)
        vm.retrySave(); runCurrent()
        assertEquals(setOf(first, second), vm.state.value.savedSigns)
        assertNull(vm.state.value.saveError)
    }
    @Test fun a_durable_observation_of_failed_save_clears_error_without_duplicate_retry() = runTest {
        val repo = FavoritesTestRepository(); val vm = vm(repo); runCurrent()
        val sign = SignSnapshot("Saved elsewhere", ThemeSnapshot(seed = 523))
        repo.addError = StorageError.Full; vm.save(sign); runCurrent()
        assertEquals(StorageError.Full, vm.state.value.saveError)
        repo.rows.value = listOf(FavoriteEntry("external", "external", sign, 123)); runCurrent()
        vm.retrySave(); runCurrent()
        assertNull(vm.state.value.saveError)
        assertEquals(1, repo.addCalls); assertEquals(sign, repo.rows.value.single().sign)
    }
    @Test fun durable_observation_before_an_inflight_save_failure_does_not_publish_a_false_failure() = runTest {
        val repo = FavoritesTestRepository(); val vm = vm(repo); runCurrent()
        val sign = SignSnapshot("Already durably saved", ThemeSnapshot(seed = 555))
        val gate = CompletableDeferred<Unit>(); repo.addGate = gate
        vm.save(sign); runCurrent()
        repo.rows.value = listOf(FavoriteEntry("external", "external", sign, 123)); runCurrent()
        repo.addError = StorageError.Full; gate.complete(Unit); runCurrent()
        assertEquals(setOf(sign), vm.state.value.savedSigns)
        assertNull(vm.state.value.saveError)
        vm.retrySave(); runCurrent(); assertEquals(1, repo.addCalls)
    }
    @Test fun favorites_preserve_valid_unknown_renderer_snapshots_without_requiring_show_admission() = runTest {
        val repo = FavoritesTestRepository(); val vm = vm(repo); runCurrent()
        val sign = SignSnapshot("Keep this saved sign", ThemeSnapshot(rendererId = "future-renderer", seed = 271))
        vm.saveEditor(editor(sign)); runCurrent()
        assertEquals(sign, repo.rows.value.single().sign)
    }
    @Test fun saved_favorites_do_not_expire_when_time_advances() = runTest {
        val row = favorite("1", "Always here", 1); val repo = FavoritesTestRepository(listOf(row)); val vm = vm(repo); runCurrent()
        advanceTimeBy(90L * 24 * 60 * 60 * 1000); runCurrent()
        assertEquals(listOf(row), vm.state.value.entries); assertEquals(0, repo.deleteCalls)
    }
    @Test fun read_failure_is_explicit_and_retry_restores_complete_uncapped_membership() = runTest {
        val rows = (0 until 650).map { favorite("$it", "Message $it", it.toLong()) }
        val repo = FavoritesTestRepository(rows); repo.readError = StorageError.ReadFailure
        val vm = vm(repo); runCurrent()
        assertFalse(vm.state.value.loading); assertEquals(StorageError.ReadFailure, vm.state.value.readError)
        repo.readError = null; vm.retryRead(); runCurrent()
        assertNull(vm.state.value.readError); assertEquals(650, vm.state.value.savedSigns.size)
        assertEquals(650, vm.state.value.entries.size)
        vm.search("mESSAGE 64"); assertEquals(11, vm.state.value.entries.size)
        assertEquals(650, vm.state.value.savedSigns.size)
        assertEquals("649", vm.state.value.entries.first().id)
    }
    @Test fun restore_returns_exact_snapshot_without_touching_recency_or_other_stores() = runTest {
        val row = favorite("1", " 00427\n\nHere ", 99).copy(sign = SignSnapshot(" 00427\n\nHere ", ThemeSnapshot(seed = 427)))
        val repo = FavoritesTestRepository(listOf(row)); val restored = mutableListOf<FavoriteEntry>(); val vm = vm(repo, restored); runCurrent()
        vm.restore("1"); vm.restore("missing"); runCurrent()
        assertEquals(listOf(row), restored); assertEquals(listOf(row), repo.rows.value)
        assertEquals(0, repo.addCalls); assertEquals(0, repo.deleteCalls)
    }
    @Test fun remove_tap_immediately_removes_without_confirmation() = runTest {
        val row = favorite("1", "Remove me", 1)
        val repo = FavoritesTestRepository(listOf(row)); val vm = vm(repo); runCurrent()
        vm.requestDelete(row.id); runCurrent()
        assertTrue("A remove tap must remove the row without a confirmation step", vm.state.value.entries.isEmpty())
        assertFalse(row.sign in vm.state.value.savedSigns)
    }
    @Test fun immediate_removal_has_short_undo_and_does_not_block_another_restore() = runTest {
        val one = favorite("1", "Remove me", 1); val two = favorite("2", "Restore me", 2)
        val repo = FavoritesTestRepository(listOf(one, two)); val restored = mutableListOf<FavoriteEntry>()
        val vm = vm(repo, restored); runCurrent()
        vm.requestDelete("1"); vm.requestDelete("1"); runCurrent()
        assertEquals(listOf(two), vm.state.value.entries); assertEquals(1, repo.deleteCalls)
        assertEquals("1", vm.state.value.undoToken?.entryId)
        vm.restore("2"); assertEquals(listOf(two), restored)
        vm.undo(); runCurrent()
        assertEquals(setOf(one, two), vm.state.value.entries.toSet()); assertNull(vm.state.value.undoToken)
    }
    @Test fun failed_remove_preserves_favorite_and_retry_owns_the_original_row() = runTest {
        val one = favorite("1", "Keep me", 1); val two = favorite("2", "Other", 2)
        val repo = FavoritesTestRepository(listOf(one, two)); val vm = vm(repo); runCurrent()
        repo.deleteError = StorageError.WriteFailure; vm.requestDelete("1"); runCurrent()
        assertEquals(StorageError.WriteFailure, vm.state.value.deleteError)
        assertTrue(one in vm.state.value.entries); assertNull(vm.state.value.undoToken)
        repo.deleteError = null; vm.requestDelete("2"); runCurrent()
        vm.retryDelete(); runCurrent()
        assertTrue(vm.state.value.entries.isEmpty()); assertNull(vm.state.value.deleteError)
        assertEquals("1", vm.state.value.undoToken?.entryId)
    }
    @Test fun history_toggle_is_silent_and_can_refavorite_the_exact_snapshot() = runTest {
        val one = favorite("1", "Same text", 1)
        val slightlyDifferent = one.sign.copy(theme = one.sign.theme.copy(motion = MotionSpec(intensity = .501f)))
        val repo = FavoritesTestRepository(listOf(one)); val vm = vm(repo); runCurrent()
        vm.toggle(one.sign); vm.toggle(one.sign); runCurrent()
        assertFalse(one.sign in vm.state.value.savedSigns); assertNull(vm.state.value.undoToken); assertNull(vm.state.value.notice)
        vm.toggle(slightlyDifferent); runCurrent(); assertTrue(slightlyDifferent in vm.state.value.savedSigns)
        vm.toggle(one.sign); runCurrent()
        assertEquals(setOf(one.sign, slightlyDifferent), vm.state.value.savedSigns)
        assertNull(vm.state.value.undoToken)
        vm.undo(); runCurrent(); assertEquals(2, repo.rows.value.size)
    }
    @Test fun default_remove_undo_disappears_at_three_seconds_without_expired_notice() = runTest {
        val row = favorite("1", "Remove me", 1); val repo = FavoritesTestRepository(listOf(row)); val vm = vm(repo); runCurrent()
        vm.requestDelete(row.id); runCurrent()
        assertTrue(vm.state.value.entries.isEmpty())
        advanceTimeBy(2_999); runCurrent(); assertNotNull(vm.state.value.undoToken)
        advanceTimeBy(1); runCurrent()
        assertNull(vm.state.value.undoToken); assertNull(vm.state.value.notice)
        assertTrue(repo.deleted.isEmpty()); assertTrue(vm.state.value.entries.isEmpty())
    }
    @Test fun editor_repeat_tap_removes_only_the_frozen_saved_snapshot() = runTest {
        val repo = FavoritesTestRepository(); val vm = vm(repo); runCurrent()
        val original = SignSnapshot("Original", ThemeSnapshot(seed = 42))
        val other = original.copy(theme = original.theme.copy(seed = 43))
        vm.saveEditor(editor(original)); vm.save(other); runCurrent()
        val gate = CompletableDeferred<Unit>(); repo.deleteGates[repo.rows.value.single { it.sign == original }.id] = gate
        vm.saveEditor(editor(original)); vm.saveEditor(editor(original)); runCurrent()
        assertEquals(1, repo.deleteCalls)
        val edited = original.copy(message = "Edited during remove")
        vm.saveEditor(editor(edited)); runCurrent()
        gate.complete(Unit); runCurrent()
        assertEquals(setOf(other, edited), vm.state.value.savedSigns)
        assertEquals(setOf(other, edited), repo.rows.value.map { it.sign }.toSet())
        assertNull(vm.state.value.undoToken); assertNull(vm.state.value.notice)
    }
    @Test fun failed_silent_toggle_retry_remains_silent_and_owns_original_snapshot() = runTest {
        val row = favorite("1", "Remove me", 1); val repo = FavoritesTestRepository(listOf(row)); val vm = vm(repo); runCurrent()
        repo.deleteError = StorageError.WriteFailure; vm.toggle(row.sign); runCurrent()
        assertEquals(StorageError.WriteFailure, vm.state.value.deleteError); assertEquals(listOf(row), vm.state.value.entries)
        repo.deleteError = null; vm.retryDelete(); runCurrent()
        assertTrue(vm.state.value.entries.isEmpty()); assertNull(vm.state.value.undoToken); assertNull(vm.state.value.notice)
    }

    @Test fun newest_successful_remove_owns_undo_even_when_receipts_complete_out_of_order() = runTest {
        val repo = FavoritesTestRepository(listOf(favorite("1", "First", 1), favorite("2", "Second", 2)))
        val vm = vm(repo); runCurrent()
        val first = CompletableDeferred<Unit>(); repo.deleteGates["1"] = first
        vm.requestDelete("1"); runCurrent(); vm.requestDelete("2"); runCurrent()
        assertEquals("2", vm.state.value.undoToken?.entryId)
        first.complete(Unit); runCurrent(); assertEquals("2", vm.state.value.undoToken?.entryId)
        vm.undo(); runCurrent(); assertEquals(listOf("2"), repo.rows.value.map { it.id })
    }
    @Test fun failed_newer_remove_does_not_steal_an_older_successful_undo() = runTest {
        val repo = FavoritesTestRepository(listOf(favorite("1", "First", 1), favorite("2", "Second", 2)))
        val vm = vm(repo); runCurrent(); val first = CompletableDeferred<Unit>(); repo.deleteGates["1"] = first
        vm.requestDelete("1"); runCurrent(); repo.deleteError = StorageError.WriteFailure
        vm.requestDelete("2"); runCurrent(); repo.deleteError = null; first.complete(Unit); runCurrent()
        assertEquals("1", vm.state.value.undoToken?.entryId); assertEquals(StorageError.WriteFailure, vm.state.value.deleteError)
    }
    @Test fun expired_newer_receipt_does_not_consume_an_older_accessible_undo() = runTest {
        val repo = FavoritesTestRepository(listOf(favorite("1", "First", 1), favorite("2", "Second", 2)))
        var request = 0
        val vm = FavoritesViewModel(repo, {}, boundaries, backgroundScope,
            undoTimeoutMillis = { if (++request == 1) 24_000 else it }) { testScheduler.currentTime + 100 }
        runCurrent(); vm.requestDelete("1"); runCurrent(); val token = vm.state.value.undoToken
        val gate = CompletableDeferred<Unit>(); repo.deleteGates["2"] = gate
        vm.requestDelete("2"); runCurrent(); advanceTimeBy(3_000); runCurrent(); gate.complete(Unit); runCurrent()
        assertEquals(token, vm.state.value.undoToken)
        vm.undo(); runCurrent(); assertEquals(listOf("1"), repo.rows.value.map { it.id })
    }
    @Test fun undo_error_keeps_the_receipt_retryable_until_expiry() = runTest {
        val row = favorite("1", "Undo me", 1); val repo = FavoritesTestRepository(listOf(row)); val vm = vm(repo); runCurrent()
        vm.requestDelete("1"); runCurrent(); repo.undoError = StorageError.WriteFailure
        vm.undo(); runCurrent(); assertNotNull(vm.state.value.undoToken); assertFalse(vm.state.value.undoInFlight)
        assertEquals(StorageError.WriteFailure, vm.state.value.undoError)
        repo.undoError = null; vm.undo(); runCurrent()
        assertEquals(listOf(row), vm.state.value.entries); assertNull(vm.state.value.undoError)
    }
    @Test fun undo_uses_accessibility_timeout_and_expiry_purges_only_removed_rows() = runTest {
        val removed = favorite("1", "Remove me", 1); val saved = favorite("2", "Keep me", 2)
        val repo = FavoritesTestRepository(listOf(removed, saved))
        val vm = FavoritesViewModel(repo, {}, boundaries, backgroundScope,
            undoTimeoutMillis = { assertEquals(3_000L, it); 24_000 }) { testScheduler.currentTime + 100 }
        runCurrent(); vm.requestDelete("1"); runCurrent()
        advanceTimeBy(8_001); runCurrent(); assertNotNull(vm.state.value.undoToken)
        advanceTimeBy(16_000); runCurrent(); assertNull(vm.state.value.undoToken)
        assertEquals(listOf(saved), vm.state.value.entries); assertTrue(repo.deleted.isEmpty())
        vm.undo(); runCurrent(); assertEquals(listOf(saved), repo.rows.value)
    }
    @Test fun undo_started_before_expiry_is_not_erased_by_the_timer_while_it_commits() = runTest {
        val row = favorite("1", "Restore me", 1); val repo = FavoritesTestRepository(listOf(row)); val vm = vm(repo); runCurrent()
        vm.requestDelete("1"); runCurrent(); advanceTimeBy(2_999)
        repo.undoGate = CompletableDeferred(); vm.undo(); runCurrent(); advanceTimeBy(2); runCurrent()
        assertTrue(vm.state.value.undoInFlight); repo.undoGate!!.complete(Unit); runCurrent()
        assertEquals(listOf(row), vm.state.value.entries); assertNull(vm.state.value.undoToken)
    }
    @Test fun durable_external_removal_after_failure_clears_the_obsolete_error_without_inventing_undo() = runTest {
        val row = favorite("1", "Removed elsewhere", 1); val repo = FavoritesTestRepository(listOf(row)); val vm = vm(repo); runCurrent()
        repo.deleteError = StorageError.WriteFailure; vm.requestDelete("1"); runCurrent()
        assertEquals(StorageError.WriteFailure, vm.state.value.deleteError)
        repo.rows.value = emptyList(); runCurrent()
        assertNull(vm.state.value.deleteError); assertNull(vm.state.value.undoToken)
        repo.deleteError = null; vm.retryDelete(); runCurrent(); assertEquals(1, repo.deleteCalls)
    }
    @Test fun durable_external_removal_before_failed_receipt_does_not_publish_an_obsolete_error() = runTest {
        val row = favorite("1", "Removed elsewhere", 1); val repo = FavoritesTestRepository(listOf(row)); val vm = vm(repo); runCurrent()
        val gate = CompletableDeferred<Unit>(); repo.deleteGates["1"] = gate
        vm.requestDelete("1"); runCurrent(); repo.rows.value = emptyList(); runCurrent()
        repo.deleteError = StorageError.WriteFailure; gate.complete(Unit); runCurrent()
        assertNull(vm.state.value.deleteError); assertNull(vm.state.value.undoToken)
        repo.deleteError = null; vm.retryDelete(); runCurrent(); assertEquals(1, repo.deleteCalls)
    }
    @Test fun durable_resave_from_another_owner_clears_obsolete_undo() = runTest {
        val row = favorite("1", "Restore elsewhere", 1); val repo = FavoritesTestRepository(listOf(row)); val vm = vm(repo); runCurrent()
        vm.requestDelete("1"); runCurrent(); repo.add(row.sign, 101); runCurrent()
        assertEquals(listOf(row), vm.state.value.entries); assertNull(vm.state.value.undoToken)
    }

}

internal fun favorite(id: String, message: String, createdAt: Long) = FavoriteEntry(id, id, SignSnapshot(message, ThemeSnapshot()), createdAt)

internal class FavoritesTestRepository(initial: List<FavoriteEntry> = emptyList()) : FavoritesRepository {
    val rows = MutableStateFlow(initial)
    var addCalls = 0
    var deleteCalls = 0
    var readError: StorageError? = null
    var addError: StorageError? = null
    var deleteError: StorageError? = null
    var addGate: CompletableDeferred<Unit>? = null
    var undoGate: CompletableDeferred<Unit>? = null
    var undoError: StorageError? = null
    val deleteGates = mutableMapOf<String, CompletableDeferred<Unit>>()
    val deleted = mutableMapOf<String, Pair<FavoriteEntry, FavoriteUndoToken>>()
    private val versions = mutableMapOf<String, Long>()
    override fun observe(query: String): Flow<List<FavoriteEntry>> = flow {
        rows.collect { value ->
            readError?.let { throw StorageException(it) }
            emit(value.filter { it.sign.message.contains(query, ignoreCase = true) })
        }
    }
    override suspend fun add(sign: SignSnapshot, now: Long): FavoriteEntry {
        addCalls++; addGate?.await(); addError?.let { throw StorageException(it) }
        rows.value.firstOrNull { it.sign == sign }?.let { return it }
        val pending = deleted.values.firstOrNull { it.first.sign == sign }
        val row = pending?.first ?: FavoriteEntry("new-$addCalls", "key-$addCalls", sign, now)
        deleted.remove(row.id)
        rows.value = rows.value + row
        return row
    }
    override suspend fun delete(id: String, now: Long, undoMillis: Long): FavoriteUndoToken? {
        deleteCalls++; deleteGates[id]?.await(); deleteError?.let { throw StorageException(it) }
        val row = rows.value.firstOrNull { it.id == id } ?: return null
        val version = (versions[id] ?: 0) + 1; versions[id] = version
        val token = FavoriteUndoToken(id, now + undoMillis, version)
        deleted[id] = row to token
        rows.value = rows.value.filterNot { it.id == id }
        return token
    }
    override suspend fun undo(token: FavoriteUndoToken, now: Long): UndoResult {
        undoGate?.await(); undoError?.let { throw StorageException(it) }
        if (versions[token.entryId] != token.deletionVersion) return UndoResult.Invalidated
        if (rows.value.any { it.id == token.entryId }) return UndoResult.AlreadyActive
        if (now >= token.expiresAt) return UndoResult.Expired
        val pending = deleted[token.entryId] ?: return UndoResult.Invalidated
        if (pending.second != token) return UndoResult.Invalidated
        deleted.remove(token.entryId); rows.value = rows.value + pending.first
        return UndoResult.Restored
    }
    override suspend fun purgeExpired(now: Long) { deleted.entries.removeAll { it.value.second.expiresAt <= now } }
}
