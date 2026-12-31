package ing.ovenl.toast.themes

import ing.ovenl.toast.model.Typography
import org.junit.Assert.*
import org.junit.Test

class ThemeWeightControlsTest {
    @Test fun weight_is_integer_numeric_control_across_the_full_supported_range() {
        val descriptor=ThemeControls.descriptors(ThemeCatalog.classic).single { it.id=="typography.weight" }
        assertEquals(ControlKind.Number,descriptor.kind)
        assertEquals(100f,descriptor.minimum); assertEquals(900f,descriptor.maximum); assertEquals(1f,descriptor.step)
        for(weight in 100..900) {
            val edited=ThemeControls.edited(ThemeCatalog.classic,"typography.weight",ControlValue.Number(weight.toFloat()))
            assertEquals(weight,edited.typography.weight)
            assertEquals(ControlValue.Number(weight.toFloat()),ThemeControls.value(edited,"typography.weight"))
        }
    }
    @Test fun switching_families_preserves_an_exact_custom_weight() {
        val original=ThemeCatalog.classic.copy(typography=Typography(weight=537))
        assertEquals(537,ThemeControls.edited(original,"typography.fontId",ControlValue.Choice("serif")).typography.weight)
    }
    @Test fun weight_rounds_integer_input_and_clamps_at_supported_boundaries() {
        for((input,expected) in listOf(537.4f to 537,537.6f to 538,1f to 100,1000f to 900))
            assertEquals(expected,ThemeControls.edited(ThemeCatalog.classic,"typography.weight",ControlValue.Number(input)).typography.weight)
    }
}
