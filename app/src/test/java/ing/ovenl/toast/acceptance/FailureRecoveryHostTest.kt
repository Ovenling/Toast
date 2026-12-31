package ing.ovenl.toast.acceptance

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.ToastNavigationState
import ing.ovenl.toast.data.*
import ing.ovenl.toast.display.*
import ing.ovenl.toast.editor.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.*
import ing.ovenl.toast.themes.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test

/** Deterministic fail-closed boundaries. Abrupt OS process-kill remains a separate device gate. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk=[36])
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class FailureRecoveryHostTest {
    @Test fun real_history_commit_before_fresh_editor_does_not_broadcast_or_resave() = runBlocking {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val database=ToastDatabase.open(context,"acceptance-${java.util.UUID.randomUUID()}.db")
        val history=RoomHistoryRepository(database)
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
        val original=Draft("recovered"," 00427\n\nAda ",ThemeCatalog.presets[12].snapshot,true,1)
        val drafts=object:DraftRepository {
            override val draft=MutableStateFlow<Draft?>(original)
            override suspend fun save(draft:Draft) { this.draft.value=draft }
            override suspend fun clear() { draft.value=null }
        }
        val prefs=object:PreferencesRepository {
            override val preferences=MutableStateFlow(Preferences(draftRestoreEnabled=true))
            override suspend fun update(transform:(Preferences)->Preferences) { preferences.value=transform(preferences.value) }
        }
        try {
            val sign=SignSnapshot(original.message,original.theme)
            val saved=history.show(sign,history.generation(),1)
            assertTrue(saved is HistoryWrite.Saved)
            // No Display entry occurs between the durable transaction and construction of fresh owners.
            val editor=EditorViewModel(drafts,prefs,history,AndroidTextBoundaries(),scope)
            val state=withTimeout(10_000) { editor.state.first { it.hydrated } }
            assertEquals(original,state.draft); assertNull(state.displaySession); assertNull(state.pendingToken)
            assertEquals(Destination.Editor,ToastNavigationState().destination)
            val rows=history.observe("").first()
            assertEquals(1,rows.size); assertEquals(1,rows.single().useCount); assertEquals(sign,rows.single().sign)
        } finally { scope.cancel(); database.close() }
    }
    @Test fun obsolete_revision_and_renderer_exception_preserve_the_original() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val sign=SignSnapshot(" 00427 ",ThemeCatalog.classic.copy(typography=Typography(maxSizeSp=48f)))
        val rect=Rect(16f,16f,464f,284f)
        val fitter=ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(context))
        val request=FitRequest(sign,SafeViewport(rect,rect,0),1,1f,1f,"en-US")
        val result=SignAdmission(fitter).evaluate(request)
        assertTrue(result.canShow)
        val publication=VerifiedLayoutPublication(); publication.begin(request); publication.begin(request.copy(revision=2))
        assertFalse(publication.publish(result)); assertNull(publication.visible)
        // A malformed decorative layer deliberately throws from the actual production renderer.
        val broken=sign.theme.copy(layers=sign.theme.layers+LayerSpec.Pattern("broken",emptyList(),.5f,1f,0f,.5f))
        val bitmap=android.graphics.Bitmap.createBitmap(480,300,android.graphics.Bitmap.Config.ARGB_8888)
        try { CanvasDrawScope().draw(Density(1f),LayoutDirection.Ltr,Canvas(bitmap.asImageBitmap()),Rect(0f,0f,480f,300f).size) {
            assertEquals(ThemeRenderResult.Fallback,ThemeRenderer.drawRecovering(this,broken,Rect(0f,0f,480f,300f),12_000_000_000))
        } } finally { bitmap.recycle() }
        assertEquals(" 00427 ",result.layout!!.originalText); assertEquals(sign,result.sign)
    }
    @Test fun serialization_failure_cannot_replace_the_prior_room_row() = runBlocking {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val database=ToastDatabase.open(context,"acceptance-corrupt-${java.util.UUID.randomUUID()}.db")
        val themes=RoomPersonalThemeRepository(database)
        val valid=PersonalTheme("synthetic","Saved",ThemeCatalog.classic,1,1)
        try {
            themes.save(valid)
            val failure=runCatching { themes.save(valid.copy(snapshot=valid.snapshot.copy(typography=Typography(lineHeightEm=Float.NaN)))) }.exceptionOrNull()
            assertTrue(failure is StorageException)
            assertEquals(listOf(valid),themes.observe().first())
        } finally { database.close() }
    }
}
