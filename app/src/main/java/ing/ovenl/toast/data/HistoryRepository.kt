package ing.ovenl.toast.data

import ing.ovenl.toast.model.HistoryEntry
import ing.ovenl.toast.model.SignSnapshot
import kotlinx.coroutines.flow.Flow

enum class StorageError { Full, ReadFailure, WriteFailure, CorruptData, UnsupportedSchema, HistoryCapacityReserved }
/** Deliberately omits the original cause: parser/SQL errors can contain private payload excerpts. */
class StorageException(val category: StorageError) : java.io.IOException("Local storage: $category")

data class UndoToken(val entryId: String, val generation: Long, val expiresAt: Long, val deletionVersion: Long)
sealed interface HistoryWrite {
    data class Saved(val entry: HistoryEntry) : HistoryWrite
    data object CancelledByClear : HistoryWrite
    data class Failed(val category: StorageError) : HistoryWrite
}
enum class UndoResult { Restored, Expired, Invalidated, AlreadyActive }
sealed interface ClearResult {
    data class Cleared(val generation: Long) : ClearResult
    data class Failed(val category: StorageError) : ClearResult
}

/** Exceptions from reads/delete/Undo/purge are typed StorageException; flows never hide errors as an empty list. */
interface HistoryRepository {
    fun observe(query: String): Flow<List<HistoryEntry>>
    suspend fun generation(): Long
    suspend fun show(sign: SignSnapshot, expectedGeneration: Long, now: Long): HistoryWrite
    suspend fun delete(id: String, now: Long, undoMillis: Long): UndoToken?
    suspend fun undo(token: UndoToken, now: Long): UndoResult
    suspend fun clear(): ClearResult
    suspend fun purgeExpired(now: Long)
}
