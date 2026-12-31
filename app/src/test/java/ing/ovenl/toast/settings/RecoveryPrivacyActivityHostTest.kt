package ing.ovenl.toast.settings

import android.os.Looper
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.data.*
import ing.ovenl.toast.editor.*
import ing.ovenl.toast.history.HistoryTestRepository
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.themes.ThemeCatalog
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** Real MainActivity roots and retained owners; only storage read failures are deterministic ports. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
class RecoveryPrivacyActivityHostTest {
    @get:Rule val compose=createEmptyComposeRule()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var contextMode:String?=null
    private class Prefs:PreferencesRepository {
        var value=Preferences(historyNoticeSeen=true,increaseScreenBrightness=false,draftRestoreEnabled=true)
        var failed=false
        private val revision=MutableStateFlow(0)
        override val preferences:Flow<Preferences> get()=revision.map { if(failed) throw StorageException(StorageError.ReadFailure); value }
        fun readFailure(fail:Boolean) { failed=fail; revision.value++ }
        override suspend fun update(transform:(Preferences)->Preferences) { value=transform(value); revision.value++ }
    }
    private val original=Draft("saved"," 00427 ",ThemeCatalog.classic,true,1)
    private val drafts=object:DraftRepository {
        override val draft=MutableStateFlow<Draft?>(original)
        override suspend fun save(draft:Draft) { this.draft.value=draft }
        override suspend fun clear() { draft.value=null }
    }
    @Before fun setup() { contextMode=System.setProperty("robolectric.createActivityContexts","true") }
    @After fun cleanup() { scope.cancel(); contextMode?.let { System.setProperty("robolectric.createActivityContexts",it) } ?: System.clearProperty("robolectric.createActivityContexts") }
    private fun activity(prefs:Prefs):org.robolectric.android.controller.ActivityController<MainActivity> {
        val controller=Robolectric.buildActivity(MainActivity::class.java)
        val editor=EditorViewModel(drafts,prefs,HistoryTestRepository(),AndroidTextBoundaries(),scope)
        val settings=SettingsViewModel(prefs,scope)
        // Seed the normal retained store through its public factory before MainActivity requests it.
        val factory=object:ViewModelProvider.Factory {
            override fun <T:ViewModel> create(modelClass:Class<T>):T {
                @Suppress("UNCHECKED_CAST")
                return when(modelClass) { EditorViewModel::class.java -> editor; SettingsViewModel::class.java -> settings; else -> error("Unexpected owner") } as T
            }
        }
        ViewModelProvider(controller.get(),factory)[EditorViewModel::class.java]
        ViewModelProvider(controller.get(),factory)[SettingsViewModel::class.java]
        return controller.setup()
    }
    @Test fun root_retry_after_recreation_recovers_same_editor_and_preserves_live_composition() {
        val prefs=Prefs().apply { failed=true }
        val a=activity(prefs)
        try {
            await { a.get().settings.state.value.error==SettingsError.Read }
            val owner=a.get().editor
            val settingsOwner=a.get().settings
            val composing=TextFieldValue("é",TextRange(2),TextRange(0,2))
            owner.onAction(EditorAction.Edit(composing)); a.get().navigation.openSettings()
            a.recreate()
            assertSame(settingsOwner,a.get().settings)
            assertSame(owner,a.get().editor); assertEquals(Destination.Settings,a.get().navigation.destination)
            assertFalse(secure(a.get().window))
            prefs.readFailure(false); a.get().settings.retry()
            await { settingsOwner.state.value.ready }
            compose.waitForIdle()
            await { owner.state.value.hydrated && owner.state.value.recoveryError==null }
            assertEquals(composing,owner.state.value.value); assertEquals(original,owner.state.value.draft)
            a.get().navigation.openEditor(); assertEquals(Destination.Editor,a.get().navigation.destination)
        } finally { a.pause().stop().destroy() }
    }
    @Test fun open_dialog_allows_capture_despite_preference_changes_and_failed_read_across_two_activities_and_recreation() {
        val prefs=Prefs(); val a=activity(prefs); val b=activity(prefs)
        try {
            await { a.get().editor.state.value.hydrated && b.get().editor.state.value.hydrated && !secure(a.get().window) && !secure(b.get().window) }
            a.get().editor.onAction(EditorAction.NewMessage)
            await { ShadowDialog.getLatestDialog()?.isShowing==true }
            var dialog=ShadowDialog.getLatestDialog()
            assertFalse(secure(dialog.window!!))
            b.get().settings.update { it.copy(increaseScreenBrightness=true) }
            await { a.get().settings.state.value.preferences.increaseScreenBrightness && b.get().settings.state.value.preferences.increaseScreenBrightness }; assertFalse(secure(a.get().window)); assertFalse(secure(b.get().window)); assertFalse(secure(dialog.window!!))
            b.get().settings.update { it.copy(increaseScreenBrightness=false) }
            await { !secure(a.get().window) && !secure(b.get().window) && !secure(dialog.window!!) }
            prefs.readFailure(true)
            await { a.get().settings.state.value.error==SettingsError.Read && b.get().settings.state.value.error==SettingsError.Read }; assertFalse(secure(a.get().window)); assertFalse(secure(b.get().window)); assertFalse(secure(dialog.window!!))
            val previousDialog=dialog
            a.recreate()
            await { ShadowDialog.getLatestDialog()!==previousDialog && ShadowDialog.getLatestDialog()?.isShowing==true }
            dialog=ShadowDialog.getLatestDialog(); assertFalse(secure(dialog.window!!)); assertFalse(secure(a.get().window))
            prefs.readFailure(false); a.get().settings.retry(); b.get().settings.retry()
            await { !secure(a.get().window) && !secure(b.get().window) && !secure(dialog.window!!) }
            assertEquals(original.message,a.get().editor.state.value.draft.message)
        } finally { a.pause().stop().destroy(); b.pause().stop().destroy() }
    }
    private fun secure(window:android.view.Window)=window.attributes.flags and FLAG_SECURE != 0
    private fun await(condition:()->Boolean) {
        val deadline=System.nanoTime()+10_000_000_000L
        compose.waitForIdle()
        while(!condition() && System.nanoTime()<deadline) { compose.waitForIdle(); Thread.sleep(5) }
        assertTrue("Expected root/window state within ten seconds",condition())
    }
}
