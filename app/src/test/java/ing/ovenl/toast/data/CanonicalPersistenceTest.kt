package ing.ovenl.toast.data

import androidx.room.withTransaction
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.CanonicalSign
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.util.UUID

/** Executes production Room repositories against Robolectric's native SQLite, not a fake store. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class CanonicalPersistenceTest {
    private lateinit var context: Context
    private lateinit var name: String
    private lateinit var db: ToastDatabase
    private lateinit var repository: RoomHistoryRepository
    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        name = "history-${UUID.randomUUID()}.db"
        db = ToastDatabase.open(context, name)
        repository = RoomHistoryRepository(db)
    }
    @After fun cleanup() { db.close(); context.deleteDatabase(name) }
    private fun sign(message: String = " 00427\t\n\n👩🏽‍🚀 ") = SignSnapshot(message, ThemeSnapshot(seed = 42))
    private suspend fun saved(message: String = "first", now: Long = 1): HistoryEntry {
        val result = repository.show(sign(message), repository.generation(), now)
        assertTrue("Expected durable save; was $result", result is HistoryWrite.Saved)
        return (result as HistoryWrite.Saved).entry
    }
    private suspend fun assertCap(expected: Int = 500) {
        val rows = db.historyDao().all()
        assertEquals(expected, rows.size)
        assertTrue(rows.size <= 500)
    }
    @Test fun custom_snapshot_retains_exact_history_favorites_and_personal_theme_records() = runBlocking<Unit> {
        val theme=ThemeSnapshot(presetId="my-theme",seed=739L,textColor=0xFF123456L,
            typography=Typography(weight=537),motion=MotionSpec(enabled=true,speed=1.37f))
        val sign=SignSnapshot(" 00427\n\nAda ",theme)
        val wire=StorageCodec.encode(sign)
        val canonical=CanonicalSign.encode(sign)
        val history=HistoryRecord("old-history",CanonicalSign.key(sign),canonical,wire,11L,12L,3)
        val favorite=FavoriteRecord("old-favorite","key",wire,wire,13L)
        val personal=PersonalThemeRecord("old-theme","Saved look",StorageCodec.encode(theme),14L,15L)
        db.historyDao().insert(history)
        db.favoritesDao().insert(favorite)
        db.personalThemeDao().save(personal)
        db.close(); db=ToastDatabase.open(context,name); repository=RoomHistoryRepository(db)
        assertEquals(sign,repository.observe("").first().single().sign)
        assertEquals(sign,RoomFavoritesRepository(db).observe("").first().single().sign)
        assertEquals(theme,RoomPersonalThemeRepository(db).observe().first().single().snapshot)
        assertEquals(history,db.historyDao().find(history.id))
        assertEquals(favorite,db.favoritesDao().find(favorite.id))
        assertEquals(personal,db.personalThemeDao().find(personal.id))
        assertEquals(wire,StorageCodec.encode(StorageCodec.decodeSign(wire)))
        assertEquals(canonical,CanonicalSign.encode(StorageCodec.decodeSign(wire)))
    }
    @Test fun dedup_updates_once_with_exact_snapshot() = runBlocking<Unit> {
        val first = saved(sign().message, 10)
        val second = saved(sign().message, 20)
        assertEquals(first.id, second.id)
        assertEquals(10, second.createdAt)
        assertEquals(20, second.lastShownAt)
        assertEquals(2, second.useCount)
        assertEquals(sign(), second.sign)
        assertEquals(listOf(second), repository.observe("").first())
    }
    @Test fun five_hundred_and_one_signs_evict_oldest_in_transaction() = runBlocking<Unit> {
        repeat(501) { saved("$it", it.toLong()) }
        assertCap()
        assertFalse(repository.observe("").first().any { it.sign.message == "0" })
        assertEquals("500", repository.observe("").first().first().sign.message)
    }
    @Test fun tombstone_reserves_capacity() = runBlocking<Unit> {
        repeat(500) { saved("$it", it.toLong()) }
        val oldest = repository.observe("").first().last()
        val token = repository.delete(oldest.id, 1000, 16_000)!!
        saved("new", 1001)
        assertCap()
        assertEquals(499, repository.observe("").first().size)
        assertEquals(UndoResult.Restored, repository.undo(token, 16_999))
        assertCap()
        assertEquals(1, repository.observe("").first().single { it.id == oldest.id }.useCount)
    }
    @Test fun all_slots_reserved_reports_temporary_capacity_then_expiry_recovers() = runBlocking<Unit> {
        repeat(500) { saved("$it") }
        repository.observe("").first().forEach { repository.delete(it.id, 10, 100) }
        assertEquals(HistoryWrite.Failed(StorageError.HistoryCapacityReserved), repository.show(sign("new"), 0, 109))
        assertCap()
        saved("0", 109)
        assertCap()
        assertEquals(2, repository.observe("").first().single().useCount)
        saved("new", 110)
        assertCap(2)
    }
    @Test fun reshow_invalidates_old_undo() = runBlocking<Unit> {
        val entry = saved()
        val token = repository.delete(entry.id, 10, 1000)!!
        val next = saved(now = 20)
        assertEquals(entry.id, next.id)
        assertEquals(entry.createdAt, next.createdAt)
        assertEquals(2, next.useCount)
        assertEquals(UndoResult.AlreadyActive, repository.undo(token, 21))
        val laterToken = repository.delete(next.id, 30, 1000)!!
        assertNotEquals(token.deletionVersion, laterToken.deletionVersion)
        assertEquals(UndoResult.Invalidated, repository.undo(token, 31))
        assertEquals(UndoResult.Restored, repository.undo(laterToken, 31))
        assertEquals(2, repository.observe("").first().single().useCount)
    }
    @Test fun clear_rejects_stale_show_and_undo() = runBlocking<Unit> {
        val generation = repository.generation()
        val token = repository.delete(saved().id, 10, 1000)!!
        assertEquals(ClearResult.Cleared(generation + 1), repository.clear())
        assertEquals(HistoryWrite.CancelledByClear, repository.show(sign(), generation, 20))
        assertEquals(UndoResult.Invalidated, repository.undo(token, 20))
        assertTrue(db.historyDao().all().isEmpty())
        saved("new")
    }
    @Test fun clear_save_races_across_database_instances_never_resurrect() = runBlocking<Unit> {
        val otherDb = ToastDatabase.open(context, name)
        try {
            val other = RoomHistoryRepository(otherDb)
            repeat(15) { iteration ->
                val generation = repository.generation()
                coroutineScope {
                    val saving = async(Dispatchers.IO) { other.show(sign("race-$iteration"), generation, 100) }
                    val clearing = async(Dispatchers.IO) { repository.clear() }
                    assertTrue(clearing.await() is ClearResult.Cleared)
                    val result = saving.await()
                    assertTrue("$result", result is HistoryWrite.Saved || result == HistoryWrite.CancelledByClear)
                }
                assertEquals(HistoryWrite.CancelledByClear, other.show(sign("stale"), generation, 200))
                assertTrue(repository.observe("").first().isEmpty())
            }
        } finally { otherDb.close() }
    }
    @Test fun full_payload_not_hash_alone_defines_identity() = runBlocking<Unit> {
        val first = saved("one")
        val target = sign("two")
        // Inject a theoretical SHA collision into the actual persisted hash index.
        db.openHelper.writableDatabase.execSQL("UPDATE history SET contentKey = ? WHERE id = ?", arrayOf(CanonicalSign.key(target), first.id))
        saved("two", 2)
        assertEquals(setOf("one", "two"), repository.observe("").first().map { it.sign.message }.toSet())
        assertEquals(2, db.historyDao().all().size)
    }
    @Test fun failed_transaction_preserves_records() = runBlocking<Unit> {
        repeat(500) { saved("$it", it.toLong()) }
        val before = db.historyDao().all().toSet()
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER fail_insert BEFORE INSERT ON history BEGIN SELECT RAISE(ABORT, 'injected write failure'); END")
        assertEquals(HistoryWrite.Failed(StorageError.WriteFailure), repository.show(sign("new"), 0, 900))
        assertEquals(before, db.historyDao().all().toSet())
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_insert")
        saved("new", 900)
        assertCap()
    }
    @Test fun failed_clear_preserves_generation_and_rows() = runBlocking<Unit> {
        saved()
        val before = db.historyDao().all()
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER fail_clear BEFORE UPDATE ON history_metadata BEGIN SELECT RAISE(ABORT, 'injected clear failure'); END")
        assertEquals(ClearResult.Failed(StorageError.WriteFailure), repository.clear())
        assertEquals(0, repository.generation())
        assertEquals(before, db.historyDao().all())
    }
    @Test fun expired_undo_and_purge_do_not_restore() = runBlocking<Unit> {
        val token = repository.delete(saved().id, 10, 100)!!
        assertEquals(UndoResult.Expired, repository.undo(token, 110))
        repository.purgeExpired(110)
        assertTrue(db.historyDao().all().isEmpty())
    }
    @Test fun corrupted_serialized_records_are_preserved_and_reported() = runBlocking<Unit> {
        val row = saved()
        db.openHelper.writableDatabase.execSQL("UPDATE history SET signJson = 'broken' WHERE id = ?", arrayOf(row.id))
        try { repository.observe("").first(); fail("Corruption must be surfaced") }
        catch (error: StorageException) { assertEquals(StorageError.CorruptData, error.category) }
        assertEquals("broken", db.historyDao().all().single().signJson)
        assertEquals(HistoryWrite.Failed(StorageError.CorruptData), repository.show(sign("first"), 0, 2))
        assertEquals("broken", db.historyDao().all().single().signJson)
    }
    @Test fun database_guard_rejects_direct_501st_slot() = runBlocking<Unit> {
        repeat(500) { saved("$it") }
        val row = db.historyDao().all().first()
        try { db.historyDao().insert(row.copy(id = "extra", canonicalPayload = "unique")); fail("Database must enforce cap") }
        catch (_: android.database.sqlite.SQLiteException) { }
        assertCap()
    }
    @Test fun cancellation_rolls_back_an_interrupted_production_write() = runBlocking<Unit> {
        saved("keep")
        val before = db.historyDao().all()
        val written = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.IO) {
            db.withTransaction {
                assertTrue(repository.show(sign("interrupted"), 0, 2) is HistoryWrite.Saved)
                written.complete(Unit)
                awaitCancellation()
            }
        }
        written.await()
        job.cancelAndJoin()
        assertEquals(before, db.historyDao().all())
    }
    @Test fun physical_full_storage_reports_full_and_preserves_committed_rows() = runBlocking<Unit> {
        saved("keep")
        val sqlite = db.openHelper.writableDatabase
        sqlite.query("PRAGMA wal_checkpoint(TRUNCATE)").use { assertTrue(it.moveToFirst()) }
        val pages = sqlite.query("PRAGMA page_count").use { it.moveToFirst(); it.getLong(0) }
        // PRAGMA limits are connection-local: apply on the primary writer, not a pooled reader.
        db.withTransaction {
            sqlite.query("PRAGMA max_page_count=$pages").use { assertTrue(it.moveToFirst()); assertEquals(pages, it.getLong(0)) }
        }
        val before = db.historyDao().all()
        val result = repository.show(sign("x".repeat(8192)), 0, 2)
        assertEquals(HistoryWrite.Failed(StorageError.Full), result)
        assertEquals(before, db.historyDao().all())
    }
    @Test fun personal_theme_edits_and_history_clear_preserve_frozen_snapshots() = runBlocking<Unit> {
        val themes = RoomPersonalThemeRepository(db)
        val original = PersonalTheme("mine", "Name", ThemeSnapshot(seed = 100), 1, 2)
        themes.save(original)
        val history = repository.show(SignSnapshot("00427", original.snapshot), 0, 3) as? HistoryWrite.Saved
        assertNotNull(history)
        themes.save(original.copy(name = "Changed", snapshot = original.snapshot.copy(seed = 200), updatedAt = 4))
        assertEquals(100, repository.observe("").first().single().sign.theme.seed)
        assertEquals(200, themes.observe().first().single().snapshot.seed)
        repository.clear()
        assertEquals(200, themes.observe().first().single().snapshot.seed)
        themes.delete(original.id)
        assertTrue(themes.observe().first().isEmpty())
    }
    @Test fun corrupted_personal_theme_is_retained_for_recovery() = runBlocking<Unit> {
        val themes = RoomPersonalThemeRepository(db)
        themes.save(PersonalTheme("mine", "Name", ThemeSnapshot(), 1, 2))
        db.openHelper.writableDatabase.execSQL("UPDATE personal_themes SET snapshotJson = 'broken' WHERE id = 'mine'")
        try { themes.observe().first(); fail("Must report damaged theme") }
        catch (error: StorageException) { assertEquals(StorageError.CorruptData, error.category) }
        db.openHelper.readableDatabase.query("SELECT snapshotJson FROM personal_themes WHERE id = 'mine'").use {
            assertTrue(it.moveToFirst()); assertEquals("broken", it.getString(0))
        }
    }
    @Test fun damaged_database_file_is_not_deleted_or_recreated() = runBlocking<Unit> {
        db.close()
        val file = context.getDatabasePath(name)
        file.parentFile!!.mkdirs()
        val damaged = ByteArray(8192) { 0x5a.toByte() }
        file.writeBytes(damaged)
        db = ToastDatabase.open(context, name)
        repository = RoomHistoryRepository(db)
        try { repository.generation(); fail("Must report database corruption") }
        catch (error: StorageException) { assertEquals(StorageError.CorruptData, error.category) }
        assertTrue(file.exists())
        assertArrayEquals(damaged, file.readBytes())
    }
    @Test fun unsupported_database_version_is_not_destructively_downgraded() = runBlocking<Unit> {
        saved("keep")
        db.openHelper.writableDatabase.execSQL("PRAGMA user_version=99")
        db.close()
        db = ToastDatabase.open(context, name)
        repository = RoomHistoryRepository(db)
        try { repository.generation(); fail("Must reject newer schema") }
        catch (error: StorageException) { assertEquals(StorageError.UnsupportedSchema, error.category) }
        assertTrue(context.getDatabasePath(name).exists())
    }
    @Test fun missing_generation_is_corruption_not_a_reset() = runBlocking<Unit> {
        saved("keep")
        db.openHelper.writableDatabase.execSQL("DELETE FROM history_metadata")
        try { repository.generation(); fail("Must not reset generation") }
        catch (error: StorageException) { assertEquals(StorageError.CorruptData, error.category) }
        assertEquals(HistoryWrite.Failed(StorageError.CorruptData), repository.show(sign("new"), 0, 2))
        assertEquals(1, db.historyDao().all().size)
    }
    @Test fun literal_search_preserves_spaces_case_and_percent_characters() = runBlocking<Unit> {
        saved("Hello % _ Friend")
        saved("Hello xxx Friend")
        assertEquals(listOf("Hello % _ Friend"), repository.observe("% _").first().map { it.sign.message })
        assertEquals(2, repository.observe("hello").first().size)
    }
}
