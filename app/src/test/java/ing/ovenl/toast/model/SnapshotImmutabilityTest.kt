package ing.ovenl.toast.model

import ing.ovenl.toast.policy.CanonicalSign
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class SnapshotImmutabilityTest {
    private val json = Json { encodeDefaults = true }
    private val black = 0xFF000000L
    private val white = 0xFFFFFFFFL
    private val green = 0xFF00FF00L

    @Test fun construction_owns_palette_layers_stops_and_pattern_colors() {
        val palette = mutableListOf(black, white)
        val stops = mutableListOf(GradientStop(0f, black), GradientStop(1f, white))
        val colors = mutableListOf(white)
        val layers = mutableListOf<LayerSpec>(LayerSpec.Solid(black, 1f),
            LayerSpec.Gradient(stops, 90f, .5f, .5f, 1f),
            LayerSpec.Pattern("waves", colors, .5f, 1f, 0f, .2f))
        val theme = ThemeSnapshot(palette = palette, layers = layers)
        val sign = SignSnapshot("00427", theme)
        val draft = Draft("draft", sign.message, theme, true, 1L)
        val payload = CanonicalSign.encode(sign)
        val key = CanonicalSign.key(sign)
        palette[0] = green
        stops[0] = GradientStop(0f, green)
        colors[0] = green
        layers.clear()
        assertEquals(listOf(black, white), sign.theme.palette)
        assertEquals(3, sign.theme.layers.size)
        assertEquals(listOf(GradientStop(0f, black), GradientStop(1f, white)), (sign.theme.layers[1] as LayerSpec.Gradient).stops)
        assertEquals(listOf(white), (sign.theme.layers[2] as LayerSpec.Pattern).colors)
        assertEquals(payload, CanonicalSign.encode(sign))
        assertEquals(key, CanonicalSign.key(sign))
        assertEquals(payload, CanonicalSign.encode(SignSnapshot(draft.message, draft.theme)))
    }

    @Test fun copies_own_replacement_collections_and_preserve_value_semantics() {
        val palette = mutableListOf(black, white)
        val stops = mutableListOf(GradientStop(0f, black), GradientStop(1f, white))
        val colors = mutableListOf(white)
        val gradient = LayerSpec.Gradient(emptyList(), 90f, .5f, .5f, 1f).copy(stops = stops)
        val pattern = LayerSpec.Pattern("waves", emptyList(), .5f, 1f, 0f, .2f).copy(colors = colors)
        val layers = mutableListOf<LayerSpec>(LayerSpec.Solid(black, 1f), gradient, pattern)
        val theme = ThemeSnapshot().copy(palette = palette, layers = layers)
        val sign = SignSnapshot("original", ThemeSnapshot()).copy(message = "00427", theme = theme)
        val copiedDraft = Draft("draft", "", ThemeSnapshot(), true, 1L).copy(message = sign.message, theme = theme)
        val payload = CanonicalSign.encode(sign)
        val hash = theme.hashCode()
        palette.clear(); stops.clear(); colors.clear(); layers.clear()
        assertEquals(payload, CanonicalSign.encode(sign))
        assertEquals(payload, CanonicalSign.encode(SignSnapshot(copiedDraft.message, copiedDraft.theme)))
        assertEquals(theme, theme.copy())
        assertEquals(hash, theme.hashCode())
        assertEquals(gradient, gradient.copy())
        assertEquals(pattern, pattern.copy())
    }

    @Test fun consumers_cannot_mutate_any_exposed_snapshot_collection() {
        val theme = complexTheme()
        val sign = SignSnapshot("00427", theme)
        val payload = CanonicalSign.encode(sign)
        assertFrozen(sign.theme.palette, green)
        assertFrozen(sign.theme.layers, LayerSpec.Solid(green, 1f))
        assertFrozen((sign.theme.layers[1] as LayerSpec.Gradient).stops, GradientStop(0f, green))
        assertFrozen((sign.theme.layers[2] as LayerSpec.Pattern).colors, green)
        assertEquals(payload, CanonicalSign.encode(sign))
    }

    @Test fun serialization_restoration_and_copy_keep_deep_owned_snapshots() {
        val original = SignSnapshot(" 00427\nA  B ", complexTheme())
        val encoded = json.encodeToString(original)
        val restored = json.decodeFromString<SignSnapshot>(encoded)
        assertEquals(original, restored)
        assertEquals(original.hashCode(), restored.hashCode())
        assertEquals(encoded, json.encodeToString(restored))
        assertEquals(CanonicalSign.encode(original), CanonicalSign.encode(restored))
        assertEquals(CanonicalSign.key(original), CanonicalSign.key(restored))
        assertFrozen(restored.theme.palette, green)
        assertFrozen(restored.theme.layers, LayerSpec.Solid(green, 1f))
        assertFrozen((restored.theme.layers[1] as LayerSpec.Gradient).stops, GradientStop(0f, green))
        assertFrozen((restored.theme.layers[2] as LayerSpec.Pattern).colors, green)
        val replacement = mutableListOf(white, black)
        val copied = restored.copy(theme = restored.theme.copy(palette = replacement))
        replacement.clear()
        assertEquals(listOf(white, black), copied.theme.palette)
        assertEquals(encoded, json.encodeToString(restored))
    }

    @Test fun standalone_theme_layer_and_draft_serializers_also_recover_frozen_values() {
        val theme = json.decodeFromString<ThemeSnapshot>(json.encodeToString(complexTheme()))
        val gradient = json.decodeFromString<LayerSpec.Gradient>(json.encodeToString(theme.layers[1] as LayerSpec.Gradient))
        val pattern = json.decodeFromString<LayerSpec.Pattern>(json.encodeToString(theme.layers[2] as LayerSpec.Pattern))
        val draft = Draft("draft", "00427", theme, false, 10L)
        val restoredDraft = json.decodeFromString<Draft>(json.encodeToString(draft))
        assertEquals(draft, restoredDraft)
        assertFrozen(theme.palette, green)
        assertFrozen(gradient.stops, GradientStop(0f, green))
        assertFrozen(pattern.colors, green)
        assertFrozen(restoredDraft.theme.layers, LayerSpec.Solid(green, 1f))
        val stops = mutableListOf(GradientStop(0f, black), GradientStop(1f, white))
        val copied = gradient.copy(stops = stops)
        stops.clear()
        assertEquals(listOf(GradientStop(0f, black), GradientStop(1f, white)), copied.stops)
    }

    private fun complexTheme() = ThemeSnapshot(
        palette = mutableListOf(black, white),
        layers = mutableListOf(LayerSpec.Solid(black, 1f),
            LayerSpec.Gradient(mutableListOf(GradientStop(0f, black), GradientStop(1f, white)), 90f, .5f, .5f, 1f),
            LayerSpec.Pattern("waves", mutableListOf(white), .5f, 1f, 0f, .2f)),
    )

    @Suppress("UNCHECKED_CAST")
    private fun <T> assertFrozen(values: List<T>, replacement: T) {
        assertThrows(UnsupportedOperationException::class.java) { (values as MutableList<T>)[0] = replacement }
        assertThrows(UnsupportedOperationException::class.java) { (values as MutableList<T>).add(replacement) }
        assertThrows(UnsupportedOperationException::class.java) { (values as MutableList<T>).clear() }
    }
}
