package ing.ovenl.toast.settings

import android.os.Looper
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.*
import ing.ovenl.toast.*
import ing.ovenl.toast.data.*
import ing.ovenl.toast.display.SafeViewport
import ing.ovenl.toast.editor.EditorAction
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.text.*
import ing.ovenl.toast.themes.ThemeCatalog
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*

/** Real Room/retained owners plus native fit proofs. This does not claim heap or physical erasure. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class MultipleActivityClearHostTest {
    @Test fun clearing_history_drops_history_only_layouts_but_preserves_current_editor_and_display_proofs() {
        val before=System.setProperty("robolectric.createActivityContexts","true")
        val context=androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        shadowOf(context.getSystemService(android.hardware.SensorManager::class.java)).addSensor(
            org.robolectric.shadows.ShadowSensor.newInstance(android.hardware.Sensor.TYPE_ACCELEROMETER))
        val a=Robolectric.buildActivity(MainActivity::class.java).setup()
        val b=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            await("initial hydration") { a.get().editor.state.value.hydrated && b.get().editor.state.value.hydrated }
            val repo=(a.get().application as ToastApplication).repositories.history
            val removed=SignSnapshot("Removed only from history",ThemeCatalog.classic)
            runBlocking { assertTrue(repo.show(removed,repo.generation(),1) is HistoryWrite.Saved) }
            await("history observers") { a.get().history.state.value.entries.size==1 && b.get().history.state.value.entries.size==1 }
            val rect=Rect(0f,0f,300f,500f)
            val fitters=listOf(a.get(),b.get()).map { ComposeSignFitter(TextMeasurer(createFontFamilyResolver(it),Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(it)) }
            val admissions=fitters.map(::SignAdmission)
            val oldRequest=FitRequest(removed,SafeViewport(rect,rect,0),1,1f,1f,"en-US")
            val old=admissions.map { it.evaluate(oldRequest) }
            val current=listOf(removed.copy(message="Open editor"),removed.copy(message="Live display"))
            val proofs=admissions.mapIndexed { index,admission -> admission.evaluate(oldRequest.copy(sign=current[index],revision=2)) }
            assertTrue(proofs.all { it.canShow })
            a.get().editor.onAction(EditorAction.Edit(TextFieldValue(current[0].message)))
            await("current Editor preview") { a.get().editor.state.value.fitResult is FitResult.Fits }
            b.get().editor.onAction(EditorAction.Edit(TextFieldValue(current[1].message)))
            b.get().navigation.activate(DisplaySession(current[1],id=43,layout=proofs[1].layout))
            a.get().history.requestClear(); a.get().history.confirmClear()
            await("committed clear observers") { a.get().history.state.value.entries.isEmpty() && b.get().history.state.value.entries.isEmpty() && !a.get().history.state.value.clearInFlight }
            assertEquals(current[0].message,a.get().editor.state.value.draft.message)
            assertEquals(current[0].message,(a.get().editor.state.value.fitResult as FitResult.Fits).layout.originalText)
            assertEquals(current[1],b.get().navigation.session!!.sign)
            assertEquals(current[1].message,b.get().navigation.session!!.layout!!.originalText)
            for(index in 0..1) {
                assertEquals(0,fitters[index].cachedLayoutCount)
                val publication=VerifiedLayoutPublication()
                publication.begin(oldRequest.copy(sign=current[index],revision=2))
                assertTrue(publication.publish(proofs[index])); assertFalse(publication.publish(old[index]))
                assertEquals(current[index].message,publication.visible!!.originalText)
            }
        } finally {
            a.pause().stop().destroy(); b.pause().stop().destroy()
            before?.let { System.setProperty("robolectric.createActivityContexts",it) } ?: System.clearProperty("robolectric.createActivityContexts")
        }
    }
    private fun await(label:String,condition:()->Boolean) {
        val until=System.nanoTime()+10_000_000_000L
        while(!condition() && System.nanoTime()<until) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
        assertTrue("Expected $label within ten seconds",condition())
    }
}
