package ing.ovenl.toast.data

import androidx.room.withTransaction
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.CanonicalSign
import java.util.UUID
import kotlinx.coroutines.flow.*

internal data class RecentHistory(val entries: List<HistoryEntry>, val activeIds: Set<String>)

/** SQLite transactions, not a process-local mutex, own every read/modify/write decision. */
class RoomHistoryRepository(private val database: ToastDatabase) : HistoryRepository {
    private val dao get() = database.historyDao()
    override fun observe(query: String): Flow<List<HistoryEntry>> = dao.observeActive()
        .map { rows -> rows.map(::entry).filter { it.sign.message.contains(query, ignoreCase = true) } }
        .catch { throw storageFailure(it as? Exception ?: throw it, writing = false) }

    internal fun observeRecent(limit: Int, canDisplay: (SignSnapshot) -> Boolean): Flow<RecentHistory> =
        dao.observeActive().map { rows ->
            val recent = rows.asSequence()
                .mapNotNull { row ->
                    try { entry(row) } catch (_: StorageException) { null }
                }
                .filter { canDisplay(it.sign) }
                .distinctBy { it.sign.message }
                .take(limit)
                .toList()
            RecentHistory(recent, rows.mapTo(HashSet()) { it.id })
        }.catch { throw storageFailure(it as? Exception ?: throw it, writing = false) }

    internal suspend fun findActive(id: String): HistoryEntry? = storageOperation {
        dao.find(id)?.takeIf { it.deletedAt == null }?.let(::entry)
    }

    internal suspend fun recordReplay(id: String, now: Long) = storageOperation(writing = true) {
        database.withTransaction {
            val row = dao.find(id)?.takeIf { it.deletedAt == null } ?: return@withTransaction
            entry(row)
            dao.update(row.copy(lastShownAt = maxOf(row.lastShownAt, now), useCount = Math.addExact(row.useCount, 1)))
        }
    }

    override suspend fun generation(): Long = storageOperation { currentGeneration() }
    private suspend fun currentGeneration(): Long = dao.generation()?.takeIf { it >= 0 }
        ?: throw StorageException(StorageError.CorruptData)

    override suspend fun show(sign: SignSnapshot, expectedGeneration: Long, now: Long): HistoryWrite = try {
        database.withTransaction {
            if (currentGeneration() != expectedGeneration) return@withTransaction HistoryWrite.CancelledByClear
            val payload = CanonicalSign.encode(sign)
            val json = StorageCodec.encode(sign)
            val key = CanonicalSign.key(sign)
            purgeInsideTransaction(now)
            // A hash narrows lookup; only the complete canonical payload is identity.
            val old = dao.matchingHash(key).firstOrNull { it.canonicalPayload == payload } ?: dao.identity(payload)
            val row = if (old != null) {
                entry(old) // Never overwrite a damaged persisted record as if it were valid.
                old.copy(contentKey = key, signJson = json, lastShownAt = now,
                    useCount = Math.addExact(old.useCount, 1), deletedAt = null, expiresAt = null)
            } else {
                if (dao.count() >= CAPACITY) {
                    val victim = dao.oldestActive()
                        ?: return@withTransaction HistoryWrite.Failed(StorageError.HistoryCapacityReserved)
                    entry(victim)
                    dao.remove(victim.id)
                }
                HistoryRecord(UUID.randomUUID().toString(), key, payload, json, now, now, 1)
            }
            if (old == null) dao.insert(row) else dao.update(row)
            HistoryWrite.Saved(entry(row))
        }
    } catch (error: Exception) { HistoryWrite.Failed(storageFailure(error, writing = true).category) }

    override suspend fun delete(id: String, now: Long, undoMillis: Long): UndoToken? = storageOperation(writing = true) {
        require(undoMillis >= 0) { "Undo timeout must not be negative" }
        database.withTransaction {
            val generation = currentGeneration()
            val row = dao.find(id) ?: return@withTransaction null
            entry(row)
            if (row.deletedAt != null) return@withTransaction null
            // The UI supplies the same accessibility-adjusted interval as its interactive Snackbar.
            val expiry = if (now > Long.MAX_VALUE - undoMillis) Long.MAX_VALUE else now + undoMillis
            val version = Math.addExact(row.deletionVersion, 1)
            dao.update(row.copy(deletedAt = now, expiresAt = expiry, deletionVersion = version))
            UndoToken(id, generation, expiry, version)
        }
    }

    override suspend fun undo(token: UndoToken, now: Long): UndoResult = storageOperation(writing = true) {
        database.withTransaction {
            if (currentGeneration() != token.generation) return@withTransaction UndoResult.Invalidated
            val row = dao.find(token.entryId)
            if (row == null) return@withTransaction if (now >= token.expiresAt) UndoResult.Expired else UndoResult.Invalidated
            entry(row)
            if (row.deletionVersion != token.deletionVersion) return@withTransaction UndoResult.Invalidated
            if (row.deletedAt == null) return@withTransaction UndoResult.AlreadyActive
            if (row.expiresAt != token.expiresAt) return@withTransaction UndoResult.Invalidated
            if (now >= token.expiresAt) return@withTransaction UndoResult.Expired
            dao.update(row.copy(deletedAt = null, expiresAt = null))
            UndoResult.Restored
        }
    }

    override suspend fun clear(): ClearResult = try {
        database.withTransaction {
            val previous = currentGeneration()
            val next = Math.addExact(previous, 1)
            dao.clear()
            if (dao.advanceGeneration(previous, next) != 1) throw StorageException(StorageError.CorruptData)
            ClearResult.Cleared(next)
        }
    } catch (error: Exception) { ClearResult.Failed(storageFailure(error, writing = true).category) }

    override suspend fun purgeExpired(now: Long) = storageOperation(writing = true) {
        database.withTransaction { currentGeneration(); purgeInsideTransaction(now) }
    }
    private suspend fun purgeInsideTransaction(now: Long) {
        val expired = dao.expired(now)
        expired.forEach(::entry) // Validate all before removing any; corruption rolls back the transaction.
        expired.forEach { dao.remove(it.id) }
    }
    private fun entry(row: HistoryRecord): HistoryEntry = StorageCodec.decode {
        StorageCodec.validateText(row.id, row.contentKey, row.canonicalPayload, row.signJson)
        StrictJson.validate(row.canonicalPayload)
        val sign = StorageCodec.decodeSign(row.signJson)
        require(row.id.isNotEmpty() && row.useCount > 0 && row.deletionVersion >= 0)
        require((row.deletedAt == null) == (row.expiresAt == null))
        require(row.deletedAt == null || (row.deletionVersion > 0 && row.expiresAt!! >= row.deletedAt))
        require(CanonicalSign.encode(sign) == row.canonicalPayload)
        HistoryEntry(row.id, row.contentKey, sign, row.createdAt, row.lastShownAt, row.useCount, row.deletedAt)
    }
    private companion object { const val CAPACITY = 500 }
}
