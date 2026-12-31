package ing.ovenl.toast.themes

import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.CanonicalSign
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class LayercakeCatalogTest {
    private val ids = listOf("ink_weather", "aurora", "velvet_light", "silk_current", "dune_light",
        "prism_drift", "eclipse_halo", "chromatic_weave", "paper_fold", "porcelain_pulse",
        "topographic_drift", "lava_lagoon", "orbiting_arcs", "pentagon_tunnel", "swirly_tunnel", "synthwave")

    @Test fun all_sixteen_native_recipes_are_supported_and_added_without_replacing_originals() {
        assertEquals(ids.map { "layercake:$it" }, ThemeCatalog.presets.filter { it.snapshot.rendererId.startsWith("layercake:") }.map { it.snapshot.rendererId })
        for (preset in ThemeCatalog.presets.filter { it.snapshot.rendererId.startsWith("layercake:") }) {
            assertTrue(preset.id, preset in ThemeCatalog.presets)
            assertTrue(preset.name, ThemeRenderer.supports(preset.snapshot))
            assertTrue(preset.snapshot.motion.enabled)
            assertEquals(1f, preset.snapshot.motion.speed)
            assertEquals(preset.name, ThemeCatalog.nameOf(preset.snapshot))
        }
    }

    @Test fun shader_identity_and_all_text_settings_survive_serialization_and_canonical_history_keys() {
        assertEquals(16, ThemeCatalog.presets.filter { it.snapshot.rendererId.startsWith("layercake:") }.size)
        for (preset in ThemeCatalog.presets.filter { it.snapshot.rendererId.startsWith("layercake:") }) {
            val custom = preset.snapshot.copy(typography=Typography(weight=543), motion=MotionSpec(enabled=false,speed=1.7f))
            val decoded = Json.decodeFromString<ThemeSnapshot>(Json.encodeToString(custom))
            assertEquals(custom, decoded)
            assertEquals(CanonicalSign.key(SignSnapshot("Original message", custom)), CanonicalSign.key(SignSnapshot("Original message", decoded)))
            assertNotEquals(CanonicalSign.key(SignSnapshot("Original message", custom)), CanonicalSign.key(SignSnapshot("Original message", custom.copy(rendererId="layered"))))
        }
    }

    @Test fun shader_customization_offers_effective_controls_and_omits_canvas_only_no_ops() {
        assertEquals(16, ThemeCatalog.presets.filter { it.snapshot.rendererId.startsWith("layercake:") }.size)
        for (preset in ThemeCatalog.presets.filter { it.snapshot.rendererId.startsWith("layercake:") }) {
            val controls = ThemeControls.descriptors(preset.snapshot).map { it.id }
            assertTrue(controls.containsAll(listOf("textColor", "typography.weight", "decoration.borderStyle", "motion.enabled", "motion.speed")))
            assertFalse(controls.any { it.startsWith("readability.") })
            assertFalse(controls.any { it.startsWith("layers") || it=="rendererId" || it=="seed" || it=="motion.intensity" || it=="motion.directionDegrees" || it=="motion.density" })
            assertTrue(ThemeControls.descriptors(preset.snapshot).first { it.id=="typography.weight" }.let { it.minimum==100f && it.maximum==900f && it.step==1f })
        }
    }

    @Test fun unknown_shader_and_future_renderer_version_are_not_silently_supported() {
        assertFalse(ThemeRenderer.supports(ThemeSnapshot(rendererId="layercake:missing")))
        assertFalse(ThemeRenderer.supports(ThemeSnapshot(rendererId="layercake:aurora",rendererVersion=2)))
    }
}
