package ing.ovenl.toast.data

import android.content.Context
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.model.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** Native SQLite exercises durability, independent retention and failure atomicity. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class FavoritesPersistenceTest {
    private lateinit var context: Context
    private lateinit var name: String
    private lateinit var db: ToastDatabase
    private lateinit var favorites: FavoritesRepository
    private lateinit var history: RoomHistoryRepository
    private val original = SignSnapshot(" 00427\n\nCafé 👩🏽‍🚀 ", ThemeSnapshot(seed = 73))

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        name = "favorites-${UUID.randomUUID()}.db"
        open()
    }
    private fun open() {
        db = ToastDatabase.open(context, name)
        favorites = RoomFavoritesRepository(db)
        history = RoomHistoryRepository(db)
    }
    @After fun cleanup() { db.close(); context.deleteDatabase(name) }

    @Test fun repeated_save_is_idempotent_while_message_and_theme_edits_are_new_snapshots() = runBlocking<Unit> {
        val saved = favorites.add(original, 10)
        assertEquals(original, saved.sign)
        assertEquals(10L, saved.createdAt)
        assertEquals(saved, favorites.add(original.copy(), 90))
        val editedMessage = favorites.add(original.copy(message = "Changed message"), 20)
        val editedTheme = favorites.add(original.copy(theme = original.theme.copy(textColor = 0xFFFFCC00L)), 30)
        val whitespaceEdit = favorites.add(original.copy(message = original.message.trim()), 40)
        assertEquals(4, setOf(saved.id, editedMessage.id, editedTheme.id, whitespaceEdit.id).size)
        assertEquals(listOf(whitespaceEdit, editedTheme, editedMessage, saved), favorites.observe("").first())
        assertEquals(listOf(editedMessage), favorites.observe("CHANGED").first())
        assertTrue(history.observe("").first().isEmpty())
        db.close(); open()
        assertEquals(saved, favorites.observe("").first().single { it.id == saved.id })
        assertEquals(4, favorites.observe("").first().size)
    }

    @Test fun fine_grained_float_and_angle_edits_save_distinct_lossless_snapshots() = runBlocking<Unit> {
        val variants = listOf(
            original.copy(theme = original.theme.copy(motion = MotionSpec(intensity = .501f, directionDegrees = .11f))),
            original.copy(theme = original.theme.copy(motion = MotionSpec(intensity = .502f, directionDegrees = .11f))),
            original.copy(theme = original.theme.copy(motion = MotionSpec(intensity = .502f, directionDegrees = .12f))),
            original.copy(theme = original.theme.copy(motion = MotionSpec(intensity = .502f, directionDegrees = 360.12f))),
        )
        val saved = variants.mapIndexed { index, sign -> favorites.add(sign, index.toLong()) }
        assertEquals(4, saved.map { it.id }.toSet().size)
        assertEquals(4, saved.map { it.key }.toSet().size)
        assertEquals(variants.toSet(), favorites.observe("").first().map { it.sign }.toSet())
        db.close(); open()
        saved.forEach { assertEquals(it, favorites.add(it.sign, 99)) }
        assertEquals(variants.toSet(), favorites.observe("").first().map { it.sign }.toSet())
    }

    @Test fun more_than_500_favorites_survive_history_eviction_delete_purge_clear_and_restart() = runBlocking<Unit> {
        val saved = (0 until 520).map { index -> favorites.add(original.copy(message = "Keep $index"), index.toLong()) }
        val generation = history.generation()
        // Fill and churn the independent capped history with the very same saved signs.
        saved.forEachIndexed { index, favorite ->
            assertTrue(history.show(favorite.sign, generation, index.toLong()) is HistoryWrite.Saved)
        }
        assertEquals(500, db.historyDao().count())
        assertFalse(history.observe("").first().any { it.sign == saved.first().sign })
        assertEquals(saved.toSet(), favorites.observe("").first().toSet())
        val lastHistory = history.observe("").first().first()
        assertNotNull(history.delete(lastHistory.id, 600, 10))
        history.purgeExpired(Long.MAX_VALUE)
        assertTrue(history.clear() is ClearResult.Cleared)
        assertTrue(history.observe("").first().isEmpty())
        assertEquals(saved.toSet(), favorites.observe("").first().toSet())
        db.close(); open()
        assertEquals(saved.toSet(), favorites.observe("").first().toSet())
        assertEquals(1L, history.generation())
    }

    @Test fun complete_payload_not_hash_alone_defines_favorite_identity() = runBlocking<Unit> {
        val first = favorites.add(original, 1)
        val another = original.copy(message = "A different message")
        val temporary = favorites.add(another, 2)
        favorites.delete(temporary.id, 2, 0)
        db.openHelper.writableDatabase.execSQL("UPDATE favorites SET contentKey = ? WHERE id = ?", arrayOf(temporary.key, first.id))
        val second = favorites.add(another, 2)
        assertNotEquals(first.id, second.id)
        assertEquals(setOf(original, another), favorites.observe("").first().map { it.sign }.toSet())
        assertEquals(first.id, favorites.add(original, 3).id)
        assertEquals(2, favorites.observe("").first().size)
    }

    @Test fun explicit_remove_deletes_only_the_selected_favorite_and_can_be_saved_again() = runBlocking<Unit> {
        val first = favorites.add(original, 1)
        val second = favorites.add(original.copy(message = "Leave this"), 2)
        val recent = history.show(original, history.generation(), 3) as HistoryWrite.Saved
        favorites.delete(first.id, 3, 8_000)
        favorites.delete(first.id, 3, 8_000) // A repeated explicit deletion is harmless.
        assertEquals(listOf(second), favorites.observe("").first())
        assertEquals(listOf(recent.entry), history.observe("").first())
        val savedAgain = favorites.add(original, 4)
        assertEquals(first.id, savedAgain.id)
        assertEquals(1L, savedAgain.createdAt)
        assertEquals(original, savedAgain.sign)
        db.close(); open()
        assertEquals(setOf(second, savedAgain), favorites.observe("").first().toSet())
    }

    @Test fun concurrent_saves_from_independent_connections_produce_one_durable_snapshot() = runBlocking<Unit> {
        val other = ToastDatabase.open(context, name)
        try {
            val secondRepository = RoomFavoritesRepository(other)
            val saved = coroutineScope {
                (0 until 12).map { index -> async(Dispatchers.IO) {
                    (if (index % 2 == 0) favorites else secondRepository).add(original, index.toLong())
                } }.awaitAll()
            }
            assertEquals(1, saved.toSet().size)
            assertEquals(saved.take(1), favorites.observe("").first())
        } finally { other.close() }
    }

    @Test fun failed_insert_and_delete_are_atomic_and_leave_existing_favorites_retryable() = runBlocking<Unit> {
        val saved = favorites.add(original, 1)
        val another = original.copy(message = "Add after retry")
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER block_favorite_insert BEFORE INSERT ON favorites BEGIN SELECT RAISE(ABORT, 'synthetic_failure'); END")
        expectStorage(StorageError.WriteFailure) { favorites.add(another, 2) }
        assertEquals(listOf(saved), favorites.observe("").first())
        assertEquals(saved, favorites.add(original, 3))
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER block_favorite_insert")
        val second = favorites.add(another, 4)
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER block_favorite_delete BEFORE UPDATE ON favorites BEGIN SELECT RAISE(ABORT, 'synthetic_failure'); END")
        expectStorage(StorageError.WriteFailure) { favorites.delete(saved.id, 5, 8_000) }
        assertEquals(listOf(second, saved), favorites.observe("").first())
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER block_favorite_delete")
        favorites.delete(saved.id, 5, 8_000)
        assertEquals(listOf(second), favorites.observe("").first())
    }

    @Test fun corrupt_snapshot_surfaces_even_under_search_and_is_never_replaced_or_deleted() = runBlocking<Unit> {
        val saved = favorites.add(original, 1)
        db.openHelper.writableDatabase.execSQL("UPDATE favorites SET signJson = ? WHERE id = ?", arrayOf("{", saved.id))
        expectStorage(StorageError.CorruptData) { favorites.observe("does not match").first() }
        expectStorage(StorageError.CorruptData) { favorites.add(original, 2) }
        expectStorage(StorageError.CorruptData) { favorites.delete(saved.id, 5, 8_000) }
        db.openHelper.writableDatabase.query("SELECT signJson FROM favorites WHERE id = ?", arrayOf(saved.id)).use {
            assertTrue(it.moveToFirst()); assertEquals("{", it.getString(0))
        }
    }

    @Test fun unsupported_snapshot_schema_and_malformed_unicode_are_not_overwritten_or_logged() = runBlocking<Unit> {
        val saved = favorites.add(original, 1)
        val unknown = StorageCodec.encode(original).replace("\"schemaVersion\":2", "\"schemaVersion\":99")
        db.openHelper.writableDatabase.execSQL("UPDATE favorites SET signJson = ? WHERE id = ?", arrayOf(unknown, saved.id))
        expectStorage(StorageError.UnsupportedSchema) { favorites.observe("").first() }
        expectStorage(StorageError.UnsupportedSchema) { favorites.add(original, 2) }
        expectStorage(StorageError.CorruptData) { favorites.add(original.copy(message = "\uD800PRIVATE_PAYLOAD"), 3) }
        db.openHelper.writableDatabase.query("SELECT signJson FROM favorites WHERE id = ?", arrayOf(saved.id)).use {
            assertTrue(it.moveToFirst()); assertEquals(unknown, it.getString(0))
        }
    }

    @Test fun valid_unknown_renderer_snapshot_is_saved_exactly_without_requiring_display_support() = runBlocking<Unit> {
        val future = original.copy(theme = original.theme.copy(presetId = null, rendererId = "future-renderer", rendererVersion = 77))
        val saved = favorites.add(future, 1)
        db.close(); open()
        assertEquals(saved, favorites.observe("").first().single())
        assertEquals(future, favorites.observe("").first().single().sign)
    }

    @Test fun canonical_payload_corruption_is_reported_without_changing_the_stored_snapshot() = runBlocking<Unit> {
        val saved = favorites.add(original, 1)
        db.openHelper.writableDatabase.execSQL("UPDATE favorites SET canonicalPayload = ? WHERE id = ?", arrayOf("{}", saved.id))
        expectStorage(StorageError.CorruptData) { favorites.observe("").first() }
        expectStorage(StorageError.CorruptData) { favorites.delete(saved.id, 5, 8_000) }
        db.openHelper.writableDatabase.query("SELECT signJson FROM favorites WHERE id = ?", arrayOf(saved.id)).use {
            assertTrue(it.moveToFirst()); assertEquals(StorageCodec.encode(original), it.getString(0))
        }
    }

    @Test fun physical_storage_full_reports_full_without_dropping_a_saved_favorite() = runBlocking<Unit> {
        val saved = favorites.add(original, 1)
        val sqlite = db.openHelper.writableDatabase
        sqlite.query("PRAGMA wal_checkpoint(TRUNCATE)").use { assertTrue(it.moveToFirst()) }
        val pages = sqlite.query("PRAGMA page_count").use { it.moveToFirst(); it.getLong(0) }
        db.withTransaction {
            sqlite.query("PRAGMA max_page_count=$pages").use { assertTrue(it.moveToFirst()); assertEquals(pages, it.getLong(0)) }
        }
        expectStorage(StorageError.Full) { favorites.add(original.copy(message = "x".repeat(8192)), 2) }
        assertEquals(listOf(saved), favorites.observe("").first())
    }

    @Test fun cancellation_of_a_transaction_rolls_back_its_favorite_and_preserves_existing_ones() = runBlocking<Unit> {
        val saved = favorites.add(original, 1)
        val written = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.IO) {
            db.withTransaction {
                favorites.add(original.copy(message = "Interrupted"), 2)
                written.complete(Unit)
                awaitCancellation()
            }
        }
        written.await()
        job.cancelAndJoin()
        assertEquals(listOf(saved), favorites.observe("").first())
    }

    @Test fun editing_and_deleting_a_personal_theme_leaves_the_complete_saved_snapshot_unchanged() = runBlocking<Unit> {
        val themes = RoomPersonalThemeRepository(db)
        val theme = PersonalTheme("my-theme", "Original", original.theme, 1, 1)
        themes.save(theme)
        val saved = favorites.add(original, 2)
        themes.save(theme.copy(name = "Changed", snapshot = theme.snapshot.copy(seed = 900), updatedAt = 3))
        themes.delete(theme.id)
        assertEquals(listOf(saved), favorites.observe("").first())
        assertEquals(original, favorites.observe("").first().single().sign)
    }

    @Test fun deletion_receipt_survives_restart_and_restores_exact_original_snapshot_and_order() = runBlocking<Unit> {
        val saved = favorites.add(original, 1); val other = favorites.add(original.copy(message = "Other"), 2)
        val token = favorites.delete(saved.id, 3, 8_000)!!
        assertEquals(listOf(other), favorites.observe("").first())
        assertNotNull(db.favoritesDao().find(saved.id))
        db.close(); open()
        assertEquals(listOf(other), favorites.observe("").first())
        assertEquals(UndoResult.Restored, favorites.undo(token, 8_002))
        assertEquals(listOf(other, saved), favorites.observe("").first())
        assertEquals(UndoResult.AlreadyActive, favorites.undo(token, 8_002))
    }
    @Test fun resave_and_second_removal_cannot_be_undone_by_an_older_receipt() = runBlocking<Unit> {
        val saved = favorites.add(original, 1); val first = favorites.delete(saved.id, 2, 8_000)!!
        assertEquals(saved, favorites.add(original, 3))
        assertEquals(UndoResult.AlreadyActive, favorites.undo(first, 4))
        val second = favorites.delete(saved.id, 5, 8_000)!!
        assertEquals(UndoResult.Invalidated, favorites.undo(first, 6))
        assertTrue(favorites.observe("").first().isEmpty())
        assertEquals(UndoResult.Restored, favorites.undo(second, 7))
        assertEquals(listOf(saved), favorites.observe("").first())
    }
    @Test fun expiry_is_strict_and_purge_never_expires_active_favorites() = runBlocking<Unit> {
        val saved = favorites.add(original, 1); val other = favorites.add(original.copy(message = "Forever"), 2)
        val token = favorites.delete(saved.id, 3, 8_000)!!
        assertEquals(UndoResult.Expired, favorites.undo(token, 8_003))
        favorites.purgeExpired(8_003)
        assertNull(db.favoritesDao().find(saved.id)); assertEquals(listOf(other), favorites.observe("").first())
        val resaved = favorites.add(original, 8_004); assertNotEquals(saved.id, resaved.id)
        favorites.purgeExpired(Long.MAX_VALUE)
        assertEquals(setOf(resaved, other), favorites.observe("").first().toSet())
    }
    @Test fun failed_undo_keeps_transactional_tombstone_and_can_be_retried() = runBlocking<Unit> {
        val saved = favorites.add(original, 1); val token = favorites.delete(saved.id, 2, 8_000)!!
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER block_undo BEFORE UPDATE ON favorites BEGIN SELECT RAISE(ABORT, 'synthetic_failure'); END")
        expectStorage(StorageError.WriteFailure) { favorites.undo(token, 3) }
        assertTrue(favorites.observe("").first().isEmpty())
        assertEquals(token.expiresAt, db.favoritesDao().find(saved.id)!!.expiresAt)
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER block_undo")
        assertEquals(UndoResult.Restored, favorites.undo(token, 4))
        assertEquals(listOf(saved), favorites.observe("").first())
    }
    @Test fun cancelled_removal_rolls_back_the_tombstone() = runBlocking<Unit> {
        val saved = favorites.add(original, 1); val written = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.IO) { db.withTransaction {
            favorites.delete(saved.id, 2, 8_000); written.complete(Unit); awaitCancellation()
        } }
        written.await(); job.cancelAndJoin()
        assertEquals(listOf(saved), favorites.observe("").first())
        assertNull(db.favoritesDao().find(saved.id)!!.deletedAt)
    }

    private suspend fun expectStorage(category: StorageError, action: suspend () -> Unit) {
        try { action(); fail("Expected typed $category") }
        catch (error: StorageException) {
            assertEquals(category, error.category)
            assertNull(error.cause)
            assertFalse(error.message.orEmpty().contains("PRIVATE_PAYLOAD"))
        }
    }
}
