package ing.ovenl.toast.data

import android.content.Context
import androidx.room.*
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "history", indices = [Index(value = ["contentKey"]), Index(value = ["canonicalPayload"], unique = true)])
internal data class HistoryRecord(
    @PrimaryKey val id: String,
    val contentKey: String,
    val canonicalPayload: String,
    val signJson: String,
    val createdAt: Long,
    val lastShownAt: Long,
    val useCount: Int,
    val deletedAt: Long? = null,
    val expiresAt: Long? = null,
    val deletionVersion: Long = 0,
)
@Entity(tableName = "history_metadata")
internal data class HistoryMetadata(@PrimaryKey val id: Int = 1, val generation: Long = 0)
@Entity(tableName = "personal_themes")
internal data class PersonalThemeRecord(@PrimaryKey val id: String, val name: String, val snapshotJson: String, val createdAt: Long, val updatedAt: Long)

/** Independent saved copies. Tombstones apply only to an explicit removal, never retention. */
@Entity(tableName = "favorites", indices = [Index(value = ["contentKey"]), Index(value = ["canonicalPayload"], unique = true)])
internal data class FavoriteRecord(
    @PrimaryKey val id: String,
    val contentKey: String,
    val canonicalPayload: String,
    val signJson: String,
    val createdAt: Long,
    val deletedAt: Long? = null,
    val expiresAt: Long? = null,
    @ColumnInfo(defaultValue = "0") val deletionVersion: Long = 0,
)

@Dao
internal interface HistoryDao {
    @Query("SELECT * FROM history WHERE deletedAt IS NULL ORDER BY lastShownAt DESC, createdAt DESC, id ASC")
    fun observeActive(): Flow<List<HistoryRecord>>
    @Query("SELECT * FROM history") suspend fun all(): List<HistoryRecord>
    @Query("SELECT generation FROM history_metadata WHERE id = 1") suspend fun generation(): Long?
    @Query("SELECT * FROM history WHERE contentKey = :key") suspend fun matchingHash(key: String): List<HistoryRecord>
    @Query("SELECT * FROM history WHERE canonicalPayload = :payload LIMIT 1") suspend fun identity(payload: String): HistoryRecord?
    @Query("SELECT * FROM history WHERE id = :id") suspend fun find(id: String): HistoryRecord?
    @Query("SELECT COUNT(*) FROM history") suspend fun count(): Int
    @Query("SELECT * FROM history WHERE deletedAt IS NULL ORDER BY lastShownAt ASC, id ASC LIMIT 1") suspend fun oldestActive(): HistoryRecord?
    @Query("SELECT * FROM history WHERE deletedAt IS NOT NULL AND expiresAt <= :now") suspend fun expired(now: Long): List<HistoryRecord>
    @Query("DELETE FROM history WHERE id = :id") suspend fun remove(id: String)
    @Query("DELETE FROM history") suspend fun clear()
    @Query("UPDATE history_metadata SET generation = :next WHERE id = 1 AND generation = :previous")
    suspend fun advanceGeneration(previous: Long, next: Long): Int
    @Update suspend fun update(row: HistoryRecord)
    @Insert suspend fun insert(row: HistoryRecord)
}
@Dao
internal interface PersonalThemeDao {
    @Query("SELECT * FROM personal_themes ORDER BY updatedAt DESC, id ASC") fun observe(): Flow<List<PersonalThemeRecord>>
    @Query("SELECT * FROM personal_themes WHERE id = :id") suspend fun find(id: String): PersonalThemeRecord?
    @Upsert suspend fun save(row: PersonalThemeRecord)
    @Query("DELETE FROM personal_themes WHERE id = :id") suspend fun delete(id: String)
}

@Dao
internal interface FavoritesDao {
    @Query("SELECT * FROM favorites WHERE deletedAt IS NULL ORDER BY createdAt DESC, id ASC") fun observe(): Flow<List<FavoriteRecord>>
    @Query("SELECT * FROM favorites WHERE contentKey = :key") suspend fun matchingHash(key: String): List<FavoriteRecord>
    @Query("SELECT * FROM favorites WHERE canonicalPayload = :payload LIMIT 1") suspend fun identity(payload: String): FavoriteRecord?
    @Query("SELECT * FROM favorites WHERE id = :id") suspend fun find(id: String): FavoriteRecord?
    @Query("SELECT * FROM favorites WHERE deletedAt IS NOT NULL AND expiresAt <= :now") suspend fun expired(now: Long): List<FavoriteRecord>
    @Update suspend fun update(row: FavoriteRecord)
    @Insert suspend fun insert(row: FavoriteRecord)
    @Query("DELETE FROM favorites WHERE id = :id") suspend fun remove(id: String)
}

@Database(entities = [HistoryRecord::class, HistoryMetadata::class, PersonalThemeRecord::class, FavoriteRecord::class], version = 4, exportSchema = true)
abstract class ToastDatabase : RoomDatabase() {
    internal abstract fun historyDao(): HistoryDao
    internal abstract fun personalThemeDao(): PersonalThemeDao
    internal abstract fun favoritesDao(): FavoritesDao
    companion object {
        fun open(context: Context, name: String = "toast.db"): ToastDatabase =
            Room.databaseBuilder(context.applicationContext, ToastDatabase::class.java, name)
                .openHelperFactory(PreservingOpenHelperFactory())
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("INSERT INTO history_metadata (id, generation) VALUES (1, 0)")
                        // An additional database-level guard protects the cap even from a faulty caller.
                        db.execSQL("""CREATE TRIGGER history_capacity_guard BEFORE INSERT ON history
                            WHEN (SELECT COUNT(*) FROM history) >= 500
                            BEGIN SELECT RAISE(ABORT, 'history_capacity_reserved'); END""")
                    }
                })
                .build()
    }
}

/** Android's default corruption callback deletes files. Preserve them instead and surface failure. */
internal class PreservingOpenHelperFactory : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val delegate = configuration.callback
        val callback = object : SupportSQLiteOpenHelper.Callback(delegate.version) {
            override fun onConfigure(db: SupportSQLiteDatabase) = delegate.onConfigure(db)
            override fun onCreate(db: SupportSQLiteDatabase) = delegate.onCreate(db)
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                throw StorageException(StorageError.UnsupportedSchema)
            }
            override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                throw StorageException(StorageError.UnsupportedSchema)
            }
            override fun onOpen(db: SupportSQLiteDatabase) = delegate.onOpen(db)
            override fun onCorruption(db: SupportSQLiteDatabase) {
                throw StorageException(StorageError.CorruptData)
            }
        }
        return FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(configuration.context)
                .name(configuration.name).callback(callback)
                .noBackupDirectory(configuration.useNoBackupDirectory)
                .allowDataLossOnRecovery(false).build(),
        )
    }
}
