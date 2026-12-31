package ing.ovenl.toast.settings

import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.data.*
import ing.ovenl.toast.editor.*
import ing.ovenl.toast.history.HistoryTestRepository
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.themes.ThemeCatalog
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SettingsPersistenceHostTest {
    @get:Rule val tmp=TemporaryFolder()
    @Test fun selected_custom_default_survives_source_rename_edit_delete_and_restored_content()=runTest {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val db=ToastDatabase.open(context,"settings-${java.util.UUID.randomUUID()}.db")
        try {
            val themes=RoomPersonalThemeRepository(db)
            val history=RoomHistoryRepository(db)
            val store=LocalStateStore.create(File(tmp.root,"state.json"),backgroundScope)
            val prefs=DataStorePreferencesRepository(store); val drafts=DataStoreDraftRepository(store)
            val frozen=ThemeCatalog.classic.copy(palette=listOf(0xFF123456,0xFFFFFFFF),layout=LayoutPreferences(paddingDp=31))
            val source=PersonalTheme("source","Original",frozen,1,1)
            themes.save(source)
            val settings=SettingsViewModel(prefs,backgroundScope); runCurrent()
            settings.useTheme(frozen,source.id); runCurrent()
            themes.save(source.copy(name="Renamed",snapshot=ThemeCatalog.presets[3].snapshot,updatedAt=2)); themes.delete(source.id)
            assertEquals(frozen,prefs.preferences.first().defaultThemeSnapshot)
            prefs.update { it.copy(draftRestoreEnabled=true) }
            val editor=EditorViewModel(drafts,prefs,history,AndroidTextBoundaries(),backgroundScope); runCurrent()
            assertEquals(frozen,editor.state.value.draft.theme)
            val old=Draft("old"," 00427 ",ThemeCatalog.presets[5].snapshot,true,1); drafts.save(old)
            val reopened=EditorViewModel(drafts,prefs,history,AndroidTextBoundaries(),backgroundScope); runCurrent()
            assertEquals(old,reopened.state.value.draft)
            settings.resetTheme(); runCurrent()
            assertEquals(old,reopened.state.value.draft); assertEquals(frozen,editor.state.value.draft.theme)
        } finally { db.close() }
    }
    @Test fun restart_restores_the_last_unshown_message_only_while_enabled() = runTest {
        val store = LocalStateStore.create(File(tmp.root, "restart.json"), backgroundScope)
        val prefs = DataStorePreferencesRepository(store)
        val drafts = DataStoreDraftRepository(store)
        val settings = SettingsViewModel(prefs, backgroundScope)
        fun startEditor() = EditorViewModel(drafts, prefs, HistoryTestRepository(),
            AndroidTextBoundaries(), backgroundScope).also { runCurrent() }

        val editor = startEditor()
        assertFalse(settings.state.value.preferences.draftRestoreEnabled)
        val message = " 00427\nAda "
        editor.onAction(EditorAction.Edit(TextFieldValue(message)))
        editor.onAction(EditorAction.ApplyTheme(ThemeCatalog.presets[3].snapshot))
        editor.background()
        runCurrent()
        assertNull(drafts.draft.first())

        settings.update { it.copy(draftRestoreEnabled = true) }
        runCurrent()
        editor.background()
        runCurrent()
        val reopened = startEditor()
        assertEquals(message, reopened.state.value.value.text)
        assertEquals(editor.state.value.draft.theme, reopened.state.value.draft.theme)
        assertNull(reopened.state.value.displaySession)

        settings.update { it.copy(draftRestoreEnabled = false) }
        runCurrent()
        assertEquals(message, reopened.state.value.value.text)
        assertEquals("", startEditor().state.value.value.text)
    }
    @Test fun draft_recovery_off_removes_only_recovery_copy_and_reenable_keeps_current_message()=runTest {
        val db=ToastDatabase.open(ApplicationProvider.getApplicationContext(),"settings-${java.util.UUID.randomUUID()}.db")
        try {
            val history=RoomHistoryRepository(db)
            history.show(SignSnapshot("Saved",ThemeCatalog.classic),history.generation(),1)
            val store=LocalStateStore.create(File(tmp.root,"draft.json"),backgroundScope)
            val prefs=DataStorePreferencesRepository(store); val drafts=DataStoreDraftRepository(store)
            prefs.update { it.copy(draftRestoreEnabled=true) }
            val old=Draft("open","Keep open",ThemeCatalog.classic,true,1); drafts.save(old)
            val editor=EditorViewModel(drafts,prefs,history,AndroidTextBoundaries(),backgroundScope); runCurrent()
            val settings=SettingsViewModel(prefs,backgroundScope); runCurrent()
            settings.update { it.copy(draftRestoreEnabled=false) }; runCurrent()
            assertNull(drafts.draft.first()); assertEquals(old,editor.state.value.draft)
            assertEquals("Saved",history.observe("").first().single().sign.message)
            settings.update { it.copy(draftRestoreEnabled=true) }; runCurrent(); advanceTimeBy(301); runCurrent()
            assertEquals(old,drafts.draft.first())
        } finally { db.close() }
    }
}
