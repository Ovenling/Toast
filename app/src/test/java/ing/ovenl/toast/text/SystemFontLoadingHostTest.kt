package ing.ovenl.toast.text

import android.graphics.fonts.Font
import android.graphics.fonts.SystemFonts
import android.os.Looper
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import ing.ovenl.toast.editor.EditableSignPreview
import ing.ovenl.toast.editor.EditorState
import ing.ovenl.toast.model.Draft
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.themes.ThemeCatalog
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],shadows=[SystemFontLoadingHostTest.InventorySource::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SystemFontLoadingHostTest {
    @get:Rule val compose=createComposeRule()
    @Implements(SystemFonts::class)
    class InventorySource : org.robolectric.shadows.ShadowNativeSystemFonts() {
        companion object {
            @Volatile var calls=0
            @Volatile var failOnce=false
            @Volatile var calledOnMain=false
            @Volatile var fonts:Set<Font> = emptySet()
            @JvmStatic @Implementation fun getAvailableFonts():Set<Font> {
                calls++
                calledOnMain=calledOnMain || Looper.myLooper()==Looper.getMainLooper()
                if(failOnce) {failOnce=false;throw IllegalStateException("Transient system font lookup")}
                return fonts
            }
        }
    }
    @org.junit.Before fun isolated_inventory_fixture() {
        android.graphics.Typeface.DEFAULT // Let the host initialize its own native font stack first.
        InventorySource.calls=0;InventorySource.failOnce=false;InventorySource.calledOnMain=false;InventorySource.fonts=emptySet()
        // Robolectric retains application singletons within a class. Reset only the app cache
        // through reflection here; do not add a production test-only reset API.
        for((field,value) in listOf("inventory" to null,"failure" to null,"loaded" to false)) {
            SystemFontCatalog::class.java.getDeclaredField(field).apply {isAccessible=true}.set(null,value)
        }
        val revision=SystemFontCatalog::class.java.getDeclaredField("revisionState").apply {isAccessible=true}.get(null) as androidx.compose.runtime.MutableIntState
        revision.intValue=0
    }
    @Test fun actual_catalog_failure_can_be_retried_instead_of_caching_empty_success() {
        InventorySource.failOnce=true
        assertThrows(IllegalStateException::class.java) {SystemFontCatalog.options()}
        assertEquals(listOf("sans-serif","serif","monospace"),SystemFontCatalog.options().map {it.id})
        assertEquals(2,InventorySource.calls)
        assertNull(SystemFontCatalog.inventoryNotice())
    }
    @Test fun recovered_inventory_replaces_cached_fallback_with_a_different_proof_identity() {
        val bytes=requireNotNull(javaClass.classLoader!!.getResourceAsStream("fonts/RobotoCondensed-Italic.ttf")).use {it.readBytes()}
        val source=Font.Builder(java.nio.ByteBuffer.allocateDirect(bytes.size).apply {put(bytes);flip()}).build()
        val id=SystemFontInventory(listOf(source)).entries.keys.single()
        InventorySource.fonts=setOf(source)
        InventorySource.failOnce=true
        assertThrows(IllegalStateException::class.java) {SystemFontCatalog.options()}
        val resolver=FontResolver(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        val typography=ing.ovenl.toast.model.Typography(fontId=id)
        val fallback=resolver.resolveForLayout(typography) as FontResolution.Ready
        SystemFontCatalog.options()
        val recovered=resolver.resolveForLayout(typography) as FontResolution.Ready
        assertNotEquals("A fallback proof cannot validate the recovered exact font",fallback.key,recovered.key)
        assertNotEquals(fallback.fontFamily,recovered.fontFamily)
    }
    @Test fun restored_composing_font_discovery_never_runs_on_ui_thread() {
        val text="Saved words"
        val theme=ThemeCatalog.classic.copy(typography=ThemeCatalog.classic.typography.copy(fontId="system:"+"0".repeat(64)))
        val state=EditorState(Draft("saved-font",text,theme,false,0),InputPolicy().validate(text,true,AndroidTextBoundaries()),
            value=TextFieldValue(text,TextRange(3),TextRange(0,3)),hydrated=true,newMessageDefaultTheme=theme)
        compose.setContent {EditableSignPreview(state,{},remember {FocusRequester()},{_,_->},null,false)}
        compose.waitUntil(20_000) {InventorySource.calls>0}
        compose.waitForIdle()
        assertFalse("Cold font enumeration must happen off the UI thread",InventorySource.calledOnMain)
    }
}
