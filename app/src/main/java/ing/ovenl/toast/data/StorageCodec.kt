package ing.ovenl.toast.data

import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteFullException
import androidx.datastore.core.CorruptionException
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.CanonicalSign
import ing.ovenl.toast.text.SystemFontCatalog
import ing.ovenl.toast.text.isWellFormedUnicode
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

/** Strict versioned wire format using the model's deeply immutable serializers. Never logs user content. */
internal object StorageCodec {
    val json = Json { encodeDefaults = true }
    fun encode(sign: SignSnapshot): String { validate(sign); return json.encodeToString(sign) }
    fun decodeSign(value: String): SignSnapshot = decode {
        val root = parse(value).jsonObject
        checkVersion(root.getValue("theme").jsonObject)
        json.decodeFromJsonElement<SignSnapshot>(root).also(::validate)
    }
    fun encode(theme: ThemeSnapshot): String { validate(theme); return json.encodeToString(theme) }
    fun decodeTheme(value: String): ThemeSnapshot = decode {
        val root = parse(value).jsonObject
        checkVersion(root)
        json.decodeFromJsonElement<ThemeSnapshot>(root).also(::validate)
    }
    /** Check every decoded string, including metadata/keys, before any lossy UTF-8 encoding. */
    fun validateText(vararg values: String) {
        if (values.any { !isWellFormedUnicode(it) }) throw StorageException(StorageError.CorruptData)
    }
    fun validateStrings(root: JsonElement) {
        val pending = ArrayDeque<JsonElement>()
        pending.addLast(root)
        while (pending.isNotEmpty()) {
            when (val value = pending.removeLast()) {
                is JsonObject -> value.forEach { (key, child) -> validateText(key); pending.addLast(child) }
                is JsonArray -> value.forEach(pending::addLast)
                is JsonPrimitive -> if (value.isString) validateText(value.content)
            }
        }
    }
    fun parse(value: String): JsonElement {
        StrictJson.validate(value)
        return json.parseToJsonElement(value).also(::validateStrings)
    }
    fun checkVersion(root: JsonObject) {
        val version = root["schemaVersion"]?.jsonPrimitive?.intOrNull
            ?: throw StorageException(StorageError.CorruptData)
        if (version != SNAPSHOT_SCHEMA_VERSION) throw StorageException(StorageError.UnsupportedSchema)
    }
    fun validate(sign: SignSnapshot) {
        validateText(sign.message)
        validate(sign.theme)
    }
    fun validate(theme: ThemeSnapshot) {
        validateStrings(json.encodeToJsonElement(theme))
        // Renderer capability is not a wire-schema migration. Preserve valid unknown renderer
        // versions verbatim so the UI can offer explicit recovery without rewriting the original.
        if (theme.schemaVersion != SNAPSHOT_SCHEMA_VERSION) throw StorageException(StorageError.UnsupportedSchema)
        require(theme.rendererVersion > 0)
        require(theme.presetVersion >= 2 && theme.rendererId.isNotBlank())
        fun color(value: Long) = require(value in 0L..0xFFFFFFFFL)
        fun finite(value: Float) = require(value.isFinite())
        fun fraction(value: Float) = require(value.isFinite() && value in 0f..1f)
        color(theme.textColor); theme.palette.forEach(::color)
        with(theme.typography) {
            require(SystemFontCatalog.isSelectableId(fontId) && weight in 1..1000)
            finite(letterSpacingEm); require(lineHeightEm.isFinite() && lineHeightEm > 0)
            require(maxSizeSp.isFinite() && maxSizeSp > 0)
        }
        with(theme.layout) { require(paddingDp in 0..64 && borderWidthDp >= 0 && outlineWidthDp >= 0 && shadowRadiusDp >= 0) }
        with(theme.decoration) { color(borderColor); color(outlineColor); color(shadowColor) }
        theme.layers.forEach {
            when (it) {
                is LayerSpec.Solid -> { color(it.color); fraction(it.opacity) }
                is LayerSpec.Gradient -> {
                    require(it.stops.size >= 2)
                    it.stops.forEach { stop -> fraction(stop.position); color(stop.color) }
                    require(it.stops.zipWithNext().all { (a, b) -> a.position <= b.position })
                    finite(it.angleDegrees); fraction(it.centerX); fraction(it.centerY)
                    require(it.scale.isFinite() && it.scale > 0)
                }
                is LayerSpec.Pattern -> {
                    require(it.kind.isNotBlank() && it.colors.isNotEmpty()); it.colors.forEach(::color)
                    fraction(it.density); fraction(it.softness); finite(it.angleDegrees)
                    require(it.scale.isFinite() && it.scale > 0)
                }
                is LayerSpec.Motifs -> {
                    require(it.kind.isNotBlank() && it.count >= 0); color(it.color)
                    fraction(it.size); fraction(it.x); fraction(it.y); fraction(it.opacity)
                }
            }
        }
        with(theme.motion) {
            require(speed.isFinite() && speed in .1f..2f)
            fraction(density); fraction(intensity); finite(directionDegrees)
        }
        // Also checks the required opaque base fill, finite values and canonical structure.
        CanonicalSign.encode(SignSnapshot("", theme))
    }
    inline fun <T> decode(block: () -> T): T = try { block() } catch (error: Exception) {
        if (error is CancellationException) throw error
        throw if (error is StorageException) error else StorageException(StorageError.CorruptData)
    }
}

internal fun storageFailure(error: Exception, writing: Boolean): StorageException {
    if (error is CancellationException) throw error
    val causes = generateSequence<Throwable>(error) { it.cause }.take(16).toList()
    causes.filterIsInstance<StorageException>().firstOrNull()?.let { return it }
    val category = when {
        causes.any { it is SQLiteFullException || (it is java.io.IOException && it.message?.contains("ENOSPC") == true) } -> StorageError.Full
        causes.any { it is SQLiteDatabaseCorruptException || it is CorruptionException || it is SerializationException } -> StorageError.CorruptData
        else -> if (writing) StorageError.WriteFailure else StorageError.ReadFailure
    }
    return StorageException(category)
}

internal suspend inline fun <T> storageOperation(writing: Boolean = false, crossinline block: suspend () -> T): T =
    try { block() } catch (error: Exception) { throw storageFailure(error, writing) }
