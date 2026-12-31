package ing.ovenl.toast.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.model.ThemeSnapshot
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.util.UUID

/** Must still run on API 30 and a current real Android runtime. Host evidence is separate. */
@RunWith(AndroidJUnit4::class)
class HistoryRepositoryTest {
    private lateinit var context: Context
    private lateinit var name: String
    private lateinit var db: ToastDatabase
    private lateinit var history: RoomHistoryRepository
    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        name = "instrumented-${UUID.randomUUID()}.db"
        db = ToastDatabase.open(context, name)
        history = RoomHistoryRepository(db)
    }
    @After fun cleanup() { db.close(); context.deleteDatabase(name) }
    private fun sign(text: String) = SignSnapshot(text, ThemeSnapshot(seed = 427))

    @Test fun dedup_and_reopen_keep_exact_snapshot() = runBlocking<Unit> {
        val exact = sign(" 00427\t\n\n👩🏽‍🚀 ")
        val first = history.show(exact, 0, 1) as HistoryWrite.Saved
        val second = history.show(exact, 0, 2) as HistoryWrite.Saved
        assertEquals(first.entry.id, second.entry.id)
        db.close()
        db = ToastDatabase.open(context, name)
        history = RoomHistoryRepository(db)
        val restored = history.observe("").first().single()
        assertEquals(exact, restored.sign)
        assertEquals(1, restored.createdAt)
        assertEquals(2, restored.useCount)
    }
    @Test fun tombstone_reserves_capacity_and_accessible_timeout() = runBlocking<Unit> {
        repeat(500) { assertTrue(history.show(sign("$it"), 0, it.toLong()) is HistoryWrite.Saved) }
        val first = history.observe("").first().last()
        val token = history.delete(first.id, 1000, 30_000)!!
        assertTrue(history.show(sign("new"), 0, 1001) is HistoryWrite.Saved)
        assertEquals(499, history.observe("").first().size)
        assertEquals(UndoResult.Restored, history.undo(token, 30_999))
        assertEquals(500, history.observe("").first().size)
    }
    @Test fun reshow_old_undo_and_clear_across_instances() = runBlocking<Unit> {
        val otherDb = ToastDatabase.open(context, name)
        try {
            val other = RoomHistoryRepository(otherDb)
            val first = history.show(sign("00427"), 0, 1) as HistoryWrite.Saved
            val token = history.delete(first.entry.id, 2, 8000)!!
            assertTrue(other.show(first.entry.sign, 0, 3) is HistoryWrite.Saved)
            assertEquals(UndoResult.AlreadyActive, history.undo(token, 4))
            val second = history.delete(first.entry.id, 5, 8000)!!
            assertEquals(UndoResult.Invalidated, other.undo(token, 6))
            assertEquals(ClearResult.Cleared(1), other.clear())
            assertEquals(UndoResult.Invalidated, history.undo(second, 7))
            assertEquals(HistoryWrite.CancelledByClear, history.show(first.entry.sign, 0, 8))
            assertTrue(history.observe("").first().isEmpty())
        } finally { otherDb.close() }
    }
    @Test fun failing_insert_rolls_back_retention() = runBlocking<Unit> {
        repeat(500) { history.show(sign("$it"), 0, it.toLong()) }
        val before = history.observe("").first()
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER fail_insert BEFORE INSERT ON history BEGIN SELECT RAISE(ABORT, 'injected failure'); END")
        assertEquals(HistoryWrite.Failed(StorageError.WriteFailure), history.show(sign("new"), 0, 600))
        assertEquals(before, history.observe("").first())
    }
}
