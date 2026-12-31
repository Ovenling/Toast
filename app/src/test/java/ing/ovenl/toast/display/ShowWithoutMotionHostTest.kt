package ing.ovenl.toast.display

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.hardware.Sensor
import android.hardware.SensorManager
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.ToastApplication
import ing.ovenl.toast.editor.EditorAction
import ing.ovenl.toast.model.Destination
import ing.ovenl.toast.text.FitResult
import ing.ovenl.toast.themes.ThemeCatalog
import ing.ovenl.toast.themes.layercake.LayercakeCatalog
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowSensor
import java.io.File

/** Actual MainActivity -> Show -> admission -> foreground, with no accelerometer events.
 * Native-host pixels establish complete foreground; this is not a physical GPU/keyboard test. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w400dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShowWithoutMotionHostTest {
    @get:Rule val compose=createEmptyComposeRule()
    private var previousContextMode:String?=null
    private lateinit var host:ActivityController<MainActivity>
    private val activity get()=host.get()
    private val editor get()=activity.editor

    @Before fun prepareHost() {
        previousContextMode=System.setProperty("robolectric.createActivityContexts","true")
        val app=ApplicationProvider.getApplicationContext<ToastApplication>()
        shadowOf(app).grantPermissions("${app.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        shadowOf(app.getSystemService(SensorManager::class.java)).addSensor(ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER))
        runBlocking { app.repositories.preferences.update { it.copy(historyEnabled=false,draftRestoreEnabled=false) } }
        host=Robolectric.buildActivity(MainActivity::class.java).setup()
        compose.waitUntil(20_000) { compose.waitForIdle(); editor.state.value.hydrated }
        dispatchInsets(imeVisible=false)
    }
    @After fun restoreHost() {
        if(::host.isInitialized) host.pause().stop().destroy()
        previousContextMode?.let { System.setProperty("robolectric.createActivityContexts",it) }
            ?: System.clearProperty("robolectric.createActivityContexts")
    }

    @Test fun static_and_gpu_themes_repeatedly_show_complete_text_without_a_sensor_event() {
        // A real animated theme never becomes animation-idle. Step its normal clock, as the
        // Activity playback tests do, rather than pausing or replacing production rendering.
        compose.mainClock.autoAdvance=false
        val themes=listOf(ThemeCatalog.classic,LayercakeCatalog.presets.first { it.id=="layercake-ink_weather" }.snapshot)
        for((index,theme) in (themes+themes).withIndex()) {
            compose.runOnIdle { editor.onAction(EditorAction.ApplyTheme(theme)) }
            compose.mainClock.advanceTimeBy(100)
            compose.onNodeWithTag("message-input").performTextReplacement(" 0042$index ")
            advanceUntil("preview fit for entry $index") { editor.state.value.fitResult is FitResult.Fits }
            compose.onNodeWithTag("show-button").performClick()
            compose.mainClock.advanceTimeBy(100)
            // The Show handoff itself, not a test-injected cardinal, must seed the source.
            compose.runOnIdle {
                assertEquals(0,activity.currentDisplayGeometry(androidx.compose.ui.geometry.Rect(0f,0f,400f,800f)).physicalDegrees)
            }
            advanceUntil("display session for entry $index") { editor.state.value.displaySession!=null }
            advanceUntil("display foreground for entry $index") { compose.onAllNodesWithTag("display-sign").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("display-sign").assertContentDescriptionEquals(" 0042$index ")
            assertForegroundPixels("display-${if(index%2==0) "static" else "layercake"}-no-motion-$index")
            assertEquals(Destination.Display,activity.navigation.destination)
            compose.onNodeWithTag("display-root").performTouchInput { doubleClick() }
            advanceUntil("editor return for entry $index") { compose.onAllNodesWithTag("message-input").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("message-input").assertTextContains(" 0042$index ")
            assertNull(editor.state.value.displaySession)
            assertEquals(Destination.Editor,activity.navigation.destination)
        }
    }

    @Test fun hidden_ime_releases_preparation_without_motion_and_back_cancels_a_later_pending_show() {
        compose.onNodeWithTag("message-input").performTextReplacement("Keep the exact draft")
        compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.fitResult is FitResult.Fits }
        dispatchInsets(imeVisible=true)
        compose.onNodeWithTag("show-button").performClick()
        compose.runOnIdle { assertTrue(editor.state.value.showInFlight); assertNull(editor.state.value.displaySession) }
        compose.onNodeWithTag("display-sign").assertDoesNotExist()
        dispatchInsets(imeVisible=false)
        advanceUntil("IME-hidden display session",stepClock=false) { editor.state.value.displaySession!=null }
        advanceUntil("IME-hidden display foreground",stepClock=false) { compose.onAllNodesWithTag("display-sign").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("display-sign").assertContentDescriptionEquals("Keep the exact draft")
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("message-input").assertTextContains("Keep the exact draft")
        dispatchInsets(imeVisible=true)
        compose.onNodeWithTag("show-button").performClick()
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        dispatchInsets(imeVisible=false)
        compose.waitForIdle()
        assertFalse(editor.state.value.showInFlight)
        assertNull(editor.state.value.displaySession)
        compose.onNodeWithTag("display-root").assertDoesNotExist()
        compose.onNodeWithTag("message-input").assertTextContains("Keep the exact draft")
    }

    private fun dispatchInsets(imeVisible:Boolean) {
        compose.runOnIdle {
            fun observingFrame(view:View):GeometryObservingFrame? {
                if(view is GeometryObservingFrame) return view
                if(view is ViewGroup) for(index in 0 until view.childCount)
                    observingFrame(view.getChildAt(index))?.let { return it }
                return null
            }
            val frame=requireNotNull(observingFrame(activity.window.decorView))
            val insets=WindowInsets.Builder()
                .setInsets(WindowInsets.Type.systemBars(),Insets.of(0,24,0,24))
                .setInsetsIgnoringVisibility(WindowInsets.Type.systemBars(),Insets.of(0,24,0,24))
                .setInsets(WindowInsets.Type.ime(),Insets.of(0,0,0,if(imeVisible) 240 else 0))
                .setVisible(WindowInsets.Type.ime(),imeVisible).build()
            frame.dispatchApplyWindowInsets(insets)
        }
    }

    private fun advanceUntil(label:String,stepClock:Boolean=true,condition:()->Boolean) {
        println("SHOW_WITHOUT_MOTION waitingFor=$label")
        // Font/raster admission also posts work to Android's Main looper. A frame-clock
        // advance alone does not drain that queue when the condition only reads VM state.
        try {
            compose.waitUntil(30_000) {
                if(stepClock) compose.mainClock.advanceTimeBy(100)
                compose.waitForIdle()
                condition()
            }
        } catch(error:Throwable) {
            val root=activity.window.decorView
            val state=editor.state.value
            println("SHOW_WITHOUT_MOTION failedAt=$label autoAdvance=${compose.mainClock.autoAdvance} "+
                "geometry=${activity.currentDisplayGeometry(androidx.compose.ui.geometry.Rect(0f,0f,root.width.toFloat(),root.height.toFloat()))} "+
                "preparing=${state.showInFlight} token=${state.pendingToken} session=${state.displaySession!=null} "+
                "fit=${state.fitResult?.javaClass?.simpleName} error=${state.error} "+
                "layoutRevision=${state.displaySession?.layout?.revision} layoutTextRect=${state.displaySession?.layout?.textRectPx}")
            throw error
        }
    }

    private fun assertForegroundPixels(name:String) {
        compose.runOnIdle {
            val root=activity.window.decorView
            val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
            try {
                root.draw(Canvas(bitmap))
                val pixels=IntArray(bitmap.width*bitmap.height)
                bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
                assertTrue("Committed fullscreen must draw readable foreground pixels",pixels.count { it==android.graphics.Color.WHITE }>40)
                File("build/reports/native-host/editor-stability/$name.png").apply { parentFile!!.mkdirs() }
                    .outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
            } finally { bitmap.recycle() }
        }
    }
}
