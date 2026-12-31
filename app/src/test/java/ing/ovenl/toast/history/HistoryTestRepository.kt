package ing.ovenl.toast.history

import ing.ovenl.toast.data.*
import ing.ovenl.toast.model.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.*

/** A deterministic transaction port. Production Room race tests remain the durability authority. */
internal class HistoryTestRepository(initial: List<HistoryEntry> = emptyList()): HistoryRepository {
    val active = MutableStateFlow(initial)
    val tombstones = mutableMapOf<String, HistoryEntry>()
    var currentGeneration = 0L
    var clearCalls = 0
    var deleteCalls = 0
    var undoCalls = 0
    var showCalls = 0
    var undoMillis: Long? = null
    var clearGate: CompletableDeferred<Unit>? = null
    var deleteReturnGate: CompletableDeferred<Unit>? = null
    var undoReturnGate: CompletableDeferred<Unit>? = null
    var clearError: StorageError? = null
    var deleteError: StorageError? = null
    var undoError: StorageError? = null
    var readError: StorageError? = null
    var pointReadGate: CompletableDeferred<Unit>? = null
    var purgeCalls = 0
    var deletedVersion = 0L
    override fun observe(query: String): Flow<List<HistoryEntry>> = flow {
        pointReadGate?.await()
        readError?.let { throw StorageException(it) }
        emitAll(active.map { rows -> readError?.let { throw StorageException(it) }; rows.filter { it.sign.message.contains(query, ignoreCase = true) } })
    }
    override suspend fun generation() = currentGeneration
    override suspend fun show(sign: SignSnapshot, expectedGeneration: Long, now: Long): HistoryWrite {
        showCalls++
        if (expectedGeneration != currentGeneration) return HistoryWrite.CancelledByClear
        val old = (active.value + tombstones.values).find { it.sign == sign }
        val entry = old?.copy(lastShownAt = now, useCount = old.useCount + 1, deletedAt = null)
            ?: historyEntry("show-$showCalls", sign.message, now, sign.theme)
        tombstones.remove(entry.id)
        active.value = active.value.filterNot { it.id == entry.id } + entry
        return HistoryWrite.Saved(entry)
    }
    override suspend fun delete(id: String, now: Long, undoMillis: Long): UndoToken? {
        deleteCalls++; this.undoMillis = undoMillis
        deleteError?.let { throw StorageException(it) }
        val row = active.value.find { it.id == id } ?: return null
        tombstones[id] = row.copy(deletedAt = now)
        active.value = active.value.filterNot { it.id == id }
        val token = UndoToken(id, currentGeneration, now + undoMillis, ++deletedVersion)
        deleteReturnGate?.await()
        return token
    }
    override suspend fun undo(token: UndoToken, now: Long): UndoResult {
        undoCalls++
        undoError?.let { throw StorageException(it) }
        val result = when {
            token.generation != currentGeneration -> UndoResult.Invalidated
            now >= token.expiresAt -> UndoResult.Expired
            active.value.any { it.id == token.entryId } -> UndoResult.AlreadyActive
            tombstones[token.entryId] == null -> UndoResult.Invalidated
            else -> {
                active.value += tombstones.remove(token.entryId)!!.copy(deletedAt = null)
                UndoResult.Restored
            }
        }
        undoReturnGate?.await()
        return result
    }
    override suspend fun clear(): ClearResult {
        clearCalls++; clearGate?.await()
        clearError?.let { return ClearResult.Failed(it) }
        active.value = emptyList(); tombstones.clear(); currentGeneration++
        return ClearResult.Cleared(currentGeneration)
    }
    override suspend fun purgeExpired(now: Long) { purgeCalls++ }
}
internal fun historyEntry(id: String, message: String, shown: Long = 1, theme: ThemeSnapshot = ThemeSnapshot()) =
    HistoryEntry(id, "key-$id", SignSnapshot(message, theme), 0, shown, 1, null)
