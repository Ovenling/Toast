package ing.ovenl.toast.editor

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.data.DraftRepository
import ing.ovenl.toast.data.Preferences
import ing.ovenl.toast.data.PreferencesRepository
import ing.ovenl.toast.history.HistoryTestRepository
import ing.ovenl.toast.model.Draft
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.text.*
import ing.ovenl.toast.themes.ThemeCatalog
import ing.ovenl.toast.ui.ToastChromeTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The production VM receives every pending/completed preview result. Snapshot-only fixtures
 * that record the proof without feeding it back into EditorState cannot expose this cycle. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class PreviewFeedbackStabilityHostTest {
    @get:Rule val compose=createComposeRule(effectContext=StandardTestDispatcher())
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val drafts=object:DraftRepository {
        override val draft=MutableStateFlow<Draft?>(Draft("feedback","",ThemeCatalog.classic,true,0))
        override suspend fun save(draft:Draft) { this.draft.value=draft }
        override suspend fun clear() { draft.value=null }
    }
    private val preferences=object:PreferencesRepository {
        override val preferences=MutableStateFlow(Preferences(historyNoticeSeen=true))
        override suspend fun update(transform:(Preferences)->Preferences) { preferences.value=transform(preferences.value) }
    }
    private val editor=EditorViewModel(drafts,preferences,HistoryTestRepository(),AndroidTextBoundaries(),scope)
    private var height by mutableIntStateOf(850)
    private data class Report(val sign:SignSnapshot,val result:AdmissionResult?)
    private data class Frame(val preview:Rect,val controls:Rect,val warning:Boolean,val pending:Boolean)
    private val reports=mutableListOf<Report>()
    @After fun stop() { scope.cancel() }

    private fun content() {
        compose.mainClock.autoAdvance=false
        compose.setContent {
            val configuration=Configuration(LocalConfiguration.current).apply {
                orientation=Configuration.ORIENTATION_PORTRAIT
            }
            CompositionLocalProvider(LocalDensity provides Density(1f),LocalConfiguration provides configuration) {
                val state by editor.state.collectAsState()
                val context=LocalContext.current.applicationContext
                val density=LocalDensity.current
                val direction=LocalLayoutDirection.current
                val measurer=remember(context,density,direction) {
                    TextMeasurer(createFontFamilyResolver(context),density,direction,cacheSize=0)
                }
                val admission=remember(measurer,context) {
                    SignAdmission(ComposeSignFitter(measurer,FontResolver(context)),editor.admissionProofs)
                }
                ToastChromeTheme {
                    Box(Modifier.requiredSize(393.dp,height.dp)) {
                        EditorScreen(state,editor::onAction,onPreviewResult={ sign,result ->
                            reports+=Report(sign,result)
                            editor.previewResult(sign,result)
                        },signAdmission=admission)
                    }
                }
            }
        }
        compose.waitUntil(20_000) {
            frame()
            editor.state.value.hydrated
        }
    }

    @Test fun typing_nine_digits_settles_without_a_distance_warning_instead_of_resizing_forever() {
        content()
        compose.onNodeWithTag("message-input").performClick().performTextInput("123456789")
        assertSettles("nine-digits")
        assertEquals("123456789",editor.state.value.value.text)
        assertTrue("The literal nine-digit report exercises its minimum-viewport small-type warning",
            reports.any { it.result?.warnsSmallType==true })
        compose.onNodeWithText("This message fits, but may be hard to read from a distance.").assertDoesNotExist()
        compose.onNodeWithText("Shorten message").assertDoesNotExist()
        compose.onNodeWithTag("show-button").assertIsEnabled()
    }

    @Test fun keyboard_sized_viewport_then_keyboard_dismissal_preserve_stable_geometry_and_selection() {
        content()
        compose.runOnIdle { height=440 }
        frame()
        val field=compose.onNodeWithTag("message-input")
        field.performClick().performTextInput("123456789")
        assertSettles("nine-digits-ime")
        field.performTextInputSelection(TextRange(2,6))
        val nativeFieldId=field.fetchSemanticsNode().id
        // A canonical 16:9 preview needs no new proof when only available height changes.
        compose.runOnIdle { height=850 }
        assertSettles("nine-digits-ime-dismissed")
        assertEquals(nativeFieldId,field.fetchSemanticsNode().id)
        assertEquals(TextRange(2,6),editor.state.value.value.selection)
        field.assertIsFocused()
    }

    private fun assertSettles(label:String) {
        // Admission runs on Dispatchers.Default. Drive actual frames, allowing the worker to
        // complete, rather than letting the test clock spin through a single final screenshot.
        compose.waitUntil(30_000) {
            frame()
            reports.any { it.sign.message=="123456789" && it.result!=null }
        }
        val frames=mutableListOf<Frame>()
        compose.waitUntil(20_000) {
            frame()
            frames+=Frame(bounds("editor-preview"),bounds("browse-themes"),
                editor.state.value.warnsSmallType,editor.state.value.fitResult==null)
            // 90 consecutive sampled rendered layouts expose periodic feedback even if a
            // particular completed proof happens to coincide with the first snapshot.
            frames.size>=90
        }
        val current=reports.filter { it.sign.message=="123456789" }
        val trace="reports="+current.joinToString { report ->
            report.result?.let { "done(warning=${it.warnsSmallType},height=${it.layout?.safeRectPx?.height},failure=${it.failure?.reason})" } ?: "pending"
        }+"\nframes="+frames.joinToString("\n")
        File("build/reports/preview-feedback/$label.txt").apply { parentFile!!.mkdirs();writeText(trace) }
        assertTrue("A fixed draft can need its original proof plus one layout-dependent proof, not an endless restart. $trace",
            current.count { it.result==null }<=2)
        assertEquals("Preview and controls must remain still in every trailing sampled frame. $trace",
            1,frames.takeLast(60).map { it.preview to it.controls }.distinct().size)
        assertTrue("The final native edit has a completed proof. $trace",editor.state.value.fitResult is FitResult.Fits)
    }

    private fun frame() { compose.mainClock.advanceTimeByFrame();compose.waitForIdle() }
    private fun bounds(tag:String)=compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
}
