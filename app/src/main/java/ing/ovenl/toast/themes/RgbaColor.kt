package ing.ovenl.toast.themes

import kotlin.math.abs
import kotlin.math.roundToInt

/** User-facing RGBA notation only. Persisted and rendered colors remain Android ARGB. */
internal object RgbaColor {
    fun parse(text: String): Long? {
        val digits = text.removePrefix("#")
        if (digits.length !in listOf(4, 6, 8) ||
            digits.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
        val rgba = when (digits.length) {
            4 -> digits.flatMap { listOf(it, it) }.joinToString("").toLong(16)
            6 -> return 0xFF000000L or digits.toLong(16)
            else -> digits.toLong(16)
        }
        return ((rgba and 0xFFL) shl 24) or (rgba shr 8)
    }

    fun format(argb: Long): String {
        val rgba = ((argb and 0xFFFFFFL) shl 8) or ((argb ushr 24) and 0xFFL)
        return "#" + rgba.toString(16).uppercase().padStart(8, '0')
    }
}

/**
 * A picker-local edit transaction. Invalid text never changes the last valid color.
 * Keep HSV independently from quantized RGB so gray/black and repeated gestures retain
 * the user's chosen hue and saturation. Hue is in degrees; saturation/value are 0..1.
 */
internal data class ColorPickerDraft(
    val argb: Long,
    val hex: String,
    val hue: Float,
    val saturation: Float,
    val value: Float,
) {
    val isValid: Boolean get() = RgbaColor.parse(hex) != null

    fun editHex(text: String): ColorPickerDraft =
        RgbaColor.parse(text)?.let { withColor(it).copy(hex = text) } ?: copy(hex = text)

    fun withHue(hue: Float): ColorPickerDraft =
        if (hue.isFinite()) withHsv(hue.coerceIn(0f, 360f), saturation, value) else this

    fun withSaturation(saturation: Float): ColorPickerDraft =
        if (saturation.isFinite()) withHsv(hue, saturation.coerceIn(0f, 1f), value) else this

    fun withValue(value: Float): ColorPickerDraft =
        if (value.isFinite()) withHsv(hue, saturation, value.coerceIn(0f, 1f)) else this

    fun withSaturationValue(saturation: Float, value: Float): ColorPickerDraft =
        if (saturation.isFinite() && value.isFinite())
            withHsv(hue, saturation.coerceIn(0f, 1f), value.coerceIn(0f, 1f)) else this

    fun withAlpha(alpha: Float): ColorPickerDraft {
        if (!alpha.isFinite()) return this
        val color = (argb and 0xFFFFFFL) or (alpha.coerceIn(0f, 1f).times(255).roundToInt().toLong() shl 24)
        return copy(argb = color, hex = RgbaColor.format(color))
    }

    fun withColor(argb: Long): ColorPickerDraft {
        val color = argb and 0xFFFFFFFFL
        // Alpha-only edits must not quantize the HSV selection or move its handles.
        if ((color and 0xFFFFFFL) == (this.argb and 0xFFFFFFL))
            return copy(argb = color, hex = RgbaColor.format(color))
        return fromColor(color, hue, saturation)
    }

    private fun withHsv(hue: Float, saturation: Float, value: Float): ColorPickerDraft {
        val sector = (hue % 360f) / 60f
        val chroma = value * saturation
        val cross = chroma * (1f - abs(sector % 2f - 1f))
        val minimum = value - chroma
        val (red, green, blue) = when (sector.toInt()) {
            0 -> Triple(chroma, cross, 0f)
            1 -> Triple(cross, chroma, 0f)
            2 -> Triple(0f, chroma, cross)
            3 -> Triple(0f, cross, chroma)
            4 -> Triple(cross, 0f, chroma)
            else -> Triple(chroma, 0f, cross)
        }
        fun channel(component: Float) = ((component + minimum) * 255f).roundToInt().coerceIn(0, 255).toLong()
        val color = (argb and 0xFF000000L) or (channel(red) shl 16) or (channel(green) shl 8) or channel(blue)
        return ColorPickerDraft(color, RgbaColor.format(color), hue, saturation, value)
    }

    companion object {
        fun fromColor(argb: Long): ColorPickerDraft = fromColor(argb and 0xFFFFFFFFL, 0f, 0f)

        private fun fromColor(argb: Long, previousHue: Float, previousSaturation: Float): ColorPickerDraft {
            val red = ((argb shr 16) and 0xFFL).toFloat() / 255f
            val green = ((argb shr 8) and 0xFFL).toFloat() / 255f
            val blue = (argb and 0xFFL).toFloat() / 255f
            val maximum = maxOf(red, green, blue)
            val minimum = minOf(red, green, blue)
            val chroma = maximum - minimum
            val hue = if (chroma == 0f) previousHue else {
                val sector = when (maximum) {
                    red -> (green - blue) / chroma
                    green -> (blue - red) / chroma + 2f
                    else -> (red - green) / chroma + 4f
                }
                (sector * 60f).let { if (it < 0f) it + 360f else it }
            }
            val saturation = if (maximum == 0f) previousSaturation else chroma / maximum
            return ColorPickerDraft(argb, RgbaColor.format(argb), hue, saturation, maximum)
        }
    }
}
