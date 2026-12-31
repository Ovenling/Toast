package ing.ovenl.toast.editor

import android.content.Context
import android.graphics.Insets
import android.view.View
import android.view.WindowInsets as NativeInsets
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.ToastApp
import ing.ovenl.toast.ToastNavigationState
import ing.ovenl.toast.data.*
import ing.ovenl.toast.display.DisplayGeometry
import ing.ovenl.toast.display.EdgeInsets
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.text.FitResult
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Native host root integration; explicit inset dispatch is a simulated IME, not a device keyboard. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImePreparationHostTest {
    @get:Rule val compose=createComposeRule()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val writes=mutableListOf<SignSnapshot>()
    private var generationReads=0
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
        override suspend fun generation():Long { generationReads++; return 7L }
        override suspend fun show(sign:SignSnapshot,expectedGeneration:Long,now:Long):HistoryWrite {
            assertEquals(7L,expectedGeneration)
            writes+=sign
            return HistoryWrite.Saved(HistoryEntry("saved","key",sign,now,now,1,null))
        }
        override suspend fun delete(id:String,now:Long,undoMillis:Long):UndoToken?=null
        override suspend fun undo(token:UndoToken,now:Long)=UndoResult.Invalidated
        override suspend fun clear():ClearResult=ClearResult.Cleared(8)
        override suspend fun purgeExpired(now:Long)=Unit
    }
    private lateinit var editor:EditorViewModel
    private lateinit var nativeView:InsetsView
    private val navigation=ToastNavigationState()

    /** Native state is intentionally plain: only normal inset dispatch may notify Compose. */
    private class InsetsView(context:Context,initialBottom:Int):View(context) {
        var nativeInsets=imeInsets(true,initialBottom)
        override fun getRootWindowInsets():NativeInsets=nativeInsets
        fun dispatchIme(visible:Boolean,bottom:Int) {
            nativeInsets=imeInsets(visible,bottom)
            dispatchApplyWindowInsets(nativeInsets)
        }
        companion object {
            fun imeInsets(visible:Boolean,bottom:Int)=NativeInsets.Builder()
                .setInsets(NativeInsets.Type.ime(),Insets.of(0,0,0,bottom))
                .setVisible(NativeInsets.Type.ime(),visible)
                .build()
        }
    }
    @After fun cleanup() { scope.cancel() }
    private fun startShowWithVisibleIme(bottom:Int):Long {
        editor=EditorViewModel(drafts,preferences,history,AndroidTextBoundaries(),scope)
        compose.setContent {
            val actualView=LocalView.current
            if(!::nativeView.isInitialized) nativeView=InsetsView(actualView.context,bottom)
            CompositionLocalProvider(LocalView provides nativeView,LocalDensity provides Density(1f)) {
                ToastApp(InputPolicy(),AndroidTextBoundaries(),navigation,physicalDegrees=0,active=true,
                    readFrameGeometry={ bounds -> DisplayGeometry(bounds,EdgeInsets(0f,0f,0f,0f),null,0,0,1f,1f) },
                    editor=editor,preparationActive=true)
            }
        }
        // Establish the platform's initial visible event while the Editor already owns its inset listener.
        compose.runOnIdle { nativeView.dispatchIme(true,bottom); editor.onAction(EditorAction.Edit(TextFieldValue(" 00427 "))) }
        compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.fitResult is FitResult.Fits }
        var token=0L
        compose.runOnIdle {
            editor.onAction(EditorAction.Show)
            token=requireNotNull(editor.state.value.pendingToken)
            editor.onAction(EditorAction.Show)
            assertEquals(token,editor.state.value.pendingToken)
        }
        compose.waitUntil(10_000) { compose.waitForIdle(); generationReads==1 }
        assertBlockedWhileVisible(token)
        return token
    }
    private fun assertBlockedWhileVisible(token:Long) {
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertTrue(nativeView.nativeInsets.isVisible(NativeInsets.Type.ime()))
        assertEquals(token,editor.state.value.pendingToken)
        assertNull(editor.state.value.displaySession)
        assertTrue("Visible IME must not permit the selected history transaction",writes.isEmpty())
        compose.onNodeWithTag("display-sign").assertDoesNotExist()
    }
    private fun dismissAndRequireExactlyOneSave(token:Long) {
        // Bounds, hardware insets, cardinal orientation and lifecycle remain fixed. No unrelated state write follows.
        compose.runOnIdle { nativeView.dispatchIme(false,0) }
        compose.waitUntil(10_000) { compose.waitForIdle(); editor.state.value.displaySession!=null }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("display-sign").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1,generationReads)
        assertEquals(1,writes.size)
        assertEquals(" 00427 ",writes.single().message)
        assertEquals(-token,editor.state.value.displaySession!!.id)
        assertEquals(writes.single(),editor.state.value.displaySession!!.sign)
        compose.onNodeWithTag("display-sign").assertContentDescriptionEquals(" 00427 ")
    }
    @Test fun floating_ime_visibility_only_dismissal_admits_and_saves_once() {
        val token=startShowWithVisibleIme(0)
        dismissAndRequireExactlyOneSave(token)
    }
    @Test fun visibility_arriving_after_animated_inset_zero_releases_the_same_show() {
        val token=startShowWithVisibleIme(120)
        compose.runOnIdle { nativeView.dispatchIme(true,0) }
        assertBlockedWhileVisible(token)
        dismissAndRequireExactlyOneSave(token)
    }
}
