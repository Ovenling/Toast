package ing.ovenl.toast.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.themes.ControlValue
import ing.ovenl.toast.themes.ThemeCatalog
import ing.ovenl.toast.themes.ThemeEditorViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.util.UUID

/** Stale editor observations must still be checked against the actual row inside Room. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class PersonalThemeUpdateRoomTest {
    private lateinit var context: Context
    private lateinit var name: String
    private lateinit var db: ToastDatabase
    private lateinit var themes: RoomPersonalThemeRepository
    private val owners = mutableListOf<CoroutineScope>()
    private val source = PersonalTheme("chosen", "Original", ThemeCatalog.classic, 3, 4)
    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        name = "personal-update-${UUID.randomUUID()}.db"
        db = ToastDatabase.open(context, name)
        themes = RoomPersonalThemeRepository(db)
    }
    @After fun cleanup() { owners.forEach { it.cancel() }; db.close(); context.deleteDatabase(name) }
    private fun editor(expected: PersonalTheme = source): ThemeEditorViewModel {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also(owners::add)
        // Freeze the source read, as can happen before Room invalidation reaches an editor.
        val repository = object : PersonalThemeRepository by themes {
            override fun observe() = flowOf(listOf(expected))
        }
        return ThemeEditorViewModel(repository, scope, { 44L }, { "copy" }).also {
            it.begin(expected.snapshot); it.beginCustomization()
            it.set("textColor", ControlValue.Color(0xFF123456))
        }
    }
    @Test fun deleted_row_is_never_reinserted_by_stale_editor_update() = runBlocking<Unit> {
        themes.save(source); val editor = editor(); themes.delete(source.id)
        assertTrue(runCatching { editor.savePersonal(source.id, "Edited") }.isFailure)
        assertEquals("Missing", editor.state.value.error?.name)
        assertTrue(themes.observe().first().isEmpty())
        assertEquals(0xFF123456, editor.state.value.working.textColor)
    }
    @Test fun changed_row_with_unchanged_timestamp_is_not_overwritten() = runBlocking<Unit> {
        themes.save(source); val editor = editor()
        val changed = source.copy(name = "Concurrent rename", snapshot = source.snapshot.copy(seed = 777))
        themes.save(changed)
        assertTrue(runCatching { editor.savePersonal(source.id, "Edited") }.isFailure)
        assertEquals("Conflict", editor.state.value.error?.name)
        assertEquals(listOf(changed), themes.observe().first())
    }
    @Test fun second_editor_cannot_overwrite_first_editor_commit_from_same_source_version() = runBlocking<Unit> {
        themes.save(source); val first = editor(); val second = editor()
        val saved = first.savePersonal(source.id, "First commit")
        assertTrue(runCatching { second.savePersonal(source.id, "Stale commit") }.isFailure)
        assertEquals("Conflict", second.state.value.error?.name)
        assertEquals(listOf(saved), themes.observe().first())
    }
    @Test fun update_changes_one_id_preserves_creation_and_keeps_history_and_favorites_byte_exact() = runBlocking<Unit> {
        themes.save(source); val other = source.copy(id = "other")
        themes.save(other)
        val history = RoomHistoryRepository(db)
        val favorites = RoomFavoritesRepository(db)
        val sign = SignSnapshot(" 00427\n\nAda ", source.snapshot)
        val historyEntry = (history.show(sign, history.generation(), 8) as HistoryWrite.Saved).entry
        val favorite = favorites.add(sign, 9)
        val historyRow = db.historyDao().find(historyEntry.id)
        val favoriteRow = db.favoritesDao().find(favorite.id)
        val editor = editor()
        val saved = editor.savePersonal(source.id, "  Updated  ", selectForEditor = true)
        assertEquals(source.id, saved.id); assertEquals(source.createdAt, saved.createdAt); assertEquals("Updated", saved.name)
        assertEquals(listOf(saved, other), themes.observe().first())
        assertEquals(historyRow, db.historyDao().find(historyEntry.id))
        assertEquals(favoriteRow, db.favoritesDao().find(favorite.id))
        assertEquals(sign, history.observe("").first().single().sign)
        assertEquals(sign, favorites.observe("").first().single().sign)
    }
}
