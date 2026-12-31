package ing.ovenl.toast.text

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[30,36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SystemFontCatalogHostTest {
    @Test fun inventory_has_generics_first_then_unique_named_system_faces() {
        val options=SystemFontCatalog.options()
        if(android.os.Build.VERSION.SDK_INT==30) {
            assertTrue("API30 native corpus must expose actual device faces",options.size>3)
            assertEquals(android.graphics.fonts.SystemFonts.getAvailableFonts().size,options.size-3)
            assertNull("Every API30 host face must be readable",SystemFontCatalog.inventoryNotice())
        }
        assertEquals(listOf("sans-serif","serif","monospace"),options.take(3).map {it.id})
        assertEquals(options.size,options.map {it.id}.distinct().size)
        assertTrue(options.all {it.label.isNotBlank()})
        assertTrue(options.drop(3).all {it.id.matches(Regex("system:[0-9a-f]{64}"))})
        assertEquals(options,SystemFontCatalog.options())
    }
    @Test fun generic_labels_and_reserved_ids_are_safe_without_reading_files() {
        assertFalse(SystemFontCatalog.isSelectableId("sans"))
        assertEquals("Monospace",SystemFontCatalog.label("monospace"))
        assertTrue(SystemFontCatalog.isSelectableId("system:"+"a".repeat(64)))
        assertFalse(SystemFontCatalog.isSelectableId("system:../evil"))
        assertFalse(SystemFontCatalog.isSelectableId("/system/fonts/Roboto-Regular.ttf"))
    }
}
