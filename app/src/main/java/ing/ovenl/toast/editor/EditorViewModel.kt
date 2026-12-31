package ing.ovenl.toast.editor

import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ing.ovenl.toast.themes.ThemeCatalog
import ing.ovenl.toast.themes.ThemePlayback
import ing.ovenl.toast.themes.ThemeRenderer
import ing.ovenl.toast.DisplaySession
import ing.ovenl.toast.data.*
import ing.ovenl.toast.settings.newMessageTheme
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.*
import ing.ovenl.toast.text.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

sealed interface EditorError {
    data class SaveFailed(val category: StorageError): EditorError
    data object UnknownRenderer: EditorError
    data object CancelledByClear: EditorError
    data object HistoryShortcutUnavailable: EditorError
    data class FitFailed(val reason: FitFailure): EditorError
}
sealed interface EditorAction {
    data class Edit(val value: TextFieldValue): EditorAction
    data object RetryRecovery: EditorAction
    data object NewMessage: EditorAction
    data class ConfirmNewMessage(val confirmed:Boolean): EditorAction
    data object ClearText: EditorAction
    data object UndoClear: EditorAction
    data object Show: EditorAction
    data object RetrySave: EditorAction
    data object ShowWithoutSaving: EditorAction
    data object CancelShow: EditorAction
    data class SetSaveToHistory(val enabled: Boolean): EditorAction
    data class Restore(val entry: HistoryEntry): EditorAction
    data class ConfirmReplace(val replace: Boolean): EditorAction
    data class ApplyTheme(val theme: ThemeSnapshot): EditorAction
    data object ReturnToEditor: EditorAction
    data object DismissHistoryNotice: EditorAction
}
data class EditorState(
    val draft: Draft,
    val inputDecision: InputDecision,
    val fitResult: FitResult? = null,
    val showInFlight: Boolean = false,
    val pendingReplace: HistoryEntry? = null,
    val error: EditorError? = null,
    val displaySession: DisplaySession? = null,
    val value: TextFieldValue = TextFieldValue(draft.message),
    val hydrated: Boolean = false,
    val recoveryError: StorageError? = null,
    val readRecoveryError: StorageError? = null,
    val recoveryReading:Boolean = false,
    val canUndoClear: Boolean = false,
    val historyNoticeVisible: Boolean = true,
    val historyEnabled: Boolean = true,
    val pendingToken: Long? = null,
    val pendingSign: SignSnapshot? = null,
    val saving: Boolean = false,
    val warnsSmallType: Boolean = false,
    val newMessageDialogVisible:Boolean = false,
    /** Frozen default for new messages. Null while preferences are loading. */
    val newMessageDefaultTheme:ThemeSnapshot? = null,
    val openingHistoryShortcut: Boolean = false,
)
/** Configuration-retained editor. Never uses SavedState for message or session recovery. */
class EditorViewModel(
    private val drafts: DraftRepository,
    private val preferences: PreferencesRepository,
    private val history: HistoryRepository,
    private val boundaries: TextBoundaries,
    workScope: CoroutineScope? = null,
    private val now: () -> Long = System::currentTimeMillis,
): ViewModel() {
    private val scope = workScope ?: viewModelScope
    private val policy = InputPolicy()
    private val committer = DraftCommitter(drafts, scope)
    private var prefs = Preferences()
    private var edited = false
    private var committedEdited = false
    private var undo: Pair<Draft, TextFieldValue>? = null
    private var nextToken = 0L
    private var intentGeneration=0L
    private var reader:Job?=null
    val admissionProofs = CurrentSignProofs()
    val previewPlayback = ThemePlayback(diagnosticSurface = ing.ovenl.toast.themes.AnimationSurface.Editor)
    private var pending: Pending? = null
    private var shortcutLoad: Job? = null
    private data class Pending(
        val token: Long, val sign: SignSnapshot, val save: Boolean,
        var generation: Long? = null, var initialized: Boolean = false,
        var revision: Long? = null, var proof: AdmissionResult? = null,
        var saved: Boolean = false, var bypass: Boolean = false, var writing: Boolean = false,
        val onShown: (() -> Unit)? = null,
    )
    private val mutableState = MutableStateFlow(EditorState(Draft(java.util.UUID.randomUUID().toString(), "", ThemeCatalog.classic, true, 0), InputDecision.Rejected(listOf(InputError.BlankInput))))
    val state: StateFlow<EditorState> = mutableState.asStateFlow()
    init {
        scope.launch {
            committer.error.collect { error -> mutableState.update { it.copy(recoveryError=it.readRecoveryError ?: error) } }
        }
        readAndObserve()
    }
    /** Restart this owner's failed reader only; ToastApp coordinates it with Settings retry. */
    fun retryRecovery() {
        if(state.value.readRecoveryError!=null) readAndObserve()
    }
    private fun readAndObserve() {
        if(reader?.isActive==true) return
        mutableState.update { it.copy(recoveryReading=true) }
        reader=scope.launch {
            try {
                if(!state.value.hydrated) {
                    val initial=combine(preferences.preferences,drafts.draft) { p,d -> p to d }.first()
                    prefs=initial.first
                    val restored=initial.second.takeIf { prefs.draftRestoreEnabled }
                    // A retry/read can suspend. Committed edits and live IME/selection still win.
                    if(!committedEdited) {
                        val draft=restored ?: state.value.draft.copy(theme=prefs.newMessageTheme())
                        mutableState.update { it.copy(draft=draft,value=if(edited) it.value else TextFieldValue(draft.message),
                            inputDecision=if(edited) it.inputDecision else validate(TextFieldValue(draft.message))) }
                    }
                    mutableState.update { it.copy(hydrated=true,newMessageDefaultTheme=prefs.newMessageTheme()) }
                    if(committedEdited) persistCommitted()
                }
                preferences.preferences.collect { value ->
                    val enableRecovery=!prefs.draftRestoreEnabled && value.draftRestoreEnabled
                    prefs=value
                    mutableState.update { it.copy(historyEnabled=value.historyEnabled,historyNoticeVisible=!value.historyNoticeSeen,
                        newMessageDefaultTheme=value.newMessageTheme(),
                        readRecoveryError=null,recoveryError=committer.error.value,recoveryReading=false) }
                    if(enableRecovery) persistCommitted()
                }
            } catch(error:StorageException) {
                mutableState.update { it.copy(readRecoveryError=error.category,recoveryError=error.category,recoveryReading=false) }
            }
        }
    }
    fun onAction(action: EditorAction) {
        // A duplicate confirmation is not a newer intent. All other explicit actions supersede
        // a suspended New message, even when Clear/Undo or another edit returns to equal values.
        if(action is EditorAction.ConfirmNewMessage && !state.value.newMessageDialogVisible) return
        val intent=++intentGeneration
        when (action) {
            EditorAction.RetryRecovery -> retryRecovery()
            is EditorAction.Edit -> if (pending==null && state.value.displaySession==null) edit(action.value)
            EditorAction.NewMessage -> if(pending==null && state.value.displaySession==null && state.value.hydrated && state.value.readRecoveryError==null) mutableState.update { it.copy(newMessageDialogVisible=true) }
            is EditorAction.ConfirmNewMessage -> if(state.value.newMessageDialogVisible) {
                mutableState.update { it.copy(newMessageDialogVisible=false) }
                val selected=prefs
                if(action.confirmed) scope.launch {
                    try {
                        val theme=selected.newMessageTheme()
                        if(intentGeneration!=intent) return@launch
                        val draft=Draft(java.util.UUID.randomUUID().toString(),"",theme,true,now())
                        admissionProofs.forget()
                        undo=null; edited=true; committedEdited=true; previewPlayback.retry()
                        mutableState.update { it.copy(draft=draft,value=TextFieldValue(""),inputDecision=validate(TextFieldValue("")),fitResult=null,
                            pendingReplace=null,error=null,canUndoClear=false,warnsSmallType=false,
                            recoveryError=it.readRecoveryError ?: committer.error.value) }
                        persistCommitted()
                    } catch(error:StorageException) {
                        if(intentGeneration==intent) mutableState.update { it.copy(recoveryError=error.category) }
                    }
                }
            }
            EditorAction.ClearText -> if (pending==null) {
                undo=state.value.draft to state.value.value
                edit(TextFieldValue(""), clearUndo=false)
                mutableState.update { it.copy(canUndoClear=true) }
            }
            EditorAction.UndoClear -> if (pending==null) undo?.let { (draft,value) ->
                admissionProofs.forget()
                undo=null; edited=true; committedEdited=true
                mutableState.update { it.copy(draft=draft,value=value,inputDecision=validate(value),fitResult=null,warnsSmallType=false,canUndoClear=false,error=null) }
                persistCommitted()
            }
            EditorAction.Show -> beginShow()
            EditorAction.RetrySave -> pending?.takeIf { state.value.error is EditorError.SaveFailed && !it.writing }?.let {
                mutableState.update { state -> state.copy(error=null) }
                if (!it.initialized) initialize(it) else progress(it)
            }
            EditorAction.ShowWithoutSaving -> pending?.takeIf { state.value.error is EditorError.SaveFailed || state.value.error==EditorError.CancelledByClear }?.let {
                it.bypass=true; it.initialized=true
                mutableState.update { state -> state.copy(error=null) }; progress(it)
            }
            EditorAction.CancelShow -> cancelShow()
            is EditorAction.SetSaveToHistory -> if (pending==null) {
                edited=true; committedEdited=true; mutableState.update { it.copy(draft=it.draft.copy(saveToHistory=action.enabled,updatedAt=now())) }; persistCommitted()
            }
            is EditorAction.Restore -> if (pending==null) {
                val current=state.value
                if ((current.value.text.isNotEmpty() || current.draft.theme!=(prefs.newMessageTheme())) && SignSnapshot(current.value.text,current.draft.theme)!=action.entry.sign)
                    mutableState.update { it.copy(pendingReplace=action.entry) }
                else restore(action.entry)
            }
            is EditorAction.ConfirmReplace -> state.value.pendingReplace?.let {
                mutableState.update { state -> state.copy(pendingReplace=null) }
                if(action.replace) restore(it)
            }
            is EditorAction.ApplyTheme -> if(pending==null && action.theme!=state.value.draft.theme) {
                if(action.theme.typography!=state.value.draft.theme.typography || action.theme.layout!=state.value.draft.theme.layout)
                    admissionProofs.forget()
                previewPlayback.retry()
                edited=true; committedEdited=true; mutableState.update { it.copy(draft=it.draft.copy(theme=action.theme,updatedAt=now()),fitResult=null,warnsSmallType=false,error=null) }; persistCommitted()
            }
            EditorAction.ReturnToEditor -> { cancelShow(); mutableState.update { it.copy(displaySession=null) } }
            EditorAction.DismissHistoryNotice -> scope.launch {
                try { preferences.update { it.copy(historyNoticeSeen=true) } }
                catch(error: StorageException) { mutableState.update { it.copy(recoveryError=error.category) } }
            }
        }
    }
    private fun validate(value: TextFieldValue) = policy.validate(value.text,value.composition!=null,boundaries)
    private fun edit(value: TextFieldValue, clearUndo: Boolean=true) {
        val previous=state.value.value
        val changed=value.text!=previous.text || value.composition!=previous.composition
        val committedChange=changed && value.composition==null
        if(changed) { admissionProofs.forget(); edited=true }
        if(committedChange) committedEdited=true
        if(clearUndo) undo=null
        val normalized=value.text.replace("\r\n","\n").replace('\r','\n')
        val sameCommittedText=value.composition==null && state.value.value.composition==null && normalized==state.value.draft.message
        mutableState.update { it.copy(value=value,inputDecision=validate(value),
            draft=if(committedChange) it.draft.copy(message=normalized,updatedAt=now()) else it.draft,
            fitResult=if(sameCommittedText) it.fitResult else null,warnsSmallType=if(sameCommittedText) it.warnsSmallType else false,error=null,canUndoClear=undo!=null) }
        if(committedChange) persistCommitted()
    }
    private fun persistCommitted() {
        val current=state.value
        if(!current.hydrated || !prefs.draftRestoreEnabled) return
        // The draft is the last committed candidate; composition is held only in value.
        val draft=current.draft
        scope.launch { committer.edited(draft) }
    }
    private fun restore(entry: HistoryEntry) {
        previewPlayback.retry()
        edited=true; committedEdited=true; undo=null
        val unchanged=state.value.inputDecision is InputDecision.Accepted && entry.sign==SignSnapshot(state.value.draft.message,state.value.draft.theme)
        if(!unchanged) admissionProofs.forget()
        val value=TextFieldValue(entry.sign.message,androidx.compose.ui.text.TextRange(entry.sign.message.length))
        mutableState.update { it.copy(draft=it.draft.copy(message=entry.sign.message,theme=entry.sign.theme,updatedAt=now()),
            value=value,inputDecision=validate(value),fitResult=if(unchanged) it.fitResult else null,warnsSmallType=if(unchanged) it.warnsSmallType else false,pendingReplace=null,canUndoClear=false,error=null) }
        persistCommitted()
    }
    fun previewResult(sign: SignSnapshot, result: AdmissionResult?) {
        val current=state.value
        if(!ThemeRenderer.supports(current.draft.theme) || current.inputDecision !is InputDecision.Accepted || sign!=SignSnapshot(current.draft.message,current.draft.theme)) return
        // A viewport refit is pending work, not a new feedback verdict. Removing its
        // warning/rejection changes the controls' height and can restart fitting forever.
        // Edits/theme changes clear feedback explicitly; Display still admits its own geometry.
        if(result==null) return
        mutableState.update { it.copy(fitResult=result.failure ?: result.layout?.let(FitResult::Fits), warnsSmallType=result.warnsSmallType) }
    }
    private fun beginShow() {
        val current=state.value
        if(pending!=null || current.openingHistoryShortcut || current.displaySession!=null || !current.hydrated || current.readRecoveryError!=null || current.inputDecision !is InputDecision.Accepted) return
        if(!ThemeRenderer.supports(current.draft.theme)) {
            mutableState.update { it.copy(error=EditorError.UnknownRenderer,fitResult=null) }; return
        }
        val sign=SignSnapshot(current.inputDecision.message,current.draft.theme)
        val request=Pending(++nextToken,sign,current.draft.saveToHistory && prefs.historyEnabled)
        prepareShow(request)
        initialize(request)
    }

    internal fun showHistoryShortcut(load: suspend () -> SignSnapshot?, onShown: () -> Unit) {
        ++intentGeneration
        cancelShow()
        mutableState.update {
            it.copy(openingHistoryShortcut = true, displaySession = null, pendingReplace = null, newMessageDialogVisible = false)
        }
        shortcutLoad = scope.launch {
            val sign = try { load() } catch (_: StorageException) { null }
            ensureActive()
            if (sign == null || !ThemeRenderer.supports(sign.theme) ||
                policy.validate(sign.message, composing = false, boundaries) !is InputDecision.Accepted
            ) {
                mutableState.update { it.copy(openingHistoryShortcut = false, error = EditorError.HistoryShortcutUnavailable) }
                return@launch
            }
            prepareShow(Pending(++nextToken, sign, save = false, initialized = true, onShown = onShown))
        }
    }

    private fun prepareShow(request: Pending) {
        pending = request
        mutableState.update { it.copy(showInFlight = true, pendingToken = request.token, pendingSign = request.sign, error = null) }
    }

    private fun initialize(request: Pending) {
        request.writing=true
        scope.launch {
            try {
                if(request.save && request.generation==null) request.generation=history.generation()
                try { committer.flush() } catch(error: StorageException) { mutableState.update { it.copy(recoveryError=error.category) } }
                if(pending!==request) return@launch
                request.initialized=true; request.writing=false; progress(request)
            } catch(error: StorageException) {
                request.writing=false
                if(pending===request) mutableState.update { it.copy(error=EditorError.SaveFailed(error.category),saving=false) }
            }
        }
    }
    /** Called whenever the authoritative final target changes, before scheduling its fit. */
    fun finalGeometryPending(token: Long, revision: Long) {
        val request=pending?.takeIf { it.token==token } ?: return
        if(request.revision?.let { revision<=it }==true) return
        request.revision=revision; request.proof=null
    }
    fun finalAdmission(token: Long, result: AdmissionResult) {
        val request=pending?.takeIf { it.token==token && it.revision==result.revision && it.sign==result.sign } ?: return
        if(!result.canShow || result.layout?.revision!=result.revision || result.layout.matches(request.sign).not()) {
            val reason=result.failure?.reason ?: FitFailure.UnsafeGeometry
            cancelShow(); mutableState.update { it.copy(error=EditorError.FitFailed(reason)) }; return
        }
        request.proof=result
        progress(request)
    }
    private fun progress(request: Pending) {
        if(pending!==request || request.writing || !request.initialized || request.proof==null || state.value.error!=null) return
        if(!request.save || request.saved || request.bypass) {
            val layout=request.proof!!.layout!!
            val session=DisplaySession(sign=request.sign,id=-request.token,layout=layout)
            pending=null
            mutableState.update { it.copy(showInFlight=false,pendingToken=null,pendingSign=null,saving=false,displaySession=session,openingHistoryShortcut=false) }
            request.onShown?.invoke()
            return
        }
        request.writing=true
        mutableState.update { it.copy(saving=true) }
        scope.launch {
            val result=history.show(request.sign,requireNotNull(request.generation),now())
            request.writing=false
            if(pending!==request) return@launch
            mutableState.update { it.copy(saving=false) }
            when(result) {
                is HistoryWrite.Saved -> { request.saved=true; progress(request) }
                is HistoryWrite.Failed -> mutableState.update { it.copy(error=EditorError.SaveFailed(result.category)) }
                HistoryWrite.CancelledByClear -> mutableState.update { it.copy(error=EditorError.CancelledByClear) }
            }
        }
    }
    private fun cancelShow() {
        shortcutLoad?.cancel()
        shortcutLoad=null
        pending=null
        mutableState.update { it.copy(showInFlight=false,pendingToken=null,pendingSign=null,error=null,saving=false,openingHistoryShortcut=false) }
    }
    override fun onCleared() { admissionProofs.forget(); super.onCleared() }
    fun background() { scope.launch { try { committer.flush() } catch(error: StorageException) { mutableState.update { it.copy(recoveryError=error.category) } } } }
}
