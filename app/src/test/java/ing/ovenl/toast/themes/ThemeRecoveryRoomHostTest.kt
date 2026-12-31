package ing.ovenl.toast.themes

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.*
import ing.ovenl.toast.data.*
import ing.ovenl.toast.editor.*
import ing.ovenl.toast.history.HistoryViewModel
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.*
import ing.ovenl.toast.text.AndroidTextBoundaries
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ThemeRecoveryRoomHostTest {
    @get:Rule val compose=createComposeRule()
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private val name="task8-${UUID.randomUUID()}.db"
    private val db=ToastDatabase.open(context,name)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val unknown=SignSnapshot(" 00427\n\nAda ",ThemeCatalog.classic.copy(rendererVersion=99))
    private val originalJson=StorageCodec.json.encodeToString(unknown)
    private val canonical=CanonicalSign.encode(unknown)
    private val historyRepo=RoomHistoryRepository(db)
    private val personalRepo=RoomPersonalThemeRepository(db)
    private val drafts=object:DraftRepository {
        override val draft=MutableStateFlow<Draft?>(null)
        override suspend fun save(draft:Draft) { this.draft.value=draft }
        override suspend fun clear() { draft.value=null }
    }
    private val prefs=object:PreferencesRepository {
        override val preferences=MutableStateFlow(Preferences(historyNoticeSeen=true))
        override suspend fun update(transform:(Preferences)->Preferences) { preferences.value=transform(preferences.value) }
    }
    private val navigation=ToastNavigationState()
    private lateinit var editor:EditorViewModel
    private lateinit var history:HistoryViewModel
    private lateinit var themes:ThemeEditorViewModel
    @Before fun setup() {
        // Simulate a valid schema-1 record written by a later renderer, without going through current write validation.
        runBlocking { db.historyDao().insert(HistoryRecord("future",CanonicalSign.key(unknown),canonical,originalJson,1,1,1)) }
        editor=EditorViewModel(drafts,prefs,historyRepo,AndroidTextBoundaries(),scope)
        history=HistoryViewModel(historyRepo,{ editor.onAction(EditorAction.Restore(it)); navigation.openEditor() },scope)
        themes=ThemeEditorViewModel(personalRepo,scope)
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            ToastApp(InputPolicy(),AndroidTextBoundaries(),navigation,editor=editor,history=history,themes=themes)
        } }
    }
    @After fun stop() { scope.cancel(); db.close(); context.deleteDatabase(name) }
    @Test fun real_history_restore_keeps_future_renderer_bytes_and_requires_recovery_before_show() {
        compose.onNodeWithTag("open-history").performScrollTo().performClick()
        compose.waitUntil(15000) { compose.waitForIdle(); !history.state.value.loading }
        compose.onNodeWithTag("history-restore-future").performScrollTo().performClick()
        assertEquals(unknown.theme,editor.state.value.draft.theme)
        compose.onNodeWithTag("show-button").assertIsNotEnabled()
        compose.runOnIdle { editor.onAction(EditorAction.Show) }; assertNull(editor.state.value.pendingToken)
        compose.onNodeWithTag("browse-themes").performScrollTo().performClick()
        compose.onNodeWithTag("recovery-keep").performClick(); compose.onNodeWithTag("theme-cancel").performClick()
        assertEquals(unknown.theme,editor.state.value.draft.theme)
        compose.onNodeWithTag("browse-themes").performScrollTo().performClick(); compose.onNodeWithTag("recovery-confirm").performClick()
        assertEquals(unknown.theme,editor.state.value.draft.theme)
        compose.onNodeWithTag("theme-apply").performClick(); assertEquals(ThemeCatalog.classic,editor.state.value.draft.theme)
        assertEquals(unknown.message,editor.state.value.value.text)
        val after=runBlocking { db.historyDao().find("future")!! }
        assertEquals(originalJson,after.signJson); assertEquals(canonical,after.canonicalPayload); assertEquals(1,after.useCount)
        val evidence=File("build/reports/native-host/task-8/unknown-renderer-original.json"); evidence.parentFile!!.mkdirs(); evidence.writeText(after.signJson)
    }
    @Test fun reopened_personal_theme_saves_new_room_row_and_keeps_original_and_history_bytes() {
        val saved=PersonalTheme("blue","My blue",ThemeCatalog.classic.copy(textColor=0xFF123456),1,1)
        runBlocking { personalRepo.save(saved) }
        compose.waitUntil(15000) { compose.waitForIdle(); themes.state.value.personalThemes.any { it.id==saved.id } }
        compose.runOnIdle { editor.onAction(EditorAction.ApplyTheme(saved.snapshot)) }
        compose.onNodeWithTag("browse-themes").performScrollTo().performClick()
        assertEquals(saved.id,themes.state.value.selectedPersonalId)
        compose.customizeSelectedTheme()
        compose.openThemeNumber("layout.paddingDp")
        compose.onNodeWithTag("number-layout.paddingDp").performTextReplacement("36")
        compose.onNodeWithTag("number-apply-layout.paddingDp").performClick()
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-mode-new").performClick()
        compose.onNodeWithTag("personal-save-confirm").performClick()
        compose.waitUntil(15000) { compose.waitForIdle(); navigation.destination==Destination.Editor && themes.state.value.personalThemes.any { it.id!=saved.id && it.snapshot.layout.paddingDp==36 } }
        val rows=runBlocking { personalRepo.observe().first() }; val stored=rows.first { it.id!=saved.id }
        assertEquals(saved,rows.first { it.id==saved.id }); assertEquals(36,stored.snapshot.layout.paddingDp)
        assertEquals(stored.snapshot,editor.state.value.draft.theme)
        val after=runBlocking { db.historyDao().find("future")!! }
        assertEquals(originalJson,after.signJson); assertEquals(canonical,after.canonicalPayload); assertEquals(1,after.useCount)
    }
    @Test fun personal_update_and_delete_do_not_mutate_room_history_or_original_saved_value() {
        val initial=PersonalTheme("personal","Future",unknown.theme,1,1)
        runBlocking { personalRepo.save(initial) }
        assertEquals(initial,runBlocking { personalRepo.observe().first().single() })
        compose.waitUntil(15000) { compose.waitForIdle(); assertNull(themes.state.value.error); themes.state.value.personalThemes.isNotEmpty() }
        compose.runOnIdle { themes.begin(unknown.theme); themes.recoverClassic() }
        // The retained save resumes on Main; never block that Looper while awaiting it.
        var saved:PersonalTheme?=null
        val save=scope.launch { saved=themes.savePersonal("personal","Recovered") }
        compose.waitUntil(15000) { compose.waitForIdle(); save.isCompleted }
        assertNotNull(saved); assertEquals("personal",saved!!.id)
        assertEquals(unknown.theme,initial.snapshot)
        runBlocking { themes.deletePersonal("personal") }
        assertTrue(runBlocking { personalRepo.observe().first().isEmpty() })
        assertEquals(originalJson,runBlocking { db.historyDao().find("future")!!.signJson })
    }
}
