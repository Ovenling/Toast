package ing.ovenl.toast.themes

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.editor.EditorPreview
import ing.ovenl.toast.editor.EditableSignPreview
import ing.ovenl.toast.editor.EditorState
import ing.ovenl.toast.model.Draft
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.AdmissionResult
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.model.SignSnapshot
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Drives production rememberThemeTime with Compose's frame clock, then paints the actual preview.
 * No injected ThemeClock timestamps and no hand-set renderer time. Native host, not a device.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36], qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeLivePlaybackHostTest {
    @get:Rule val compose=createComposeRule()
    private val playback=ThemePlayback()
    private var theme by mutableStateOf(ThemeCatalog.presets.take(31).first { it.snapshot.motion.enabled }.snapshot)
    private var active by mutableStateOf(true)
    private var paused by mutableStateOf(false)
    private lateinit var view:android.view.View
    private var editable=false
    private var admission:AdmissionResult?=null

    private fun content() {
        compose.mainClock.autoAdvance=false
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            view=LocalView.current
            Box(Modifier.requiredSize(360.dp,240.dp)) {
                if(editable) {
                    val state=EditorState(Draft("live","00427",theme,true,0),InputPolicy().validate("00427",false,AndroidTextBoundaries()),hydrated=true)
                    EditableSignPreview(state,{},remember { FocusRequester() },{ _,result -> admission=result },playback,active)
                } else EditorPreview(SignSnapshot("00427",theme),true,{ _,result -> admission=result },playback,active,paused)
            }
        } }
        awaitPreview()
    }

    private fun awaitPreview() {
        compose.mainClock.advanceTimeBy(100)
        compose.waitUntil(30_000) {
            compose.mainClock.advanceTimeByFrame()
            compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty() &&
                admission?.layout?.matches(SignSnapshot("00427",theme))==true
        }
        compose.mainClock.advanceTimeBy(100)
    }

    private fun pixels():IntArray {
        val bounds=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        lateinit var pixels:IntArray
        compose.runOnIdle {
            val root=view.rootView
            val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
            try {
                root.draw(android.graphics.Canvas(bitmap))
                val width=bounds.width.toInt(); val height=bounds.height.toInt()
                pixels=IntArray(width*height)
                bitmap.getPixels(pixels,0,width,bounds.left.toInt(),bounds.top.toInt(),width,height)
            } finally { bitmap.recycle() }
        }
        return pixels
    }

    @Test fun every_animated_preset_paints_new_pixels_from_the_live_compose_clock() = verifyAnimatedPresets(false)

    @Test fun focused_native_editing_keeps_every_animated_background_visibly_moving() = verifyAnimatedPresets(true)

    private fun verifyAnimatedPresets(focused:Boolean) {
        editable=focused
        content()
        val report=StringBuilder("theme,elapsedBeforeNanos,elapsedAfterNanos,changedBackgroundPixels,visibleChannelDeltaAtLeast8,totalPixels\n")
        for(preset in ThemeCatalog.presets.take(31).filter { it.snapshot.motion.enabled } + LoopingThemeCatalog.presets) {
            compose.runOnIdle { theme=preset.snapshot; playback.retry() }
            awaitPreview()
            if(focused) compose.onNodeWithTag("message-input").performClick().assertIsFocused()
            val first=pixels()
            val bounds=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
            val width=bounds.width.toInt()
            val scale=bounds.width/640f
            // Ignore all foreground/caret pixels: cursor blink must never count as background motion.
            val excluded=requireNotNull(admission?.layout).inkBoundsPx.inflate(24f)
            fun background(index:Int)=!excluded.contains(Offset((index%width)/scale,(index/width)/scale))
            val before=playback.clock.elapsedNanos
            compose.mainClock.advanceTimeBy(2_000)
            val later=pixels()
            val after=playback.clock.elapsedNanos
            val changed=first.indices.count { background(it) && first[it]!=later[it] }
            val visible=first.indices.count { index -> background(index) && listOf(0,8,16).any { shift ->
                kotlin.math.abs(((first[index] ushr shift) and 255)-((later[index] ushr shift) and 255))>=8
            } }
            report.append("${preset.id},$before,$after,$changed,$visible,${first.size}\n")
            assertTrue("${preset.id}: the visible selected preview must receive real Compose frames",after>before)
            assertTrue("${preset.id}: advancing the production clock must repaint its background",changed>0)
            assertFalse("${preset.id}: renderer must not have entered fallback",playback.failed)
        }
        File("build/reports/native-host/night-console/live-motion${if(focused) "-focused" else ""}.csv").apply { parentFile!!.mkdirs() }.writeText(report.toString())
    }

    @Test fun explicit_pause_and_inactive_preview_freeze_pixels_then_resume_without_catchup() {
        theme=ThemeCatalog.presets.take(31).first { it.id=="gradient-flow" }.snapshot
        content()
        compose.mainClock.advanceTimeBy(2_000)
        for(pauseInsteadOfHide in listOf(true,false)) {
            compose.runOnIdle { paused=pauseInsteadOfHide; active=pauseInsteadOfHide }
            compose.mainClock.advanceTimeBy(100)
            compose.waitForIdle()
            val before=playback.clock.elapsedNanos
            val frozen=pixels()
            compose.mainClock.advanceTimeBy(10_000)
            assertEquals(before,playback.clock.elapsedNanos)
            assertArrayEquals(frozen,pixels())
            compose.runOnIdle { paused=false; active=true }
            // Deliver the snapshotFlow transition before advancing the animation interval.
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
            assertTrue("Preview must resume after ${if(pauseInsteadOfHide) "pause" else "inactivity"}: before=$before after=${playback.clock.elapsedNanos}",playback.clock.elapsedNanos>before)
            assertTrue("Inactive wall time must not be added on resume",playback.clock.elapsedNanos-before<2_000_000_000)
            val resumed=pixels()
            assertTrue(frozen.indices.any { frozen[it]!=resumed[it] })
        }
    }
}
