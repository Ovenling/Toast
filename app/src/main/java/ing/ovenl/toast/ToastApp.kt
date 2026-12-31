package ing.ovenl.toast

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import ing.ovenl.toast.model.Destination
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.text.AdmissionResult
import ing.ovenl.toast.text.TextBoundaries
import ing.ovenl.toast.display.*
import ing.ovenl.toast.editor.*
import ing.ovenl.toast.history.*
import ing.ovenl.toast.favorites.*
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.themes.*
import ing.ovenl.toast.settings.*
import ing.ovenl.toast.ui.ToastChrome
import ing.ovenl.toast.ui.ToastChromeTheme

/** A live, admitted session is deliberately not SavedState or a persisted route.
 */
data class DisplaySession(val sign: SignSnapshot,val motionPaused: Boolean=false,val id: Long=0L,val layout: ing.ovenl.toast.text.VerifiedLayout?=null,val playback: ThemePlayback=ThemePlayback(diagnosticSurface=AnimationSurface.Fullscreen))

class ToastNavigationState: ViewModel() {
    private var nextSessionId=0L
    var preparationId by mutableStateOf<Long?>(null)
        private set
    fun prepare(token:Long?) { preparationId=token?.let { -it } }
    fun activate(value:DisplaySession) {
        if(session?.id==value.id) return
        session=value; destination=Destination.Display; preparationId=null; editorExplanation=null
    }
    private val orientationMemory=SessionOrientationMemory()
    var destination by mutableStateOf(Destination.Editor)
        private set
    var session by mutableStateOf<DisplaySession?>(null)
        private set
    var editorExplanation by mutableStateOf<String?>(null)
        private set
    fun show(admission: AdmissionResult): Boolean {
        if(!admission.canShow || !ThemeRenderer.supports(admission.sign.theme)) return false
        session=DisplaySession(admission.sign,id=++nextSessionId)
        orientationMemory.bind(null)
        editorExplanation=null
        destination=Destination.Display
        return true
    }
    internal fun orientationContext(displayId: Int): OrientationContext? =
        (session?.takeIf { destination==Destination.Display }?.id ?: preparationId)?.let { OrientationContext(it,displayId) }
    internal fun orientationSeed(context: OrientationContext?): Int? = orientationMemory.bind(context)
    internal fun retainPhysicalOrientation(context: OrientationContext,degrees: Int): Boolean =
        orientationContext(context.displayId)==context && orientationMemory.record(context,degrees)
    fun openHistory() {
        if(destination==Destination.Editor && session==null && preparationId==null) destination=Destination.History
    }
    fun openFavorites() { if(destination==Destination.Editor && session==null && preparationId==null) destination=Destination.Favorites }
    fun openEditor() { if(destination in listOf(Destination.Favorites,Destination.History,Destination.Themes,Destination.ThemeEditor,Destination.Settings)) destination=Destination.Editor }
    fun openSettings() { if(destination==Destination.Editor && session==null && preparationId==null) destination=Destination.Settings }
    fun openThemes() { if(destination==Destination.Editor && session==null && preparationId==null) destination=Destination.Themes }
    fun customizeTheme() { if(destination==Destination.Themes) destination=Destination.ThemeEditor }
    fun browseThemes() { if(destination==Destination.ThemeEditor) destination=Destination.Themes }
    fun setMotionPaused(paused: Boolean) { session=session?.copy(motionPaused=paused) }
    fun exitDisplay(explanation: String?=null) {
        destination=Destination.Editor
        preparationId=null
        session=null
        orientationMemory.bind(null)
        editorExplanation=explanation
    }
}

/** The Editor VM owns only in-memory Show intent; the existing navigation VM owns live routing. */
@Composable
fun ToastApp(inputPolicy: InputPolicy,boundaries: TextBoundaries,
                  navigation: ToastNavigationState=remember { ToastNavigationState() },
                  physicalDegrees: Int?=null,windowDegrees: Int=0,orientationAvailable: Boolean=true,
                  active: Boolean=false,hingePx: Rect?=null,
                  onDestinationChanged: () -> Unit={},onExit: (String?) -> Unit={ navigation.exitDisplay(it) },
                  readFrameGeometry: ((Rect) -> DisplayGeometry)?=null,
                  editor: EditorViewModel?=null,preparationActive: Boolean=false,history: HistoryViewModel?=null,foregroundActive: Boolean=false,themes: ThemeEditorViewModel?=null,settings: SettingsViewModel?=null,favorites: FavoritesViewModel?=null) {
    val retainedEditor=editor ?: requireNotNull((LocalActivity.current as? MainActivity)?.editor) { "Provide the retained EditorViewModel" }
    val themeOwner=themes ?: (LocalActivity.current as? MainActivity)?.themes
    val state by retainedEditor.state.collectAsState()
    val favoritesOwner=favorites ?: (LocalActivity.current as? MainActivity)?.favorites
    val favoritesState=favoritesOwner?.state?.collectAsState()?.value
    val editorSign=(state.inputDecision as? ing.ovenl.toast.policy.InputDecision.Accepted)?.let { SignSnapshot(it.message,state.draft.theme) }
    val settingsOwner=settings ?: (LocalActivity.current as? MainActivity)?.settings
    val settingsState=settingsOwner?.state?.collectAsState()?.value
    LaunchedEffect(settingsState?.ready,settingsState?.readSuccessEpoch) {
        if(settingsState?.ready==true) retainedEditor.retryRecovery()
    }
    val personalState=themeOwner?.state?.collectAsState()?.value
    val personalThemes=personalState?.personalThemes.orEmpty()
    // Proof layouts survive Activity rotation; resolve their fonts from application context.
    val fitContext=androidx.compose.ui.platform.LocalContext.current.applicationContext
    val fitDensity=androidx.compose.ui.platform.LocalDensity.current
    val fitDirection=androidx.compose.ui.platform.LocalLayoutDirection.current
    val fitMeasurer=remember(fitContext,fitDensity,fitDirection) {
        androidx.compose.ui.text.TextMeasurer(androidx.compose.ui.text.font.createFontFamilyResolver(fitContext),
            fitDensity,fitDirection,cacheSize=0)
    }
    val admission=remember(fitMeasurer,fitContext,retainedEditor.admissionProofs) {
        ing.ovenl.toast.text.SignAdmission(ing.ovenl.toast.text.ComposeSignFitter(fitMeasurer,ing.ovenl.toast.text.FontResolver(fitContext)),retainedEditor.admissionProofs)
    }
    val keyboard=LocalSoftwareKeyboardController.current
    val preparing=state.showInFlight
    val openingHistoryShortcut=state.openingHistoryShortcut
    val token=state.pendingToken
    SideEffect {
        navigation.prepare(token)
        state.displaySession?.let(navigation::activate)
        onDestinationChanged()
    }
    LaunchedEffect(token) { if(token!=null) keyboard?.hide() }
    val leave:(String?)->Unit={ reason -> retainedEditor.onAction(EditorAction.ReturnToEditor); onExit(reason) }
    BackHandler(navigation.destination==Destination.Display || preparing || openingHistoryShortcut) { leave(null) }
    val session=navigation.session ?: state.displaySession
    val sign=state.pendingSign ?: session?.sign
    // Theme names are temporary preview content, not the user's current draft lineage.
    // Keep at most one frame for each owner, so browsing cannot replace or clear the
    // native portrait frame needed when returning to a still-warming GPU theme.
    val editorPreviewFrames=remember { PreviewFrames() }
    val themePreviewFrames=remember { PreviewFrames() }
    SideEffect {
        // Apply invalidation even while the editor is unmounted. A clear/composition or
        // actual message change must never leave a private earlier draft to resurrect.
        if(editorSign==null) editorPreviewFrames.forget()
        else editorPreviewFrames.retainOnlyMessage(editorSign.message)
    }
    val themePreviewRoute=navigation.destination==Destination.Themes || navigation.destination==Destination.ThemeEditor
    CompositionLocalProvider(LocalPreviewAdmission provides admission,
        LocalPreviewFrames provides if(themePreviewRoute) themePreviewFrames else editorPreviewFrames) {
    ToastChromeTheme {
        Surface(Modifier.fillMaxSize(),color=ToastChrome.Background) {
            Box(Modifier.fillMaxSize()) {
                // Keep the same editor/preview composition on screen until final geometry and the
                // requested history write are ready. Preflight observes the real fullscreen target
                // transparently; its already-published proof survives the atomic Display reveal.
                if(!openingHistoryShortcut && (session==null || preparing)) {
                    if(navigation.destination==Destination.History) {
                        val retainedHistory=history ?: requireNotNull((LocalActivity.current as? MainActivity)?.history) { "Provide the retained HistoryViewModel" }
                        val historyState by retainedHistory.state.collectAsState()
                        BackHandler {
                            if(historyState.clearDialogVisible) retainedHistory.cancelClear() else navigation.openEditor()
                        }
                        HistoryScreen(historyState,retainedHistory::search,retainedHistory::restore,retainedHistory::delete,
                            retainedHistory::undo,retainedHistory::requestClear,retainedHistory::cancelClear,
                            retainedHistory::confirmClear,retainedHistory::retry,navigation::openEditor,ThemeCatalog::nameOf,historyEnabled=state.historyEnabled,
                            favorites=favoritesState,onFavorite={ favoritesOwner?.toggle(it) },
                            onRetryFavoritesRead={ favoritesOwner?.retryRead() },onRetryFavoriteSave={ favoritesOwner?.retrySave() },
                            onRetryFavoriteDelete={ favoritesOwner?.retryDelete() })
                    } else if(navigation.destination==Destination.Favorites) {
                        val owner=requireNotNull(favoritesOwner) { "Provide the retained FavoritesViewModel" }
                        val current=requireNotNull(favoritesState)
                        BackHandler { navigation.openEditor() }
                        FavoritesScreen(current,owner::search,owner::restore,owner::requestDelete,owner::undo,owner::retryRead,navigation::openEditor,ThemeCatalog::nameOf,onRetrySave=owner::retrySave,onRetryDelete=owner::retryDelete)
                    } else if(navigation.destination==Destination.Settings) {
                        val owner=requireNotNull(settingsOwner) { "Provide the retained SettingsViewModel" }
                        val currentSettings=requireNotNull(settingsState)
                        val defaultTheme=currentSettings.preferences.newMessageTheme()
                        val classicLabel=stringResource(R.string.classic_short)
                        fun label(theme:ing.ovenl.toast.model.ThemeSnapshot):String? = matchingPersonalTheme(personalThemes,theme,personalState?.selectedPersonalId?.takeIf {personalState.working==theme})?.name
                            ?: ThemeCatalog.nameOf(theme)?.let { if(theme==ThemeCatalog.classic) classicLabel else it }
                        BackHandler { navigation.openEditor() }
                        SettingsScreen(currentSettings,label(state.draft.theme) ?: stringResource(R.string.custom_theme),
                            label(defaultTheme) ?: stringResource(R.string.custom_theme),owner::update,
                            { owner.useTheme(state.draft.theme,matchingPersonalTheme(personalThemes,state.draft.theme,personalState?.selectedPersonalId?.takeIf {personalState.working==state.draft.theme})?.id ?: state.draft.theme.presetId) },
                            owner::resetTheme,{ owner.retry(); retainedEditor.retryRecovery() },navigation::openEditor,
                            editorReadFailed=state.readRecoveryError!=null,editorReading=state.recoveryReading)
                    } else if(navigation.destination==Destination.Themes || navigation.destination==Destination.ThemeEditor) {
                        val owner=themes ?: requireNotNull((LocalActivity.current as? MainActivity)?.themes) { "Provide the retained ThemeEditorViewModel" }
                        val themeState by owner.state.collectAsState()
                        val cancel={ owner.cancel(); keyboard?.hide(); navigation.openEditor() }
                        val apply={ if(themeState.supported) { retainedEditor.onAction(EditorAction.ApplyTheme(owner.apply())); navigation.openEditor() } }
                        val browse={ owner.discardCustomization(); keyboard?.hide(); navigation.browseThemes() }
                        LaunchedEffect(themeState.savedForEditor) {
                            themeState.savedForEditor?.let { completion ->
                                val saved=owner.consumeSavedForEditor(completion.id) ?: return@LaunchedEffect
                                retainedEditor.onAction(EditorAction.ApplyTheme(saved.snapshot))
                                keyboard?.hide()
                                navigation.openEditor()
                            }
                        }
                        BackHandler { if(navigation.destination==Destination.ThemeEditor) browse() else cancel() }
                        if(navigation.destination==Destination.Themes)
                            ThemeBrowserScreen(owner,themeState,state.value.text,foregroundActive,{ owner.beginCustomization(); keyboard?.hide(); navigation.customizeTheme() },apply,cancel)
                        else ThemeEditorScreen(owner,themeState,state.value.text,foregroundActive,browse,cancel)
                    } else EditorScreen(state,retainedEditor::onAction,retainedEditor::previewResult,navigation.editorExplanation,navigation::openHistory,retainedEditor.previewPlayback,foregroundActive,onThemes={
                        val owner=requireNotNull(themeOwner) { "Provide the retained ThemeEditorViewModel" }
                        owner.begin(state.draft.theme); navigation.openThemes()
                    },onSettings=navigation::openSettings,themeLabel=matchingPersonalTheme(personalThemes,state.draft.theme,personalState?.selectedPersonalId?.takeIf {personalState.working==state.draft.theme})?.name,signAdmission=admission,
                        onFavorites=navigation::openFavorites,onSaveFavorite={ favoritesOwner?.saveEditor(retainedEditor.state.value) },
                        favoriteSaved=editorSign!=null && favoritesState?.savedSigns?.contains(editorSign)==true,
                        favoriteSaving=editorSign!=null && favoritesState?.savingSigns?.contains(editorSign)==true,
                        favoritesLoading=favoritesState?.loading==true || favoritesState?.undoInFlight==true,favoritesReadError=favoritesState?.readError,favoriteSaveError=favoritesState?.saveError,
                        onRetryFavoritesRead={ favoritesOwner?.retryRead() },onRetryFavoriteSave={ favoritesOwner?.retrySave() },
                        favoriteRemovalState=favoritesState,onRetryFavoriteDelete={ favoritesOwner?.retryDelete() })
                }
                if(sign!=null && (preparing || session!=null)) {
                    DisplayScreen(sign,physicalDegrees,windowDegrees,active || preparationActive,
                        orientationAvailable,hingePx,session?.motionPaused ?: false,
                        navigation::setMotionPaused,onExit=leave,readFrameGeometry=readFrameGeometry,preparing=preparing,
                        onFinalGeometry={ revision -> token?.let { retainedEditor.finalGeometryPending(it,revision) } },
                        onFinalAdmission={ result -> token?.let { retainedEditor.finalAdmission(it,result) } },playback=session?.playback,signAdmission=admission)
                }
                EditorDialogs(state,retainedEditor::onAction)
            }
        }
}
}
}
