package ing.ovenl.toast.themes

import ing.ovenl.toast.model.Typography
import org.junit.Assert.*
import org.junit.Test

class ThemeFontControlsTest {
    @Test fun font_choices_start_with_the_three_platform_generic_families() {
        val descriptor=ThemeControls.descriptors(ThemeCatalog.classic).single {it.id=="typography.fontId"}
        assertEquals(listOf("sans-serif","serif","monospace"),descriptor.choices)
    }

    @Test fun selecting_each_generic_family_preserves_custom_weight_and_spacing() {
        val original=ThemeCatalog.classic.copy(typography=Typography(weight=537,letterSpacingEm=.07f))
        for (id in listOf("sans-serif","serif","monospace")) {
            val result=ThemeControls.edited(original,"typography.fontId",ControlValue.Choice(id))
            assertEquals(original.copy(typography=original.typography.copy(fontId=id)),result)
        }
    }

    @Test fun stable_device_font_selection_is_retained_without_changing_weight() {
        val fontId="system:"+"0123456789abcdef".repeat(4)
        val original=ThemeCatalog.classic.copy(typography=Typography(weight=537))
        val result=ThemeControls.edited(original,"typography.fontId",ControlValue.Choice(fontId))
        assertEquals(original.copy(typography=original.typography.copy(fontId=fontId)),result)
    }

    @Test fun malformed_font_ids_and_unlisted_other_choices_remain_rejected() {
        for(id in listOf("system:","system:"+"g".repeat(64),"/system/fonts/Font.ttf","Roboto","Sans")) {
            assertThrows(IllegalArgumentException::class.java) {
                ThemeControls.edited(ThemeCatalog.classic,"typography.fontId",ControlValue.Choice(id))
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            ThemeControls.edited(ThemeCatalog.classic,"rendererId",ControlValue.Choice("system:"+"a".repeat(64)))
        }
    }
}
