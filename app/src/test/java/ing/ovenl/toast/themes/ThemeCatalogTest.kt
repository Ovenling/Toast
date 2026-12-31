package ing.ovenl.toast.themes

import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.CanonicalSign
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ThemeCatalogTest {
    private val names = listOf("Classic White on Black", "Black on White", "Amber Board", "Ocean Blue", "Sunrise", "Midnight", "Mint Sky", "Berry Glow", "Soft Waves", "Contour Lines", "Paper Grain", "Seeded Mosaic", "Taxi Yellow", "Checker Cab", "Night Pickup", "Pumpkin Night", "Friendly Ghosts", "Cobweb Corners", "Haunted Mist", "Evergreen", "Candy Cane", "Snowfall", "Warm Lights", "Confetti", "Party Ribbon", "Firework Glow", "Festival Lights", "Aurora Drift", "Gradient Flow", "Floating Bubbles", "Starfield")
    @Test fun editor_ranges_match_the_approved_task8_contract() {
        val theme = ThemeCatalog.presets.take(31)[8].snapshot
        val descriptors = ThemeControls.descriptors(theme).associateBy { it.id }
        fun range(id: String, min: Float, max: Float) {
            assertEquals(id,min,descriptors.getValue(id).minimum!!,0f)
            assertEquals(id,max,descriptors.getValue(id).maximum!!,0f)
        }
        range("typography.letterSpacingEm",-.05f,.20f)
        range("typography.lineHeightEm",1f,2f)
        range("typography.maxSizeSp",24f,512f)
        range("layout.borderWidthDp",0f,8f)
        range("layout.outlineWidthDp",0f,4f)
        range("layout.shadowRadiusDp",0f,12f)
        range("layers[1].scale",.25f,4f)
        val gradient = ThemeControls.descriptors(ThemeCatalog.presets.take(31)[4].snapshot).first { it.id=="layers[1].scale" }
        assertEquals(.25f,gradient.minimum!!,0f)
    }
    @Test fun current_catalog_has_distinct_ids_and_the_expected_family_sizes() {
        val available = ThemeCatalog.presets
        assertEquals(82, available.size)
        assertEquals(available.size, available.distinctBy { it.id }.size)
        assertEquals(listOf(7, 10, 13, 5, 7, 6, 6, 19, 9),
            ThemeFamily.entries.map { family -> available.count { it.family == family } })
    }
    @Test fun base_catalog_has_31_presets_and_nine_animated() {
        assertEquals(names, ThemeCatalog.presets.take(31).map { it.name })
        assertEquals(31, ThemeCatalog.presets.take(31).map { it.id }.distinct().size)
        assertEquals(listOf(4,4,4,3,4,4,4,4), ThemeCatalog.presets.take(31).groupBy { it.family }.values.map { it.size })
        assertEquals((1L..32L) - 15L, ThemeCatalog.presets.take(31).map { it.snapshot.seed })
        assertEquals(listOf("Haunted Mist", "Snowfall", "Warm Lights", "Confetti", "Festival Lights", "Aurora Drift", "Gradient Flow", "Floating Bubbles", "Starfield"), ThemeCatalog.presets.take(31).filter { it.snapshot.motion.enabled }.map { it.name })
        val first = ThemeCatalog.presets.take(31).first().snapshot
        assertEquals(0xFFFFFFFFL, first.textColor)
        assertEquals(LayerSpec.Solid(0xFF000000L, 1f), first.layers.first())
        assertEquals(first, ThemeCatalog.classic)
    }
    @Test fun snapshots_are_complete_frozen_and_round_trip_without_identity_rewrites() {
        assertEquals(31, ThemeCatalog.presets.take(31).size)
        for (preset in ThemeCatalog.presets.take(31)) {
            val theme = preset.snapshot
            assertEquals(preset.id, theme.presetId); assertEquals(1, theme.rendererVersion)
            assertEquals(preset.name, ThemeCatalog.nameOf(theme))
            assertNull(ThemeCatalog.nameOf(theme.copy(textColor = theme.textColor xor 0xFF)))
            val roundTrip = Json.decodeFromString<ThemeSnapshot>(Json.encodeToString(theme))
            assertEquals(theme, roundTrip)
            assertEquals(CanonicalSign.encode(SignSnapshot(" 00427\n ", theme)), CanonicalSign.encode(SignSnapshot(" 00427\n ", roundTrip)))
        }
    }
    @Test fun radial_gradients_hide_inapplicable_angle_and_unlisted_recipes_are_custom() {
        assertFalse(ThemeControls.descriptors(ThemeCatalog.presets.take(31)[5].snapshot).any { it.id == "layers[1].angleDegrees" })
        assertNull(ThemeCatalog.nameOf(ThemeSnapshot()))
        assertNull(ThemeCatalog.nameOf(ThemeSnapshot(seed = 77)))
    }
    @Test fun evergreen_seed_variants_keep_the_catalog_name_but_other_edits_remain_custom() {
        val evergreen=ThemeCatalog.presets.take(31).first { it.id=="evergreen" }
        val variant=evergreen.snapshot.copy(seed=738L)
        assertEquals("Evergreen",ThemeCatalog.nameOf(variant))
        assertNull(ThemeCatalog.nameOf(variant.copy(textColor=0xFF334455)))
        assertNull(ThemeCatalog.nameOf(variant.copy(layout=variant.layout.copy(paddingDp=28))))
        assertNull(ThemeCatalog.nameOf(variant.copy(presetVersion=99)))
        assertNull(ThemeCatalog.nameOf(variant.copy(presetId="custom")))
        assertNull(ThemeCatalog.nameOf(variant.copy(presetVersion=1)))
        for(preset in ThemeCatalog.presets.take(31)) {
            val expected = if (preset.snapshot.layers.any { it is LayerSpec.Motifs && it.kind != "cobweb" }) preset.name else null
            assertEquals(preset.id, expected, ThemeCatalog.nameOf(preset.snapshot.copy(seed=738L)))
        }
    }
    @Test fun only_particle_layers_expose_motion_density() {
        assertFalse(ThemeControls.descriptors(ThemeCatalog.presets.take(31)[28].snapshot).any { it.id == "motion.density" })
        assertTrue(ThemeControls.descriptors(ThemeCatalog.presets.take(31)[29].snapshot).any { it.id == "motion.density" })
    }
    @Test fun all_presets_have_editable_descriptors() {
        // A concrete solid ensures this test also fails before a catalog exists.
        assertTrue(ThemeControls.descriptors(ThemeSnapshot()).isNotEmpty())
        val common = setOf("textColor", "typography.fontId", "typography.weight", "typography.letterSpacingEm", "typography.lineHeightEm", "typography.maxSizeSp", "layout.horizontal", "layout.vertical", "layout.paddingDp", "layout.borderWidthDp", "layout.outlineWidthDp", "layout.shadowRadiusDp", "decoration.borderStyle", "decoration.borderColor", "decoration.outlineColor", "decoration.shadowColor", "rendererId", "layers")
        for (preset in ThemeCatalog.presets.take(31)) {
            val controls = ThemeControls.descriptors(preset.snapshot)
            assertTrue(preset.name, controls.map { it.id }.containsAll(common))
            assertEquals(controls.size, controls.map { it.id }.distinct().size)
            assertTrue(controls.all { it.labelResource != 0 })
            assertFalse("Opaque base cannot be made transparent", controls.any { it.id == "layers[0].opacity" })
            for ((i, layer) in preset.snapshot.layers.withIndex()) {
                val fields = when(layer) {
                    is LayerSpec.Solid -> listOf("color")
                    is LayerSpec.Gradient -> listOf("stops", "centerX", "centerY", "scale") + if (preset.snapshot.rendererId == "radial") emptyList() else listOf("angleDegrees")
                    is LayerSpec.Pattern -> listOf("kind", "colors", "density", "scale", "angleDegrees", "softness")
                    is LayerSpec.Motifs -> listOf("kind", "color", "size", "count", "x", "y", "opacity")
                }
                for (field in fields) assertTrue("${preset.name}: $field", controls.any { it.id == "layers[$i].$field" })
            }
            val numbers = controls.filter { it.kind == ControlKind.Number }
            assertTrue(numbers.all { it.minimum != null && it.maximum != null && it.step!! > 0 && it.minimum <= it.maximum })
            if (preset.snapshot.motion.enabled) assertTrue(controls.map { it.id }.containsAll(listOf("motion.enabled", "motion.speed", "motion.intensity", "motion.directionDegrees")))
        }
    }
}
