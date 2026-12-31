package ing.ovenl.toast.data

import ing.ovenl.toast.model.FavoriteEntry
import ing.ovenl.toast.model.SignSnapshot
import kotlinx.coroutines.flow.Flow

data class FavoriteUndoToken(val entryId: String, val expiresAt: Long, val deletionVersion: Long)

/** Uncapped saved snapshots. Only explicit individual deletion removes an entry.
 * Reads and writes surface typed StorageException; failures never look like an empty collection.
 */
interface FavoritesRepository {
    fun observe(query: String): Flow<List<FavoriteEntry>>
    /** Returns the original entry unchanged when this exact message and theme were already saved. */
    suspend fun add(sign: SignSnapshot, now: Long): FavoriteEntry
    /** Hides a saved copy immediately; only this exact removal can be undone before expiry. */
    suspend fun delete(id: String, now: Long, undoMillis: Long): FavoriteUndoToken?
    suspend fun undo(token: FavoriteUndoToken, now: Long): UndoResult
    /** Cleans up explicit removals only; active favorites never expire. */
    suspend fun purgeExpired(now: Long)
}
