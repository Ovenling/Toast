package ing.ovenl.toast

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.geometry.Rect
import ing.ovenl.toast.display.DisplayGeometry
import ing.ovenl.toast.display.GeometryObservingFrame
import ing.ovenl.toast.display.WindowGeometrySource
import ing.ovenl.toast.display.OrientationContext
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import ing.ovenl.toast.editor.EditorViewModel
import ing.ovenl.toast.editor.EditorAction
import ing.ovenl.toast.history.HistoryShortcuts
import ing.ovenl.toast.history.HistoryViewModel
import ing.ovenl.toast.favorites.*
import ing.ovenl.toast.themes.ThemeEditorViewModel
import ing.ovenl.toast.settings.*
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import ing.ovenl.toast.display.DisplayWindowController
import ing.ovenl.toast.display.PhysicalRotationController
import ing.ovenl.toast.model.Destination
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.AndroidTextBoundaries
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val inputPolicy=InputPolicy()
    private val boundaries=AndroidTextBoundaries()
    lateinit var navigation: ToastNavigationState
        private set
    lateinit var editor: EditorViewModel
        private set
    lateinit var history: HistoryViewModel
        private set
    lateinit var favorites: FavoritesViewModel
        private set
    lateinit var themes: ThemeEditorViewModel
        private set
    lateinit var settings:SettingsViewModel
        private set
    private var preparationActive by mutableStateOf(false)
    private lateinit var windowController: DisplayWindowController
    private var rotationController: PhysicalRotationController? by mutableStateOf(null)
    private var rotationContext: OrientationContext?=null
    private lateinit var geometrySource: WindowGeometrySource
    val displayActive: Boolean get()=active
    private var resumed=false
    private var active by mutableStateOf(false)
    private var foregroundActive by mutableStateOf(false)
    private var rotationDegrees by mutableIntStateOf(0)
    private var hingePx by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    private var receiverRegistered=false
    private lateinit var displayManager: DisplayManager
    private val screenReceiver=object: BroadcastReceiver() {
        override fun onReceive(context: Context?,intent: Intent?) { refreshWindowState() }
    }
    private val displayListener=object: DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if(display?.displayId==displayId) {
                rotationDegrees=(display?.rotation ?: 0)*90
                geometrySource.updateRotation(rotationDegrees)
                refreshWindowState()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        allowWindowCapture(window) // Fixed before content, hydration, or a failed preference read.
        // Live routes survive configuration changes in the retained ViewModel.
        navigation=ViewModelProvider(this)[ToastNavigationState::class.java]
        val repositories=(application as ToastApplication).repositories
        editor=ViewModelProvider(this,object:ViewModelProvider.Factory {
            override fun <T:ViewModel> create(modelClass:Class<T>):T {
                require(modelClass==EditorViewModel::class.java)
                @Suppress("UNCHECKED_CAST")
                return EditorViewModel(repositories.drafts,repositories.preferences,repositories.history,boundaries) as T
            }
        })[EditorViewModel::class.java]
        val retainedEditor=editor
        val retainedNavigation=navigation
        val accessibility=applicationContext.getSystemService(AccessibilityManager::class.java)
        history=ViewModelProvider(this,object:ViewModelProvider.Factory {
            override fun <T:ViewModel> create(modelClass:Class<T>):T {
                require(modelClass==HistoryViewModel::class.java)
                @Suppress("UNCHECKED_CAST")
                return HistoryViewModel(repositories.history,{ entry ->
                    retainedEditor.onAction(EditorAction.Restore(entry))
                    retainedNavigation.openEditor()
                },undoTimeoutMillis={ original ->
                    accessibility.getRecommendedTimeoutMillis(original.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                        AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS).toLong()
                }) as T
            }
        })[HistoryViewModel::class.java]
        favorites=ViewModelProvider(this,object:ViewModelProvider.Factory {
            override fun <T:ViewModel> create(modelClass:Class<T>):T {
                require(modelClass==FavoritesViewModel::class.java)
                @Suppress("UNCHECKED_CAST")
                return FavoritesViewModel(repositories.favorites,{ entry ->
                    retainedEditor.onAction(EditorAction.Restore(entry.asHistoryEntry()))
                    retainedNavigation.openEditor()
                },boundaries,undoTimeoutMillis={ original ->
                    accessibility.getRecommendedTimeoutMillis(original.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                        AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS).toLong()
                }) as T
            }
        })[FavoritesViewModel::class.java]
        themes=ViewModelProvider(this,object:ViewModelProvider.Factory {
            override fun <T:ViewModel> create(modelClass:Class<T>):T {
                require(modelClass==ThemeEditorViewModel::class.java)
                @Suppress("UNCHECKED_CAST")
                return ThemeEditorViewModel(repositories.personalThemes) as T
            }
        })[ThemeEditorViewModel::class.java]
        settings=ViewModelProvider(this,object:ViewModelProvider.Factory {
            override fun <T:ViewModel> create(modelClass:Class<T>):T {
                require(modelClass==SettingsViewModel::class.java)
                @Suppress("UNCHECKED_CAST")
                return SettingsViewModel(repositories.preferences) as T
            }
        })[SettingsViewModel::class.java]
        windowController=DisplayWindowController(this)
        geometrySource=WindowGeometrySource(this)
        rotationDegrees=(display?.rotation ?: 0)*90
        refreshWindowState() // Restore the retained fullscreen window lock before composing anything.
        displayManager=getSystemService(DisplayManager::class.java)
        displayManager.registerDisplayListener(displayListener,Handler(Looper.getMainLooper()))
        ContextCompat.registerReceiver(this,screenReceiver,IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT)
        },ContextCompat.RECEIVER_NOT_EXPORTED)
        receiverRegistered=true
        lifecycleScope.launch {
            settings.state.map { it.preferences.increaseScreenBrightness }.distinctUntilChanged().collect {
                refreshWindowState()
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                WindowInfoTracker.getOrCreate(this@MainActivity).windowLayoutInfo(this@MainActivity).collect { info ->
                    hingePx=fullOcclusionBounds(info.displayFeatures.filterIsInstance<FoldingFeature>())
                    geometrySource.updateHinge(hingePx)
                }
            }
        }
        // Own this inset-observation container; no existing host listener is replaced.
        val frame=GeometryObservingFrame(this,geometrySource)
        val composeView=ComposeView(this)
        frame.addView(composeView,ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT))
        if (savedInstanceState == null) openHistoryShortcut(intent)
        setContentView(frame)
        composeView.setContent {
            val controller=rotationController!!
            val physical by controller.orientation.collectAsState()
            ToastApp(inputPolicy,boundaries,navigation,physical,rotationDegrees,controller.isAvailable,
                active,hingePx,onDestinationChanged=::refreshWindowState,onExit=::exitDisplay,readFrameGeometry=geometrySource::read,
                editor=editor,preparationActive=preparationActive,history=history,foregroundActive=foregroundActive,themes=themes,settings=settings,favorites=favorites)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openHistoryShortcut(intent)
    }

    private fun openHistoryShortcut(intent: Intent?) {
        val id = HistoryShortcuts.entryId(this, intent) ?: return
        val repositories = (application as ToastApplication).repositories
        if (navigation.session != null || navigation.preparationId != null) exitDisplay()
        else navigation.openEditor()
        editor.showHistoryShortcut(
            load = { repositories.history.findActive(id)?.sign },
            onShown = { repositories.recordHistoryShortcutShown(id) },
        )
    }

    fun refreshWindowState() {
        if(!::windowController.isInitialized) return
        val context=navigation.orientationContext(display?.displayId ?: -1)
        if(rotationController==null || rotationContext!=context) {
            rotationController?.close()
            rotationContext=context
            // A fresh Show must not wait for physical movement (a flat/diagonal device may
            // emit no usable cardinal). Start in the actual held window orientation; the
            // first accepted sensor reading replaces it normally. A retained live-session
            // cardinal still wins, and no attached display still means unknown geometry.
            val seed=navigation.orientationSeed(context) ?: context?.let { display?.rotation?.times(90) }
            geometrySource.updatePhysical(seed)
            rotationController=PhysicalRotationController(this,seed) { degrees ->
                context?.let { navigation.retainPhysicalOrientation(it,degrees) }
                geometrySource.updatePhysical(degrees)
            }
        }
        val interactive=getSystemService(PowerManager::class.java).isInteractive &&
            !getSystemService(KeyguardManager::class.java).isKeyguardLocked
        foregroundActive=resumed && interactive
        preparationActive=navigation.preparationId!=null && resumed && interactive
        active=navigation.destination==Destination.Display && navigation.session!=null && resumed && interactive
        editor.previewPlayback.setHostActive(foregroundActive && navigation.destination==Destination.Editor && navigation.preparationId==null)
        if(::themes.isInitialized) themes.playback.setHostActive(foregroundActive && navigation.destination in listOf(Destination.Themes,Destination.ThemeEditor))
        navigation.session?.playback?.setHostActive(active)
        windowController.update(navigation.destination,resumed,interactive,navigation.session!=null,
            preparing=navigation.preparationId!=null,increaseScreenBrightness=settings.state.value.preferences.increaseScreenBrightness)
        rotationController?.setActive(active || preparationActive)
    }

    fun currentDisplayGeometry(bounds: Rect): DisplayGeometry = geometrySource.read(bounds)

    fun exitDisplay(explanation: String?=null) {
        // Restore FULL_USER before the Editor can be presented by the next composition.
        windowController.update(Destination.Editor,resumed,true,false)
        rotationController?.setActive(false)
        active=false
        navigation.session?.playback?.setHostActive(false)
        preparationActive=false
        editor.onAction(EditorAction.ReturnToEditor)
        navigation.exitDisplay(explanation)
    }

    override fun onStart() { geometrySource.awaitHinge(); super.onStart() }
    override fun onResume() {
        super.onResume()
        resumed=true
        refreshWindowState()
        (application as ToastApplication).repositories.historyShortcuts.refresh()
    }
    override fun onPause() { editor.background(); resumed=false; refreshWindowState(); super.onPause() }
    override fun onDestroy() {
        if(receiverRegistered) unregisterReceiver(screenReceiver)
        if(::displayManager.isInitialized) displayManager.unregisterDisplayListener(displayListener)
        rotationController?.close()
        if(::windowController.isInitialized) windowController.close()
        super.onDestroy()
    }
}

/** Conservatively reserve the bounding rectangle of ALL fully occluding folds. The existing
 * single-region model may sacrifice usable inter-fold space, but must never ignore a later fold.
 */
internal fun fullOcclusionBounds(features: List<FoldingFeature>): Rect? =
    features.filter { it.occlusionType==FoldingFeature.OcclusionType.FULL }.map {
        Rect(it.bounds.left.toFloat(),it.bounds.top.toFloat(),it.bounds.right.toFloat(),it.bounds.bottom.toFloat())
    }.reduceOrNull { a,b -> Rect(minOf(a.left,b.left),minOf(a.top,b.top),maxOf(a.right,b.right),maxOf(a.bottom,b.bottom)) }
