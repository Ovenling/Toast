package ing.ovenl.toast.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import ing.ovenl.toast.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DraftRecoveryTest {
    private lateinit var file: File
    private val scopes = mutableListOf<CoroutineScope>()
    @Before fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        file = File(context.filesDir, "recovery-${UUID.randomUUID()}.json")
    }
    private fun store(): Pair<LocalStateStore, CoroutineScope> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also(scopes::add)
        return LocalStateStore.create(file, scope) to scope
    }
    @After fun cleanup() = runBlocking<Unit> {
        scopes.forEach { it.coroutineContext[Job]!!.cancelAndJoin() }
        file.delete()
    }
    private fun draft() = Draft("draft", " 00427\n\n👩🏽‍🚀 \t", ThemeSnapshot(seed = 427), true, 1)
    @Test fun reopen_returns_last_successful_commit_without_a_display_session() = runBlocking<Unit> {
        val (store, scope) = store()
        DataStorePreferencesRepository(store).update { it.copy(draftRestoreEnabled = true) }
        DataStoreDraftRepository(store).save(draft())
        scope.coroutineContext[Job]!!.cancelAndJoin()
        val restored = DataStoreDraftRepository(store().first).draft.first()
        assertEquals(draft(), restored)
    }
    @Test fun disabling_restoration_clears_persisted_data_without_mutating_editor_value() = runBlocking<Unit> {
        val store = store().first
        val live = draft()
        val drafts = DataStoreDraftRepository(store)
        val preferences = DataStorePreferencesRepository(store)
        assertFalse(preferences.preferences.first().draftRestoreEnabled)
        preferences.update { it.copy(draftRestoreEnabled = true) }
        drafts.save(live)
        assertEquals(live, drafts.draft.first())
        preferences.update { it.copy(draftRestoreEnabled = false) }
        drafts.save(live.copy(message = "late pending edit"))
        assertNull(drafts.draft.first())
        assertEquals(draft(), live)
    }
    @Test fun corrupted_draft_is_preserved_and_reported() = runBlocking<Unit> {
        file.writeText("damaged draft")
        try { DataStoreDraftRepository(store().first).draft.first(); fail("Must report corruption") }
        catch (error: StorageException) { assertEquals(StorageError.CorruptData, error.category) }
        assertEquals("damaged draft", file.readText())
    }
}
