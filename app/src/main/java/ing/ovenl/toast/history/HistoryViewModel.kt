package ing.ovenl.toast.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ing.ovenl.toast.data.*
import ing.ovenl.toast.model.HistoryEntry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class HistoryUiState(
    val entries: List<HistoryEntry> = emptyList(), val query: String = "", val clearCount: Int = 0,
    val clearDialogVisible: Boolean = false, val clearInFlight: Boolean = false,
    val undoToken: UndoToken? = null, val error: StorageError? = null,
    val loading: Boolean = true, val busyIds: Set<String> = emptySet(), val undoInFlight: Boolean = false,
    val notice: HistoryNotice? = null,
)
enum class HistoryNotice { Deleted, Cleared, DeletionUndone, UndoExpired, UndoUnavailable, AlreadyActive }

/** Retained presentation state; SQLite remains the authority for every mutation and generation. */
class HistoryViewModel(
    private val history: HistoryRepository, private val onRestore: (HistoryEntry) -> Unit,
    workScope: CoroutineScope? = null, private val now: () -> Long = System::currentTimeMillis,
    private val undoTimeoutMillis: (Long) -> Long = { it },
): ViewModel() {
    private val scope = workScope ?: viewModelScope
    private val mutableState = MutableStateFlow(HistoryUiState())
    val state: StateFlow<HistoryUiState> = mutableState.asStateFlow()
    private var activeEntries = emptyList<HistoryEntry>()
    private var observer: Job? = null
    private var observerVersion = 0L
    private var generation: Long? = null
    private var mutationEpoch = 0L
    private var nextDeleteRequest = 0L
    private var undoOwner = 0L
    private var observationError: StorageError? = null
    private var expiry: Job? = null
    private var failedAction: (() -> Unit)? = null
    private var errorBeforeClear: StorageError? = null
    private val deleting = mutableSetOf<String>()

    init { observe(); purge() }

    private fun observe() {
        observer?.cancel()
        val version = ++observerVersion
        observer = scope.launch {
            try {
                val initialGeneration = history.generation()
                if (version != observerVersion) return@launch
                updateGeneration(initialGeneration)
                history.observe("").collect { rows ->
                    var source = rows
                    var currentGeneration = history.generation()
                    // A snapshot queued before an external clear cannot be published in its new generation.
                    if (generation != currentGeneration) {
                        do {
                            val before = currentGeneration
                            source = history.observe("").first()
                            currentGeneration = history.generation()
                        } while (before != currentGeneration)
                    }
                    if (version != observerVersion) return@collect
                    updateGeneration(currentGeneration)
                    val previousReadError = observationError
                    observationError = null
                    if (previousReadError != null) mutableState.update { it.copy(error = if (it.error == previousReadError && !it.clearDialogVisible) null else it.error) }
                    activeEntries = source.filter { it.deletedAt == null }
                        .sortedWith(compareByDescending<HistoryEntry> { it.lastShownAt }.thenByDescending { it.createdAt }.thenBy { it.id })
                    publishEntries()
                    mutableState.update { it.copy(loading = false) }
                }
            } catch (error: StorageException) {
                if (version == observerVersion) {
                    observationError = error.category
                    mutableState.update { it.copy(loading = false) }
                    fail(error.category) { observe() }
                }
            }
        }
    }
    private fun updateGeneration(value: Long) {
        if (generation != null && generation != value) {
            mutationEpoch++
            expiry?.cancel()
            val hadUndo = state.value.undoToken != null
            mutableState.update { it.copy(undoToken = null, undoInFlight = false,
                notice = if (hadUndo) HistoryNotice.UndoUnavailable else it.notice) }
        }
        generation = value
    }
    private fun publishEntries() {
        mutableState.update { old -> old.copy(entries = activeEntries.filter { it.sign.message.contains(old.query, ignoreCase = true) }, clearCount = activeEntries.size) }
    }
    fun search(query: String) {
        mutableState.update { it.copy(query = query) }
        publishEntries()
    }
    fun restore(id: String) {
        if (state.value.clearInFlight || id in deleting) return
        activeEntries.find { it.id == id }?.let(onRestore)
    }
    fun delete(id: String) {
        if (state.value.clearInFlight || state.value.undoInFlight || !deleting.add(id)) return
        if (activeEntries.none { it.id == id }) { deleting.remove(id); return }
        val epoch = mutationEpoch
        val request = ++nextDeleteRequest
        mutableState.update { it.copy(busyIds = deleting.toSet(), error = null) }
        scope.launch {
            try {
                val token = history.delete(id, now(), undoTimeoutMillis(BASE_UNDO_MILLIS).coerceAtLeast(BASE_UNDO_MILLIS))
                if (!currentDelete(epoch, request) || token == null) return@launch
                publishDeletion(token, epoch, request)
            } catch (error: StorageException) {
                if (epoch == mutationEpoch) fail(error.category) { delete(id) }
            } finally {
                deleting.remove(id)
                mutableState.update { it.copy(busyIds = deleting.toSet()) }
            }
        }
    }
    // Requests that fail never acquire Undo ownership or suppress another transaction's receipt.
    private fun currentDelete(epoch: Long, request: Long) = epoch == mutationEpoch && request >= undoOwner
    private suspend fun publishDeletion(token: UndoToken, epoch: Long, request: Long) {
        if (!currentDelete(epoch, request)) return
        try {
            val currentGeneration = history.generation()
            if (!currentDelete(epoch, request)) return
            if (currentGeneration != token.generation) {
                updateGeneration(currentGeneration)
                mutableState.update { it.copy(notice = HistoryNotice.UndoUnavailable) }
                return
            }
            if (now() >= token.expiresAt) {
                if (state.value.undoToken == null) mutableState.update { it.copy(notice = null) }
                purge(); return
            }
            undoOwner = request
            // A successful receipt already supports Undo. Whole-list corruption must not hide that action.
            mutableState.update { it.copy(undoToken = token, notice = HistoryNotice.Deleted,
                error = if (it.clearDialogVisible || it.error != null) it.error else observationError) }
            scheduleExpiry(token)
            // Optional refresh must not delay availability of this successful transaction's Undo.
            scope.launch { checkReactivation(token, epoch, request) }
        } catch (error: StorageException) {
            if (currentDelete(epoch, request)) retryReceipt(error.category, token, epoch, request)
        }
    }
    private suspend fun checkReactivation(token: UndoToken, epoch: Long, request: Long) {
        try {
            val activeNow = history.observe("").first()
            val finalGeneration = history.generation()
            if (!currentDelete(epoch, request) || state.value.undoToken != token) return
            if (finalGeneration != token.generation) {
                updateGeneration(finalGeneration)
                mutableState.update { it.copy(notice = HistoryNotice.UndoUnavailable) }
                return
            }
            if (activeNow.any { it.id == token.entryId }) {
                mutableState.update { it.copy(undoToken = null, notice = HistoryNotice.AlreadyActive) }
                expiry?.cancel()
            }
            // A completed optional read cannot consume another row's reported failure/Retry.
            if (state.value.error == null && errorBeforeClear == null)
                failedAction = if (observationError == null) null else ({ observe() })
        } catch (error: StorageException) {
            if (currentDelete(epoch, request)) retryReceipt(error.category, token, epoch, request)
        }
    }
    private fun retryReceipt(error: StorageError, token: UndoToken, epoch: Long, request: Long) {
        // Preserve a reported transaction failure's Retry rather than replace it with optional refresh work.
        if ((state.value.error != null || errorBeforeClear != null) && failedAction != null) return
        // The deletion already committed. Its receipt remains available while the list refresh is retried.
        fail(error) {
            observe()
            scope.launch { publishDeletion(token, epoch, request) }
        }
    }

    private fun scheduleExpiry(token: UndoToken) {
        expiry?.cancel()
        expiry = scope.launch {
            delay((token.expiresAt - now()).coerceAtLeast(0))
            if (state.value.undoToken == token && !state.value.undoInFlight) {
                mutableState.update { it.copy(undoToken = null, notice = null) }
            }
            purge()
        }
    }
    fun undo() {
        val current = state.value
        val token = current.undoToken ?: return
        if (current.clearInFlight || current.undoInFlight || deleting.isNotEmpty()) return
        val clickedAt = now()
        if (clickedAt >= token.expiresAt) {
            mutableState.update { it.copy(undoToken = null, notice = null) }; purge(); return
        }
        expiry?.cancel() // A timely Undo owns its receipt while the storage transaction waits.
        val epoch = mutationEpoch
        undoOwner = ++nextDeleteRequest // An explicit Undo consumes the receipt and invalidates its optional read.
        mutableState.update { it.copy(undoInFlight = true, error = if (it.clearDialogVisible) it.error else observationError) }
        scope.launch {
            try {
                val result = history.undo(token, clickedAt)
                if (epoch != mutationEpoch) return@launch
                expiry?.cancel()
                failedAction = if (observationError == null) null else ({ observe() })
                mutableState.update { it.copy(undoToken = null, undoInFlight = false,
                    error = if (it.clearDialogVisible) it.error else observationError, notice = when (result) {
                    UndoResult.Restored -> HistoryNotice.DeletionUndone
                    UndoResult.Expired -> null
                    UndoResult.Invalidated -> HistoryNotice.UndoUnavailable
                    UndoResult.AlreadyActive -> HistoryNotice.AlreadyActive
                }) }
            } catch (error: StorageException) {
                if (epoch == mutationEpoch) {
                    mutableState.update { it.copy(undoInFlight = false) }
                    fail(error.category) { undo() }
                    scheduleExpiry(token)
                }
            }
        }
    }
    fun requestClear() {
        if (state.value.clearDialogVisible || state.value.clearInFlight || state.value.clearCount == 0) return
        errorBeforeClear = state.value.error
        mutableState.update { it.copy(clearDialogVisible = true, error = null) }
    }
    fun cancelClear() {
        if (!state.value.clearDialogVisible || state.value.clearInFlight) return
        mutableState.update { it.copy(clearDialogVisible = false, error = errorBeforeClear) }
        errorBeforeClear = null
    }
    /** The only presentation entry point allowed to call clear. Each success consumes its modal. */
    fun confirmClear() {
        if (!state.value.clearDialogVisible || state.value.clearInFlight) return
        mutableState.update { it.copy(clearInFlight = true, error = null) }
        scope.launch {
            when (val result = history.clear()) {
                is ClearResult.Failed -> {
                    mutableState.update { it.copy(clearInFlight = false, error = result.category) }
                }
                is ClearResult.Cleared -> {
                    mutationEpoch++
                    generation = result.generation
                    expiry?.cancel(); observer?.cancel(); ++observerVersion
                    activeEntries = emptyList(); failedAction = null; errorBeforeClear = null
                    mutableState.update { it.copy(entries = emptyList(), clearCount = 0,
                        clearDialogVisible = false, clearInFlight = false, undoToken = null,
                        undoInFlight = false, notice = HistoryNotice.Cleared, error = null) }
                    // New observations originate after commit; cancelled pre-clear emissions cannot revive rows.
                    observe()
                }
            }
        }
    }
    fun retry() {
        if (state.value.clearInFlight) return
        if (state.value.clearDialogVisible) { confirmClear(); return }
        if (state.value.error == null) return
        val action = failedAction ?: return
        failedAction = null
        mutableState.update { it.copy(error = null) }
        action()
    }
    private fun fail(error: StorageError, retry: () -> Unit) {
        failedAction = retry
        if (state.value.clearDialogVisible) errorBeforeClear = error
        else mutableState.update { it.copy(error = error) }
    }
    /** Startup and Undo expiry are safe local maintenance passes, never a background service. */
    private fun purge() {
        val epoch = mutationEpoch
        scope.launch {
            try { history.purgeExpired(now()) }
            catch (error: StorageException) { if (epoch == mutationEpoch) fail(error.category) { purge() } }
        }
    }
    private companion object { const val BASE_UNDO_MILLIS = 3_000L }
}
