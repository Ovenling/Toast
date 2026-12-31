package ing.ovenl.toast.themes

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.editor.EditorAction
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Real Activity lifecycle, real retained playback and actual Compose clocks/Canvas.
 * This is native Robolectric integration evidence, not physical-device proof.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeActivityPlaybackHostTest {
    @get:Rule val compose=createEmptyComposeRule()

    @Test fun actual_activity_editor_moves_pixels_stops_in_background_and_resumes() = verifyActivityPlayback("gradient-flow")

    @Test fun periodic_checker_uses_the_normal_activity_and_motion_preference_contract() = verifyActivityPlayback("checker-glide")

    private fun verifyActivityPlayback(id: String) {
        val previous=System.setProperty("robolectric.createActivityContexts","true")
        compose.mainClock.autoAdvance=false
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity=controller.get()
            compose.waitUntil(20_000) {
                compose.mainClock.advanceTimeBy(100)
                activity.editor.state.value.hydrated
            }
            val theme=ThemeCatalog.presets.first { it.id==id }.snapshot
            compose.runOnIdle { activity.editor.onAction(EditorAction.ApplyTheme(theme)) }
            compose.mainClock.advanceTimeBy(1_000)
            val playback=activity.editor.previewPlayback
            val before=playback.clock.elapsedNanos
            val first=pixels(activity)
            compose.mainClock.advanceTimeBy(2_000)
            val after=playback.clock.elapsedNanos
            val second=pixels(activity)
            assertTrue("MainActivity must activate the live editor clock",after>before)
            assertTrue("The actual Activity editor background must visibly change",first.indices.any { first[it]!=second[it] })
            assertFalse(playback.failed)

            // OS animation preferences must not silently stop an explicitly animated sign.
            val power=activity.getSystemService(android.os.PowerManager::class.java)
            org.robolectric.Shadows.shadowOf(power).setIsPowerSaveMode(true)
            android.provider.Settings.Global.putFloat(activity.contentResolver,android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0f)
            assertTrue(power.isPowerSaveMode)
            assertEquals(0f,android.provider.Settings.Global.getFloat(activity.contentResolver,android.provider.Settings.Global.ANIMATOR_DURATION_SCALE))
            val reducedBefore=playback.clock.elapsedNanos
            val reducedFirst=pixels(activity)
            compose.mainClock.advanceTimeBy(2_000)
            assertTrue(playback.clock.elapsedNanos>reducedBefore)
            val reducedLater=pixels(activity)
            assertTrue("Zero OS animator scale and battery saver must not stop the sign",reducedFirst.indices.any { reducedFirst[it]!=reducedLater[it] })

            controller.pause().stop()
            val stopped=playback.clock.elapsedNanos
            compose.mainClock.advanceTimeBy(10_000)
            assertEquals(stopped,playback.clock.elapsedNanos)
            controller.start().resume()
            compose.mainClock.advanceTimeBy(1_000)
            val resumed=playback.clock.elapsedNanos
            assertTrue("MainActivity resume must reactivate the retained clock",resumed>stopped)
            assertTrue("Background wall time must not be added",resumed-stopped<2_000_000_000)
        } finally {
            controller.pause().stop().destroy()
            previous?.let { System.setProperty("robolectric.createActivityContexts",it) } ?: System.clearProperty("robolectric.createActivityContexts")
        }
    }

    private fun pixels(activity:MainActivity):IntArray {
        val bounds=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        lateinit var result:IntArray
        compose.runOnIdle {
            val root=activity.window.decorView
            val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
            try {
                root.draw(android.graphics.Canvas(bitmap))
                val width=bounds.width.toInt(); val height=bounds.height.toInt()
                result=IntArray(width*height)
                bitmap.getPixels(result,0,width,bounds.left.toInt(),bounds.top.toInt(),width,height)
            } finally { bitmap.recycle() }
        }
        return result
    }
}
