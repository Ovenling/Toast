package ing.ovenl.toast.text

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.icu.lang.UCharacter
import android.icu.lang.UProperty
import android.os.Build
import androidx.compose.ui.text.font.FontFamily
import ing.ovenl.toast.model.Typography

sealed interface FontResolution {
    data class Ready(val fontFamily: FontFamily, val key: String) : FontResolution
    data class Unavailable(val reason: String, val suggestedFontId: String?, val coverageFailure: Boolean = false) : FontResolution
}

/** One system Typeface is shared by native editing, Compose layout and glyph proof. */
class FontResolver(@Suppress("UNUSED_PARAMETER") context: Context) {
    // Continuous editing must not retain every device face and requested weight indefinitely.
    private val faces=object:LinkedHashMap<String,Typeface>(16,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Typeface>?)=size>16
    }
    private val boundaries=AndroidTextBoundaries()

    fun resolve(typography: Typography, text: String): FontResolution =
        resolve(typography,text,android.os.LocaleList.getDefault().toLanguageTags())

    /** Acquires the selected system face only. This is NOT a text/glyph-coverage proof. */
    @Synchronized fun resolveForLayout(typography:Typography):FontResolution {
        if (!SystemFontCatalog.isSelectableId(typography.fontId)) return FontResolution.Unavailable("Choose an available system font.","sans-serif")
        if (typography.weight !in 100..900) return FontResolution.Unavailable("Choose an integer font weight from 100 to 900.",null)
        val id=typography.fontId
        val entry=if(id.startsWith("system:")) SystemFontCatalog.find(id) else null
        // Capture source and identity together. A concurrent inventory retry must never
        // label an old fallback with the recovered exact face's key.
        val source=if(id.startsWith("system:") && entry==null) "sans-serif/missing-$id" else id
        val key="system-v1/$source/${typography.weight}/fallback-${Build.FINGERPRINT}"
        val typeface=try {
            faces[key] ?: run {
                val resolved=if(entry!=null) {
                    try {entry.typeface(typography.weight)} catch (_: Exception) {
                        return FontResolution.Unavailable("This system font could not be loaded. Choose another font.","sans-serif")
                    }
                } else generic(if(id.startsWith("system:")) "sans-serif" else id,typography.weight)
                faces[key]=resolved
                resolved
            }
        } catch (_: RuntimeException) {
            return FontResolution.Unavailable("The system font could not be loaded.","sans-serif")
        }
        return FontResolution.Ready(FontFamily(typeface),key)
    }

    private fun generic(id:String,weight:Int):Typeface = Typeface.create(Typeface.create(id,Typeface.NORMAL),weight,false)
    companion object {
        internal fun currentFontKey(typography:Typography):String =
            "system-v1/${SystemFontCatalog.resolvedIdentity(typography.fontId)}/${typography.weight}/fallback-${Build.FINGERPRINT}"
        internal fun isCurrentKey(key:String,typography:Typography):Boolean =
            key==currentFontKey(typography)
    }

    @Synchronized fun resolve(typography: Typography, text: String, localeTags: String): FontResolution {
        val face=resolveForLayout(typography)
        if(face is FontResolution.Unavailable) return face
        if (!isWellFormedUnicode(text)) return FontResolution.Unavailable("The message contains malformed Unicode.",null,true)
        // Check the entire text before ICU segmentation: default-ignorable tags must not
        // disappear into scalar checks or an older segmenter's cluster boundaries.
        if(EmojiCoverage.classify(text,hasEmojiScalar=false)==SequenceCoverageKind.Tag) {
            return FontResolution.Unavailable("The requested subdivision emoji flag requires verified tag-sequence support for this system fallback. Base-flag availability cannot prove it.",null,true)
        }
        val typeface=requireNotNull(faces[(face as FontResolution.Ready).key])
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { this.typeface=typeface; textSize=48f; textLocales=android.os.LocaleList.forLanguageTags(localeTags) }
        var offset=0
        while(offset<text.length) {
            val scalar=text.codePointAt(offset)
            // Format controls/variation selectors shape other glyphs and need not have standalone ink.
            if(!Character.isWhitespace(scalar) && !Character.isSpaceChar(scalar) && Character.getType(scalar)!=Character.FORMAT.toInt() &&
                scalar !in 0xFE00..0xFE0F && scalar !in 0xE0100..0xE01EF && !paint.hasGlyph(String(Character.toChars(scalar)))) {
                return FontResolution.Unavailable("The selected font and system fallback cannot render U+${scalar.toString(16).uppercase()}.",null,true)
            }
            offset+=Character.charCount(scalar)
        }
        var start=0
        for(end in boundaries.graphemeEnds(text)) {
            val cluster=text.substring(start,end)
            val scalars=cluster.codePoints().toArray()
            val kind=EmojiCoverage.classify(cluster,scalars.any { UCharacter.hasBinaryProperty(it,UProperty.EMOJI) })
            // hasGlyph is intentionally used on a whole cluster ONLY for a requested emoji ligature.
            if(kind==SequenceCoverageKind.EmojiLigature && !paint.hasGlyph(cluster)) return FontResolution.Unavailable("This joined emoji or flag is unavailable in the resolved system fallback.",null,true)
            start=end
        }
        // Scalar and sequence checks are API-30 runtime evidence, not a claim that every
        // script has passed reader-reviewed shaping/screenshots. That remains a release gate.
        return face
    }
}
