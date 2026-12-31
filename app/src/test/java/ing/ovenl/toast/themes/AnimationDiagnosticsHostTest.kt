package ing.ovenl.toast.themes

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.display.DisplayGeometry
import ing.ovenl.toast.display.DisplayScreen
import ing.ovenl.toast.display.EdgeInsets
import ing.ovenl.toast.editor.EditableSignPreview
import ing.ovenl.toast.editor.EditorState
import ing.ovenl.toast.model.Draft
import ing.ovenl.toast.model.LayerSpec
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.model.ThemeSnapshot
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.ui.ToastChrome
import ing.ovenl.toast.ui.ToastChromeTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Hook correctness only: forced software host draws and the Compose test clock deliberately
 * provide controlled inputs. These tests do not prove automatic invalidation, GPU rendering,
 * device animation, or presentation. The diagnostic panel is never shown beside a tested sign.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AnimationDiagnosticsHostTest {
    @get:Rule val compose = createComposeRule()
    @org.junit.Before fun debugBuildOnly() { org.junit.Assume.assumeTrue(ing.ovenl.toast.BuildConfig.DEBUG) }
    private lateinit var view: android.view.View
    private val privateMessage = "PRIVATE SIGN 7394"
    private val privateRecipe = "PRIVATE-RECIPE-8462"

    @Test fun panel_captures_once_even_after_trace_changes_and_unrelated_recomposition() {
        val editor = animationDiagnostics.begin(AnimationSurface.Editor)
        animationDiagnostics.begin(AnimationSurface.Fullscreen)
        editor.draw(40_000_000L, false)
        editor.failure(IllegalArgumentException(privateMessage))
        val expected = animationDiagnosticReport()
        var unrelated by mutableIntStateOf(0)
        var open by mutableStateOf(true)
        var parentCompositions = 0
        compose.setContent {
            @Suppress("UNUSED_VARIABLE") val observedUnrelatedState = unrelated
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                view = LocalView.current
                ToastChromeTheme {
                    Surface(Modifier.requiredSize(393.dp, 850.dp), color = ToastChrome.Background) {
                        Column { if (open) AnimationDiagnosticsPanel() }
                    }
                }
            }
            SideEffect { parentCompositions++ }
        }
        compose.onNodeWithTag("animation-diagnostics-report").assertTextEquals(expected)
        captureReadout() // Static native-host UI sizing/contrast evidence only.
        val initialCompositions = parentCompositions
        compose.runOnIdle {
            editor.draw(240_000_000L, true)
            editor.emitted(240_000_000L)
        }
        compose.waitForIdle()
        assertEquals("Plain trace mutations must not schedule composition", initialCompositions, parentCompositions)
        compose.onNodeWithTag("animation-diagnostics-report").assertTextEquals(expected)
        compose.runOnIdle { unrelated++ }
        compose.waitForIdle()
        assertTrue(parentCompositions > initialCompositions)
        compose.onNodeWithTag("animation-diagnostics-report").assertTextEquals(expected)
        assertFalse(expected.contains(privateMessage))
        assertFalse("Unobserved diagnostic values are labeled unknown",expected.contains("null"))

        compose.runOnIdle { open = false }
        compose.onNodeWithTag("animation-diagnostics-report").assertDoesNotExist()
        compose.runOnIdle { open = true }
        val reopened = animationDiagnosticReport()
        assertNotEquals(expected, reopened)
        compose.onNodeWithTag("animation-diagnostics-report").assertTextEquals(reopened)
    }

    @Test fun empty_editor_canvas_records_consumed_time_and_failure_only_in_editor_record() = verifyEditorHooks("")

    @Test fun admitted_editor_sign_surface_records_consumed_time_and_failure_only_in_editor_record() = verifyEditorHooks(privateMessage)

    private fun verifyEditorHooks(message: String) {
        val untouched = animationDiagnostics.begin(AnimationSurface.Fullscreen).snapshot()
        val playback = ThemePlayback(diagnosticSurface = AnimationSurface.Editor)
        val trace = requireNotNull(playback.diagnostics)
        val valid = theme()
        var state by mutableStateOf(candidate(message, valid))
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                view = LocalView.current
                Box(Modifier.requiredSize(360.dp, 240.dp)) {
                    EditableSignPreview(state, {}, remember { FocusRequester() }, { _, _ -> }, playback, true)
                }
            }
        }
        awaitTag(if (message.isEmpty()) "editor-preview-background" else "editor-preview-sign")
        assertAdvancingConsumedTimes(trace)
        assertEquals(untouched, animationDiagnostics.snapshot(AnimationSurface.Fullscreen))

        compose.runOnIdle { state = candidate(message, broken(valid)) }
        awaitTag(if (message.isEmpty()) "editor-preview-background" else "editor-preview-sign")
        drawWindow()
        assertEquals("IllegalArgumentException", trace.snapshot().failure)
        assertTrue(playback.failed)
        assertEquals(false, trace.snapshot().hardware)
        assertEquals(untouched, animationDiagnostics.snapshot(AnimationSurface.Fullscreen))
        assertNoPrivateContent()
    }

    @Test fun display_surface_records_consumed_time_and_failure_only_in_fullscreen_record() {
        val untouched = animationDiagnostics.begin(AnimationSurface.Editor).snapshot()
        val playback = ThemePlayback(diagnosticSurface = AnimationSurface.Fullscreen)
        val trace = requireNotNull(playback.diagnostics)
        val valid = theme()
        var sign by mutableStateOf(SignSnapshot(privateMessage, valid))
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                view = LocalView.current
                Box(Modifier.requiredSize(360.dp, 240.dp)) {
                    DisplayScreen(sign, 0, 0, true, true, onExit = {}, playback = playback,
                        readFrameGeometry = { DisplayGeometry(it, EdgeInsets(0f, 0f, 0f, 0f), null, 0, 0, 1f, 1f) })
                }
            }
        }
        awaitTag("display-sign")
        assertAdvancingConsumedTimes(trace)
        assertEquals(untouched, animationDiagnostics.snapshot(AnimationSurface.Editor))
        compose.runOnIdle { sign = sign.copy(theme = broken(valid)) }
        awaitTag("display-sign")
        drawWindow()
        assertEquals("IllegalArgumentException", trace.snapshot().failure)
        assertTrue(playback.failed)
        assertEquals(false, trace.snapshot().hardware)
        assertEquals(untouched, animationDiagnostics.snapshot(AnimationSurface.Editor))
        assertNoPrivateContent()
    }

    private fun assertAdvancingConsumedTimes(trace: AnimationTrace) {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        drawWindow()
        val first = trace.snapshot()
        assertTrue("Actual surface draw must invoke its diagnostic hook", first.draws > 0L)
        assertEquals(false, first.hardware)
        assertNotNull(first.drawNanos)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        drawWindow()
        val later = trace.snapshot()
        assertTrue(later.draws > first.draws)
        assertTrue("A later Canvas draw must record the consumed animation timestamp", later.drawNanos!! > first.drawNanos!!)
        assertTrue(later.advancingDraws > first.advancingDraws)
        // Emission and composition/draw are asynchronous: a newer emission may be pending when
        // the native draw completes. Exact equality would conflate the two diagnostic stages.
        assertTrue("A draw cannot consume a timestamp newer than any successful emission",
            later.drawNanos!! <= later.emittedNanos)
        assertNull(later.failure)
    }

    private fun awaitTag(tag: String) {
        compose.mainClock.advanceTimeByFrame()
        compose.waitUntil(30_000) {
            compose.mainClock.advanceTimeByFrame()
            compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
    }

    private fun theme() = ThemeCatalog.presets.first { it.id == "snowfall" }.snapshot.copy(presetId = privateRecipe)
    private fun broken(theme: ThemeSnapshot) = theme.copy(layers = theme.layers +
        LayerSpec.Pattern(privateRecipe, emptyList(), .5f, 1f, 0f, .5f))
    private fun candidate(message: String, theme: ThemeSnapshot) = EditorState(
        Draft("test-only", message, theme, true, 0),
        InputPolicy().validate(message, false, AndroidTextBoundaries()), hydrated = true)

    private fun assertNoPrivateContent() {
        val report = animationDiagnosticReport()
        assertFalse(report.contains(privateMessage))
        assertFalse(report.contains(privateRecipe))
    }

    private fun drawWindow() {
        compose.runOnIdle {
            val root = view.rootView
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            try { root.draw(android.graphics.Canvas(bitmap)) } finally { bitmap.recycle() }
        }
    }

    private fun captureReadout() {
        compose.runOnIdle {
            val root = view.rootView
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            try {
                root.draw(android.graphics.Canvas(bitmap))
                val file = File("build/reports/native-host/animation-diagnostics/readout.png")
                file.parentFile!!.mkdirs()
                file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally { bitmap.recycle() }
        }
    }
}
