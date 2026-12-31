package ing.ovenl.toast.themes.layercake

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Asset/default contracts only. These host tests do not claim to execute GLES. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class LayercakeShadersTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val ids = setOf(
        "ink_weather", "aurora", "velvet_light", "silk_current", "dune_light",
        "prism_drift", "eclipse_halo", "chromatic_weave", "paper_fold",
        "porcelain_pulse", "topographic_drift", "lava_lagoon", "orbiting_arcs",
        "pentagon_tunnel", "swirly_tunnel", "synthwave",
    )

    @Test fun all_exact_original_defaults_match_bundled_json_without_color_quantization() {
        val json = context.assets.open("layercake/defaults.json").bufferedReader().use { it.readText() }
        val catalogue = Json.parseToJsonElement(json).jsonObject
        assertEquals(ids, catalogue.keys)
        for (id in ids) {
            val source = catalogue.getValue(id).jsonObject
            val actual = LayercakeShaders.uniforms(id)
            assertEquals(id, source.keys, actual.keys)
            for ((name, value) in source) {
                val expected = if (value is JsonArray) value.map { it.jsonPrimitive.float }.toFloatArray()
                else floatArrayOf(value.jsonPrimitive.float)
                assertArrayEquals("$id.$name", expected, actual.getValue(name), 0f)
            }
        }
        assertArrayEquals(floatArrayOf(0.025f, 0.115f, 0.48f), LayercakeShaders.uniforms("ink_weather").getValue("blue"), 0f)
        assertArrayEquals(floatArrayOf(0.082353f, 0.054902f, 0.094118f), LayercakeShaders.uniforms("lava_lagoon").getValue("background"), 0f)
        assertEquals(0.273f, LayercakeShaders.uniforms("synthwave").getValue("sun_radius").single(), 0f)
    }

    @Test fun uniform_arrays_do_not_share_mutable_state_between_renders() {
        val first = LayercakeShaders.uniforms("ink_weather")
        val second = LayercakeShaders.uniforms("ink_weather")
        assertNotSame(first, second)
        assertNotSame(first.getValue("blue"), second.getValue("blue"))
        first.getValue("blue")[0] = 999f
        first.getValue("speed")[0] = -999f
        assertArrayEquals(floatArrayOf(0.025f, 0.115f, 0.48f), second.getValue("blue"), 0f)
        assertEquals(1f, LayercakeShaders.uniforms("ink_weather").getValue("speed").single(), 0f)
    }

    @Test fun every_fragment_loads_from_assets_with_all_parameter_uniforms() {
        for (id in ids) {
            val fragment = LayercakeShaders.fragment(context, id)
            assertTrue(id, fragment.startsWith("#version 300 es\nprecision highp float;\nprecision highp int;\n"))
            assertTrue(fragment.contains("in vec2 v_uv;"))
            assertTrue(fragment.contains("uniform float u_layercake_time;"))
            assertEquals(id != "aurora", fragment.contains("uniform vec2 u_layercake_resolution;"))
            assertTrue(fragment.contains("uniform float u_qt_Opacity;"))
            for ((name, value) in LayercakeShaders.uniforms(id)) {
                val type = if (value.size == 3) "vec3" else "float"
                assertTrue("$id.$name", fragment.contains("uniform $type u_$name;"))
            }
            assertFalse(fragment.contains("ubuf."))
            assertFalse(fragment.contains("#include"))
            assertEquals(fragment, LayercakeShaders.fragment(context, id))
        }
    }

    @Test fun unknown_ids_fail_closed_before_asset_lookup() {
        for (id in listOf("", "unknown", "../defaults", "INK_WEATHER", "ink_weather.frag")) {
            assertThrows(IllegalArgumentException::class.java) { LayercakeShaders.uniforms(id) }
            assertThrows(IllegalArgumentException::class.java) { LayercakeShaders.fragment(context, id) }
        }
    }
}
