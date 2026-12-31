package ing.ovenl.toast.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.policy.CanonicalSign
import ing.ovenl.toast.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.security.MessageDigest
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SystemFontRoomTest {
    private lateinit var context: Context
    private lateinit var name: String
    private lateinit var db: ToastDatabase

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        name = "font-room-${UUID.randomUUID()}.db"
        db = ToastDatabase.open(context, name)
    }
    @After fun cleanup() { db.close(); context.deleteDatabase(name) }

    @Test fun history_favorites_and_personal_themes_reopen_with_original_ids_bytes_and_keys() = runBlocking<Unit> {
        for ((index, fontId) in listOf("sans-serif", "serif", "monospace", "system:" + "3".repeat(64)).withIndex()) {
            val sign = SignSnapshot("00427", ThemeSnapshot(typography = Typography(fontId = fontId)))
            val wire = StorageCodec.encode(sign)
            val key = MessageDigest.getInstance("SHA-256").digest(wire.toByteArray()).joinToString("") { "%02x".format(it) }
            val history = HistoryRecord("history-$index", CanonicalSign.key(sign), CanonicalSign.encode(sign), wire, 11, 12, 3)
            val favorite = FavoriteRecord("favorite-$index", key, wire, wire, 13)
            val personal = PersonalThemeRecord("personal-$index", "Saved $index", StorageCodec.encode(sign.theme), 14, 15)
            db.historyDao().insert(history)
            db.favoritesDao().insert(favorite)
            db.personalThemeDao().save(personal)
            db.close()
            db = ToastDatabase.open(context, name)

            val restoredHistory = RoomHistoryRepository(db).observe("").first().single { it.id == history.id }
            val restoredFavorite = RoomFavoritesRepository(db).observe("").first().single { it.id == favorite.id }
            val restoredPersonal = RoomPersonalThemeRepository(db).observe().first().single { it.id == personal.id }
            assertEquals(sign, restoredHistory.sign)
            assertEquals(history.contentKey, restoredHistory.key)
            assertEquals(sign, restoredFavorite.sign)
            assertEquals(favorite.contentKey, restoredFavorite.key)
            assertEquals(sign.theme, restoredPersonal.snapshot)
            assertEquals(history, db.historyDao().find(history.id))
            assertEquals(favorite, db.favoritesDao().find(favorite.id))
            assertEquals(personal, db.personalThemeDao().find(personal.id))
            assertEquals("Saving the same restored favorite must deduplicate to its original ID", favorite.id,
                RoomFavoritesRepository(db).add(restoredFavorite.sign, 100).id)
            assertEquals(favorite, db.favoritesDao().find(favorite.id))
        }
    }
}
