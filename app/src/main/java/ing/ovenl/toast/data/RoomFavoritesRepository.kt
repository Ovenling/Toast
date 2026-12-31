package ing.ovenl.toast.data

import androidx.room.withTransaction
import ing.ovenl.toast.model.FavoriteEntry
import ing.ovenl.toast.model.SignSnapshot
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn

/** Active Favorites have no capacity, retention, history generation, or foreign-key dependency. */
class RoomFavoritesRepository(private val database: ToastDatabase) : FavoritesRepository {
    private val dao get() = database.favoritesDao()

    override fun observe(query: String): Flow<List<FavoriteEntry>> = dao.observe()
        .map { rows -> rows.map(::entry).filter { it.sign.message.contains(query, ignoreCase = true) } }
        .catch { throw storageFailure(it as? Exception ?: throw it, writing = false) }
        .flowOn(Dispatchers.Default) // Uncapped snapshot decoding must not run on the UI collector.

    override suspend fun add(sign: SignSnapshot, now: Long): FavoriteEntry = storageOperation(writing = true) {
        // History's canonical format rounds appearance values. Favorites preserve every edit,
        // so their identity is the lossless, deterministic wire encoding with explicit defaults.
        val payload = StorageCodec.encode(sign)
        val key = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xFF) }
        preservingTransaction {
            purgeInsideTransaction(now)
            // SQLite serializes competing saves across repository and database instances.
            // A hash narrows lookup only; full payload equality owns identity.
            val candidates = dao.matchingHash(key)
            candidates.forEach(::entry)
            val existing = candidates.firstOrNull { it.canonicalPayload == payload } ?: dao.identity(payload)
            if (existing != null) {
                entry(existing)
                val active = existing.copy(deletedAt = null, expiresAt = null)
                if (existing.deletedAt != null) dao.update(active)
                return@preservingTransaction entry(active)
            }
            val row = FavoriteRecord(UUID.randomUUID().toString(), key, payload, payload, now)
            dao.insert(row)
            entry(row)
        }
    }

    override suspend fun delete(id: String, now: Long, undoMillis: Long): FavoriteUndoToken? = storageOperation(writing = true) {
        StorageCodec.validateText(id)
        require(undoMillis >= 0)
        preservingTransaction {
            val row = dao.find(id) ?: return@preservingTransaction null
            entry(row) // Never silently discard malformed saved data.
            if (row.deletedAt != null) return@preservingTransaction null
            val expires = if (now > Long.MAX_VALUE - undoMillis) Long.MAX_VALUE else now + undoMillis
            val version = Math.addExact(row.deletionVersion, 1)
            dao.update(row.copy(deletedAt = now, expiresAt = expires, deletionVersion = version))
            FavoriteUndoToken(id, expires, version)
        }
    }

    override suspend fun undo(token: FavoriteUndoToken, now: Long): UndoResult = storageOperation(writing = true) {
        preservingTransaction {
            val row = dao.find(token.entryId) ?: return@preservingTransaction (
                if (now >= token.expiresAt) UndoResult.Expired else UndoResult.Invalidated)
            entry(row)
            if (row.deletionVersion != token.deletionVersion) return@preservingTransaction UndoResult.Invalidated
            if (row.deletedAt == null) return@preservingTransaction UndoResult.AlreadyActive
            if (row.expiresAt != token.expiresAt) return@preservingTransaction UndoResult.Invalidated
            if (now >= token.expiresAt) return@preservingTransaction UndoResult.Expired
            dao.update(row.copy(deletedAt = null, expiresAt = null))
            UndoResult.Restored
        }
    }

    override suspend fun purgeExpired(now: Long) = storageOperation(writing = true) {
        preservingTransaction { purgeInsideTransaction(now) }
    }
    private suspend fun purgeInsideTransaction(now: Long) {
        val expired = dao.expired(now)
        expired.forEach(::entry) // Validate every removed copy before deleting any of them.
        expired.forEach { dao.remove(it.id) }
    }

    /** SQLITE_FULL may roll back SQLite itself, making Room's final rollback throw a second
     * exception. Preserve the operation's original failure so its typed category survives cleanup.
     */
    private suspend fun <T> preservingTransaction(block: suspend () -> T): T {
        var originalFailure: Exception? = null
        return try {
            database.withTransaction {
                try { block() }
                catch (error: Exception) { originalFailure = error; throw error }
            }
        } catch (error: Exception) { throw originalFailure ?: error }
    }

    private fun entry(row: FavoriteRecord): FavoriteEntry = StorageCodec.decode {
        StorageCodec.validateText(row.id, row.contentKey, row.canonicalPayload, row.signJson)
        require(row.id.isNotEmpty() && row.contentKey.isNotEmpty() && row.deletionVersion >= 0)
        require((row.deletedAt == null) == (row.expiresAt == null))
        require(row.deletedAt == null || (row.deletionVersion > 0 && row.expiresAt!! >= row.deletedAt))
        StrictJson.validate(row.canonicalPayload)
        val sign = StorageCodec.decodeSign(row.signJson)
        require(StorageCodec.encode(sign) == row.canonicalPayload)
        FavoriteEntry(row.id, row.contentKey, sign, row.createdAt)
    }
}
