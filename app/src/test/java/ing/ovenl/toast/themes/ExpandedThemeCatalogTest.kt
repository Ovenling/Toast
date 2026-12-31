package ing.ovenl.toast.themes

import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.CanonicalSign
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ExpandedThemeCatalogTest {
    private val newNames = listOf(
        "Blueprint Grid", "Linen Ledger", "Ivory Corners",
        "Opal Pools", "Ember Rim",
        "Truchet Garden", "Circuit Loom", "Petal Lattice",
        "Runway Lights", "Metro Lines",
        "Bat Roost", "Bubbling Brew", "Candle Crypt",
        "Present Parade", "Winter Tapestry",
        "Balloon Parade", "Gilded Medallions",
        "Rain on Glass", "Kinetic Lattice", "Velvet Current",
    )

    @Test fun current_designs_cover_all_eight_original_families() {
        val originalFamilies = ThemeCatalog.presets.take(31).map { it.family }.toSet()
        assertEquals(8, originalFamilies.size)
        val additions = ExpandedThemeCatalog.presets
        assertEquals(newNames, additions.map { it.name })
        assertEquals(originalFamilies, additions.map { it.family }.toSet())
        assertTrue(additions.groupBy { it.family }.values.all { it.size in 2..3 })
        assertEquals((1001L..1024L) - setOf(1006L,1012L,1016L,1020L), additions.map { it.snapshot.seed })
    }

    @Test fun additions_are_complete_editable_plate_free_snapshots_with_round_trip_identity() {
        val additions = ExpandedThemeCatalog.presets
        assertEquals(20, additions.size)
        for (preset in additions) {
            val theme = preset.snapshot
            assertEquals(preset.id, theme.presetId)
            assertEquals(2, theme.presetVersion)
            assertEquals(1, theme.rendererVersion)
            assertTrue(theme.rendererId in listOf("layered", "radial"))
            assertTrue(preset.name, theme.layers.size in 2..8)
            val base = theme.layers.first() as LayerSpec.Solid
            assertEquals(1f, base.opacity, 0f)
            assertEquals(255L, base.color ushr 24)
            theme.layers.forEach { layer -> when (layer) {
                is LayerSpec.Pattern -> assertTrue("${preset.name}: ${layer.kind}", layer.kind in ThemeControls.patternKinds)
                is LayerSpec.Motifs -> assertTrue("${preset.name}: ${layer.kind}", layer.kind in ThemeControls.motifKinds)
                else -> Unit
            } }
            assertEquals(preset.name, ThemeCatalog.nameOf(theme))
            assertNull(ThemeCatalog.nameOf(theme.copy(textColor = theme.textColor xor 0x0000FF)))
            val roundTrip = Json.decodeFromString<ThemeSnapshot>(Json.encodeToString(ThemeSnapshot.serializer(), theme))
            assertEquals(theme, roundTrip)
            assertEquals(CanonicalSign.key(SignSnapshot("Original message", theme)), CanonicalSign.key(SignSnapshot("Original message", roundTrip)))
            assertTrue(ThemeControls.descriptors(theme).any { it.id == "textColor" })
        }
        assertTrue(additions.filter { it.family == ThemeFamily.AmbientMotion }.all { it.snapshot.motion.enabled })
    }

    @Test fun redistributed_native_presets_keep_the_original_shader_order() {
        val expectedFamilies = listOf(
            ThemeFamily.Generative, ThemeFamily.AmbientMotion, ThemeFamily.Gradients, ThemeFamily.AmbientMotion,
            ThemeFamily.Gradients, ThemeFamily.Gradients, ThemeFamily.AmbientMotion, ThemeFamily.Generative,
            ThemeFamily.Generative, ThemeFamily.Gradients, ThemeFamily.Generative, ThemeFamily.AmbientMotion,
            ThemeFamily.AmbientMotion, ThemeFamily.Generative, ThemeFamily.Generative, ThemeFamily.AmbientMotion,
        )
        assertEquals(expectedFamilies, ThemeCatalog.presets.filter { it.snapshot.rendererId.startsWith("layercake:") }.map { it.family })
    }

    @Test fun every_new_numeric_default_survives_setting_the_unchanged_displayed_value() {
        val additions = ExpandedThemeCatalog.presets
        assertEquals(20, additions.size)
        for (preset in additions) {
            val theme = preset.snapshot
            for (descriptor in ThemeControls.descriptors(theme).filter { it.kind == ControlKind.Number }) {
                val value = (ThemeControls.value(theme, descriptor.id) as ControlValue.Number).value
                // Match the editor's integer-or-two-decimal presentation before pressing Set.
                val displayed = if (value % 1f == 0f) value.toLong().toString()
                    else "%.2f".format(java.util.Locale.ROOT, value)
                val edited = ThemeControls.edited(theme, descriptor.id, ControlValue.Number(displayed.toFloat()))
                assertEquals("${preset.id}: unchanged ${descriptor.id} displayed as $displayed", theme, edited)
            }
        }
    }
}
