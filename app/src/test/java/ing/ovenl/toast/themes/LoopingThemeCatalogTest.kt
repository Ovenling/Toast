package ing.ovenl.toast.themes

import ing.ovenl.toast.data.StorageCodec
import ing.ovenl.toast.model.*
import org.junit.Assert.*
import org.junit.Test

class LoopingThemeCatalogTest {
    @Test fun adds_exactly_six_distinct_periodic_backgrounds() {
        val added = LoopingThemeCatalog.presets
        assertTrue(ThemeCatalog.presets.containsAll(added))
        assertEquals(listOf("Horizontal Drift", "Vertical Drift", "Diagonal Drift", "Checker Glide", "Crosshatch Drift", "Dot Matrix"), added.map { it.name })
        assertEquals((2001L..2006L).toList(), added.map { it.snapshot.seed })
        for (preset in added) {
            assertEquals(ThemeFamily.AmbientMotion, preset.family)
            assertTrue(preset.id, preset.snapshot.motion.enabled)
            assertEquals(preset.name, ThemeCatalog.nameOf(preset.snapshot))
            assertTrue(preset.snapshot.layers.filterIsInstance<LayerSpec.Pattern>().all { it.kind in ThemeControls.patternKinds })
            assertEquals(preset.snapshot, StorageCodec.decodeTheme(StorageCodec.encode(preset.snapshot)))
            for (descriptor in ThemeControls.descriptors(preset.snapshot).filter { it.kind == ControlKind.Number }) {
                val value = ThemeControls.value(preset.snapshot, descriptor.id)
                assertEquals("${preset.id}/${descriptor.id}", preset.snapshot, ThemeControls.edited(preset.snapshot, descriptor.id, value))
            }
        }
    }

    @Test fun checker_and_candy_have_one_current_recipe_each() {
        for ((id, kind) in mapOf("checker-cab" to "loop-checker", "candy-cane" to "loop-lines")) {
            val preset = ThemeCatalog.presets.single { it.id == id }
            val theme = preset.snapshot
            assertEquals(3, theme.presetVersion)
            assertEquals(kind, (theme.layers[1] as LayerSpec.Pattern).kind)
            assertEquals(preset.name, ThemeCatalog.nameOf(theme))
            assertNull(ThemeCatalog.nameOf(theme.copy(presetVersion = 2)))
            assertEquals(theme, StorageCodec.decodeTheme(StorageCodec.encode(theme)))
        }
    }
}
