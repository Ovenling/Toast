package ing.ovenl.toast.editor

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import ing.ovenl.toast.history.HistoryThemeThumbnail
import ing.ovenl.toast.favorites.*
import ing.ovenl.toast.ui.ToastChrome
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import ing.ovenl.toast.themes.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*
import ing.ovenl.toast.settings.captureDialogProperties
import ing.ovenl.toast.ui.ToastAlertDialog
import ing.ovenl.toast.R
import ing.ovenl.toast.data.StorageError
import ing.ovenl.toast.display.*
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.policy.*
import ing.ovenl.toast.text.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/** Full-width portrait editing; a retained native preview and scrolling controls in landscape. */
@Composable
fun EditorScreen(state: EditorState,onAction: (EditorAction)->Unit,
                 onPreviewResult:(SignSnapshot,AdmissionResult?)->Unit={ _,_ -> },explanation:String?=null,onHistory:()->Unit={},previewPlayback: ThemePlayback?=null,foregroundActive: Boolean=false,onThemes:()->Unit={},themeLabel:String?=null,onSettings:()->Unit={},signAdmission:SignAdmission?=null,
                 onFavorites:()->Unit={},onSaveFavorite:()->Unit={},favoriteSaved:Boolean=false,favoriteSaving:Boolean=false,
                 favoritesLoading:Boolean=false,favoritesReadError:StorageError?=null,favoriteSaveError:StorageError?=null,
                 onRetryFavoritesRead:()->Unit={},onRetryFavoriteSave:()->Unit={},
                 favoriteRemovalState:FavoritesUiState?=null,onRetryFavoriteDelete:()->Unit={}) {
    val fieldFocus=remember { FocusRequester() }
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    var inspectingOriginal by remember { mutableStateOf(false) }
    if(inspectingOriginal) LogicalTextInspectionDialog(state.value.text) { inspectingOriginal=false }
    val retainedPlayback=previewPlayback ?: remember(state.draft.theme) { ThemePlayback() }
    val preview:@Composable ()->Unit={
        EditableSignPreview(state,{ onAction(EditorAction.Edit(it)) },fieldFocus,onPreviewResult,
            retainedPlayback,foregroundActive,signAdmission,showRecovery=false,modifier=Modifier.fillMaxSize())
    }
    val header:@Composable (Boolean)->Unit={ dense ->
        Row(Modifier.fillMaxWidth().padding(start=12.dp,end=10.dp,top=if(dense) 0.dp else 4.dp,bottom=if(dense) 0.dp else 11.dp)
            .heightIn(min=if(dense) 48.dp else 56.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).testTag("toast-mark"),contentAlignment=Alignment.Center) {
                Image(painterResource(R.drawable.ic_launcher_foreground),contentDescription=null,modifier=Modifier.requiredSize(56.dp).offset(x=4.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.app_name),color=ToastChrome.Text,fontSize=if(dense) 20.sp else 28.sp,
                lineHeight=if(dense) 24.sp else TextUnit.Unspecified,fontWeight=FontWeight.Bold,
                modifier=Modifier.weight(1f).semantics { heading() })
            IconButton(onClick=onHistory,enabled=!state.showInFlight,modifier=Modifier.size(48.dp).testTag("open-history")) {
                Icon(painterResource(R.drawable.ic_history),stringResource(R.string.history),Modifier.size(28.dp),tint=ToastChrome.Secondary)
            }
            IconButton(onClick=onFavorites,enabled=!state.showInFlight,modifier=Modifier.size(48.dp).testTag("open-favorites")) {
                Icon(painterResource(R.drawable.ic_star_outline),stringResource(R.string.favorites),Modifier.size(28.dp),tint=ToastChrome.Secondary)
            }
            IconButton(onClick=onSettings,enabled=!state.showInFlight,modifier=Modifier.size(48.dp).testTag("open-settings")) {
                Icon(painterResource(R.drawable.ic_settings),stringResource(R.string.settings),Modifier.size(28.dp),tint=ToastChrome.Secondary)
            }
        }
    }
    val controls:@Composable ()->Unit={
        Column(Modifier.padding(start=22.dp,end=22.dp,top=8.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Surface(onClick=onThemes,enabled=state.hydrated && !state.showInFlight,color=Color.Transparent,
                modifier=Modifier.fillMaxWidth().testTag("browse-themes")) {
                Row(Modifier.fillMaxWidth().heightIn(min=76.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(48.dp*LocalDensity.current.fontScale.coerceIn(1f,2f)).clip(RoundedCornerShape(4.dp)).border(1.dp,ToastChrome.Outline,RoundedCornerShape(4.dp)),contentAlignment=Alignment.Center) {
                        HistoryThemeThumbnail(state.draft.theme,Modifier.fillMaxSize())
                        Text("Aa",color=Color(state.draft.theme.textColor.toInt()),fontSize=23.sp,fontWeight=FontWeight.SemiBold)
                    }
                    Column(Modifier.weight(1f)) {
                        val classic=themeLabel==null && state.draft.theme==ThemeCatalog.classic
                        Text(if(classic) stringResource(R.string.classic_short) else themeLabel ?: ThemeCatalog.nameOf(state.draft.theme) ?: stringResource(R.string.custom_theme),
                            color=ToastChrome.Text,fontSize=17.sp,lineHeight=23.sp,fontWeight=FontWeight.SemiBold)
                        Text(stringResource(if(classic) R.string.classic_description else if(state.draft.theme.motion.enabled) R.string.theme_animated_description else R.string.theme_static_description),
                            color=ToastChrome.Secondary,fontSize=13.sp,lineHeight=19.sp)
                    }
                    Icon(painterResource(R.drawable.ic_chevron_right),null,Modifier.size(32.dp),tint=ToastChrome.Secondary)
                }
            }
            SaveFavoriteButton(favoriteSaved,favoriteSaving,
                state.hydrated && state.readRecoveryError==null && !state.showInFlight && !favoritesLoading && favoritesReadError==null &&
                    state.value.composition==null && state.inputDecision is InputDecision.Accepted,onSaveFavorite,
                messageFirst=true)
            FavoriteFeedback(favoritesReadError,favoriteSaveError,onRetryFavoritesRead,onRetryFavoriteSave)
            favoriteRemovalState?.let { FavoriteRemovalFeedback(it, onRetryFavoriteDelete) }
            explanation?.let { Text(it,modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite }) }
            if(state.value.text.isNotEmpty() && state.inputDecision is InputDecision.Rejected) {
                state.inputDecision.reasons.forEach { Text(stringResource(it.messageResource()),modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite }) }
                if(InputError.UnsupportedControl in state.inputDecision.reasons) TextButton(onClick={
                    val repaired=InputPolicy().removeUnsupportedControls(state.value.text)
                    onAction(EditorAction.Edit(TextFieldValue(repaired,TextRange(repaired.length))))
                }) { Text(stringResource(R.string.remove_controls)) }
            }
            if(state.inputDecision is InputDecision.Composing) Text(stringResource(R.string.composing_help))
            if(state.inputDecision is InputDecision.Accepted && InputWarning.DirectionalOverrides in state.inputDecision.warnings) {
                Text(stringResource(R.string.directional_override_warning))
                TextButton(onClick={ inspectingOriginal=true },modifier=Modifier.heightIn(min=48.dp)) { Text(stringResource(R.string.inspect_original_text)) }
            }
            if('\t' in state.value.text) Text(stringResource(R.string.tab_spacing_help))
            if(state.canUndoClear) TextButton(onClick={ onAction(EditorAction.UndoClear) }) { Text(stringResource(R.string.undo)) }
            if(!ThemeRenderer.supports(state.draft.theme)) Text(stringResource(R.string.theme_unsupported_editor),modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite })
            (state.fitResult as? FitResult.Rejected)?.let { Text(it.detail,modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite }) }
            (state.error as? EditorError.FitFailed)?.let { Text(stringResource(it.reason.messageResource()),modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite }) }
            if(state.error == EditorError.HistoryShortcutUnavailable)
                Text(stringResource(R.string.history_shortcut_unavailable),modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite })
            if(!state.historyEnabled) Text(stringResource(R.string.history_disabled))
            state.recoveryError?.let { Text(stringResource(R.string.draft_storage_error),modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite }) }
            if(state.readRecoveryError!=null) TextButton(onClick={ onAction(EditorAction.RetryRecovery) },enabled=!state.recoveryReading) { Text(stringResource(R.string.retry)) }
            if(!state.hydrated && state.recoveryError==null) Text(stringResource(R.string.loading_draft))
            PreviewRendererRecovery(retainedPlayback)
        }
    }
    var footerHeightPx by remember { mutableIntStateOf(0) }
    val footer:@Composable (Boolean)->Unit={ dense ->
        Column(Modifier.fillMaxWidth().onSizeChanged { footerHeightPx=it.height }.padding(top=12.dp,bottom=12.dp).testTag("editor-footer")) {
            Box(Modifier.fillMaxWidth().padding(horizontal=22.dp)) {
                Button(onClick={ focus.clearFocus(); keyboard?.hide(); onAction(EditorAction.Show) },
                    enabled=state.hydrated && state.readRecoveryError==null && ThemeRenderer.supports(state.draft.theme) && state.inputDecision is InputDecision.Accepted && state.fitResult !is FitResult.Rejected && !state.showInFlight,
                    shape=RoundedCornerShape(13.dp),colors=ButtonDefaults.buttonColors(containerColor=ToastChrome.Primary,contentColor=ToastChrome.OnPrimary,
                        disabledContainerColor=ToastChrome.DisabledPrimary,disabledContentColor=ToastChrome.DisabledText),
                    modifier=Modifier.fillMaxWidth().heightIn(min=60.dp).testTag("show-button")) {
                    Icon(painterResource(R.drawable.ic_open_in_full),null,Modifier.size(24.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(stringResource(R.string.show),fontSize=if(dense) 20.sp else 22.sp,
                        lineHeight=if(dense) 24.sp else 30.sp,fontWeight=FontWeight.SemiBold)
                }
            }
        }
    }
    val portraitScroll=rememberScrollState()
    val landscapeScroll=rememberScrollState()
    // A portrait keyboard can make the remaining viewport wide; orientation must not
    // switch the editing hierarchy merely because the IME opened. Very narrow windows
    // retain the full-width scrolling layout rather than crushing two control panes.
    val landscape=LocalConfiguration.current.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE
    BoxWithConstraints(Modifier.fillMaxSize().background(ToastChrome.Background).safeDrawingPadding().imePadding().testTag("editor-root")) {
        val split=landscape && maxWidth>=600.dp
        val denseToolbar=split && maxHeight<200.dp
        Column(Modifier.fillMaxSize()) {
            if(split) header(denseToolbar)
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                // Keep Show pinned while there is room for a useful control row. Very short
                // IME windows scroll the complete control pane instead of clipping the button.
                val scrollFooter=with(LocalDensity.current) { maxHeight.roundToPx()<footerHeightPx+64.dp.roundToPx() }
                Row(Modifier.fillMaxSize()) {
                    // The native field keeps every layout ancestor and its single callsite.
                    // Reparenting even remembered/movable content makes native focus emit a
                    // blur, which collapses the selection and commits an IME composition.
                    Column((if(split) Modifier.weight(1f) else Modifier.fillMaxWidth())
                        .fillMaxHeight().then(if(split) Modifier else Modifier.testTag("editor-control-pane"))) {
                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                            val viewportHeight=constraints.maxHeight
                            // Keep one full-width 16:9 sign in portrait. Feedback and keyboard
                            // height affect scrolling, never the preview aspect or native field
                            // hierarchy. Landscape fits the same aspect inside its left pane.
                            Layout(content={
                                Box { if(!split) header(false) }
                                Box { preview() }
                                Column { if(!split) { controls(); if(scrollFooter) footer(false) } }
                            },modifier=Modifier.fillMaxWidth().verticalScroll(portraitScroll)) { children,limits ->
                                val width=limits.maxWidth
                                val unconstrained=Constraints(minWidth=width,maxWidth=width)
                                val top=children[0].measure(unconstrained)
                                val bottom=children[2].measure(unconstrained)
                                val previewWidth=if(split) minOf(width,(viewportHeight*16f/9f).roundToInt()) else width
                                val previewHeight=if(split) minOf(viewportHeight,(previewWidth*9f/16f).roundToInt())
                                    else (width*9f/16f).roundToInt()
                                val sign=children[1].measure(Constraints.fixed(previewWidth.coerceAtLeast(1),previewHeight.coerceAtLeast(1)))
                                val height=if(split) viewportHeight else top.height+sign.height+bottom.height
                                layout(width,height) {
                                    top.place(0,0)
                                    sign.place((width-sign.width)/2,if(split) (height-sign.height)/2 else top.height)
                                    bottom.place(0,top.height+sign.height)
                                }
                            }
                        }
                        if(!split && !scrollFooter) footer(false)
                    }
                    if(split) Column(Modifier.weight(1f).fillMaxHeight().testTag("editor-control-pane")) {
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(landscapeScroll)) {
                            controls()
                            if(scrollFooter) footer(denseToolbar)
                        }
                        if(!scrollFooter) footer(denseToolbar)
                    }
                }
            }
        }
    }
}


/** Explicit read-only inspection: ASCII escapes cannot be reordered by the inspected bidi controls. */
@Composable
internal fun LogicalTextInspectionDialog(original: String,onClose: () -> Unit) {
    ToastAlertDialog(properties=captureDialogProperties(),onDismissRequest=onClose,
        title={ Text(stringResource(R.string.inspect_original_text)) },
        text={ Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.logical_inspection_help))
            Text(logicalTextInspection(original),modifier=Modifier.testTag("logical-text-inspection"),
                style=MaterialTheme.typography.bodyMedium.copy(fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace,
                    textDirection=androidx.compose.ui.text.style.TextDirection.Ltr))
            directionalControlDescriptions(original).forEach { Text(it) }
        } },
        confirmButton={ TextButton(onClick=onClose,modifier=Modifier.heightIn(min=48.dp)) { Text(stringResource(R.string.close_inspection)) } })
}

private val previewRevisions=AtomicLong()
/** A labelled 9:16 / 16:9 target; same complete admission, resolver and foreground as Display. */
@Composable
fun EditorPreview(sign: SignSnapshot,landscape: Boolean,onResult:(SignSnapshot,AdmissionResult?)->Unit,playback: ThemePlayback?,active: Boolean,paused: Boolean=false,signAdmission:SignAdmission?=null,showRecovery:Boolean=true) {
    val result=rememberPreviewAdmission(sign,landscape,onResult,signAdmission)
    val retainedPlayback=playback ?: remember { ThemePlayback() }
    val density=LocalDensity.current
    val locales=LocalConfiguration.current.locales.toLanguageTags()
    // Geometric changes need new proof. Keep the entire old safe frame together, rather than
    // flashing black or pairing a new theme with an incompatible old measurement.
    val routeFrames=LocalPreviewFrames.current
    var previous by remember(sign.message,landscape,density,locales) {
        mutableStateOf(routeFrames?.read(sign,landscape,density,locales))
    }
    val frame=(if(result==null) previous else result)?.takeIf { it.canShow && it.layout?.matches(it.sign)==true }
    SideEffect { if(result!=null) previous=result.takeIf { it.canShow } }
    // A proof is only half of a GPU frame. Keep the previous complete sign above a warming
    // replacement, then reveal background + matching text together after real pixels exist.
    var presented by remember(sign.message,landscape,density,locales) {
        mutableStateOf(routeFrames?.read(sign,landscape,density,locales))
    }
    val currentPresented=presented?.takeIf { it.layout?.matches(it.sign)==true }
    var backgroundReady by remember(frame?.sign) { mutableStateOf(false) }
    val reveal=frame!=null && (retainedPlayback.failed ||
        ing.ovenl.toast.themes.layercake.LayercakeCatalog.id(frame.sign.theme)==null || backgroundReady)
    SideEffect {
        if(reveal) {
            presented=frame
            frame?.let { routeFrames?.retain(it,landscape,density,locales) }
        } else if(result!=null && !result.canShow) { presented=null; routeFrames?.forget() }
    }
    val view=LocalView.current
    var onScreen by remember { mutableStateOf(false) }
    val time by rememberThemeTime(retainedPlayback,frame?.sign?.theme ?: sign.theme,active && onScreen && frame?.layout!=null,paused)
    Box(Modifier.fillMaxWidth().aspectRatio(if(landscape) 16f/9f else 9f/16f).background(Color.Black).testTag("editor-preview").onGloballyPositioned { coordinates ->
        val bounds=coordinates.boundsInWindow()
        onScreen=view.isShown && bounds.width>0 && bounds.height>0 && bounds.overlaps(Rect(0f,0f,view.width.toFloat(),view.height.toFloat()))
    }) {
        if(frame==null && ThemeRenderer.supports(sign.theme))
            UnprovenPreviewBackground(sign,landscape,time,retainedPlayback,Modifier.fillMaxSize())
        frame?.let { admitted -> admitted.layout?.let {
            VerifiedPreviewSurface(admitted.sign,it,landscape,time,retainedPlayback,Modifier.fillMaxSize(),
                decorative=!reveal && currentPresented!=null,visibleTag=reveal || currentPresented==null,
                onBackgroundReady={ ready -> backgroundReady=ready })
        } }
        if(!reveal) currentPresented?.takeIf { frame!=null && it.sign!=frame.sign }?.let { held -> held.layout?.let {
            VerifiedPreviewSurface(held.sign,it,landscape,time,retainedPlayback,Modifier.fillMaxSize())
        } }
    }
    if(showRecovery) PreviewRendererRecovery(retainedPlayback)
}

/** Shared admission path for read-only theme previews and the direct native Editor. */
@Composable
internal fun rememberPreviewAdmission(sign:SignSnapshot?,landscape:Boolean,onResult:(SignSnapshot,AdmissionResult?)->Unit,signAdmission:SignAdmission?=null):AdmissionResult? =
    rememberPreviewFit(sign,landscape,onResult,signAdmission,prepareForEditing=false).result

internal data class PreviewFit(val candidate:SignLayoutCandidate?,val result:AdmissionResult?)

@Composable
internal fun rememberPreviewFit(sign:SignSnapshot?,landscape:Boolean,onResult:(SignSnapshot,AdmissionResult?)->Unit,
                                signAdmission:SignAdmission?=null,prepareForEditing:Boolean,previewViewport:PreviewViewport?=null):PreviewFit {
    // Blank, invalid, unknown-renderer and composing input have no admission owner.
    val retainedAdmission=signAdmission ?: LocalPreviewAdmission.current
    val routeFrames=LocalPreviewFrames.current
    if(sign==null) { SideEffect { retainedAdmission?.forget(); routeFrames?.forget() }; return PreviewFit(null,null) }
    SideEffect { routeFrames?.retainOnlyMessage(sign.message) }
    val context=LocalContext.current.applicationContext
    val density=LocalDensity.current
    val locales=LocalConfiguration.current.locales.toLanguageTags()
    val measurer=rememberTextMeasurer(cacheSize=0)
    val admission=retainedAdmission ?: remember(measurer,context) { SignAdmission(ComposeSignFitter(measurer,FontResolver(context))) }
    val geometry=(previewViewport ?: canonicalPreviewViewport(landscape,density)).geometry(density)
    val fontState=rememberSystemFontReadiness(sign.theme.typography.fontId)
    val target=displayFitTarget(sign,geometry)
    val request=remember(sign.message,sign.theme,geometry,locales,fontState) { target?.viewport?.let { FitRequest(sign,it,previewRevisions.incrementAndGet(),density.fontScale,density.density,locales) } }
    val candidate=if(prepareForEditing && fontState.ready) {
        // A separate UI-owned measurer/selector never waits on an in-flight raster worker's lock.
        val editingDirection=LocalLayoutDirection.current
        val editingMeasurer=remember(context,density,editingDirection) {
            androidx.compose.ui.text.TextMeasurer(androidx.compose.ui.text.font.createFontFamilyResolver(context),
                density,editingDirection,cacheSize=0)
        }
        val selector=remember(editingMeasurer,context) { ComposeSignFitter(editingMeasurer,FontResolver(context)) }
        remember(request,selector,fontState) { request?.let(selector::prepareCandidate) }
    } else null
    var completed by remember { mutableStateOf<AdmissionResult?>(null) }
    // A paint-only theme edit changes no glyphs, bounds or effects. Rebind the complete
    // current proof immediately; a coroutine round trip must not blank a safe preview.
    val retained=request?.let { next ->
        completed?.takeIf { old -> old.canShow && old.layout?.isCompatibleWith(next)==true }
            ?.let { old -> old.copy(sign=sign,revision=next.revision,layout=old.layout!!.atRevision(next.revision)) }
    }
    // Navigation creates a new composition, but does not invalidate the root's complete proof.
    // Read it synchronously so the first draw cannot be a blank coroutine-loading frame.
    val current=if(!prepareForEditing) request?.let(admission::current) else null
    val result=completed?.takeIf { it.revision==request?.revision && it.sign==sign } ?: retained ?: current
    val report by rememberUpdatedState(onResult)
    LaunchedEffect(request,admission) {
        val immediate=retained ?: current
        if(immediate!=null && !prepareForEditing) {
            completed=immediate
            report(sign,immediate)
            return@LaunchedEffect
        }
        report(sign,null)
        request?.let {
            val measured=withContext(Dispatchers.Default) { runInterruptible { admission.evaluate(it,candidate) } }
            completed=measured; report(it.sign,measured)
        }
    }
    return PreviewFit(candidate,result)
}

/** Cold/blank/rejected previews have no text proof. Paint only their actual selected recipe
 * in the same sign coordinates while admission works; never resurrect an earlier message.
 */
@Composable
private fun UnprovenPreviewBackground(sign:SignSnapshot,landscape:Boolean,time:Long,playback:ThemePlayback,
                                      modifier:Modifier=Modifier) {
    val density=LocalDensity.current
    val width=if(landscape) 640f else 360f
    val height=if(landscape) 360f else 640f
    val geometry=DisplayGeometry(Rect(0f,0f,width*density.density,height*density.density),
        EdgeInsets(0f,0f,0f,0f),null,0,0,density.density,density.fontScale)
    val viewport=displayFitTarget(sign,geometry)?.viewport
    Layout(content={
        Box(Modifier.fillMaxSize()) {
            val gpu=!playback.failed && ing.ovenl.toast.themes.layercake.LayercakeCatalog.id(sign.theme)!=null
            if(gpu) ing.ovenl.toast.themes.layercake.LayercakeBackground(sign.theme,time,Modifier.matchParentSize()) {
                playback.diagnostics?.failure(it); playback.renderingFailed()
            }
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize().testTag("editor-preview-background")) {
                val status=ThemeRenderer.drawRecovering(this,sign.theme,Rect(0f,0f,size.width,size.height),
                    time,playback.failed,gpu) { playback.diagnostics?.failure(it) }
                viewport?.inkLimitRectPx?.let { ThemeRenderer.drawBorder(this,sign.theme,it,density.density) }
                if(status!=ThemeRenderResult.Rendered && !playback.failed) playback.renderingFailed()
            }
        }
    },modifier=modifier) { children,constraints ->
        val pixelsW=(width*density.density).roundToInt();val pixelsH=(height*density.density).roundToInt()
        val child=children.single().measure(Constraints.fixed(pixelsW,pixelsH))
        val scale=minOf(constraints.maxWidth.toFloat()/pixelsW,constraints.maxHeight.toFloat()/pixelsH)
        layout(constraints.maxWidth,constraints.maxHeight) {
            child.placeWithLayer(0,0) { scaleX=scale;scaleY=scale;transformOrigin=TransformOrigin(0f,0f) }
        }
    }
}

@Composable
internal fun VerifiedPreviewSurface(sign:SignSnapshot,verified:VerifiedLayout,landscape:Boolean,time:Long,playback:ThemePlayback,modifier:Modifier=Modifier,decorative:Boolean=false,
                                    visibleTag:Boolean=true,onBackgroundReady:(Boolean)->Unit={},previewViewport:PreviewViewport?=null) {
    val density=LocalDensity.current
    val viewport=previewViewport ?: canonicalPreviewViewport(landscape,density)
    Layout(content={ SignSurface(sign,verified,time,Modifier.fillMaxSize().testTag(if(visibleTag) "editor-preview-sign" else "editor-preview-pending").semantics { if(decorative) hideFromAccessibility() },playback.failed,playback::renderingFailed,onBackgroundReady=onBackgroundReady) },modifier=modifier) { children,constraints ->
        val pixelsW=viewport.widthPx; val pixelsH=viewport.heightPx
        val child=children.single().measure(Constraints.fixed(pixelsW,pixelsH))
        val actualWidth=constraints.maxWidth; val actualHeight=constraints.maxHeight
        val scale=minOf(actualWidth.toFloat()/pixelsW,actualHeight.toFloat()/pixelsH)
        layout(actualWidth,actualHeight) { child.placeWithLayer(0,0) { scaleX=scale; scaleY=scale; transformOrigin=TransformOrigin(0f,0f) } }
    }
}

@Composable
internal fun PreviewRendererRecovery(playback:ThemePlayback) {
    if(playback.failed) {
        Text(stringResource(R.string.theme_render_failure),modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite })
        TextButton(onClick=playback::retry) { Text(stringResource(R.string.theme_retry)) }
    }
}

@Composable
fun EditorDialogs(state: EditorState,onAction: (EditorAction)->Unit) {
    if(state.newMessageDialogVisible) ToastAlertDialog(properties=captureDialogProperties(),onDismissRequest={ onAction(EditorAction.ConfirmNewMessage(false)) },
        title={ Text(stringResource(R.string.new_message_title)) },text={ Text(stringResource(R.string.new_message_help)) },
        confirmButton={ TextButton(onClick={ onAction(EditorAction.ConfirmNewMessage(true)) }) { Text(stringResource(R.string.start_new_message)) } },
        dismissButton={ TextButton(onClick={ onAction(EditorAction.ConfirmNewMessage(false)) }) { Text(stringResource(R.string.cancel)) } })
    state.pendingReplace?.let {
        ToastAlertDialog(properties=captureDialogProperties(),onDismissRequest={ onAction(EditorAction.ConfirmReplace(false)) },
            title={ Text(stringResource(R.string.replace_title)) },
            text={ Text(stringResource(R.string.replace_body)) },
            confirmButton={ TextButton(onClick={ onAction(EditorAction.ConfirmReplace(true)) }) { Text(stringResource(R.string.replace)) } },
            dismissButton={ TextButton(onClick={ onAction(EditorAction.ConfirmReplace(false)) }) { Text(stringResource(R.string.keep_editing)) } })
    }
    if(state.error is EditorError.SaveFailed || state.error==EditorError.CancelledByClear) {
        val failure=state.error as? EditorError.SaveFailed
        ToastAlertDialog(properties=captureDialogProperties(),onDismissRequest={ onAction(EditorAction.CancelShow) },
            title={ Text(stringResource(if(failure==null) R.string.save_cancelled_title else R.string.save_failed_title)) },
            text={ Text(stringResource(if(failure==null) R.string.save_cancelled_body else failure.category.messageResource())) },
            confirmButton={ Column {
                if(failure!=null) TextButton(onClick={ onAction(EditorAction.RetrySave) }) { Text(stringResource(R.string.retry)) }
                TextButton(onClick={ onAction(EditorAction.ShowWithoutSaving) }) { Text(stringResource(R.string.show_without_saving)) }
            } },
            dismissButton={ TextButton(onClick={ onAction(EditorAction.CancelShow) }) { Text(stringResource(R.string.cancel)) } })
    }
}

@StringRes private fun InputError.messageResource():Int=when(this) {
    InputError.BlankInput->R.string.input_blank; InputError.CharacterLimit->R.string.input_characters
    InputError.LineLimit->R.string.input_lines; InputError.ByteLimit->R.string.input_bytes
    InputError.ClusterLimit->R.string.input_cluster; InputError.MalformedUnicode->R.string.input_unicode
    InputError.UnsupportedControl->R.string.input_controls; InputError.UnsupportedGlyph->R.string.input_glyph
}
@StringRes private fun FitFailure.messageResource():Int=when(this) {
    FitFailure.TooSmallViewport->R.string.display_larger_window
    FitFailure.BelowMinimumSize->R.string.fit_below_minimum
    FitFailure.UnsupportedGlyph->R.string.input_glyph
    FitFailure.FontUnavailable->R.string.fit_font_unavailable
    FitFailure.UnsafeGeometry->R.string.fit_unsafe
}
@StringRes private fun StorageError.messageResource():Int=when(this) {
    StorageError.HistoryCapacityReserved->R.string.history_capacity_reserved
    StorageError.Full->R.string.storage_full
    StorageError.ReadFailure->R.string.storage_read_failure
    StorageError.WriteFailure->R.string.storage_write_failure
    StorageError.CorruptData->R.string.storage_corrupt
    StorageError.UnsupportedSchema->R.string.storage_unsupported
}
