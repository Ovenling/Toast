package ing.ovenl.toast.policy

import ing.ovenl.toast.model.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class CanonicalSignTest {
    private val sign = SignSnapshot("00427", ThemeSnapshot())
    @Test fun matches_the_reviewable_v2_payload_and_sha256_fixture() {
        val expected = requireNotNull(javaClass.getResource("/canonical/classic-sign-v2.json")).readText().trimEnd('\n')
        assertEquals(expected, CanonicalSign.encode(sign))
        assertEquals("cbc487294c4a920b577b30434e36a9a4d73c067362ce7bfc353b7395997b9ce1", CanonicalSign.key(sign))
    }
    @Test fun identity_ignores_metadata_not_content() {
        val first = HistoryEntry("a", "unused", sign, 1L, 2L, 1, null)
        val second = first.copy(id = "b", createdAt = 9L, lastShownAt = 40L, useCount = 7, deletedAt = 50L)
        assertEquals(CanonicalSign.key(first.sign), CanonicalSign.key(second.sign))
        assertNotEquals(CanonicalSign.key(sign), CanonicalSign.key(sign.copy(message = "427")))
        assertNotEquals(CanonicalSign.key(sign), CanonicalSign.key(sign.copy(message = " 00427")))
        assertNotEquals(CanonicalSign.key(sign), CanonicalSign.key(sign.copy(message = "00427 ")))
        assertNotEquals(CanonicalSign.key(sign), CanonicalSign.key(sign.copy(message = "00 427")))
        assertNotEquals(CanonicalSign.key(sign), CanonicalSign.key(sign.copy(theme = sign.theme.copy(seed = 1L))))
        assertNotEquals(CanonicalSign.key(sign), CanonicalSign.key(sign.copy(theme = sign.theme.copy(rendererVersion = 2))))
    }
    @Test fun identity_includes_render_inputs() {
        val changes = listOf(
            sign.theme.copy(textColor = 0xFF00FF00L),
            sign.theme.copy(palette = listOf(0xFF112233L)),
            sign.theme.copy(typography = Typography(weight = 400)),
            sign.theme.copy(layout = LayoutPreferences(paddingDp = 17)),
            sign.theme.copy(decoration = DecorationSpec(borderStyle = BorderStyle.Dashed)),
            sign.theme.copy(layers = listOf(LayerSpec.Solid(0xFF000000L, 1f), LayerSpec.Solid(0xFF112233L, .5f))),
            sign.theme.copy(motion = MotionSpec(enabled = true)),
        )
        for (theme in changes) assertNotEquals(CanonicalSign.key(sign), CanonicalSign.key(sign.copy(theme = theme)))
    }
    @Test fun canonical_encoding_is_explicit_versioned_ordered_and_lossless() {
        val special = sign.copy(message = " \t\n\"\\\u202E")
        val encoded = CanonicalSign.encode(special)
        val parsed = Json.parseToJsonElement(encoded).jsonObject
        assertEquals(listOf("schemaVersion", "message", "theme"), parsed.keys.toList())
        assertEquals(special.message, parsed.getValue("message").jsonPrimitive.content)
        val theme = parsed.getValue("theme").jsonObject
        assertEquals(listOf("schemaVersion", "presetId", "presetVersion", "rendererId", "rendererVersion", "textColor", "palette", "typography", "layout", "decoration", "layers", "seed", "motion"), theme.keys.toList())
        assertEquals("2", parsed.getValue("schemaVersion").jsonPrimitive.content)
        assertEquals("center", theme.getValue("layout").jsonObject.getValue("horizontal").jsonPrimitive.content)
        assertFalse(encoded.contains("createdAt"))
        assertFalse(encoded.contains("displayName"))
        assertTrue(CanonicalSign.key(sign).matches(Regex("[0-9a-f]{64}")))
        assertEquals(CanonicalSign.encode(sign), CanonicalSign.encode(sign.copy()))
    }
    @Test fun quantizes_slider_values_before_identity() {
        val a = sign.copy(theme = sign.theme.copy(typography = Typography(letterSpacingEm = .101f), motion = MotionSpec(speed = .501f, directionDegrees = 12.1f)))
        val b = sign.copy(theme = sign.theme.copy(typography = Typography(letterSpacingEm = .104f), motion = MotionSpec(speed = .504f, directionDegrees = 12.4f)))
        assertEquals(CanonicalSign.encode(a), CanonicalSign.encode(b))
        assertNotEquals(CanonicalSign.key(a), CanonicalSign.key(b.copy(theme = b.theme.copy(motion = b.theme.motion.copy(speed = .52f)))))
    }
    @Test fun clamps_fraction_and_color_values_to_supported_storage_ranges() {
        val a = sign.copy(theme = sign.theme.copy(textColor = -5L, motion = MotionSpec(speed = -1f, density = 2f)))
        val b = sign.copy(theme = sign.theme.copy(textColor = 0L, motion = MotionSpec(speed = 0f, density = 1f)))
        assertEquals(CanonicalSign.encode(b), CanonicalSign.encode(a))
    }
    @Test fun serializes_all_layer_variants_and_null_preset_with_stable_tokens() {
        val theme = sign.theme.copy(presetId = null, layers = listOf(
            LayerSpec.Solid(0xFF000000L, 1f),
            LayerSpec.Gradient(listOf(GradientStop(0f, 0xFF000000L), GradientStop(1f, 0xFFFFFFFFL)), 90f, .5f, .5f, 1f),
            LayerSpec.Pattern("waves", listOf(0xFFFFFFFFL), .5f, 1f, 0f, .2f),
            LayerSpec.Motifs("stars", 0xFFFFFFFFL, .1f, 2, .3f, .4f, .8f),
        ))
        val json = Json.parseToJsonElement(CanonicalSign.encode(sign.copy(theme = theme))).jsonObject.getValue("theme").jsonObject
        assertEquals(JsonNull, json.getValue("presetId"))
        assertEquals(listOf("solid", "gradient", "pattern", "motifs"), json.getValue("layers").jsonArray.map { it.jsonObject.getValue("type").jsonPrimitive.content })
    }
    @Test fun rejects_nonfinite_values_and_undefined_base_fills() {
        assertThrows(IllegalArgumentException::class.java) { CanonicalSign.encode(sign.copy(theme = sign.theme.copy(typography = Typography(letterSpacingEm = Float.NaN)))) }
        assertThrows(IllegalArgumentException::class.java) { CanonicalSign.encode(sign.copy(theme = sign.theme.copy(layers = emptyList()))) }
        assertThrows(IllegalArgumentException::class.java) { CanonicalSign.encode(sign.copy(theme = sign.theme.copy(layers = listOf(LayerSpec.Solid(0L, .5f))))) }
    }
    @Test fun supported_motion_speed_multipliers_have_distinct_payloads_and_keys() {
        val signs = listOf(1f, 1.1f, 2f).map { speed -> sign.copy(theme = sign.theme.copy(motion = MotionSpec(enabled = true, speed = speed))) }
        assertEquals(3, signs.map(CanonicalSign::encode).toSet().size)
        assertEquals(3, signs.map(CanonicalSign::key).toSet().size)
    }
    @Test fun speed_quantization_uses_the_supported_multiplier_range() {
        fun atSpeed(speed: Float) = sign.copy(theme = sign.theme.copy(motion = MotionSpec(enabled = true, speed = speed)))
        assertEquals(CanonicalSign.encode(atSpeed(1.101f)), CanonicalSign.encode(atSpeed(1.104f)))
        assertNotEquals(CanonicalSign.key(atSpeed(1.104f)), CanonicalSign.key(atSpeed(1.12f)))
        assertEquals(CanonicalSign.encode(atSpeed(.1f)), CanonicalSign.encode(atSpeed(-1f)))
        assertEquals(CanonicalSign.encode(atSpeed(2f)), CanonicalSign.encode(atSpeed(3f)))
        for (nonfinite in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) { CanonicalSign.encode(atSpeed(nonfinite)) }
        }
    }
    @Test fun reusable_speed_normalization_matches_identity_endpoints_and_quantization() {
        assertEquals(.1f, MotionNormalization.normalizeSpeed(-1f), 0f)
        assertEquals(2f, MotionNormalization.normalizeSpeed(3f), 0f)
        assertEquals(1.10f, MotionNormalization.normalizeSpeed(1.104f), 0f)
        assertEquals(1.11f, MotionNormalization.normalizeSpeed(1.106f), 0f)
        for (nonfinite in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) { MotionNormalization.normalizeSpeed(nonfinite) }
        }
    }

}
