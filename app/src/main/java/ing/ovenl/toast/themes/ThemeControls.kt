package ing.ovenl.toast.themes

import ing.ovenl.toast.R
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.SystemFontCatalog
import kotlinx.serialization.json.*
import kotlin.math.roundToInt


enum class ThemeSection { Text, Background, Decorations, Motion }
enum class ControlKind { Color, Number, Choice, Toggle }
data class ControlDescriptor(val id: String, val section: ThemeSection, val labelResource: Int, val kind: ControlKind,
    val minimum: Float? = null, val maximum: Float? = null, val step: Float? = null, val choices: List<String> = emptyList())

/** Field paths use the existing wire model, including indexed layers/stops/colors. Collection Choices
 * describe structural edits (add/remove/replace); their editor must preserve the opaque base.
 * Pause is deliberately session state, not a fictitious serialized property or customization field.
 */
object ThemeControls {
    val patternKinds = listOf("waves", "contours", "grain", "mosaic", "checker", "arrivals", "mist", "candy", "ribbons", "aurora",
        "grid", "weave", "brackets", "truchet", "circuits", "rosettes", "runway", "rain", "loop-lines", "loop-checker", "loop-grid", "loop-dots") +
        ThemeCatalog.presets.filter { it.family == ThemeFamily.Postcards }.map { it.id }
    val motifKinds = listOf("pumpkin", "ghost", "cobweb", "evergreen", "snow", "lights", "confetti", "firework", "bubble", "star",
        "compass", "bat", "potion", "candle", "holly", "gift", "balloon", "pennant", "cat", "witch-hat", "spider", "ornament", "gingerbread", "bells")
    fun descriptors(theme: ThemeSnapshot): List<ControlDescriptor> = buildList {
        fun color(id: String, section: ThemeSection, label: Int) { add(ControlDescriptor(id, section, label, ControlKind.Color)) }
        fun number(id: String, section: ThemeSection, label: Int, min: Float, max: Float, step: Float = .01f) {
            add(ControlDescriptor(id, section, label, ControlKind.Number, min, max, step))
        }
        fun choice(id: String, section: ThemeSection, label: Int, vararg values: String) {
            add(ControlDescriptor(id, section, label, ControlKind.Choice, choices = values.toList()))
        }
        fun toggle(id: String, section: ThemeSection, label: Int) { add(ControlDescriptor(id, section, label, ControlKind.Toggle)) }
        val text = ThemeSection.Text; val bg = ThemeSection.Background; val decor = ThemeSection.Decorations; val motion = ThemeSection.Motion
        color("textColor", text, R.string.theme_control_text_color)
        choice("typography.fontId", text, R.string.theme_control_font, "sans-serif", "serif", "monospace")
        number("typography.weight", text, R.string.theme_control_weight, 100f, 900f, 1f)
        number("typography.letterSpacingEm", text, R.string.theme_control_letter_spacing, -.05f, .20f)
        number("typography.lineHeightEm", text, R.string.theme_control_line_height, 1f, 2f)
        number("typography.maxSizeSp", text, R.string.theme_control_max_size, 24f, 512f, 1f)
        choice("layout.horizontal", text, R.string.theme_control_horizontal, "Start", "Center", "End")
        choice("layout.vertical", text, R.string.theme_control_vertical, "Top", "Center", "Bottom")
        number("layout.paddingDp", text, R.string.theme_control_padding, 0f, 64f, 1f)
        number("layout.borderWidthDp", decor, R.string.theme_control_border_width, 0f, 8f, 1f)
        number("layout.outlineWidthDp", decor, R.string.theme_control_outline_width, 0f, 4f, 1f)
        number("layout.shadowRadiusDp", decor, R.string.theme_control_shadow_radius, 0f, 12f, 1f)
        choice("decoration.borderStyle", decor, R.string.theme_control_border_style, "None", "Solid", "Dashed", "Double")
        color("decoration.borderColor", decor, R.string.theme_control_border_color)
        color("decoration.outlineColor", decor, R.string.theme_control_outline_color)
        color("decoration.shadowColor", decor, R.string.theme_control_shadow_color)
        if (ing.ovenl.toast.themes.layercake.LayercakeCatalog.id(theme) != null) {
            toggle("motion.enabled", motion, R.string.theme_control_enabled)
            number("motion.speed", motion, R.string.theme_control_speed, .1f, 2f)
            return@buildList
        }
        choice("rendererId", bg, R.string.theme_control_renderer, "layered", "radial")
        choice("layers", bg, R.string.theme_control_layers, "solid", "gradient", "pattern", "motifs")
        theme.layers.forEachIndexed { index, layer ->
            val path = "layers[$index]"
            if (index > 0) choice("$path.type", if (layer is LayerSpec.Motifs) decor else bg, R.string.theme_control_layer_type, "solid", "gradient", "pattern", "motifs", "remove")
            when (layer) {
                is LayerSpec.Solid -> {
                    color("$path.color", bg, R.string.theme_control_color)
                    if (index != 0) number("$path.opacity", bg, R.string.theme_control_opacity, 0f, 1f)
                }
                is LayerSpec.Gradient -> {
                    choice("$path.stops", bg, R.string.theme_control_stops, "2", "3", "4", "5")
                    layer.stops.forEachIndexed { i, _ ->
                        color("$path.stops[$i].color", bg, R.string.theme_control_color)
                        // Stops retain their ordered slots during every event of a continuing adjustment.
                        // Inclusive bounds permit ties, but never allow a drag to target another color.
                        number("$path.stops[$i].position", bg, R.string.theme_control_stop_position,
                            layer.stops.getOrNull(i - 1)?.position ?: 0f, layer.stops.getOrNull(i + 1)?.position ?: 1f)
                    }
                    if (theme.rendererId != "radial") number("$path.angleDegrees", bg, R.string.theme_control_angle, 0f, 359f, 1f)
                    number("$path.centerX", bg, R.string.theme_control_center_x, 0f, 1f)
                    number("$path.centerY", bg, R.string.theme_control_center_y, 0f, 1f)
                    number("$path.scale", bg, R.string.theme_control_scale, .25f, 4f)
                }
                is LayerSpec.Pattern -> {
                    choice("$path.kind", bg, R.string.theme_control_pattern, *patternKinds.toTypedArray())
                    choice("$path.colors", bg, R.string.theme_control_palette, "1", "2", "3", "4", "5")
                    layer.colors.forEachIndexed { i, _ -> color("$path.colors[$i]", bg, R.string.theme_control_color) }
                    number("$path.density", bg, R.string.theme_control_density, 0f, 1f)
                    number("$path.scale", bg, R.string.theme_control_scale, .25f, 4f)
                    number("$path.angleDegrees", bg, R.string.theme_control_angle, 0f, 359f, 1f)
                    number("$path.softness", bg, R.string.theme_control_softness, 0f, 1f)
                }
                is LayerSpec.Motifs -> {
                    choice("$path.kind", decor, R.string.theme_control_motif, *motifKinds.toTypedArray())
                    color("$path.color", decor, R.string.theme_control_color)
                    number("$path.size", decor, R.string.theme_control_size, 0f, 1f)
                    number("$path.count", decor, R.string.theme_control_count, 0f, 64f, 1f)
                    number("$path.x", decor, R.string.theme_control_x, 0f, 1f)
                    number("$path.y", decor, R.string.theme_control_y, 0f, 1f)
                    number("$path.opacity", decor, R.string.theme_control_opacity, 0f, 1f)
                }
            }
        }
        if (theme.layers.any { it is LayerSpec.Pattern || it is LayerSpec.Motifs })
            number("seed", bg, R.string.theme_control_seed, 0f, 16_777_215f, 1f)
        if (theme.layers.any { it !is LayerSpec.Solid }) {
            toggle("motion.enabled", motion, R.string.theme_control_enabled)
            number("motion.speed", motion, R.string.theme_control_speed, .1f, 2f)
            if (theme.layers.any { it is LayerSpec.Pattern || it is LayerSpec.Motifs })
                number("motion.density", motion, R.string.theme_control_density, 0f, 1f)
            number("motion.intensity", motion, R.string.theme_control_intensity, 0f, 1f)
            number("motion.directionDegrees", motion, R.string.theme_control_motion_direction, 0f, 359f, 1f)
        }
    }

    private val json = Json { encodeDefaults = true }
    private fun path(id: String) = Regex("[^.\\[\\]]+").findAll(id).map { it.value }.toList()
    private fun read(root: JsonElement, path: List<String>): JsonElement = path.fold(root) { node, part ->
        if (node is JsonArray) node[part.toInt()] else node.jsonObject.getValue(part)
    }
    private fun replace(root: JsonElement, path: List<String>, value: JsonElement): JsonElement {
        if (path.isEmpty()) return value
        val part = path.first(); val tail = path.drop(1)
        return if (root is JsonArray) JsonArray(root.mapIndexed { index, item -> if (index == part.toInt()) replace(item, tail, value) else item })
        else JsonObject(root.jsonObject.mapValues { (key, item) -> if (key == part) replace(item, tail, value) else item })
    }
    fun value(theme: ThemeSnapshot, id: String): ControlValue {
        val d = descriptors(theme).first { it.id == id }
        if (id == "layers") return ControlValue.Choice("solid") // An Add action, not a stored field.
        val element = read(json.encodeToJsonElement(theme), path(id))
        if (element is JsonArray) return ControlValue.Choice(element.size.toString())
        val v = element.jsonPrimitive
        return when (d.kind) {
            ControlKind.Color -> ControlValue.Color(v.long)
            ControlKind.Number -> ControlValue.Number(v.float)
            ControlKind.Choice -> ControlValue.Choice(v.content)
            ControlKind.Toggle -> ControlValue.Toggle(v.boolean)
        }
    }
    /** Only descriptor-listed values or validated stable system-font IDs can be edited. Decoding produces owned immutable collections.
     * Existing snapshots are never globally normalized: only deliberately changed fields are touched.
     */
    fun edited(theme: ThemeSnapshot, id: String, value: ControlValue): ThemeSnapshot {
        val d = descriptors(theme).firstOrNull { it.id == id } ?: throw IllegalArgumentException("Unknown control")
        val primitive = when (value) {
            is ControlValue.Color -> { require(d.kind == ControlKind.Color && value.value in 0L..0xFFFFFFFFL); JsonPrimitive(if (id == "layers[0].color") value.value or 0xFF000000L else value.value) }
            is ControlValue.Number -> {
                require(d.kind == ControlKind.Number && value.value.isFinite())
                val step = requireNotNull(d.step)
                val minimum = requireNotNull(d.minimum)
                val maximum = requireNotNull(d.maximum)
                val number = when {
                    // Gradient neighbors can have precise off-grid positions. Clamping must
                    // reach those exact bounds, rather than quantizing inward and changing them.
                    value.value <= minimum -> minimum
                    value.value >= maximum -> maximum
                    else -> ((value.value / step).roundToInt() * step)
                        // Integer seeds are already exact; decimal rounding loses low bits at large values.
                        .let { if (step == 1f) it else (it * 100).roundToInt() / 100f }.coerceIn(minimum, maximum)
                }
                if (step == 1f) JsonPrimitive(number.toLong()) else JsonPrimitive(number)
            }
            is ControlValue.Choice -> {
                require(d.kind == ControlKind.Choice &&
                    if (id == "typography.fontId") SystemFontCatalog.isSelectableId(value.value) else value.value in d.choices)
                JsonPrimitive(value.value)
            }
            is ControlValue.Toggle -> { require(d.kind == ControlKind.Toggle); JsonPrimitive(value.value) }
        }
        if (id == "layers") {
            require(theme.layers.size < 8) { "Layer limit" }
            return theme.copy(layers = theme.layers + newLayer((value as ControlValue.Choice).value, theme))
        }
        val layerIndex = Regex("layers\\[(\\d+)]").find(id)?.groupValues?.get(1)?.toInt()
        if (layerIndex != null && id.endsWith(".type")) {
            require(layerIndex > 0)
            val kind = (value as ControlValue.Choice).value
            if (ThemeControls.value(theme, id) == value) return theme
            return theme.copy(layers = theme.layers.mapIndexedNotNull { index, layer ->
                if (index != layerIndex) layer else if (kind == "remove") null else newLayer(kind, theme)
            })
        }
        if (layerIndex != null && id.endsWith(".stops")) {
            val old = theme.layers[layerIndex] as LayerSpec.Gradient
            val count = (value as ControlValue.Choice).value.toInt()
            if (count == old.stops.size) return theme
            val stops = List(count) { index ->
                val position = index.toFloat() / (count - 1)
                // Retain endpoints and distribute existing colors deterministically, never randomize.
                GradientStop(position, old.stops[(position * (old.stops.size - 1)).roundToInt()].color)
            }
            return theme.copy(layers = theme.layers.mapIndexed { index, layer -> if (index == layerIndex) old.copy(stops = stops) else layer })
        }
        if (layerIndex != null && id.endsWith(".colors")) {
            val old = theme.layers[layerIndex] as LayerSpec.Pattern
            val colors = List((value as ControlValue.Choice).value.toInt()) { old.colors[it % old.colors.size] }
            return theme.copy(layers = theme.layers.mapIndexed { index, layer -> if (index == layerIndex) old.copy(colors = colors) else layer })
        }
        var changed = json.decodeFromJsonElement<ThemeSnapshot>(replace(json.encodeToJsonElement(theme), path(id), primitive))
        if (id == "layers[0].color") changed = changed.copy(palette = listOf((changed.layers.first() as LayerSpec.Solid).color) + changed.palette.drop(1))
        return changed
    }
    private fun newLayer(kind: String, theme: ThemeSnapshot): LayerSpec {
        val base = (theme.layers.first() as LayerSpec.Solid).color
        return when (kind) {
            "solid" -> LayerSpec.Solid(theme.textColor, .25f)
            "gradient" -> LayerSpec.Gradient(listOf(GradientStop(0f, base), GradientStop(1f, theme.textColor)), 90f, .5f, .5f, 1f)
            "pattern" -> LayerSpec.Pattern("waves", listOf(theme.textColor, base), .5f, 1f, 0f, .4f)
            "motifs" -> LayerSpec.Motifs("star", theme.textColor, .08f, 16, .5f, .5f, .8f)
            else -> throw IllegalArgumentException("Unknown layer")
        }
    }
}
