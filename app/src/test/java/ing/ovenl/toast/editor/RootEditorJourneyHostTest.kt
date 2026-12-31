package ing.ovenl.toast.editor

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.asAndroidBitmap
import java.io.File
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.*
import ing.ovenl.toast.data.*
import ing.ovenl.toast.display.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Full root/preview/preflight/render integration on native Robolectric graphics, not a device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RootEditorJourneyHostTest {
    @get:Rule val compose=createComposeRule()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var rootActive by mutableStateOf(true)
    private var degrees by mutableIntStateOf(0)
    private var historyGate:CompletableDeferred<Unit>?=null
    private val calls=mutableListOf<SignSnapshot>()
    private var historyFailure:StorageError?=null
    private val drafts=object:DraftRepository {
        override val draft=MutableStateFlow<Draft?>(null)
        override suspend fun save(draft:Draft) { this.draft.value=draft }
        override suspend fun clear() { draft.value=null }
    }
    private val preferences=object:PreferencesRepository {
        override val preferences=MutableStateFlow(Preferences())
        override suspend fun update(transform:(Preferences)->Preferences) { preferences.value=transform(preferences.value) }
    }
    private val history=object:HistoryRepository {
        override fun observe(query:String)=flowOf(emptyList<HistoryEntry>())
        override suspend fun generation()=0L
        override suspend fun show(sign:SignSnapshot,expectedGeneration:Long,now:Long):HistoryWrite {
            calls+=sign; historyGate?.await(); historyFailure?.let { return HistoryWrite.Failed(it) }; return HistoryWrite.Saved(HistoryEntry("1","key",sign,now,now,1,null))
        }
        override suspend fun delete(id:String,now:Long,undoMillis:Long):UndoToken?=null
        override suspend fun undo(token:UndoToken,now:Long)=UndoResult.Invalidated
        override suspend fun clear():ClearResult=ClearResult.Cleared(1)
        override suspend fun purgeExpired(now:Long)=Unit
    }
    private lateinit var backDispatcher:androidx.activity.OnBackPressedDispatcher
    private lateinit var view:android.view.View
    private lateinit var focusManager:androidx.compose.ui.focus.FocusManager
    private lateinit var editor:EditorViewModel
    private val navigation=ToastNavigationState()
    @Before fun setup() {
        editor=EditorViewModel(drafts,preferences,history,AndroidTextBoundaries(),scope)
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            view=LocalView.current
            focusManager=androidx.compose.ui.platform.LocalFocusManager.current
            backDispatcher=androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            ToastApp(InputPolicy(),AndroidTextBoundaries(),navigation,physicalDegrees=degrees,active=rootActive,
                readFrameGeometry={ bounds -> DisplayGeometry(bounds,EdgeInsets(0f,0f,0f,0f),null,degrees,0,1f,1f) },
                editor=editor,preparationActive=rootActive)
        } }
    }
    @After fun cleanup() { scope.cancel() }
    @Test fun entry_preview_show_and_double_tap_return_use_one_exact_snapshot() {
        compose.onNodeWithTag("message-input").performTextInput(" 00427 ")
        compose.onNodeWithTag("show-button").assertExists()
        // Raster painting is Main-affine; drain the host Main queue while awaiting its proof.
        compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.fitResult is FitResult.Fits }
        assertTrue(calls.isEmpty())
        screenshot("editor-synthetic-order.png")
        compose.onNodeWithTag("show-button").performClick()
        awaitSession()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("display-sign").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("display-sign").assertContentDescriptionEquals(" 00427 ")
        screenshot("display-synthetic-order.png")
        assertEquals(listOf(editor.state.value.displaySession!!.sign),calls)
        compose.onNodeWithTag("display-root").performTouchInput { doubleClick() }
        compose.onNodeWithTag("message-input").assertTextContains(" 00427 ")
        assertEquals(1,calls.size)
    }
    @Test fun system_back_returns_to_the_exact_editor_draft() {
        val original=" 007\n\nCafe\u0301 "
        compose.onNodeWithTag("message-input").performTextInput(original)
        compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.fitResult is FitResult.Fits }
        compose.onNodeWithTag("show-button").performClick()
        awaitSession()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("display-sign").fetchSemanticsNodes().isNotEmpty() }
        compose.runOnIdle { backDispatcher.onBackPressed() }
        compose.onNodeWithTag("message-input").assertTextContains(original)
        compose.onNodeWithTag("display-root").assertDoesNotExist()
        assertEquals(Destination.Editor,navigation.destination)
        assertEquals(1,calls.size)
    }
    @Test fun retained_clear_and_new_message_policies_preserve_selection_without_editor_entry_buttons() {
        compose.onNodeWithTag("message-input").performTextInput(" 00427 ")
        compose.onNodeWithTag("message-input").performTextInputSelection(androidx.compose.ui.text.TextRange(1,4))
        val original=editor.state.value.value
        compose.onNodeWithText("Clear text").assertDoesNotExist()
        compose.runOnIdle { editor.onAction(EditorAction.ClearText) }
        assertEquals("",editor.state.value.value.text)
        compose.onNodeWithText("Undo").performScrollTo().performClick()
        assertEquals(original,editor.state.value.value)
        compose.onNodeWithText("New message").assertDoesNotExist()
        // Exercise retained policy directly; its editor entry button was removed.
        compose.runOnIdle { editor.onAction(EditorAction.NewMessage) }
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(original,editor.state.value.value)
        compose.onNodeWithText("New message").assertDoesNotExist()
        // Exercise retained policy directly; its editor entry button was removed.
        compose.runOnIdle { editor.onAction(EditorAction.NewMessage) }
        compose.onNodeWithText("Start new message").performClick()
        compose.waitUntil(5_000) { editor.state.value.value.text.isEmpty() }
        assertTrue(calls.isEmpty())
        compose.onNodeWithTag("message-input").assertTextContains("")
    }
    private fun awaitSession() { compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.displaySession!=null } }
    @Test fun pending_save_and_rotated_refit_never_publish_early_or_resave() {
        historyGate=CompletableDeferred()
        compose.onNodeWithTag("message-input").performTextInput("Ada")
        compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.fitResult is FitResult.Fits }
        compose.onNodeWithTag("show-button").performClick()
        compose.waitUntil(30_000) { compose.waitForIdle(); calls.size==1 }
        compose.onNodeWithTag("display-sign").assertDoesNotExist()
        compose.runOnIdle { degrees=90 }
        compose.onNodeWithTag("display-sign").assertDoesNotExist()
        compose.runOnIdle { historyGate!!.complete(Unit) }
        awaitSession()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("display-sign").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("display-sign").assertContentDescriptionEquals("Ada")
        compose.runOnIdle { rootActive=false }
        compose.onNodeWithTag("display-sign").assertDoesNotExist()
        compose.runOnIdle { rootActive=true }
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("display-sign").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1,calls.size)
    }
    @Test fun show_keeps_the_themed_preview_until_ready_without_a_black_status_screen() {
        historyGate=CompletableDeferred()
        compose.onNodeWithTag("message-input").performTextInput("Ready immediately")
        compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.fitResult is FitResult.Fits }
        // Remove caret/selection ink before comparing complete native preview frames.
        compose.runOnIdle { focusManager.clearFocus() }
        val previewBounds=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        val beforeShow=previewPixels(previewBounds)
        assertTrue("The reference preview must contain real foreground ink",beforeShow.any { it==android.graphics.Color.WHITE })
        screenshot("show-before-pending-editor.png")
        compose.onNodeWithTag("show-button").performClick()
        compose.waitUntil(30_000) { compose.waitForIdle(); calls.size==1 }
        compose.onNodeWithTag("editor-preview").assertIsDisplayed()
        compose.runOnIdle {
            val bitmap=android.graphics.Bitmap.createBitmap(view.width,view.height,android.graphics.Bitmap.Config.ARGB_8888)
            try {
                view.draw(android.graphics.Canvas(bitmap))
                val pixels=IntArray(bitmap.width*bitmap.height)
                bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
                assertTrue("The real pending frame must retain the editor background, not just its semantics",pixels.count { it==0xFF0E161D.toInt() }>pixels.size/4)
            } finally { bitmap.recycle() }
        }
        // A metric edit candidate can legitimately need a smaller raster-proven Display
        // layout. Its identity-only verified tag is not a visibility guarantee; compare the
        // complete actual frame so missing, changed, or partly erased text all fail.
        assertEquals(previewBounds,compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot)
        assertArrayEquals("Pending Show must retain every preview pixel",beforeShow,previewPixels(previewBounds))
        compose.onNodeWithTag("message-input").assertTextContains("Ready immediately")
        compose.onNodeWithTag("message-input").assert(SemanticsMatcher.keyNotDefined(androidx.compose.ui.semantics.SemanticsActions.SetText))
        compose.onNodeWithTag("open-history").assertIsNotEnabled()
        assertEquals(Destination.Editor,navigation.destination)
        compose.onNodeWithText("Checking the complete sign…").assertDoesNotExist()
        compose.onNodeWithText("Saving this sign…").assertDoesNotExist()
        compose.onNodeWithTag("display-sign").assertDoesNotExist()
        screenshot("show-pending-themed-editor.png")
        compose.mainClock.autoAdvance=false
        compose.runOnIdle { historyGate!!.complete(Unit) }
        repeat(8) { frame ->
            compose.mainClock.advanceTimeByFrame()
            if(frame==0) screenshot("show-first-committed-frame.png")
            val showingEditor=compose.onAllNodesWithTag("editor-preview").fetchSemanticsNodes().isNotEmpty()
            if(!showingEditor) compose.onNodeWithTag("display-sign").assertContentDescriptionEquals("Ready immediately")
            else assertArrayEquals("Committed Show frame $frame must retain every preview pixel",beforeShow,previewPixels(previewBounds))
            compose.runOnIdle {
                val bitmap=android.graphics.Bitmap.createBitmap(view.width,view.height,android.graphics.Bitmap.Config.ARGB_8888)
                try {
                    view.draw(android.graphics.Canvas(bitmap))
                    val pixels=IntArray(bitmap.width*bitmap.height)
                    bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
                    assertTrue("Committed Show frame $frame must contain editor pixels or complete sign ink",
                        if(showingEditor) pixels.count { it==0xFF0E161D.toInt() }>pixels.size/4
                        else pixels.count { it==android.graphics.Color.WHITE }>40)
                } finally { bitmap.recycle() }
            }
        }
        compose.mainClock.autoAdvance=true
        awaitSession()
        compose.onNodeWithTag("display-sign").assertContentDescriptionEquals("Ready immediately")
        compose.onNodeWithTag("editor-preview").assertDoesNotExist()
    }
    @Test fun back_cancels_pending_show_while_the_editor_remains_visible() {
        historyGate=CompletableDeferred()
        compose.onNodeWithTag("message-input").performTextInput("Keep this draft")
        compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.fitResult is FitResult.Fits }
        compose.onNodeWithTag("show-button").performClick()
        compose.waitUntil(30_000) { compose.waitForIdle(); calls.size==1 }
        compose.onNodeWithTag("editor-preview").assertIsDisplayed()
        compose.runOnIdle { backDispatcher.onBackPressed() }
        assertFalse(editor.state.value.showInFlight)
        compose.onNodeWithTag("message-input").assertTextContains("Keep this draft")
        compose.runOnIdle { historyGate!!.complete(Unit) }
        compose.waitForIdle()
        assertNull(editor.state.value.displaySession)
    }
    @Test fun save_failure_is_recoverable_above_the_retained_preview() {
        historyFailure=StorageError.WriteFailure
        compose.onNodeWithTag("message-input").performTextInput("Recover this sign")
        compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.fitResult is FitResult.Fits }
        compose.onNodeWithTag("show-button").performClick()
        compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.error is EditorError.SaveFailed }
        compose.onNodeWithTag("editor-preview").assertExists()
        compose.onNodeWithText("Show without saving").assertIsDisplayed().performClick()
        awaitSession()
        compose.onNodeWithTag("display-sign").assertContentDescriptionEquals("Recover this sign")
        assertEquals(1,calls.size)
    }
    @Test fun prepared_geometry_is_reused_on_reveal_without_a_new_admission_revision() {
        historyGate=CompletableDeferred()
        compose.onNodeWithTag("message-input").performTextInput("Reuse prepared proof")
        compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.fitResult is FitResult.Fits }
        compose.onNodeWithTag("show-button").performClick()
        compose.waitUntil(30_000) { compose.waitForIdle(); calls.size==1 }
        val prepared=editor.admissionProofs.owner.get().current!!
        compose.runOnIdle { historyGate!!.complete(Unit) }
        awaitSession()
        compose.onNodeWithTag("display-sign").assertContentDescriptionEquals("Reuse prepared proof")
        repeat(12) {
            compose.mainClock.advanceTimeByFrame()
            compose.runOnIdle { assertSame("Revealing an unchanged proven target must not restart admission",prepared,editor.admissionProofs.owner.get().current) }
        }
    }
    @OptIn(ExperimentalTestApi::class)
    @Test fun escape_cancels_pending_show_without_losing_the_draft() {
        historyGate=CompletableDeferred()
        compose.onNodeWithTag("message-input").performTextInput("Keyboard cancel")
        compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.fitResult is FitResult.Fits }
        compose.onNodeWithTag("show-button").performClick()
        compose.waitUntil(30_000) { compose.waitForIdle(); calls.size==1 }
        compose.onNodeWithTag("display-root").performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Escape) }
        compose.runOnIdle { assertFalse(editor.state.value.showInFlight) }
        compose.onNodeWithTag("message-input").assertTextContains("Keyboard cancel")
    }
    @Test fun pending_show_has_a_discoverable_screen_reader_cancel_action() {
        historyGate=CompletableDeferred()
        compose.onNodeWithTag("message-input").performTextInput("Accessible cancel")
        compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.fitResult is FitResult.Fits }
        compose.onNodeWithTag("show-button").performClick()
        compose.waitUntil(30_000) { compose.waitForIdle(); calls.size==1 }
        val cancel=compose.onNodeWithContentDescription("Cancel")
        cancel.assertExists().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { action -> assertTrue(action()) }
        compose.runOnIdle { assertFalse(editor.state.value.showInFlight) }
        compose.onNodeWithTag("message-input").assertTextContains("Accessible cancel")
    }
    private fun previewPixels(bounds:androidx.compose.ui.geometry.Rect):IntArray {
        val width=bounds.width.toInt();val height=bounds.height.toInt()
        val pixels=IntArray(width*height)
        compose.runOnIdle {
            val bitmap=android.graphics.Bitmap.createBitmap(view.width,view.height,android.graphics.Bitmap.Config.ARGB_8888)
            val canvas=android.graphics.Canvas(bitmap)
            try {
                view.draw(canvas)
                bitmap.getPixels(pixels,0,width,bounds.left.toInt(),bounds.top.toInt(),width,height)
            } finally { canvas.setBitmap(null); bitmap.recycle() }
        }
        return pixels
    }
    private fun screenshot(name:String) {
        val folder=File("build/reports/native-host/host-rendering").apply { mkdirs() }
        compose.runOnIdle {
            val root=view.rootView
            val bitmap=android.graphics.Bitmap.createBitmap(root.width,root.height,android.graphics.Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(bitmap))
            File(folder,name).outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
            bitmap.recycle()
        }
    }
    @Test fun over_limit_candidate_has_no_sign_and_cannot_show() {
        compose.onNodeWithTag("message-input").performTextInput("A".repeat(241))
        compose.onNodeWithTag("show-button").assertIsNotEnabled()
        compose.onNodeWithTag("editor-preview-sign").assertDoesNotExist()
        assertTrue(calls.isEmpty())
    }
}
