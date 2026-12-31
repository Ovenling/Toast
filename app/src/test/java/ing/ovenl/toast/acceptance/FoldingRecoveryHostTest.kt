package ing.ovenl.toast.acceptance

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.*
import ing.ovenl.toast.data.*
import ing.ovenl.toast.display.*
import ing.ovenl.toast.editor.EditorViewModel
import ing.ovenl.toast.history.HistoryTestRepository
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.AndroidTextBoundaries
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FoldingRecoveryHostTest {
    @get:Rule val compose=createComposeRule()
    @Test fun unsupported_folding_layout_explains_recovery_and_preserves_exact_draft() {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        val original=Draft("synthetic"," 00427\n\nAda ",ThemeSnapshot(),true,1)
        val drafts=object:DraftRepository {
            override val draft=MutableStateFlow<Draft?>(original)
            override suspend fun save(draft:Draft) { this.draft.value=draft }
            override suspend fun clear() { draft.value=null }
        }
        val prefs=object:PreferencesRepository {
            override val preferences=MutableStateFlow(Preferences(historyNoticeSeen=true,draftRestoreEnabled=true))
            override suspend fun update(transform:(Preferences)->Preferences) { preferences.value=transform(preferences.value) }
        }
        val editor=EditorViewModel(drafts,prefs,HistoryTestRepository(),AndroidTextBoundaries(),scope)
        val navigation=ToastNavigationState()
        try {
            compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
                ToastApp(InputPolicy(),AndroidTextBoundaries(),navigation,physicalDegrees=0,active=true,editor=editor,
                    readFrameGeometry={ bounds -> DisplayGeometry(bounds,EdgeInsets(0f,0f,0f,0f),bounds,0,0,1f,1f) })
            } }
            compose.waitUntil(10_000) { editor.state.value.hydrated }
            compose.runOnIdle { navigation.activate(DisplaySession(SignSnapshot(original.message,original.theme))) }
            compose.waitUntil(10_000) { compose.waitForIdle(); navigation.destination==Destination.Editor }
            compose.onNodeWithText("This folding layout has no supported clear sign area. Unfold the device or move the window to a clear pane.").assertExists()
            assertEquals(original,editor.state.value.draft)
            compose.onNodeWithTag("message-input").assertTextContains(original.message)
            compose.onNodeWithTag("display-sign").assertDoesNotExist()
        } finally { scope.cancel() }
    }
}
