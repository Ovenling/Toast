package ing.ovenl.toast.themes

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import ing.ovenl.toast.data.StorageCodec
import ing.ovenl.toast.model.LayerSpec
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.policy.CanonicalSign
import org.junit.Assert.*
import org.junit.Test

class PostcardCatalogTest {
    private val postcards = ThemeCatalog.presets.filter { it.family == ThemeFamily.Postcards }

    @Test fun four_prints_and_five_moving_scenes_follow_the_existing_catalog() {
        val prints = listOf("Alpine Glow", "Red Mesa", "Blue Hour", "Lemon Grove")
        val moving = listOf("Harbor Lights", "Sky Lanterns", "Meteor Lake", "Cloud Nine", "Firefly Fen")
        assertEquals(prints + moving, postcards.map { it.name })
        assertEquals(moving, postcards.filter { it.snapshot.motion.enabled }.map { it.name })
        assertEquals(postcards, ThemeCatalog.presets.drop(73))
        assertEquals((4001L..4010L) - 4003L, postcards.map { it.snapshot.seed })
        val kinds = postcards.map { it.snapshot.layers.filterIsInstance<LayerSpec.Pattern>().single().kind }
        assertEquals(9, kinds.distinct().size)
        assertTrue(ThemeControls.patternKinds.containsAll(kinds))
        assertFalse("rice-terraces" in ThemeControls.patternKinds)
    }

    @Test fun presets_remain_editable_and_saved_signs_keep_their_identity() {
        for (preset in postcards) {
            val theme = preset.snapshot
            assertEquals(preset.name.lowercase().replace(' ', '-'), preset.id)
            assertEquals(preset.id, theme.presetId)
            val sign = SignSnapshot(" 00427\nAda ", theme)
            val restored = StorageCodec.decodeSign(StorageCodec.encode(sign))
            assertEquals(sign, restored)
            assertEquals(CanonicalSign.key(sign), CanonicalSign.key(restored))
            assertEquals(preset.name, ThemeCatalog.nameOf(restored.theme))
            for (control in ThemeControls.descriptors(theme).filter { it.kind == ControlKind.Number }) {
                val value = ThemeControls.value(theme, control.id)
                assertEquals("${preset.id}/${control.id}", theme, ThemeControls.edited(theme, control.id, value))
            }
            val edited = ThemeControls.edited(theme, "layers[2].colors[4]", ControlValue.Color(0xFF1278AC))
            assertNull(ThemeCatalog.nameOf(edited))
            assertEquals(edited, StorageCodec.decodeTheme(StorageCodec.encode(edited)))
            assertEquals(preset.name, ThemeCatalog.nameOf(theme))
        }
    }

    @Test fun default_text_contrast_is_bounded_across_all_frames() {
        for (preset in postcards) {
            val theme = preset.snapshot
            val base = theme.layers[0] as LayerSpec.Solid
            val sky = theme.layers[1] as LayerSpec.Gradient
            val scene = theme.layers[2] as LayerSpec.Pattern
            assertEquals(3, theme.layers.size)
            val pigments = listOf(base.color) + sky.stops.map { it.color } + scene.colors
            assertTrue((pigments + theme.textColor).all { it ushr 24 == 255L })
            // Gradients, antialiasing and source-over blends stay within each channel's
            // extrema. Widen both bounds by one code value for raster rounding.
            fun bound(upper: Boolean): Float {
                fun channel(shift: Int): Int {
                    val values = pigments.map { (it.toInt() ushr shift) and 255 }
                    return if (upper) (values.max() + 1).coerceAtMost(255)
                    else (values.min() - 1).coerceAtLeast(0)
                }
                return Color(channel(16), channel(8), channel(0)).luminance()
            }
            val text = Color(theme.textColor.toInt()).luminance()
            val nearest = text.coerceIn(bound(false), bound(true))
            val contrast = (maxOf(text, nearest) + .05f) / (minOf(text, nearest) + .05f)
            assertTrue("${preset.id} minimum contrast $contrast", contrast >= 4.5f)
        }
    }
}
