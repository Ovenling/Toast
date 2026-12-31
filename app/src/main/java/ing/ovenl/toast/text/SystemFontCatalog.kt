package ing.ovenl.toast.text

import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import android.graphics.fonts.FontVariationAxis
import android.graphics.fonts.SystemFonts
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Locale
import androidx.compose.runtime.mutableIntStateOf

/** Selection identity is content + collection member + applied variation/style, never a guessed alias. */
data class SystemFontOption(val id: String, val label: String)

internal data class SystemFontEntry(val option: SystemFontOption, val font: Font, val metadata: OpenTypeFontMetadata) {
    fun typeface(weight: Int): Typeface {
        val axis=metadata.axes.firstOrNull {it.tag=="wght"}?.takeIf {
            // Some system fonts (e.g. Khmer) use a different coordinate scale: CSS400
            // maps to wght90. Never reinterpret such an instance as CSS400 coordinates.
            val current=font.axes.orEmpty().firstOrNull {axis->axis.tag=="wght"}?.styleValue ?: it.defaultValue
            it.defaultValue in 100f..900f && kotlin.math.abs(current-font.style.weight)<.01f
        }
        val source=if(axis==null) font else {
            val coordinates=font.axes.orEmpty().filter {it.tag!="wght"}+
                FontVariationAxis("wght",weight.toFloat().coerceIn(axis.minimum,axis.maximum))
            // Builder(Font) starts at API 31. The direct source buffer is public on API 29+.
            Font.Builder(font.buffer.duplicate()).setTtcIndex(font.ttcIndex)
                .setFontVariationSettings(coordinates.toTypedArray())
                .setWeight(weight).setSlant(font.style.slant).build()
        }
        val exact=Typeface.CustomFallbackBuilder(FontFamily.Builder(source).build())
            .setSystemFallback("sans-serif").setStyle(FontStyle(weight,font.style.slant)).build()
        // CustomFallbackBuilder already sets the requested weight/slant. Wrapping this
        // transient face in Typeface.create adds a native-pointer-keyed weight cache;
        // native lifetime tests show that pointer reuse can substitute another TTC face.
        // Return the exact styled family directly. No distinct-ink promise for every weight.
        return exact
    }
}

/** Builds an immutable inventory from public Fonts; does no XML or hidden-family reflection. */
internal class SystemFontInventory(fonts: Collection<Font>) {
    val entries: Map<String,SystemFontEntry>
    val skipped: Int
    init {
        val hashes=mutableMapOf<String,String>()
        val collected=linkedMapOf<String,SystemFontEntry>()
        var failures=0
        for(font in fonts) try {
            val buffer=font.buffer
            val sourceKey=font.file?.absolutePath?.let {"$it/${buffer.capacity()}"}
            val digest=sourceKey?.let {hashes[it]} ?: hash(buffer).also {if(sourceKey!=null) hashes[sourceKey]=it}
            val axes=font.axes.orEmpty().sortedBy {it.tag}.joinToString(",") {"${it.tag}=${it.styleValue}"}
            val identity="$digest/${font.ttcIndex}/${font.style.weight}/${font.style.slant}/$axes"
            val id="system:"+hash(ByteBuffer.wrap(identity.toByteArray(Charsets.UTF_8)))
            val metadata=OpenTypeFontMetadata.read(buffer,font.ttcIndex)
            val family=metadata.familyName ?: metadata.fullName ?: font.file?.nameWithoutExtension ?: "System font"
            val style=metadata.subfamilyName?.takeIf {it.isNotBlank() && !it.equals("Regular",true)}
            val label=buildString {
                append(family)
                style?.let {append(" · ");append(it)}
                append(" · ");append(font.style.weight)
                if(font.style.slant==FontStyle.FONT_SLANT_ITALIC && style?.contains("italic",true)!=true) append(" Italic")
                if(axes.isNotEmpty()) {append(" · ");append(axes)}
                if(font.ttcIndex>0) {append(" · face ");append(font.ttcIndex+1)}
            }
            collected.putIfAbsent(id,SystemFontEntry(SystemFontOption(id,label),font,metadata))
        } catch (_: RuntimeException) { failures++ }
        val repeated=collected.values.groupingBy {it.option.label}.eachCount()
        entries=collected.values.map { entry ->
            if(repeated.getValue(entry.option.label)>1) entry.copy(option=entry.option.copy(label="${entry.option.label} · ${entry.option.id.takeLast(8)}")) else entry
        }.sortedWith(compareBy<SystemFontEntry> {it.option.label.lowercase(Locale.ROOT)}.thenBy {it.option.id})
            .associateBy {it.option.id}
        skipped=failures
    }
    companion object {
        private fun hash(buffer: ByteBuffer): String {
            val copy=buffer.asReadOnlyBuffer().apply {clear()}
            return MessageDigest.getInstance("SHA-256").apply {update(copy)}.digest().joinToString("") {"%02x".format(Locale.ROOT,it.toInt() and 255)}
        }
    }
}

/** Cached once per process, enumerated on the picker's IO dispatcher (or a background proof).
 * Public API lists faces, not every Android alias; fonts and weights differ by OS/device.
 */
object SystemFontCatalog {
    private val generics=listOf(SystemFontOption("sans-serif","Sans-serif"),SystemFontOption("serif","Serif"),SystemFontOption("monospace","Monospace"))
    private val deviceId=Regex("system:[0-9a-f]{64}")
    @Volatile private var inventory: SystemFontInventory?=null
    @Volatile private var failure: RuntimeException?=null
    private val revisionState=mutableIntStateOf(0)
    val revision:Int get()=revisionState.intValue
    internal val isLoaded:Boolean get()=loaded
    @Volatile private var loaded=false
    fun isSelectableId(id: String): Boolean = generics.any {it.id==id} || deviceId.matches(id)
    @Synchronized private fun load(retryFailure:Boolean=false): SystemFontInventory? {
        if(!loaded || (retryFailure && failure!=null)) {
            try {
                inventory=SystemFontInventory(SystemFonts.getAvailableFonts())
                failure=null
            } catch (error: RuntimeException) {failure=error}
            loaded=true
            revisionState.intValue++
        }
        return inventory
    }
    fun options(): List<SystemFontOption> {
        val current=load(retryFailure=true)
        failure?.let {throw IllegalStateException("The system font inventory could not be read.",it)}
        return generics+current?.entries.orEmpty().values.map {it.option}
    }
    /** Cache-only: safe while composing the ordinary editor; never starts disk work. */
    fun label(id: String): String = generics.firstOrNull {it.id==id}?.label
        ?: inventory?.entries?.get(id)?.option?.label
        ?: if(deviceId.matches(id)) {
            if(loaded) "Unavailable font · Sans-serif fallback" else "Saved system font"
        } else "Unavailable font"
    fun inventoryNotice(): String? = failure?.let {"This system’s font list could not be read. The three generic fonts are still available."} ?: inventory?.takeIf {it.skipped>0}?.let {
        "${it.skipped} system font entries could not be read. All readable faces are listed."
    }
    internal fun ensureAttempted() { load() }
    internal fun find(id: String): SystemFontEntry? =
        if(loaded) inventory?.entries?.get(id) else load()?.entries?.get(id)
    internal fun resolvedIdentity(id:String):String {
        return if(!id.startsWith("system:") || inventory?.entries?.containsKey(id)==true) id
            else "sans-serif/missing-$id"
    }
}
