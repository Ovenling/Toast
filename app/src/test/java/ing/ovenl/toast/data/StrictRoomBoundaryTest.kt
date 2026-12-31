package ing.ovenl.toast.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.model.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class StrictRoomBoundaryTest {
    private lateinit var context: Context
    private lateinit var name: String
    private lateinit var db: ToastDatabase
    private lateinit var history: RoomHistoryRepository
    private lateinit var themes: RoomPersonalThemeRepository
    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        name = "strict-${UUID.randomUUID()}.db"
        db = ToastDatabase.open(context, name)
        history = RoomHistoryRepository(db)
        themes = RoomPersonalThemeRepository(db)
    }
    @After fun cleanup() { db.close(); context.deleteDatabase(name) }
    private val sign = SignSnapshot(" 00427\n👩🏽‍🚀 ", ThemeSnapshot(presetId = "MARKER"))
    private val theme = PersonalTheme("mine", "Name", sign.theme, 1, 2)
    private suspend fun assertHistoryCorruptionPreserved(json: String) {
        history.clear()
        val generation = history.generation()
        val saved = history.show(sign, generation, 10) as HistoryWrite.Saved
        db.openHelper.writableDatabase.execSQL("UPDATE history SET signJson = ? WHERE id = ?", arrayOf(json, saved.entry.id))
        val row = db.historyDao().all().single()
        try { history.observe("").first(); fail("Malformed persisted snapshot must fail") }
        catch (error: StorageException) { assertEquals(StorageError.CorruptData, error.category); assertNull(error.cause) }
        assertEquals(HistoryWrite.Failed(StorageError.CorruptData), history.show(sign, generation, 11))
        assertEquals(row, db.historyDao().all().single())
    }
    private suspend fun assertThemeCorruptionPreserved(json: String) {
        themes.delete(theme.id)
        themes.save(theme)
        db.openHelper.writableDatabase.execSQL("UPDATE personal_themes SET snapshotJson = ? WHERE id = ?", arrayOf(json, theme.id))
        val row = db.personalThemeDao().find(theme.id)
        try { themes.observe().first(); fail("Malformed personal snapshot must fail") }
        catch (error: StorageException) { assertEquals(StorageError.CorruptData, error.category) }
        try { themes.save(theme.copy(name = "Unrelated rename")); fail("Rename must not erase corruption") }
        catch (error: StorageException) { assertEquals(StorageError.CorruptData, error.category) }
        assertEquals(row, db.personalThemeDao().find(theme.id))
    }
    @Test fun escaped_surrogates_in_room_snapshots_block_reshow_and_theme_rename() = runBlocking<Unit> {
        for (escape in listOf("\\ud800", "\\udfff")) {
            assertHistoryCorruptionPreserved(StorageCodec.encode(sign).replace("MARKER", escape))
            assertThemeCorruptionPreserved(StorageCodec.encode(sign.theme).replace("MARKER", escape))
        }
    }
    @Test fun personal_theme_ids_names_and_snapshot_metadata_validate_before_sql_writes() = runBlocking<Unit> {
        themes.save(theme)
        val before = db.personalThemeDao().find(theme.id)
        for (surrogate in listOf("\uD800", "\uDFFF")) {
            for (candidate in listOf(theme.copy(id = surrogate), theme.copy(name = surrogate), theme.copy(snapshot = theme.snapshot.copy(presetId = surrogate)))) {
                try { themes.save(candidate); fail("Malformed Unicode must not reach SQL") }
                catch (error: StorageException) { assertEquals(StorageError.CorruptData, error.category) }
                assertEquals(before, db.personalThemeDao().find(theme.id))
            }
        }
        assertEquals(listOf(theme), themes.observe().first())
    }
    @Test fun duplicate_schema_and_nested_appearance_keys_block_reshow_and_rename() = runBlocking<Unit> {
        for ((key, duplicate) in listOf(
            "\"schemaVersion\":2" to "\"schemaVersion\":99,\"schemaVersion\":2",
            "\"schemaVersion\":2" to "\"schemaVersion\":2,\"schemaVersion\":2",
            "\"schemaVersion\":2" to "\"schemaVersion\":2,\"\\u0073chemaVersion\":2",
            "\"fontId\":\"sans-serif\"" to "\"fontId\":\"sans-serif\",\"fontId\":\"sans-serif\"",
        )) {
            assertHistoryCorruptionPreserved(StorageCodec.encode(sign).replace(key, duplicate))
            assertThemeCorruptionPreserved(StorageCodec.encode(sign.theme).replace(key, duplicate))
        }
    }
    @Test fun unescaped_snapshot_controls_are_not_rewritten_as_valid_escapes() = runBlocking<Unit> {
        assertHistoryCorruptionPreserved(StorageCodec.encode(sign).replace("\\n", "\n"))
        assertThemeCorruptionPreserved(StorageCodec.encode(sign.theme).replace("MARKER", "raw\nID"))
    }
    @Test fun valid_supplementary_personal_metadata_and_history_snapshot_remain_exact() = runBlocking<Unit> {
        val exact = theme.copy(id = "id-𝄞", name = "👩🏽‍🚀\nLook", snapshot = theme.snapshot.copy(presetId = "𝄞", rendererId = "renderer-👩🏽‍🚀"))
        themes.save(exact)
        assertEquals(exact, themes.observe().first().single())
        val exactSign = sign.copy(theme = exact.snapshot)
        val first = history.show(exactSign, 0, 10) as HistoryWrite.Saved
        assertEquals(exactSign, first.entry.sign)
        assertEquals(exactSign, history.observe("").first().single().sign)
    }
}
