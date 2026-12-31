package ing.ovenl.toast.display

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.R
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.text.*
import ing.ovenl.toast.themes.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

private val displayRevisions=AtomicLong()

/** Complete current-revision fitting with buttonless display and a direct accessible exit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DisplayScreen(sign: SignSnapshot,physicalDegrees: Int?,windowDegrees: Int,active: Boolean,
                  orientationAvailable: Boolean,hingePx: Rect?=null,
                  motionPaused: Boolean=false,onMotionPausedChanged: (Boolean) -> Unit={},
                  onExit: (String?) -> Unit,readFrameGeometry: ((Rect) -> DisplayGeometry)?=null,
                  preparing: Boolean=false,onFinalGeometry:(Long)->Unit={},
                  onFinalAdmission:(AdmissionResult)->Unit={},playback: ThemePlayback?=null,signAdmission: SignAdmission?=null) {
    val retainedPlayback=playback ?: remember(sign) { ThemePlayback() }
    val context=LocalContext.current
    val view=LocalView.current
    val density=LocalDensity.current
    val measurer=rememberTextMeasurer(cacheSize=0)
    val fitter=remember(measurer,context) { ComposeSignFitter(measurer,FontResolver(context)) }
    val admission=signAdmission ?: remember(fitter) { SignAdmission(fitter) }
    val publication=remember { VerifiedLayoutPublication() }
    val revisions=displayRevisions
    var geometry by remember { mutableStateOf<DisplayGeometry?>(null) }
    var published by remember { mutableStateOf<PublishedDisplayLayout?>(null) }
    val exit by rememberUpdatedState(onExit)
    val incompatible=stringResource(R.string.rotation_incompatible)
    val largerWindow=stringResource(R.string.display_larger_window)
    val exitLabel=stringResource(R.string.display_exit)
    val cancelLabel=stringResource(R.string.cancel)
    val motionLabel=stringResource(if(motionPaused) R.string.display_resume_motion else R.string.display_pause_motion)
    val retryLabel=stringResource(R.string.theme_paused_retry)
    val failure=stringResource(R.string.theme_render_failure)
    val waiting=stringResource(R.string.display_orientation_waiting)
    val focus=remember { FocusRequester() }
    val maximumInsets=WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout).union(WindowInsets.waterfall)
    // Defer all platform/Compose inset reads until layout and draw. The Activity supplies a
    // directly observed native boundary; standalone callers still read Compose insets late.
    val fallbackReader: (Rect) -> DisplayGeometry={ bounds ->
        val insets=EdgeInsets(maximumInsets.getLeft(density,androidx.compose.ui.unit.LayoutDirection.Ltr).toFloat(),
            maximumInsets.getTop(density).toFloat(),maximumInsets.getRight(density,androidx.compose.ui.unit.LayoutDirection.Ltr).toFloat(),
            maximumInsets.getBottom(density).toFloat()).reserve(maximumWindowInsetsPx(view.rootWindowInsets))
        DisplayGeometry(bounds,insets,hingePx,physicalDegrees,windowDegrees,density.density,density.fontScale,view.rootWindowInsets!=null)
    }
    val reader=readFrameGeometry ?: fallbackReader
    val imeBottom=WindowInsets.ime.getBottom(density)
    // Visibility has its own snapshot state: floating/final-animation IME changes may keep bottom=0.
    val imeVisible=WindowInsets.isImeVisible
    val nativeImeHidden=view.rootWindowInsets?.let {
        !it.isVisible(android.view.WindowInsets.Type.ime()) && it.getInsets(android.view.WindowInsets.Type.ime()).bottom==0
    } ?: (readFrameGeometry!=null)
    val fitGeometry=geometry?.takeIf { it.geometryReady && it.density==density.density && it.fontScale==density.fontScale &&
        (!preparing || (!imeVisible && imeBottom==0 && nativeImeHidden)) }
    val unavailableGeometry=if(fitGeometry?.hingePx!=null) stringResource(R.string.display_folding_layout) else largerWindow
    val target=remember(sign,fitGeometry) { fitGeometry?.let { displayFitTarget(sign,it) } }
    val viewport=target?.viewport
    val localeTags=androidx.compose.ui.platform.LocalConfiguration.current.locales.toLanguageTags()
    val fontState=rememberSystemFontReadiness(sign.theme.typography.fontId)
    val revision=remember(sign,geometry,imeVisible,imeBottom,nativeImeHidden,density.density,density.fontScale,localeTags,fontState) { revisions.incrementAndGet() }
    val request=remember(sign,viewport,fitGeometry,revision,localeTags) {
        if(fontState.ready) viewport?.let { FitRequest(sign,it,revision,density.fontScale,density.density,localeTags) } else null
    }
    val reportGeometry by rememberUpdatedState(onFinalGeometry)
    val reportAdmission by rememberUpdatedState(onFinalAdmission)
    SideEffect { if(preparing) reportGeometry(revision) }
    LaunchedEffect(orientationAvailable) { if(!orientationAvailable) exit(incompatible) }
    LaunchedEffect(request,fitGeometry,active,fontState) {
        if(!fontState.ready) return@LaunchedEffect
        if(!active || fitGeometry==null || fitGeometry.physicalDegrees==null) return@LaunchedEffect
        if(request==null) { published=null; exit(unavailableGeometry); return@LaunchedEffect }
        // Revealing or resuming the same final target does not invalidate its existing
        // admission. Placement/draw still recheck the live native geometry every frame.
        if(published?.let { it.layout.revision==request.revision && it.forTarget(request,fitGeometry)!=null }==true) return@LaunchedEffect
        publication.begin(request)
        // Keep the last coherent frame independently of candidate publication. A sensor
        // target can invalidate the candidate viewport without invalidating the original
        // physical placement; the retained proof below still checks every native boundary.
        // runInterruptible cancels the serialized shaping/raster loop as soon as inputs change.
        val result=withContext(Dispatchers.Default) { runInterruptible { admission.evaluate(request) } }
        val current=reader(fitGeometry.boundsPx)
        if(!geometryIsCurrent(fitGeometry,current)) { geometry=current; return@LaunchedEffect }
        if(preparing) reportAdmission(result)
        if(!publication.publish(result)) return@LaunchedEffect
        published=publication.visible?.let { PublishedDisplayLayout(it,fitGeometry) }
        if(!result.canShow) exit(if(result.failure?.reason==FitFailure.TooSmallViewport) unavailableGeometry else result.failure?.detail)
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val frameProof=if(active && !preparing && request!=null && fitGeometry!=null)
        published?.forRetainedSensorFrame(request,fitGeometry) else null
    val visibleLayout=frameProof?.layout
    val motionTime by rememberThemeTime(retainedPlayback,sign.theme,active && !preparing && visibleLayout!=null,motionPaused)
    val interaction=Modifier.focusRequester(focus).onPreviewKeyEvent {
            if(it.key==Key.Escape && it.type==KeyEventType.KeyDown) { exit(null); true } else false
        }.focusable().semantics {
            val actionLabel=if(preparing) cancelLabel else exitLabel
            if(preparing) contentDescription=cancelLabel
            onClick(actionLabel) { exit(null); true }
            customActions=buildList {
                add(CustomAccessibilityAction(actionLabel) { exit(null); true })
                if(!preparing && retainedPlayback.failed) add(CustomAccessibilityAction(retryLabel) { retainedPlayback.retry(); true })
                else if(!preparing && sign.theme.motion.enabled) add(CustomAccessibilityAction(motionLabel) { onMotionPausedChanged(!motionPaused); true })
            }
            if(!preparing && retainedPlayback.failed) { contentDescription=failure; liveRegion=LiveRegionMode.Polite }
        }
    Box(Modifier.fillMaxSize().background(if(preparing) Color.Transparent else Color.Black).testTag("display-root")
        .then(interaction).pointerInput(Unit) { detectTapGestures(onDoubleTap={ exit(null) }) }) {
        FrameGeometryLayer(frameProof?.geometry ?: geometry,reader,{ if(geometry!=it) geometry=it },frameProof) {
            Box(Modifier.fillMaxSize()) {
                visibleLayout?.let { SignSurface(sign,it,motionTime,Modifier.fillMaxSize().testTag("display-sign"),retainedPlayback.failed,retainedPlayback::renderingFailed,retainedPlayback.diagnostics) }
                if(!preparing && geometry?.physicalDegrees==null && orientationAvailable) {
                    Text(waiting,Modifier.safeDrawingPadding().padding(16.dp))
                }
            }
        }
    }
}

/** Gate placement AND draw, including cached layers, on exact geometry or a current-compatible proof. */
@Composable
internal fun FrameGeometryLayer(expected: DisplayGeometry?,readGeometry: (Rect) -> DisplayGeometry,
                                onObserved: (DisplayGeometry) -> Unit,proof: DisplayFrameProof?=null,content: @Composable () -> Unit) {
    val reader by rememberUpdatedState(readGeometry)
    val observed by rememberUpdatedState(onObserved)
    val permits: (DisplayGeometry) -> Boolean={ current ->
        if(proof==null) geometryIsCurrent(expected,current)
        else proof.geometry==expected && proof.permits(current)
    }
    val transform=expected?.physicalDegrees?.takeIf { expected.boundsPx.valid() }?.let {
        rotationTransform(it,expected.windowDegrees,expected.boundsPx)
    }
    Layout(content=content,modifier=Modifier.fillMaxSize().drawWithContent {
        val current=reader(Rect(0f,0f,size.width,size.height))
        observed(current)
        if(permits(current)) drawContent()
    }) { measurables,constraints ->
        val bounds=Rect(0f,0f,constraints.maxWidth.toFloat(),constraints.maxHeight.toFloat())
        observed(reader(bounds))
        val logical=transform?.logicalBoundsPx ?: bounds
        val child=measurables.single().measure(Constraints.fixed(logical.width.roundToInt(),logical.height.roundToInt()))
        layout(constraints.maxWidth,constraints.maxHeight) {
            val current=reader(bounds)
            observed(current)
            if(permits(current)) {
                val offset=transform?.logicalPlacementPx ?: androidx.compose.ui.geometry.Offset.Zero
                val x=offset.x.toInt(); val y=offset.y.toInt()
                child.placeWithLayer(x,y) {
                    translationX=offset.x-x; translationY=offset.y-y
                    rotationZ=transform?.rotationDegrees?.toFloat() ?: 0f
                }
            }
        }
    }
}
