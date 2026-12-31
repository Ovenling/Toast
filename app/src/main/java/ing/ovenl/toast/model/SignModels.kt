package ing.ovenl.toast.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.util.Collections

internal const val SNAPSHOT_SCHEMA_VERSION = 2

@Serializable
data class SignSnapshot(val message: String, val theme: ThemeSnapshot)

@Serializable
data class Draft(val id: String, val message: String, val theme: ThemeSnapshot, val saveToHistory: Boolean, val updatedAt: Long)

/** Collection-bearing values own unmodifiable copies on construction, copy and decoding.
 * Explicit immutable classes preserve value semantics without shallow data-class collection copies.
 */
@Serializable(with = ThemeSnapshot.Serializer::class)
class ThemeSnapshot(
    schemaVersion: Int = SNAPSHOT_SCHEMA_VERSION,
    presetId: String? = "classic-white-on-black",
    presetVersion: Int = 2,
    rendererId: String = "layered",
    rendererVersion: Int = 1,
    textColor: Long = 0xFFFFFFFFL,
    palette: List<Long> = listOf(0xFF000000L),
    typography: Typography = Typography(),
    layout: LayoutPreferences = LayoutPreferences(),
    decoration: DecorationSpec = DecorationSpec(),
    layers: List<LayerSpec> = listOf(LayerSpec.Solid(0xFF000000L, 1f)),
    seed: Long = 0L,
    motion: MotionSpec = MotionSpec(),
) {
    private val value = ThemeSnapshotWire(
        schemaVersion,
        presetId,
        presetVersion,
        rendererId,
        rendererVersion,
        textColor,
        ownedList(palette),
        typography,
        layout,
        decoration,
        ownedList(layers),
        seed,
        motion,
    )

    val schemaVersion: Int get() = value.schemaVersion
    val presetId: String? get() = value.presetId
    val presetVersion: Int get() = value.presetVersion
    val rendererId: String get() = value.rendererId
    val rendererVersion: Int get() = value.rendererVersion
    val textColor: Long get() = value.textColor
    val palette: List<Long> get() = value.palette
    val typography: Typography get() = value.typography
    val layout: LayoutPreferences get() = value.layout
    val decoration: DecorationSpec get() = value.decoration
    val layers: List<LayerSpec> get() = value.layers
    val seed: Long get() = value.seed
    val motion: MotionSpec get() = value.motion

    fun copy(
        schemaVersion: Int = this.schemaVersion,
        presetId: String? = this.presetId,
        presetVersion: Int = this.presetVersion,
        rendererId: String = this.rendererId,
        rendererVersion: Int = this.rendererVersion,
        textColor: Long = this.textColor,
        palette: List<Long> = this.palette,
        typography: Typography = this.typography,
        layout: LayoutPreferences = this.layout,
        decoration: DecorationSpec = this.decoration,
        layers: List<LayerSpec> = this.layers,
        seed: Long = this.seed,
        motion: MotionSpec = this.motion,
    ): ThemeSnapshot = ThemeSnapshot(
        schemaVersion,
        presetId,
        presetVersion,
        rendererId,
        rendererVersion,
        textColor,
        palette,
        typography,
        layout,
        decoration,
        layers,
        seed,
        motion,
    )

    operator fun component1(): Int = schemaVersion
    operator fun component2(): String? = presetId
    operator fun component3(): Int = presetVersion
    operator fun component4(): String = rendererId
    operator fun component5(): Int = rendererVersion
    operator fun component6(): Long = textColor
    operator fun component7(): List<Long> = palette
    operator fun component8(): Typography = typography
    operator fun component9(): LayoutPreferences = layout
    operator fun component10(): DecorationSpec = decoration
    operator fun component11(): List<LayerSpec> = layers
    operator fun component12(): Long = seed
    operator fun component13(): MotionSpec = motion

    override fun equals(other: Any?): Boolean = other is ThemeSnapshot && value == other.value
    override fun hashCode(): Int = value.hashCode()
    override fun toString(): String = value.toString().replaceFirst("ThemeSnapshotWire(", "ThemeSnapshot(")

    object Serializer : KSerializer<ThemeSnapshot> {
        override val descriptor: SerialDescriptor = ThemeSnapshotWire.serializer().descriptor
        override fun serialize(encoder: Encoder, value: ThemeSnapshot) {
            encoder.encodeSerializableValue(ThemeSnapshotWire.serializer(), value.value)
        }
        override fun deserialize(decoder: Decoder): ThemeSnapshot {
            val value = decoder.decodeSerializableValue(ThemeSnapshotWire.serializer())
            return ThemeSnapshot(
                value.schemaVersion,
                value.presetId,
                value.presetVersion,
                value.rendererId,
                value.rendererVersion,
                value.textColor,
                value.palette,
                value.typography,
                value.layout,
                value.decoration,
                value.layers,
                value.seed,
                value.motion,
            )
        }
    }
}

@Serializable
data class Typography(
    val fontId: String = "sans-serif",
    val weight: Int = 700,
    val letterSpacingEm: Float = 0f,
    val lineHeightEm: Float = 1.2f,
    val maxSizeSp: Float = 512f,
    val direction: TextDirection = TextDirection.Auto,
)

@Serializable enum class TextDirection { Auto, Ltr, Rtl }
@Serializable enum class HorizontalAlignment { Start, Center, End }
@Serializable enum class VerticalAlignment { Top, Center, Bottom }
@Serializable enum class BorderStyle { None, Solid, Dashed, Double }

@Serializable
data class LayoutPreferences(
    val horizontal: HorizontalAlignment = HorizontalAlignment.Center,
    val vertical: VerticalAlignment = VerticalAlignment.Center,
    val paddingDp: Int = 16,
    val borderWidthDp: Int = 0,
    val outlineWidthDp: Int = 0,
    val shadowRadiusDp: Int = 0,
)

@Serializable
data class DecorationSpec(
    val borderStyle: BorderStyle = BorderStyle.None,
    val borderColor: Long = 0xFFFFFFFFL,
    val outlineColor: Long = 0xFF000000L,
    val shadowColor: Long = 0xFF000000L,
)

@Serializable
sealed interface LayerSpec {
    @Serializable @SerialName("solid")
    data class Solid(val color: Long, val opacity: Float) : LayerSpec
    @Serializable(with = Gradient.Serializer::class)
    @SerialName("gradient")
    class Gradient(
        stops: List<GradientStop>,
        angleDegrees: Float,
        centerX: Float,
        centerY: Float,
        scale: Float,
    ) : LayerSpec {
        private val value = GradientWire(
            ownedList(stops),
            angleDegrees,
            centerX,
            centerY,
            scale,
        )

        val stops: List<GradientStop> get() = value.stops
        val angleDegrees: Float get() = value.angleDegrees
        val centerX: Float get() = value.centerX
        val centerY: Float get() = value.centerY
        val scale: Float get() = value.scale

        fun copy(
            stops: List<GradientStop> = this.stops,
            angleDegrees: Float = this.angleDegrees,
            centerX: Float = this.centerX,
            centerY: Float = this.centerY,
            scale: Float = this.scale,
        ): Gradient = Gradient(
            stops,
            angleDegrees,
            centerX,
            centerY,
            scale,
        )

        operator fun component1(): List<GradientStop> = stops
        operator fun component2(): Float = angleDegrees
        operator fun component3(): Float = centerX
        operator fun component4(): Float = centerY
        operator fun component5(): Float = scale

        override fun equals(other: Any?): Boolean = other is Gradient && value == other.value
        override fun hashCode(): Int = value.hashCode()
        override fun toString(): String = value.toString().replaceFirst("GradientWire(", "Gradient(")

        object Serializer : KSerializer<Gradient> {
            override val descriptor: SerialDescriptor = GradientWire.serializer().descriptor
            override fun serialize(encoder: Encoder, value: Gradient) {
                encoder.encodeSerializableValue(GradientWire.serializer(), value.value)
            }
            override fun deserialize(decoder: Decoder): Gradient {
                val value = decoder.decodeSerializableValue(GradientWire.serializer())
                return Gradient(
                    value.stops,
                    value.angleDegrees,
                    value.centerX,
                    value.centerY,
                    value.scale,
                )
            }
        }
    }

    @Serializable(with = Pattern.Serializer::class)
    @SerialName("pattern")
    class Pattern(
        kind: String,
        colors: List<Long>,
        density: Float,
        scale: Float,
        angleDegrees: Float,
        softness: Float,
    ) : LayerSpec {
        private val value = PatternWire(
            kind,
            ownedList(colors),
            density,
            scale,
            angleDegrees,
            softness,
        )

        val kind: String get() = value.kind
        val colors: List<Long> get() = value.colors
        val density: Float get() = value.density
        val scale: Float get() = value.scale
        val angleDegrees: Float get() = value.angleDegrees
        val softness: Float get() = value.softness

        fun copy(
            kind: String = this.kind,
            colors: List<Long> = this.colors,
            density: Float = this.density,
            scale: Float = this.scale,
            angleDegrees: Float = this.angleDegrees,
            softness: Float = this.softness,
        ): Pattern = Pattern(
            kind,
            colors,
            density,
            scale,
            angleDegrees,
            softness,
        )

        operator fun component1(): String = kind
        operator fun component2(): List<Long> = colors
        operator fun component3(): Float = density
        operator fun component4(): Float = scale
        operator fun component5(): Float = angleDegrees
        operator fun component6(): Float = softness

        override fun equals(other: Any?): Boolean = other is Pattern && value == other.value
        override fun hashCode(): Int = value.hashCode()
        override fun toString(): String = value.toString().replaceFirst("PatternWire(", "Pattern(")

        object Serializer : KSerializer<Pattern> {
            override val descriptor: SerialDescriptor = PatternWire.serializer().descriptor
            override fun serialize(encoder: Encoder, value: Pattern) {
                encoder.encodeSerializableValue(PatternWire.serializer(), value.value)
            }
            override fun deserialize(decoder: Decoder): Pattern {
                val value = decoder.decodeSerializableValue(PatternWire.serializer())
                return Pattern(
                    value.kind,
                    value.colors,
                    value.density,
                    value.scale,
                    value.angleDegrees,
                    value.softness,
                )
            }
        }
    }
    @Serializable @SerialName("motifs")
    data class Motifs(val kind: String, val color: Long, val size: Float, val count: Int, val x: Float, val y: Float, val opacity: Float) : LayerSpec
}

@Serializable data class GradientStop(val position: Float, val color: Long)
@Serializable data class MotionSpec(val enabled: Boolean = false, val speed: Float = 0.5f, val density: Float = 0.5f, val intensity: Float = 0.5f, val directionDegrees: Float = 0f)
@Serializable
data class HistoryEntry(val id: String, val key: String, val sign: SignSnapshot, val createdAt: Long, val lastShownAt: Long, val useCount: Int, val deletedAt: Long?)

/** Each layer containing collections freezes them too, so a theme's layer graph is immutable. */
private fun <T> ownedList(elements: List<T>): List<T> = Collections.unmodifiableList(ArrayList(elements))

@Serializable
private data class ThemeSnapshotWire(
    val schemaVersion: Int = SNAPSHOT_SCHEMA_VERSION,
    val presetId: String? = "classic-white-on-black",
    val presetVersion: Int = 2,
    val rendererId: String = "layered",
    val rendererVersion: Int = 1,
    val textColor: Long = 0xFFFFFFFFL,
    val palette: List<Long> = listOf(0xFF000000L),
    val typography: Typography = Typography(),
    val layout: LayoutPreferences = LayoutPreferences(),
    val decoration: DecorationSpec = DecorationSpec(),
    val layers: List<LayerSpec> = listOf(LayerSpec.Solid(0xFF000000L, 1f)),
    val seed: Long = 0L,
    val motion: MotionSpec = MotionSpec(),
)

@Serializable
@SerialName("gradient")
private data class GradientWire(
    val stops: List<GradientStop>,
    val angleDegrees: Float,
    val centerX: Float,
    val centerY: Float,
    val scale: Float,
)

@Serializable
@SerialName("pattern")
private data class PatternWire(
    val kind: String,
    val colors: List<Long>,
    val density: Float,
    val scale: Float,
    val angleDegrees: Float,
    val softness: Float,
)
