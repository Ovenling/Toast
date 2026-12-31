package ing.ovenl.toast.themes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ing.ovenl.toast.data.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.isWellFormedUnicode
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.random.Random

sealed interface ControlValue {
    data class Color(val value: Long): ControlValue
    data class Number(val value: Float): ControlValue
    data class Choice(val value: String): ControlValue
    data class Toggle(val value: Boolean): ControlValue
}
enum class ThemeEditError { Hex, Value, LayerLimit, Storage, Name, Missing, Conflict }
data class ThemeEditorState(val original: ThemeSnapshot = ThemeCatalog.classic, val working: ThemeSnapshot = ThemeCatalog.classic,
    val personalThemes: List<PersonalTheme> = emptyList(), val selectedPersonalId: String? = null,
    val paused: Boolean = false, val canUndo: Boolean = false, val error: ThemeEditError? = null,
    val saving: Boolean = false, val loading: Boolean = true, val savedForEditor: PersonalTheme? = null,
    val customizationSource: ThemeSnapshot? = null, val customizationTarget: PersonalTheme? = null) {
    val customizationPersonalId get() = customizationTarget?.id
    val customizationName get() = customizationTarget?.name
    val supported get() = ThemeRenderer.supports(working)
    val displayName get() = personalThemes.firstOrNull { it.id == selectedPersonalId && it.snapshot == working }?.name ?: ThemeCatalog.nameOf(working)
    // Keep the source row frozen even if it is renamed, edited, or deleted elsewhere.
    val customizationDisplayName get() = if (customizationSource == null) displayName else
        customizationName ?: ThemeCatalog.nameOf(customizationSource)
    val custom get() = displayName == null
}

/** A deliberate ID wins. Appearance alone is a target only when exactly one row matches. */
internal fun matchingPersonalTheme(rows: List<PersonalTheme>, snapshot: ThemeSnapshot, preferredId: String? = null): PersonalTheme? =
    if (preferredId != null) rows.firstOrNull { it.id == preferredId && it.snapshot == snapshot }
    else rows.filter { it.snapshot == snapshot }.singleOrNull()

/** Suggest a readable unused copy name; names never resolve an update target. */
internal fun availablePersonalCopyName(sourceName: String, rows: List<PersonalTheme>): String {
    val base = sourceName.trim()
    require(base.isNotBlank() && isWellFormedUnicode(base))
    val used = rows.map { it.name.trim().lowercase() }.toSet()
    val stem = "$base copy"
    if (stem.lowercase() !in used) return stem
    var suffix = 2
    while ("$stem $suffix".lowercase() in used) suffix++
    return "$stem $suffix"
}

/** In-memory edit transaction, retained across configuration changes but never process restoration.
 * The draft and history are intentionally inaccessible here. Only the root can apply to the draft.
 */
class ThemeEditorViewModel(private val repository: PersonalThemeRepository, scope: CoroutineScope? = null,
    private val now: () -> Long = System::currentTimeMillis, private val newId: () -> String = { java.util.UUID.randomUUID().toString() }): ViewModel() {
    private val scope = scope ?: viewModelScope
    private val mutableState = MutableStateFlow(ThemeEditorState())
    val state: StateFlow<ThemeEditorState> = mutableState.asStateFlow()
    val playback = ThemePlayback()
    private var baseline = ThemeCatalog.classic
    private var originalPersonalId: String? = null
    private var originalPersonalSource: PersonalTheme? = null
    private var selectedPersonalSource: PersonalTheme? = null
    private var undo: ThemeSnapshot? = null
    private data class CustomizationStart(val snapshot: ThemeSnapshot, val personalId: String?, val source: PersonalTheme?)
    private var customizationStart: CustomizationStart? = null
    private var generation = 0L
    private var editRevision = 0L
    private var savedForEditorRequestId: String? = null
    private var observation: Job? = null
    private var hasPersonalObservation = false
    private var personalObservationRevision = 0L
    // A late first read matches the transaction's starting appearance, never its subsequent edits.
    private data class PendingPersonalMatch(val snapshot: ThemeSnapshot, val preferredId: String?, val original: Boolean)
    private var awaitingPersonalMatch: PendingPersonalMatch? = null
    init { retry() }
    fun retry() {
        observation?.cancel()
        observation = scope.launch {
            mutableState.update { it.copy(loading = true, error = null) }
            try { repository.observe().collect { themes ->
                hasPersonalObservation = true
                personalObservationRevision++
                val pendingMatch = awaitingPersonalMatch; awaitingPersonalMatch = null
                val matched = pendingMatch?.let { pending ->
                    if (pending.preferredId != null) themes.firstOrNull { it.id == pending.preferredId && it.snapshot == pending.snapshot }
                    else matchingPersonalTheme(themes, pending.snapshot)
                }
                if (matched != null) {
                    selectedPersonalSource = matched
                    if (pendingMatch?.original == true) { originalPersonalId = matched.id; originalPersonalSource = matched }
                    customizationStart = customizationStart?.let { start ->
                        if (start.snapshot == pendingMatch?.snapshot) start.copy(personalId = matched.id, source = matched) else start
                    }
                }
                mutableState.update { current -> current.copy(personalThemes = themes, loading = false,
                    selectedPersonalId = current.selectedPersonalId ?: matched?.id,
                    customizationTarget = current.customizationTarget ?: matched?.takeIf { current.customizationSource == pendingMatch?.snapshot }) }
            } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { mutableState.update { it.copy(loading = false, error = ThemeEditError.Storage) } }
        }
    }
    fun begin(snapshot: ThemeSnapshot) {
        val previous = state.value
        val preferredId = previous.selectedPersonalId.takeIf { previous.working == snapshot }
        val retained = selectedPersonalSource?.takeIf { it.id == previous.selectedPersonalId && it.snapshot == snapshot }
        val source = retained ?: matchingPersonalTheme(previous.personalThemes, snapshot, preferredId)
        val personalId = source?.id ?: preferredId
        awaitingPersonalMatch = if (!hasPersonalObservation || previous.loading)
            PendingPersonalMatch(snapshot, preferredId, original = true) else null
        selectedPersonalSource = source; originalPersonalSource = source; originalPersonalId = personalId
        generation++; baseline = snapshot; undo = null; customizationStart = null; playback.retry()
        mutableState.update { it.copy(original = snapshot, working = snapshot, selectedPersonalId = personalId, paused = false, canUndo = false,
            error = null, saving = false, savedForEditor = null, customizationSource = null, customizationTarget = null) }
    }
    fun select(snapshot: ThemeSnapshot, personalId: String? = null) {
        awaitingPersonalMatch = null
        // Only a deliberate catalog selection creates a new layout. Opening an existing
        // snapshot or choosing a saved personal theme must retain its exact appearance.
        val selected = if (personalId == null &&
            ThemeCatalog.presets.any { it.snapshot == snapshot && ThemeCatalog.variesPlacement(it) }) {
            // Match the editable seed range (exactly representable by its Float control).
            // Resolve even a random collision without an unbounded retry loop.
            var seed = Random.nextInt(16_777_216).toLong()
            val previousSeed = state.value.working.seed
            while (seed == snapshot.seed || seed == previousSeed) seed = (seed + 1) % 16_777_216
            snapshot.copy(seed = seed)
        } else snapshot
        selectedPersonalSource = state.value.personalThemes.firstOrNull { it.id == personalId && it.snapshot == selected }
        if (personalId != null && (!hasPersonalObservation || state.value.loading))
            awaitingPersonalMatch = PendingPersonalMatch(selected, personalId, original = false)
        generation++; baseline = selected; undo = null; playback.retry()
        mutableState.update { it.copy(working = selected, selectedPersonalId = personalId, canUndo = false, error = null, saving = false,
            savedForEditor = null, customizationSource = null, customizationTarget = null) }
    }
    fun beginCustomization() {
        val current = state.value
        val source = selectedPersonalSource?.takeIf { it.id == current.selectedPersonalId }
            ?: current.personalThemes.firstOrNull { it.id == current.selectedPersonalId && it.snapshot == current.working }
        customizationStart = CustomizationStart(current.working, current.selectedPersonalId, source)
        generation++
        mutableState.update { it.copy(customizationSource = it.working, customizationTarget = source,
            saving = false, savedForEditor = null, error = null) }
    }
    fun discardCustomization() {
        val start = customizationStart ?: CustomizationStart(state.value.original, originalPersonalId, originalPersonalSource)
        customizationStart = null; awaitingPersonalMatch = null; generation++; undo = null; baseline = start.snapshot; playback.retry()
        selectedPersonalSource = start.source
        mutableState.update { it.copy(working = start.snapshot, selectedPersonalId = start.personalId, canUndo = false,
            error = null, saving = false, savedForEditor = null, customizationSource = null, customizationTarget = null) }
    }
    /** Claim the current completion atomically; a queued UI effect cannot revive a canceled save. */
    fun consumeSavedForEditor(id: String): PersonalTheme? = mutableState.getAndUpdate {
        if (it.savedForEditor?.id == id) it.copy(savedForEditor = null) else it
    }.savedForEditor?.takeIf { it.id == id }
    fun set(controlId: String, value: ControlValue) {
        if (!state.value.supported) return
        try { change(ThemeControls.edited(state.value.working, controlId, value)) }
        catch (_: IllegalArgumentException) { mutableState.update { it.copy(error = if (controlId == "layers" && it.working.layers.size >= 8) ThemeEditError.LayerLimit else ThemeEditError.Value) } }
    }
    fun value(controlId: String): ControlValue = ThemeControls.value(state.value.working, controlId)
    fun setHex(controlId: String, hex: String): Boolean {
        val color = RgbaColor.parse(hex)
        if (color == null) {
            mutableState.update { it.copy(error = ThemeEditError.Hex) }; return false
        }
        set(controlId, ControlValue.Color(color))
        return state.value.error == null
    }
    private fun change(theme: ThemeSnapshot) {
        val changed = theme != state.value.working
        if (changed) { playback.retry(); editRevision++ }
        mutableState.update { it.copy(working = theme, error = null, savedForEditor = if (changed) null else it.savedForEditor) }
    }
    private fun reset(theme: ThemeSnapshot) {
        undo = state.value.working; change(theme); mutableState.update { it.copy(canUndo = true) }
    }
    fun resetSection(section: ThemeSection) {
        if (!state.value.supported) return
        val current = state.value.working
        val candidate = when (section) {
            ThemeSection.Text -> current.copy(textColor = baseline.textColor, typography = baseline.typography, layout = current.layout.copy(
                horizontal = baseline.layout.horizontal, vertical = baseline.layout.vertical, paddingDp = baseline.layout.paddingDp))
            ThemeSection.Background -> current.copy(rendererId = baseline.rendererId, rendererVersion = baseline.rendererVersion, palette = baseline.palette, seed = baseline.seed,
                layers = resetLayers(current.layers, baseline.layers) { it !is LayerSpec.Motifs })
            ThemeSection.Decorations -> current.copy(decoration = baseline.decoration,
                layout = current.layout.copy(borderWidthDp = baseline.layout.borderWidthDp, outlineWidthDp = baseline.layout.outlineWidthDp, shadowRadiusDp = baseline.layout.shadowRadiusDp),
                layers = resetLayers(current.layers, baseline.layers) { it is LayerSpec.Motifs })
            ThemeSection.Motion -> current.copy(motion = baseline.motion)
        }
        if (candidate.layers.size > 8) {
            mutableState.update { it.copy(error = ThemeEditError.LayerLimit) }; return
        }
        reset(candidate)
    }
    /** Replace only this section's slots; other-section layers retain their relative position.
     * Extra restored layers append, and the caller rejects capacity overflow without truncation.
     */
    private fun resetLayers(current: List<LayerSpec>, baseline: List<LayerSpec>, owns: (LayerSpec) -> Boolean): List<LayerSpec> {
        val restored = ArrayDeque(baseline.filter(owns))
        return current.mapNotNull { layer -> if (owns(layer)) restored.removeFirstOrNull() else layer } + restored
    }
    fun resetTheme() { if (state.value.supported) reset(baseline) }
    fun undoReset() { undo?.let { change(it) }; undo = null; mutableState.update { it.copy(canUndo = false) } }
    fun apply(): ThemeSnapshot { check(state.value.supported) { "Confirm Classic recovery before applying" }; return state.value.working }
    fun cancel() {
        awaitingPersonalMatch = null; customizationStart = null; generation++; undo = null; playback.setHostActive(false)
        selectedPersonalSource = originalPersonalSource
        mutableState.update { it.copy(working = it.original, selectedPersonalId = originalPersonalId,
            canUndo = false, saving = false, error = null, savedForEditor = null, customizationSource = null, customizationTarget = null) }
    }
    fun recoverClassic() { select(ThemeCatalog.classic) }
    fun pause(paused: Boolean) { mutableState.update { it.copy(paused = paused) } }
    suspend fun savePersonal(id: String?, name: String, selectForEditor: Boolean = false): PersonalTheme {
        val trimmedName = name.trim()
        if (trimmedName.isBlank() || !isWellFormedUnicode(trimmedName)) {
            mutableState.update { it.copy(error = ThemeEditError.Name) }; throw IllegalArgumentException("Name required")
        }
        val current = state.value
        check(current.supported && !current.saving)
        // A second queued click after commit, or a recreated caller, claims the same completion.
        current.savedForEditor?.takeIf { selectForEditor && it.snapshot == current.working &&
            it.name == trimmedName && id == savedForEditorRequestId }?.let { return it }
        val snapshot = current.working
        val token = generation
        val revision = editRevision
        val observationAtSave = personalObservationRevision
        val old = id?.let { key ->
            val target = current.customizationTarget?.takeIf { it.id == key }
            if (current.customizationSource != null) target
            else target ?: selectedPersonalSource?.takeIf { it.id == key } ?: current.personalThemes.firstOrNull { it.id == key }
        }
        if (id != null && old == null) {
            val result = if (current.personalThemes.any { it.id == id }) PersonalThemeUpdateResult.Conflict else PersonalThemeUpdateResult.Missing
            mutableState.update { it.copy(error = if (result == PersonalThemeUpdateResult.Missing) ThemeEditError.Missing else ThemeEditError.Conflict) }
            throw PersonalThemeUpdateException(result)
        }
        val timestamp = maxOf(now(), old?.updatedAt?.let { if (it == Long.MAX_VALUE) it else it + 1 } ?: Long.MIN_VALUE)
        val personal = PersonalTheme(id ?: newId(), trimmedName, snapshot, old?.createdAt ?: timestamp, timestamp)
        mutableState.update { it.copy(saving = true, error = null) }
        // The retained owner completes deliberate writes even if the dialog/Activity await is
        // cancelled. Both session and edit revision guard navigation and identity afterward.
        return scope.async {
            try {
                if (old == null) repository.save(personal) else {
                    val result = repository.update(old, personal)
                    if (result != PersonalThemeUpdateResult.Updated) throw PersonalThemeUpdateException(result)
                }
                val stillCurrent = token == generation && revision == editRevision
                if (stillCurrent) {
                    awaitingPersonalMatch = null; selectedPersonalSource = personal
                    if (selectForEditor) savedForEditorRequestId = id
                }
                mutableState.update {
                    val observed = it.personalThemes.firstOrNull { row -> row.id == personal.id }
                    // A successful write can return after a newer observation or edit. Never
                    // overwrite that row or recreate an already observed post-commit deletion.
                    val merge = stillCurrent && if (observed == null) personalObservationRevision == observationAtSave else observed == old
                    it.copy(personalThemes = if (merge) it.personalThemes.filterNot { row -> row.id == personal.id } + personal else it.personalThemes,
                        selectedPersonalId = if (stillCurrent) personal.id else it.selectedPersonalId,
                        customizationTarget = if (stillCurrent && it.customizationSource != null) personal else it.customizationTarget,
                        savedForEditor = if (selectForEditor && stillCurrent) personal else it.savedForEditor)
                }
                Result.success(personal)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (token == generation && revision == editRevision) mutableState.update { it.copy(error = when ((e as? PersonalThemeUpdateException)?.result) {
                    PersonalThemeUpdateResult.Missing -> ThemeEditError.Missing
                    PersonalThemeUpdateResult.Conflict -> ThemeEditError.Conflict
                    else -> ThemeEditError.Storage
                }) }
                Result.failure(e)
            } finally { if (token == generation) mutableState.update { it.copy(saving = false) } }
        }.await().getOrThrow()
    }
    suspend fun deletePersonal(id: String) {
        try {
            repository.delete(id)
            mutableState.update { it.copy(personalThemes = it.personalThemes.filterNot { row -> row.id == id }, selectedPersonalId = it.selectedPersonalId.takeUnless { key -> key == id }, error = null) }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { mutableState.update { it.copy(error = ThemeEditError.Storage) }; throw e }
    }
}
