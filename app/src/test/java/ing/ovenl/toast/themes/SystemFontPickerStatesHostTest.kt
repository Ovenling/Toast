package ing.ovenl.toast.themes

import android.os.Looper
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.text.SystemFontOption
import ing.ovenl.toast.ui.ToastChromeTheme
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SystemFontPickerStatesHostTest {
    @get:Rule val compose=createComposeRule()
    private fun id(index:Int)="system:"+index.toString(16).padStart(64,'0')

    @Test fun discovery_runs_off_main_and_loading_keeps_generic_choices_usable() {
        val release=CountDownLatch(1)
        val entered=CountDownLatch(1)
        val ranOnMain=AtomicBoolean(true)
        try {
            compose.setContent {ToastChromeTheme {SystemFontPicker("sans-serif",{},{},loadOptions={
                ranOnMain.set(Looper.myLooper()==Looper.getMainLooper())
                entered.countDown()
                check(release.await(20,TimeUnit.SECONDS))
                listOf(SystemFontOption(id(1),"Fixture Sans"))
            })}}
            assertTrue(entered.await(10,TimeUnit.SECONDS))
            assertFalse(ranOnMain.get())
            compose.onNodeWithTag("font-picker-loading").assertIsDisplayed()
            compose.onNodeWithTag("option-typography.fontId-sans-serif").assertIsSelected()
            compose.onNodeWithTag("option-typography.fontId-monospace").assertHasClickAction()
            release.countDown()
            compose.waitUntil(20_000) {compose.onAllNodesWithText("Fixture Sans").fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithTag("font-picker-loading").assertDoesNotExist()
        } finally {release.countDown()}
    }

    @Test fun inventory_error_preserves_generics_and_retry_recovers_device_options() {
        var attempts=0
        compose.setContent {ToastChromeTheme {SystemFontPicker("serif",{},{},loadOptions={
            if(attempts++==0) throw IllegalStateException("Fixture unavailable")
            listOf(SystemFontOption(id(2),"Recovered Serif"))
        })}}
        compose.waitUntil(20_000) {compose.onAllNodesWithTag("font-picker-error").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("option-typography.fontId-serif").assertIsSelected()
        compose.onNodeWithTag("option-typography.fontId-monospace").assertHasClickAction()
        compose.onNodeWithTag("font-picker-search").performTextInput("Recovered")
        compose.onNodeWithTag("font-picker-empty").assertDoesNotExist()
        compose.onNodeWithTag("font-picker-retry").performClick()
        compose.waitUntil(20_000) {compose.onAllNodesWithText("Recovered Serif").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("font-picker-error").assertDoesNotExist()
        assertEquals(2,attempts)
    }

    @Test fun large_inventory_is_lazy_and_search_finds_and_selects_a_distant_face() {
        var selected:String?=null
        val options=(1..600).map {SystemFontOption(id(it),"Fixture Font ${it.toString().padStart(4,'0')}")}
        compose.setContent {ToastChromeTheme {SystemFontPicker("sans-serif",{selected=it},{},loadOptions={options})}}
        compose.waitUntil(20_000) {compose.onAllNodesWithText("Fixture Font 0001").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("option-typography.fontId-${id(521)}").assertDoesNotExist()
        compose.onNodeWithTag("font-picker-list").performScrollToNode(hasTestTag("option-typography.fontId-${id(600)}"))
        compose.onNodeWithTag("option-typography.fontId-${id(600)}").assertIsDisplayed()
        compose.onNodeWithTag("font-picker-search").performTextInput("  fIxTuRe fOnT 0521  ")
        compose.onNodeWithTag("option-typography.fontId-${id(521)}").assertIsDisplayed().performClick()
        assertEquals(id(521),selected)
        compose.onNodeWithTag("font-picker-search").performTextClearance()
        compose.onNodeWithTag("option-typography.fontId-sans-serif").assertIsDisplayed()
        compose.onNodeWithTag("option-typography.fontId-serif").assertIsDisplayed()
        compose.onNodeWithTag("option-typography.fontId-monospace").assertIsDisplayed()
    }

    @Test @Config(sdk=[30],qualifiers="w320dp-h480dp-mdpi")
    fun compact_picker_keeps_search_close_and_deep_choices_reachable() {
        var closed=false
        val options=(1..80).map {SystemFontOption(id(it),"Fixture font $it")}
        compose.setContent {ToastChromeTheme {SystemFontPicker("serif",{},{closed=true},loadOptions={options})}}
        compose.onNodeWithTag("font-picker-search").assertIsDisplayed()
        compose.waitUntil(20_000) {compose.onAllNodesWithTag("font-picker-loading").fetchSemanticsNodes().isEmpty()}
        compose.onNodeWithTag("font-picker-list").performScrollToNode(hasTestTag("option-typography.fontId-${id(80)}"))
        compose.onNodeWithTag("option-typography.fontId-${id(80)}").assertIsDisplayed()
        compose.onNodeWithTag("font-picker-close").assertIsDisplayed().performClick()
        assertTrue(closed)
    }

    @Test @Config(sdk=[36],qualifiers="w640dp-h360dp-mdpi")
    fun landscape_large_text_keeps_search_close_and_matching_choice_reachable() {
        var selected:String?=null
        compose.setContent {CompositionLocalProvider(LocalDensity provides Density(1f,2f)) {ToastChromeTheme {
            SystemFontPicker("serif",{selected=it},{},loadOptions={listOf(SystemFontOption(id(3),"Fixture readable font"))})
        }}}
        compose.onNodeWithTag("font-picker-search").assertIsDisplayed().performTextInput("fixture readable")
        compose.waitUntil(20_000) {compose.onAllNodesWithTag("option-typography.fontId-${id(3)}").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("option-typography.fontId-${id(3)}").assertIsDisplayed().performClick()
        assertEquals(id(3),selected)
        compose.onNodeWithTag("font-picker-close").assertIsDisplayed()
    }
}
