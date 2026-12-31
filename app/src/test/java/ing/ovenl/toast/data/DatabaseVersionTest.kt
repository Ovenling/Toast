package ing.ovenl.toast.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import java.util.UUID
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class DatabaseVersionTest {
    private lateinit var context: Context
    private lateinit var name: String
    private var db: ToastDatabase? = null
    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        name = "database-version-${UUID.randomUUID()}.db"
    }
    @After fun cleanup() { db?.close(); context.deleteDatabase(name) }

    @Test fun fresh_database_has_an_independent_favorites_table() {
        db = ToastDatabase.open(context, name)
        val sqlite = db!!.openHelper.writableDatabase
        sqlite.query("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'favorites'").use {
            assertTrue(it.moveToFirst())
            assertEquals("Favorites needs its own persistent table", 1, it.getInt(0))
        }
    }

    @Test fun unsupported_versions_preserve_the_original_database() {
        val path = context.getDatabasePath(name)
        path.parentFile!!.mkdirs()
        for (version in listOf(1, 2, 3, 5)) {
            SQLiteDatabase.openOrCreateDatabase(path, null).use { sqlite ->
                sqlite.execSQL("CREATE TABLE IF NOT EXISTS sentinel (value INTEGER PRIMARY KEY)")
                sqlite.execSQL("INSERT INTO sentinel VALUES (?)", arrayOf(version))
                sqlite.version = version
            }
            val unsupported = ToastDatabase.open(context, name)
            try {
                val failure = assertThrows(Exception::class.java) { unsupported.openHelper.writableDatabase }
                assertEquals(StorageError.UnsupportedSchema, storageFailure(failure, writing = false).category)
            } finally { unsupported.close() }
            SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY).use { original ->
                assertEquals(version, original.version)
                original.rawQuery("SELECT value FROM sentinel WHERE value = $version", null).use {
                    assertTrue(it.moveToFirst())
                    assertEquals(version, it.getInt(0))
                }
            }
        }
    }
}
