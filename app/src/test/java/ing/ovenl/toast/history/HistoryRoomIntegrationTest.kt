package ing.ovenl.toast.history

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.data.*
import ing.ovenl.toast.model.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** The real presentation model against native SQLite/Room and actual DataStore files. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class HistoryRoomIntegrationTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var context: Context
    private lateinit var db: ToastDatabase
    private lateinit var name: String
    private lateinit var repository: RoomHistoryRepository
    private val presentation = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val storage = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        name = "history-ui-${UUID.randomUUID()}.db"
        db = ToastDatabase.open(context, name); repository = RoomHistoryRepository(db)
    }
    @After fun cleanup() {
        presentation.cancel(); runBlocking { storage.coroutineContext[Job]!!.cancelAndJoin() }
        shadowOf(Looper.getMainLooper()).idle(); db.close(); context.deleteDatabase(name)
    }
    private fun await(condition: () -> Boolean) {
        val end = System.nanoTime() + 15_000_000_000L
        while (!condition() && System.nanoTime() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
        shadowOf(Looper.getMainLooper()).idle(); assertTrue("Room/presentation did not reach the asserted state", condition())
    }
    private fun saved(message: String, now: Long): HistoryEntry = runBlocking {
        (repository.show(SignSnapshot(message, ThemeSnapshot(seed = now)), repository.generation(), now) as HistoryWrite.Saved).entry
    }
    @Test fun exact_restore_delete_undo_and_clear_use_real_transactions_and_preserve_other_local_data() {
        val first = saved(" 00427\n\nAda ", 1); saved("Taxi", 2)
        val stateFile = File(temp.root, "state.json")
        val local = LocalStateStore.create(stateFile, storage)
        val drafts = DataStoreDraftRepository(local); val preferences = DataStorePreferencesRepository(local)
        val draft = Draft("live", "Café", ThemeSnapshot(seed = 99), false, 10)
        val theme = PersonalTheme("mine", "Stored theme", ThemeSnapshot(seed = 77), 1, 1)
        val themes = RoomPersonalThemeRepository(db)
        runBlocking {
            preferences.update { it.copy(draftRestoreEnabled = true, increaseScreenBrightness = false) }
            drafts.save(draft)
            themes.save(theme)
        }
        val stateBytes = stateFile.readBytes()
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("synthetic", "Clipboard stays"))
        val restored = mutableListOf<HistoryEntry>()
        val vm = HistoryViewModel(repository, restored::add, presentation, { 100L })
        await { vm.state.value.clearCount == 2 }
        vm.restore(first.id); assertEquals(listOf(first), restored)
        vm.delete(first.id); await { vm.state.value.undoToken != null }
        val staleUndo = vm.state.value.undoToken!!
        vm.undo(); await { vm.state.value.notice == HistoryNotice.DeletionUndone && vm.state.value.entries.any { it.id == first.id } }
        assertEquals(first, runBlocking { repository.observe("").first().first { it.id == first.id } })
        vm.delete(first.id); await { vm.state.value.undoToken != null && vm.state.value.clearCount == 1 }
        vm.search("Taxi"); vm.requestClear(); saved("Arrivals before confirmation", 3)
        await { vm.state.value.clearCount == 2 }
        assertEquals(1, vm.state.value.entries.size)
        vm.confirmClear(); vm.confirmClear(); await { vm.state.value.notice == HistoryNotice.Cleared }
        runBlocking {
            assertTrue(db.historyDao().all().isEmpty()); assertEquals(1L, repository.generation())
            assertEquals(UndoResult.Invalidated, repository.undo(staleUndo, 101))
            assertEquals(HistoryWrite.CancelledByClear, repository.show(first.sign, 0, 101))
            assertEquals(draft, drafts.draft.first()); assertFalse(preferences.preferences.first().increaseScreenBrightness)
            assertEquals(listOf(theme), themes.observe().first())
        }
        assertArrayEquals(stateBytes, stateFile.readBytes())
        assertEquals("Clipboard stays", clipboard.primaryClip!!.getItemAt(0).text.toString())
    }
    @Test fun actual_sqlite_clear_failure_retains_rows_generation_and_retryable_modal() {
        val first = saved("Ada", 1); val vm = HistoryViewModel(repository, {}, presentation, { 100L })
        await { vm.state.value.clearCount == 1 }
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER block_clear BEFORE DELETE ON history BEGIN SELECT RAISE(ABORT, 'synthetic_failure'); END")
        vm.requestClear(); vm.confirmClear(); await { !vm.state.value.clearInFlight && vm.state.value.error != null }
        assertTrue(vm.state.value.clearDialogVisible); assertEquals(listOf(first), vm.state.value.entries)
        runBlocking { assertEquals(0L, repository.generation()); assertEquals(1, db.historyDao().count()) }
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER block_clear")
        vm.confirmClear(); await { vm.state.value.notice == HistoryNotice.Cleared }
        runBlocking { assertEquals(1L, repository.generation()); assertEquals(0, db.historyDao().count()) }
    }
    @Test fun unrelated_corrupt_row_does_not_hide_undo_from_a_successful_delete_receipt() {
        val first = saved("Ada", 1); val other = saved("Taxi", 2)
        val vm = HistoryViewModel(repository, {}, presentation, { 100L }); await { vm.state.value.clearCount == 2 }
        db.openHelper.writableDatabase.execSQL("UPDATE history SET signJson = ? WHERE id = ?", arrayOf("{", other.id))
        vm.delete(first.id); await { vm.state.value.error == StorageError.CorruptData && vm.state.value.busyIds.isEmpty() }
        assertNotNull("The intact row's committed deletion receipt remains available without reading every row", vm.state.value.undoToken)
        vm.undo(); await { vm.state.value.notice == HistoryNotice.DeletionUndone }
        runBlocking { assertNull(db.historyDao().find(first.id)!!.deletedAt); assertEquals(1, db.historyDao().find(first.id)!!.useCount) }
        assertNull(vm.state.value.undoToken)
    }

}
