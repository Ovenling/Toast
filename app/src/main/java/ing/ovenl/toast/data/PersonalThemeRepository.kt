package ing.ovenl.toast.data

import ing.ovenl.toast.model.ThemeSnapshot
import androidx.room.withTransaction
import kotlinx.coroutines.flow.*

@kotlinx.serialization.Serializable
data class PersonalTheme(val id: String, val name: String, val snapshot: ThemeSnapshot, val createdAt: Long, val updatedAt: Long)
enum class PersonalThemeUpdateResult { Updated, Missing, Conflict }

/** An expected-row mismatch is distinct from a storage failure and never discards the edit. */
class PersonalThemeUpdateException(val result: PersonalThemeUpdateResult) : IllegalStateException("Personal theme update: $result")

interface PersonalThemeRepository {
    fun observe(): Flow<List<PersonalTheme>>
    suspend fun save(theme: PersonalTheme)
    /** Compare the complete original row and replace it atomically; never recreate a deleted row. */
    suspend fun update(expected: PersonalTheme, replacement: PersonalTheme): PersonalThemeUpdateResult
    suspend fun delete(id: String)
}
class RoomPersonalThemeRepository(private val database: ToastDatabase) : PersonalThemeRepository {
    private val dao get() = database.personalThemeDao()
    override fun observe(): Flow<List<PersonalTheme>> = dao.observe().map { rows -> rows.map(::decode) }
        .catch { throw storageFailure(it as? Exception ?: throw it, writing = false) }
    override suspend fun save(theme: PersonalTheme) = storageOperation(writing = true) {
        StorageCodec.validateText(theme.id, theme.name)
        require(theme.id.isNotBlank() && theme.name.isNotBlank())
        val json = StorageCodec.encode(theme.snapshot)
        database.withTransaction {
            val old = dao.find(theme.id)
            old?.let(::decode)
            dao.save(PersonalThemeRecord(theme.id, theme.name, json, old?.createdAt ?: theme.createdAt, theme.updatedAt))
        }
    }
    override suspend fun update(expected: PersonalTheme, replacement: PersonalTheme): PersonalThemeUpdateResult = storageOperation(writing = true) {
        StorageCodec.validateText(replacement.id, replacement.name)
        require(replacement.id == expected.id && replacement.id.isNotBlank() && replacement.name.isNotBlank())
        require(replacement.createdAt == expected.createdAt)
        val json = StorageCodec.encode(replacement.snapshot)
        database.withTransaction {
            val old = dao.find(expected.id) ?: return@withTransaction PersonalThemeUpdateResult.Missing
            if (decode(old) != expected) return@withTransaction PersonalThemeUpdateResult.Conflict
            // The existence/version check and write share Room's exclusive transaction.
            // A concurrent delete or update cannot slip between them.
            dao.save(PersonalThemeRecord(replacement.id, replacement.name, json, old.createdAt, replacement.updatedAt))
            PersonalThemeUpdateResult.Updated
        }
    }
    override suspend fun delete(id: String) = storageOperation(writing = true) { dao.delete(id) }
    private fun decode(row: PersonalThemeRecord): PersonalTheme = StorageCodec.decode {
        StorageCodec.validateText(row.id, row.name)
        require(row.id.isNotBlank() && row.name.isNotBlank())
        PersonalTheme(row.id, row.name, StorageCodec.decodeTheme(row.snapshotJson), row.createdAt, row.updatedAt)
    }
}
