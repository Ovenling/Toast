package ing.ovenl.toast.settings

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import androidx.compose.material3.Text
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.editor.EditorPreview
import ing.ovenl.toast.editor.rememberPreviewAdmission
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.text.AdmissionResult
import ing.ovenl.toast.themes.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class PreviewReuseHostTest {
    // The default Unconfined test dispatcher can resume admission's completion and apply
    // layout changes on its Default worker. Queue them for Compose's Main-owned test clock.
    @get:Rule val compose=createComposeRule(effectContext=StandardTestDispatcher())
    @Test fun host_composition_resumes_on_main_after_background_work() {
        val entered=java.util.concurrent.CountDownLatch(1)
        val release=java.util.concurrent.CountDownLatch(1)
        val resumed=java.util.concurrent.atomic.AtomicReference<Thread>()
        try {
            compose.setContent {
                LaunchedEffect(Unit) {
                    withContext(Dispatchers.Default) {
                        entered.countDown()
                        release.await()
                    }
                    resumed.set(Thread.currentThread())
                }
            }
            compose.waitUntil(5_000) { compose.waitForIdle(); entered.count==0L }
            release.countDown()
            compose.waitUntil(5_000) { compose.waitForIdle(); resumed.get()!=null }
            assertSame("Host composition must retain UI ownership after a background admission completes",
                android.os.Looper.getMainLooper().thread,resumed.get())
        } finally { release.countDown() }
    }

    @Test fun moving_background_uses_current_proof_without_per_frame_measurement() {
        val frames=Channel<Long>(Channel.UNLIMITED)
        val playback=ThemePlayback(ThemeClock { frames.receive() })
        var sign by mutableStateOf(SignSnapshot("00427",ThemeCatalog.presets.first { it.id == "starfield" }.snapshot))
        var shown by mutableStateOf(false)
        val proofs=mutableListOf<AdmissionResult>()
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            if(shown) EditorPreview(sign,false,{ _,result -> if(result!=null) proofs+=result },playback,true)
        } }
        compose.runOnIdle { shown=true }
        compose.waitUntil(30_000) { compose.waitForIdle(); proofs.isNotEmpty() }
        assertTrue(proofs.single().canShow)
        val layout=proofs.single().layout!!.textLayout
        for(time in listOf(0L,40_000_000L,80_000_000L)) {
            compose.runOnIdle { frames.trySend(time) }
            // Injected channel deliveries are queued work, not Compose frame awaiters.
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        assertEquals(1,proofs.size)
        assertTrue("The animated background actually advanced",playback.clock.elapsedNanos>0)
        compose.runOnIdle { sign=sign.copy(theme=sign.theme.copy(textColor=0xFFFFFF00)) }
        compose.waitUntil(30_000) { compose.waitForIdle(); proofs.size==2 }
        assertSame(layout,proofs.last().layout!!.textLayout)
    }
    @Test fun equal_snapshot_recreated_by_parent_admission_callback_keeps_one_verified_request() {
        var reported by mutableStateOf<AdmissionResult?>(null)
        var generation by mutableIntStateOf(0)
        val proofs=mutableListOf<AdmissionResult>()
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,2f)) {
            val status="$generation ${reported?.canShow}"
            // Matches ThemeSelectedPreview: the parent reads the callback's state and constructs
            // a new, value-equal SignSnapshot while recomposing after successful admission.
            EditorPreview(SignSnapshot(" 00427\nAda ",ThemeCatalog.classic),true,{ _,result ->
                reported=result
                if(result!=null) proofs+=result
            },null,false)
            Text(status)
        } }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("editor-preview-sign").assertContentDescriptionEquals(" 00427\nAda ")
        assertEquals(1,proofs.size)
        val proof=proofs.single()
        compose.runOnIdle { generation++ }
        compose.waitForIdle()
        assertEquals(1,proofs.size)
        assertSame(proof,reported)
    }

    @Test fun paint_only_edits_never_publish_an_empty_preview_frame() {
        var sign by mutableStateOf(SignSnapshot("Taxi",ThemeCatalog.classic))
        val observed=mutableListOf<AdmissionResult?>()
        var proof:AdmissionResult?=null
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            val result=rememberPreviewAdmission(sign,true,{ _,value -> proof=value })
            SideEffect { observed+=result }
        } }
        compose.waitUntil(30_000) { compose.waitForIdle(); proof?.canShow==true }
        compose.runOnIdle {
            observed.clear()
            sign=sign.copy(theme=sign.theme.copy(textColor=0xFFFFFF00))
        }
        compose.waitUntil(30_000) { compose.waitForIdle(); proof?.sign==sign }
        assertTrue(observed.isNotEmpty())
        assertTrue("A compatible existing proof must be available in the colour-change composition",observed.all { it?.canShow==true && it.sign==sign })
    }

    @Test fun geometric_edit_keeps_complete_old_frame_until_latest_proof_is_ready() {
        val context=androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val native=ing.ovenl.toast.text.ComposeSignFitter(androidx.compose.ui.text.TextMeasurer(
            androidx.compose.ui.text.font.createFontFamilyResolver(context),Density(1f),
            androidx.compose.ui.unit.LayoutDirection.Ltr,cacheSize=0),ing.ovenl.toast.text.FontResolver(context))
        val started=java.util.concurrent.CountDownLatch(1)
        val release=java.util.concurrent.CountDownLatch(1)
        val admission=ing.ovenl.toast.text.SignAdmission { request ->
            if(request.sign.theme.typography.maxSizeSp==80f) { started.countDown(); release.await() }
            native.fit(request)
        }
        var sign by mutableStateOf(SignSnapshot("Taxi",ThemeCatalog.classic))
        var result:AdmissionResult?=null
        try {
            compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
                EditorPreview(sign,true,{ _,proof -> result=proof },null,false,signAdmission=admission)
            } }
            compose.waitUntil(30_000) { compose.waitForIdle(); result?.canShow==true }
            compose.runOnIdle { sign=sign.copy(theme=sign.theme.copy(typography=sign.theme.typography.copy(maxSizeSp=80f))) }
            compose.waitUntil(5_000) { compose.waitForIdle(); started.count==0L }
            compose.onNodeWithTag("editor-preview-sign").assertContentDescriptionEquals("Taxi")
            assertNull(result)
            compose.runOnIdle { sign=sign.copy(theme=sign.theme.copy(typography=sign.theme.typography.copy(maxSizeSp=100f))) }
            compose.waitUntil(30_000) { compose.waitForIdle(); result?.canShow==true && result?.sign==sign }
            assertEquals(100f,result!!.sign.theme.typography.maxSizeSp,0f)
            compose.onNodeWithTag("editor-preview-sign").assertContentDescriptionEquals("Taxi")
            compose.runOnIdle { sign=sign.copy(theme=sign.theme.copy(typography=sign.theme.typography.copy(maxSizeSp=7f))) }
            compose.waitUntil(30_000) { compose.waitForIdle(); result?.canShow==false && result?.sign==sign }
            compose.onNodeWithTag("editor-preview-sign").assertDoesNotExist()
        } finally { release.countDown() }
    }

    @Test fun null_candidate_discards_current_preview_cache_before_same_message_returns() {
        var candidate by mutableStateOf<SignSnapshot?>(SignSnapshot("Private current draft",ThemeCatalog.classic))
        val proofs=mutableListOf<AdmissionResult>()
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            val result=rememberPreviewAdmission(candidate,true,onResult={ _,proof -> if(proof!=null) proofs+=proof })
            Text(if(result==null) "No admitted candidate" else "Admitted candidate")
        } }
        // Raster painting is Main-affine; drain the host Main queue while awaiting its proof.
        compose.waitUntil(5_000) { compose.waitForIdle(); proofs.size==1 }
        val former=proofs.single().layout!!.textLayout
        compose.runOnIdle { candidate=null }
        compose.onNodeWithText("No admitted candidate").assertExists()
        // Blank, invalid and IME-composing candidates all use this same null-sign helper path.
        compose.runOnIdle { candidate=SignSnapshot("Private current draft",ThemeCatalog.classic) }
        compose.waitUntil(5_000) { compose.waitForIdle(); proofs.size>=2 }
        assertNotSame("No earlier message layout remains cached across a null candidate",former,proofs.last().layout!!.textLayout)
    }

}
