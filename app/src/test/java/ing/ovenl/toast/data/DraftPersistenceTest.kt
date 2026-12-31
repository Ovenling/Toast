package ing.ovenl.toast.data

import ing.ovenl.toast.model.*
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class DraftPersistenceTest {
    @get:Rule val temp = TemporaryFolder()
    private fun draft(message: String = " 00427\t\n\n👩🏽‍🚀  ") = Draft("draft", message, ThemeSnapshot(seed = 427), false, 10)
    private fun TestScope.store(file: File = File(temp.root, "state.json")) = LocalStateStore.create(file, backgroundScope)
    private suspend fun LocalStateStore.withDraftRecovery() = apply {
        DataStorePreferencesRepository(this).update { it.copy(draftRestoreEnabled = true) }
    }

    @Test fun fresh_store_ignores_drafts_until_recovery_is_enabled() = runTest {
        val store = store()
        val preferences = DataStorePreferencesRepository(store)
        val drafts = DataStoreDraftRepository(store)
        assertFalse(Preferences().draftRestoreEnabled)
        assertFalse(preferences.preferences.first().draftRestoreEnabled)
        drafts.save(draft())
        assertNull(drafts.draft.first())
        preferences.update { it.copy(draftRestoreEnabled = true) }
        assertNull(drafts.draft.first())
        val committed = draft("After opt-in")
        drafts.save(committed)
        assertEquals(committed, drafts.draft.first())
    }

    @Test fun draft_and_default_theme_keep_custom_values_after_reopen() = runTest {
        val file=File(temp.root,"state.json")
        val scope=CoroutineScope(SupervisorJob()+StandardTestDispatcher(testScheduler))
        val stateStore=LocalStateStore.create(file,scope).withDraftRecovery()
        val theme=ThemeSnapshot(presetId="custom",seed=739L,textColor=0xFF123456L,
            typography=Typography(weight=537))
        val expected=draft().copy(theme=theme)
        DataStoreDraftRepository(stateStore).save(expected)
        DataStorePreferencesRepository(stateStore).update { it.copy(defaultThemeSnapshot=theme) }
        scope.coroutineContext[Job]!!.cancelAndJoin()
        val reopened=store(file)
        assertEquals(expected,DataStoreDraftRepository(reopened).draft.first())
        assertEquals(theme,DataStorePreferencesRepository(reopened).preferences.first().defaultThemeSnapshot)
    }
    @Test fun committed_draft_restores_exact_text_and_snapshot_after_reopen() = runTest {
        val file = File(temp.root, "state.json")
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val repository = DataStoreDraftRepository(LocalStateStore.create(file, scope).withDraftRecovery())
        repository.save(draft())
        assertEquals(draft(), repository.draft.first())
        scope.coroutineContext[Job]!!.cancelAndJoin()
        assertEquals(draft(), DataStoreDraftRepository(store(file)).draft.first())
    }
    @Test fun preferences_and_frozen_default_snapshot_survive_reopen() = runTest {
        val file = File(temp.root, "state.json")
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val repo = DataStorePreferencesRepository(LocalStateStore.create(file, scope))
        val theme = ThemeSnapshot(presetId = null, seed = 1234, textColor = 0xFF123456)
        val expected = Preferences(historyEnabled = false, increaseScreenBrightness = false, defaultThemeSnapshot = theme)
        repo.update { expected }
        scope.coroutineContext[Job]!!.cancelAndJoin()
        val actual = DataStorePreferencesRepository(store(file)).preferences.first()
        assertEquals(expected, actual)
        assertEquals(null, actual.defaultThemeId)
        assertEquals(theme, actual.defaultThemeSnapshot)
    }
    @Test fun disabling_restoration_atomically_clears_stored_draft_and_rejects_late_saves() = runTest {
        val store = store().withDraftRecovery()
        val drafts = DataStoreDraftRepository(store)
        val preferences = DataStorePreferencesRepository(store)
        val live = draft()
        drafts.save(live)
        assertEquals(live, drafts.draft.first())
        preferences.update { it.copy(draftRestoreEnabled = false) }
        drafts.save(live.copy(message = "late pending save"))
        assertNull(drafts.draft.first())
        assertEquals(" 00427\t\n\n👩🏽‍🚀  ", live.message)
        preferences.update { it.copy(draftRestoreEnabled = true) }
        assertNull(drafts.draft.first())
    }
    @Test fun preference_updates_do_not_lose_concurrent_draft_commits() = runTest {
        val store = store().withDraftRecovery()
        val drafts = DataStoreDraftRepository(store)
        val preferences = DataStorePreferencesRepository(store)
        coroutineScope {
            launch { drafts.save(draft()) }
            launch { preferences.update { it.copy(historyEnabled = false) } }
        }
        assertEquals(draft(), drafts.draft.first())
        assertFalse(preferences.preferences.first().historyEnabled)
    }
    @Test fun debounce_is_300ms_and_composition_is_never_committed() = runTest {
        val drafts = DataStoreDraftRepository(store().withDraftRecovery())
        val writer = DraftCommitter(drafts, backgroundScope)
        writer.edited(draft("a"))
        advanceTimeBy(299); runCurrent()
        assertNull(drafts.draft.first())
        writer.edited(draft("b"))
        advanceTimeBy(299); runCurrent()
        assertNull(drafts.draft.first())
        advanceTimeBy(1); runCurrent()
        assertEquals("b", drafts.draft.first()?.message)
        writer.edited(draft("composing"), composing = true)
        advanceTimeBy(400); runCurrent()
        writer.flush()
        assertEquals("b", drafts.draft.first()?.message)
    }
    @Test fun show_or_background_flush_commits_latest_without_waiting() = runTest {
        val drafts = DataStoreDraftRepository(store().withDraftRecovery())
        val writer = DraftCommitter(drafts, backgroundScope)
        writer.edited(draft("one"))
        writer.edited(draft("00427"))
        writer.flush()
        assertEquals("00427", drafts.draft.first()?.message)
        advanceTimeBy(400); runCurrent()
        assertEquals("00427", drafts.draft.first()?.message)
        assertNull(writer.error.value)
    }
    @Test fun corruption_preserves_bytes_and_surfaces_error_on_read_and_write() = runTest {
        val file = File(temp.root, "state.json").apply { writeText("{damaged draft}") }
        val drafts = DataStoreDraftRepository(store(file))
        try { drafts.draft.first(); fail("Must report corruption") }
        catch (error: StorageException) { assertEquals(StorageError.CorruptData, error.category) }
        try { drafts.save(draft()); fail("Must not overwrite damaged data") }
        catch (error: StorageException) { assertEquals(StorageError.CorruptData, error.category) }
        assertEquals("{damaged draft}", file.readText())
    }
    @Test fun unsupported_store_schema_is_preserved() = runTest {
        val file = File(temp.root, "state.json").apply { writeText("{\"schemaVersion\":99}") }
        val drafts = DataStoreDraftRepository(store(file))
        try { drafts.draft.first(); fail("Must report unsupported schema") }
        catch (error: StorageException) { assertEquals(StorageError.UnsupportedSchema, error.category) }
        assertEquals("{\"schemaVersion\":99}", file.readText())
    }
    @Test fun failed_file_write_is_reported_and_pending_draft_can_retry() = runTest {
        val drafts = DataStoreDraftRepository(store().withDraftRecovery())
        // Keep the opted-in state readable. Block only DataStore's atomic write, and
        // keep the directory nonempty so its cleanup cannot remove the block on retry.
        val blocked = temp.newFolder("state.json.tmp")
        val marker = File(blocked, "blocker").apply { writeText("blocker") }
        val writer = DraftCommitter(drafts, backgroundScope)
        writer.edited(draft())
        advanceTimeBy(300); runCurrent()
        assertEquals(StorageError.WriteFailure, writer.error.value)
        try { writer.flush(); fail("Flush must report failed persistence") }
        catch (error: StorageException) { assertEquals(StorageError.WriteFailure, error.category) }
        assertTrue(marker.delete())
        assertTrue(blocked.delete())
        writer.flush()
        assertEquals(draft(), drafts.draft.first())
        assertNull(writer.error.value)
    }
    @Test fun clear_removes_only_draft_and_keeps_preferences() = runTest {
        val store = store()
        val drafts = DataStoreDraftRepository(store)
        val preferences = DataStorePreferencesRepository(store)
        preferences.update { it.copy(historyEnabled = false, draftRestoreEnabled = true) }
        drafts.save(draft())
        assertEquals(draft(), drafts.draft.first())
        drafts.clear()
        assertNull(drafts.draft.first())
        assertFalse(preferences.preferences.first().historyEnabled)
        assertTrue(preferences.preferences.first().draftRestoreEnabled)
    }
}
