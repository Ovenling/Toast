package ing.ovenl.toast.policy

import ing.ovenl.toast.model.*
import java.math.BigDecimal
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.serialization.json.*

/** Versioned, explicit defaults and field order. Never use Kotlin hashCode as persisted identity. */
object CanonicalSign {
    fun encode(sign: SignSnapshot): String = obj(
        "schemaVersion" to num(SNAPSHOT_SCHEMA_VERSION),
        "message" to str(sign.message),
        "theme" to theme(sign.theme),
    ).toString()

    /** A lookup index only: compare full encode() payloads before history deduplication. */
    fun key(sign: SignSnapshot): String = MessageDigest.getInstance("SHA-256")
        .digest(encode(sign).toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xFF) }

    private fun theme(value: ThemeSnapshot): JsonObject {
        require(value.schemaVersion == SNAPSHOT_SCHEMA_VERSION && value.presetVersion > 0 && value.rendererVersion > 0) { "Unsupported snapshot version" }
        val base = value.layers.firstOrNull() as? LayerSpec.Solid
        require(base != null && colorValue(base.color) ushr 24 == 0xFFL && finite(base.opacity) >= 1f) {
            "Layers must start with an opaque solid base fill"
        }
        return obj(
            "schemaVersion" to num(value.schemaVersion),
            "presetId" to (value.presetId?.let(::str) ?: JsonNull),
            "presetVersion" to num(value.presetVersion),
            "rendererId" to str(value.rendererId),
            "rendererVersion" to num(value.rendererVersion),
            "textColor" to color(value.textColor),
            "palette" to colors(value.palette),
            "typography" to typography(value.typography),
            "layout" to layout(value.layout),
            "decoration" to decoration(value.decoration),
            "layers" to JsonArray(value.layers.map(::layer)),
            "seed" to num(value.seed),
            "motion" to motion(value.motion),
        )
    }

    private fun typography(value: Typography) = obj(
        "fontId" to str(value.fontId),
        "weight" to num(value.weight.coerceIn(1, 1000)),
        "letterSpacingEm" to decimal(value.letterSpacingEm),
        "lineHeightEm" to decimal(finite(value.lineHeightEm).coerceAtLeast(.01f)),
        "maxSizeSp" to decimal(finite(value.maxSizeSp).coerceAtLeast(0f)),
        "direction" to token(value.direction),
    )

    private fun layout(value: LayoutPreferences) = obj(
        "horizontal" to token(value.horizontal),
        "vertical" to token(value.vertical),
        "paddingDp" to num(value.paddingDp.coerceIn(0, 64)),
        "borderWidthDp" to num(value.borderWidthDp.coerceAtLeast(0)),
        "outlineWidthDp" to num(value.outlineWidthDp.coerceAtLeast(0)),
        "shadowRadiusDp" to num(value.shadowRadiusDp.coerceAtLeast(0)),
    )

    private fun decoration(value: DecorationSpec) = obj(
        "borderStyle" to token(value.borderStyle),
        "borderColor" to color(value.borderColor),
        "outlineColor" to color(value.outlineColor),
        "shadowColor" to color(value.shadowColor),
    )

    private fun layer(value: LayerSpec): JsonObject = when (value) {
        is LayerSpec.Solid -> obj("type" to str("solid"), "color" to color(value.color), "opacity" to fraction(value.opacity))
        is LayerSpec.Gradient -> obj(
            "type" to str("gradient"),
            "stops" to JsonArray(value.stops.map { obj("position" to fraction(it.position), "color" to color(it.color)) }),
            "angleDegrees" to angle(value.angleDegrees), "centerX" to fraction(value.centerX), "centerY" to fraction(value.centerY),
            "scale" to positive(value.scale),
        )
        is LayerSpec.Pattern -> obj(
            "type" to str("pattern"), "kind" to str(value.kind), "colors" to colors(value.colors),
            "density" to fraction(value.density), "scale" to positive(value.scale),
            "angleDegrees" to angle(value.angleDegrees), "softness" to fraction(value.softness),
        )
        is LayerSpec.Motifs -> obj(
            "type" to str("motifs"), "kind" to str(value.kind), "color" to color(value.color),
            "size" to fraction(value.size), "count" to num(value.count.coerceAtLeast(0)),
            "x" to fraction(value.x), "y" to fraction(value.y), "opacity" to fraction(value.opacity),
        )
    }

    private fun motion(value: MotionSpec) = obj(
        "enabled" to JsonPrimitive(value.enabled), "speed" to decimal(MotionNormalization.normalizeSpeed(value.speed)), "density" to fraction(value.density),
        "intensity" to fraction(value.intensity), "directionDegrees" to angle(value.directionDegrees),
    )

    private fun obj(vararg fields: Pair<String, JsonElement>) = JsonObject(linkedMapOf(*fields))
    private fun str(value: String) = JsonPrimitive(value)
    private fun num(value: Number) = JsonPrimitive(value)
    private fun token(value: Enum<*>) = str(value.name.lowercase(Locale.ROOT))
    private fun colorValue(value: Long) = value.coerceIn(0L, 0xFFFFFFFFL)
    private fun color(value: Long) = num(colorValue(value))
    private fun colors(values: List<Long>) = JsonArray(values.map(::color))
    private fun finite(value: Float): Float {
        require(value.isFinite()) { "Rendering values must be finite" }
        return value
    }
    private fun decimal(value: Float) = num(BigDecimal.valueOf((finite(value).toDouble() * 100).roundToLong(), 2))
    private fun fraction(value: Float) = decimal(finite(value).coerceIn(0f, 1f))
    private fun positive(value: Float) = decimal(finite(value).coerceAtLeast(.01f))
    private fun angle(value: Float): JsonPrimitive {
        val normalized = ((finite(value).toDouble() % 360) + 360) % 360
        return num(normalized.roundToInt() % 360)
    }
}
