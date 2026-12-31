package ing.ovenl.toast.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.ToastApp
import ing.ovenl.toast.ToastNavigationState
import ing.ovenl.toast.data.*
import ing.ovenl.toast.history.HistoryTestRepository
import ing.ovenl.toast.model.Draft
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.themes.*
import ing.ovenl.toast.themes.layercake.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Exercises production routing and its theme-name samples, not two interchangeable previews. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class MainNavigationContinuityHostTest {
    @get:Rule val compose=createComposeRule(effectContext=StandardTestDispatcher())
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val ocean=ThemeCatalog.presets.first { it.id=="ocean-blue" }.snapshot
    private var shaderId="synthwave"
    private val gpu get()=LayercakeCatalog.presets.first { LayercakeCatalog.id(it.snapshot)==shaderId }.snapshot
    private val message="ORDER\n4827"
    private val drafts=object:DraftRepository {
        override val draft=MutableStateFlow<Draft?>(Draft("main-route",message,ocean,true,0))
        override suspend fun save(draft:Draft) { this.draft.value=draft }
        override suspend fun clear() { draft.value=null }
    }
    private val preferences=object:PreferencesRepository {
        override val preferences=MutableStateFlow(Preferences(historyNoticeSeen=true,draftRestoreEnabled=true))
        override suspend fun update(transform:(Preferences)->Preferences) { preferences.value=transform(preferences.value) }
    }
    private val editor=EditorViewModel(drafts,preferences,HistoryTestRepository(emptyList()),AndroidTextBoundaries(),scope)
    private val themes=ThemeEditorViewModel(ThemeEditorViewModelTest.Personal(),scope)
    private val navigation=ToastNavigationState()
    private lateinit var view:android.view.View
    @After fun stop() { scope.cancel() }
    private fun content() {
        compose.mainClock.autoAdvance=false
        compose.setContent {
            view=LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                androidx.compose.foundation.layout.Box(Modifier.requiredSize(393.dp,850.dp)) {
                    ToastApp(InputPolicy(),AndroidTextBoundaries(),navigation,editor=editor,themes=themes)
                }
            }
        }
        compose.waitUntil(20_000) {
            compose.mainClock.advanceTimeByFrame();compose.waitForIdle()
            editor.state.value.hydrated && compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty()
        }
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        assertEquals("Production Main uses the canonical 16:9 sign",16f/9f,preview.width/preview.height,.01f)
        compose.onNodeWithTag("message-edit-affordance").assertDoesNotExist()
    }
    private fun matchingGpuKey():LayercakeGpuThumbnailKey {
        val dimensions=requireNotNull(layercakeGpuThumbnailSize(640,360))
        return LayercakeGpuThumbnailKey(shaderId,gpu.rendererVersion,dimensions.first,dimensions.second)
    }
    private fun openThemesAndSelectColdGpu() {
        compose.onNodeWithTag("browse-themes").performClick()
        compose.waitUntil(20_000) {
            compose.mainClock.advanceTimeByFrame();compose.waitForIdle()
            compose.onAllNodesWithTag("themes-root").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("editor-preview-sign").assertContentDescriptionEquals("Ocean Blue")
        // Main and theme-name previews now share 16:9. Seed only a genuinely different
        // aspect: a matching canonical background would legitimately warm both routes.
        val otherAspect=Bitmap.createBitmap(384,288,Bitmap.Config.ARGB_8888).apply { eraseColor(0xffbc3564.toInt()) }
        LayercakeGpuRuntime.retainFrame(LayercakeGpuThumbnailKey(shaderId,gpu.rendererVersion,384,288),otherAspect)
        assertNull("The fixture must start without matching 16:9 GPU pixels",LayercakeGpuRuntime.retainedFrame(matchingGpuKey(),true))
        compose.runOnIdle { themes.select(gpu) }
        repeat(3) { compose.mainClock.advanceTimeByFrame();pixels("theme-sample") }
        assertNull("Browsing must leave the selected canonical background cold",LayercakeGpuRuntime.retainedFrame(matchingGpuKey(),true))
    }
    private fun pixels(label:String):IntArray {
        val bounds=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        lateinit var pixels:IntArray
        compose.runOnIdle {
            val root=view.rootView
            val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
            try {
                root.draw(Canvas(bitmap))
                val width=bounds.width.toInt()-12;val height=bounds.height.toInt()-12
                pixels=IntArray(width*height)
                bitmap.getPixels(pixels,0,width,bounds.left.toInt()+6,bounds.top.toInt()+6,width,height)
                File("build/reports/ui-mockups/main-navigation-$label.png").apply { parentFile!!.mkdirs() }
                    .outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
            } finally { bitmap.recycle() }
        }
        return pixels
    }
    @Test fun production_theme_name_route_retains_the_prior_draft_until_matching_gpu_pixels_arrive() {
        content()
        val before=pixels("before-themes")
        openThemesAndSelectColdGpu()
        compose.onNodeWithTag("theme-apply").performClick()
        compose.mainClock.advanceTimeByFrame();compose.waitForIdle()
        compose.onNodeWithTag("message-input").assertTextContains(message)
        repeat(3) {
            compose.mainClock.advanceTimeByFrame()
            assertNull("This frame still lacks matching GPU pixels",LayercakeGpuRuntime.retainedFrame(matchingGpuKey(),true))
            assertArrayEquals("A theme-name sample or wrong-aspect GPU frame cannot replace the prior draft while its background is cold",before,pixels("cold-return-$it"))
        }
        val key=matchingGpuKey()
        val ready=Bitmap.createBitmap(key.width,key.height,Bitmap.Config.ARGB_8888).apply { eraseColor(0xff38a47b.toInt()) }
        compose.runOnIdle { LayercakeGpuRuntime.retainFrame(key,ready) }
        repeat(5) { compose.mainClock.advanceTimeByFrame();pixels("ready-$it") }
        val revealed=pixels("revealed")
        assertTrue("Matching canonical GPU pixels must release the held frame",revealed.count {it==0xff38a47b.toInt()}>revealed.size*.6)
    }
    @Test fun clearing_the_draft_while_browsing_discards_its_prior_frame_even_if_the_same_text_returns() {
        shaderId="aurora"
        content()
        val before=pixels("private-before")
        openThemesAndSelectColdGpu()
        compose.runOnIdle { editor.onAction(EditorAction.ClearText) }
        compose.mainClock.advanceTimeBy(32);compose.waitForIdle()
        assertEquals("",editor.state.value.value.text)
        compose.runOnIdle { editor.onAction(EditorAction.Edit(TextFieldValue(message))) }
        compose.mainClock.advanceTimeBy(32);compose.waitForIdle()
        compose.onNodeWithTag("theme-apply").performClick()
        compose.mainClock.advanceTimeByFrame()
        val after=pixels("cleared-return")
        assertFalse("An explicitly cleared draft frame must never be resurrected by matching text",before.contentEquals(after))
        compose.onNodeWithTag("editor-preview-pending").assertDoesNotExist()
        compose.onNodeWithTag("message-input").assertTextContains(message)
    }
}
