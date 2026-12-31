package ing.ovenl.toast.favorites

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ing.ovenl.toast.data.*
import ing.ovenl.toast.editor.EditorState
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.*
import ing.ovenl.toast.text.TextBoundaries
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class FavoritesUiState(
    val entries: List<FavoriteEntry> = emptyList(),
    val query: String = "",
    val loading: Boolean = true,
    val savedSigns: Set<SignSnapshot> = emptySet(),
    val savingSigns: Set<SignSnapshot> = emptySet(),
    val readError: StorageError? = null,
    val saveError: StorageError? = null,
    val busyIds: Set<String> = emptySet(),
    val undoToken: FavoriteUndoToken? = null,
    val undoInFlight: Boolean = false,
    val undoError: StorageError? = null,
    val cleanupError: StorageError? = null,
    val notice: FavoriteNotice? = null,
    val deleteError: StorageError? = null,
)

enum class FavoriteNotice { Removed, Restored, UndoExpired, UndoUnavailable, AlreadySaved }

/** Favorites never invoke History retention, deletion, recency or Show. */
class FavoritesViewModel(
    private val favorites: FavoritesRepository,
    private val onRestore: (FavoriteEntry) -> Unit,
    private val boundaries: TextBoundaries,
    workScope: CoroutineScope? = null,
    private val undoTimeoutMillis: (Long) -> Long = { it },
    private val now: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private val scope = workScope ?: viewModelScope
    private val mutableState = MutableStateFlow(FavoritesUiState())
    val state: StateFlow<FavoritesUiState> = mutableState.asStateFlow()
    private var activeEntries = emptyList<FavoriteEntry>()
    private var observer: Job? = null
    private var observerVersion = 0L
    private var failedSave: SignSnapshot? = null
    private val saving = mutableSetOf<SignSnapshot>()
    private val policy = InputPolicy()
    private val deleting = mutableMapOf<String, SignSnapshot>()
    private var nextDeleteRequest = 0L
    private var undoOwner = 0L
    private var undoEntry: FavoriteEntry? = null
    private var expiry: Job? = null
    private data class DeleteRequest(val id: String, val offerUndo: Boolean)
    private var failedDelete: DeleteRequest? = null

    init { observe(); purge() }

    private fun observe() {
        observer?.cancel()
        val version = ++observerVersion
        observer = scope.launch {
            try {
                favorites.observe("").collect { rows ->
                    if (version != observerVersion) return@collect
                    activeEntries = rows.sortedWith(compareByDescending<FavoriteEntry> { it.createdAt }.thenBy { it.id })
                    publish()
                    val token = state.value.undoToken
                    if (token != null && !state.value.undoInFlight && activeEntries.any { it.id == token.entryId }) {
                        clearUndo(FavoriteNotice.AlreadySaved)
                    }
                    // A validated durable observation can acknowledge a save that another owner
                    // completed after this owner's failure, without issuing a duplicate write.
                    reconcileFailedSave()
                    reconcileFailedDelete()
                    mutableState.update { it.copy(loading = false, readError = null) }
                }
            } catch (error: StorageException) {
                if (version == observerVersion) mutableState.update { it.copy(loading = false, readError = error.category) }
            }
        }
    }
    private fun publish() {
        mutableState.update { old -> old.copy(
            entries = activeEntries.filter { it.sign.message.contains(old.query, ignoreCase = true) },
            savedSigns = activeEntries.mapTo(mutableSetOf()) { it.sign },
        ) }
    }
    fun search(query: String) {
        mutableState.update { it.copy(query = query) }
        publish()
    }
    /** Snapshot and IME eligibility are captured synchronously at the user's favorite click. */
    fun saveEditor(editor: EditorState) {
        if (!editor.hydrated || editor.readRecoveryError != null || editor.showInFlight ||
            editor.value.composition != null || editor.inputDecision !is InputDecision.Accepted) return
        toggle(SignSnapshot(editor.inputDecision.message, editor.draft.theme))
    }
    fun save(sign: SignSnapshot) {
        val current = state.value
        if (current.loading || current.readError != null || sign in current.savedSigns || sign in saving || sign in deleting.values || current.undoInFlight ||
            policy.validate(sign.message, false, boundaries) !is InputDecision.Accepted) return
        saving.add(sign)
        publishBusy()
        scope.launch {
            try {
                val row = favorites.add(sign, now())
                // Only a committed receipt changes membership. Cancel the pre-write reader so a
                // queued old snapshot cannot overwrite this acknowledged save.
                activeEntries = (activeEntries.filterNot { it.id == row.id } + row)
                    .sortedWith(compareByDescending<FavoriteEntry> { it.createdAt }.thenBy { it.id })
                publish()
                if (state.value.undoToken?.entryId == row.id) clearUndo(FavoriteNotice.AlreadySaved)
                if (failedSave == sign) {
                    failedSave = null
                    mutableState.update { it.copy(saveError = null) }
                }
                observe()
            } catch (error: StorageException) {
                // Another owner may have saved the identical sign while this call suspended.
                // Its validated durable observation wins over this redundant write's failure.
                if (sign !in state.value.savedSigns) {
                    failedSave = sign
                    mutableState.update { it.copy(saveError = error.category) }
                }
                reconcileFailedSave()
            } finally {
                saving.remove(sign)
                publishBusy()
            }
        }
    }
    fun retryRead() {
        if (state.value.readError == null) return
        mutableState.update { it.copy(loading = true) }
        observe()
    }
    private fun reconcileFailedSave() {
        if (failedSave == null || failedSave !in state.value.savedSigns) return
        failedSave = null
        mutableState.update { it.copy(saveError = null) }
    }
    /** Retry always belongs to the failed frozen sign, regardless of later editor changes. */
    fun retrySave() {
        reconcileFailedSave()
        failedSave?.let(::save)
    }
    /** Editor and History toggle only the exact clicked snapshot, without removal feedback. */
    fun toggle(sign: SignSnapshot) {
        if (state.value.loading || state.value.readError != null || sign in saving ||
            sign in deleting.values || state.value.undoInFlight) return
        val saved = activeEntries.firstOrNull { it.sign == sign }
        if (saved == null) save(sign) else remove(DeleteRequest(saved.id, offerUndo = false))
    }
    fun restore(id: String) {
        if (id in deleting) return
        activeEntries.find { it.id == id }?.let(onRestore)
    }
    private fun publishBusy() {
        mutableState.update { it.copy(busyIds = deleting.keys.toSet(),
            savingSigns = saving + deleting.values + if (it.undoInFlight) listOfNotNull(undoEntry?.sign) else emptyList()) }
    }
    fun requestDelete(id: String) {
        remove(DeleteRequest(id, offerUndo = true))
    }
    private fun remove(deletion: DeleteRequest) {
        val id = deletion.id
        val entry = activeEntries.find { it.id == id } ?: return
        if (state.value.undoInFlight || id in deleting || entry.sign in saving) return
        deleting[id] = entry.sign
        val request = ++nextDeleteRequest
        publishBusy()
        scope.launch {
            try {
                val timeout = if (deletion.offerUndo) undoTimeoutMillis(BASE_UNDO_MILLIS).coerceAtLeast(BASE_UNDO_MILLIS) else 0L
                val token = favorites.delete(id, now(), timeout)
                // Every committed receipt updates membership, regardless of which request owns Undo.
                activeEntries = activeEntries.filterNot { it.id == id }
                publish()
                if (failedDelete?.id == id) {
                    failedDelete = null
                    mutableState.update { it.copy(deleteError = null) }
                }
                if (token != null && deletion.offerUndo && request >= undoOwner) {
                    if (now() < token.expiresAt) {
                        undoOwner = request
                        undoEntry = entry
                        mutableState.update { it.copy(undoToken = token, notice = FavoriteNotice.Removed, undoError = null) }
                        scheduleExpiry(token)
                    } else {
                        // A late receipt has no action to offer and cannot consume an older
                        // still-valid accessibility-extended receipt.
                        if (state.value.undoToken == null) clearUndo(null)
                        purge()
                    }
                }
                if (!deletion.offerUndo) purge()
                // Cancel queued pre-transaction observations before accepting the new durable reader.
                observe()
            } catch (error: StorageException) {
                // Another owner may have removed this row while this write was suspended.
                // A validated durable observation takes precedence over a redundant failed write.
                if (activeEntries.any { it.id == id }) {
                    failedDelete = deletion
                    mutableState.update { it.copy(deleteError = error.category) }
                }
                reconcileFailedDelete()
            } finally {
                deleting.remove(id)
                publishBusy()
            }
        }
    }
    private fun reconcileFailedDelete() {
        val id = failedDelete?.id ?: return
        if (activeEntries.any { it.id == id }) return
        failedDelete = null
        mutableState.update { it.copy(deleteError = null) }
    }
    fun retryDelete() {
        reconcileFailedDelete()
        failedDelete?.let(::remove)
        if (state.value.cleanupError != null) purge()
    }
    private fun clearUndo(notice: FavoriteNotice?) {
        expiry?.cancel()
        undoEntry = null
        mutableState.update { it.copy(undoToken = null, undoError = null, notice = notice) }
    }
    private fun scheduleExpiry(token: FavoriteUndoToken) {
        expiry?.cancel()
        expiry = scope.launch {
            delay((token.expiresAt - now()).coerceAtLeast(0))
            if (state.value.undoToken == token && !state.value.undoInFlight) {
                // Do not cancel this coroutine before its maintenance launch below.
                undoEntry = null
                mutableState.update { it.copy(undoToken = null, undoError = null, notice = null) }
            }
            purge()
        }
    }
    fun undo() {
        val current = state.value
        val token = current.undoToken ?: return
        val entry = undoEntry ?: return
        if (current.undoInFlight || deleting.isNotEmpty() || saving.isNotEmpty()) return
        val clickedAt = now()
        if (clickedAt >= token.expiresAt) { clearUndo(null); purge(); return }
        expiry?.cancel() // A timely Undo must not race its own expiry cleanup while committing.
        undoOwner = ++nextDeleteRequest
        mutableState.update { it.copy(undoInFlight = true, undoError = null) }
        publishBusy()
        scope.launch {
            try {
                val result = favorites.undo(token, clickedAt)
                if (result == UndoResult.Restored || result == UndoResult.AlreadyActive) {
                    activeEntries = (activeEntries.filterNot { it.id == entry.id } + entry)
                        .sortedWith(compareByDescending<FavoriteEntry> { it.createdAt }.thenBy { it.id })
                    publish()
                }
                clearUndo(when (result) {
                    UndoResult.Restored -> FavoriteNotice.Restored
                    UndoResult.AlreadyActive -> FavoriteNotice.AlreadySaved
                    UndoResult.Expired -> null
                    UndoResult.Invalidated -> FavoriteNotice.UndoUnavailable
                })
                observe()
            } catch (error: StorageException) {
                mutableState.update { it.copy(undoError = error.category) }
                scheduleExpiry(token)
            } finally {
                mutableState.update { it.copy(undoInFlight = false) }
                publishBusy()
            }
        }
    }
    private fun purge() {
        scope.launch {
            try {
                favorites.purgeExpired(now())
                mutableState.update { it.copy(cleanupError = null) }
            } catch (error: StorageException) {
                mutableState.update { it.copy(cleanupError = error.category) }
            }
        }
    }
    private companion object { const val BASE_UNDO_MILLIS = 3_000L }

}

/** Only adapts the existing guarded Editor restore command; this row is never written to History. */
internal fun FavoriteEntry.asHistoryEntry() = HistoryEntry(id, key, sign, createdAt, createdAt, 0, null)
