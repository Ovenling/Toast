package ing.ovenl.toast.text

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

data class OpenTypeVariationAxis(val tag: String, val minimum: Float, val defaultValue: Float,
    val maximum: Float, val displayName: String?, val hidden: Boolean)

data class OpenTypeFontMetadata(val familyName: String? = null, val subfamilyName: String? = null,
    val fullName: String? = null, val postScriptName: String? = null,
    val axes: List<OpenTypeVariationAxis> = emptyList()) {
    companion object {
        /** Reads the selected SFNT face from byte zero through [buffer]'s limit without changing
         * its position, mark, limit or order. Missing/invalid metadata is deliberately optional.
         * Names prefer English, then language-neutral Unicode, with a deterministic fallback.
         * Legacy non-Unicode encodings and named variation instances are not interpreted.
         */
        fun read(buffer: ByteBuffer, ttcIndex: Int = 0): OpenTypeFontMetadata =
            MetadataReader(buffer.duplicate().order(ByteOrder.BIG_ENDIAN)).read(ttcIndex)
    }
}

/** A small metadata reader, not a font validator. Every untrusted offset stays a Long until
 * checked against both its containing table and the supplied buffer limit. See the OpenType
 * specifications for the table directory, name table and fvar table:
 * https://learn.microsoft.com/en-us/typography/opentype/spec/otff
 * https://learn.microsoft.com/en-us/typography/opentype/spec/name
 * https://learn.microsoft.com/en-us/typography/opentype/spec/fvar
 */
private class MetadataReader(private val buffer: ByteBuffer) {
    private data class Table(val start: Long, val length: Long) {
        fun contains(offset: Long, size: Long) = offset >= 0 && size >= 0 && offset <= length && size <= length - offset
    }
    private data class RawAxis(val tag: String, val minimum: Float, val defaultValue: Float,
        val maximum: Float, val nameId: Int, val hidden: Boolean)
    private data class NameValue(val value: String, val preference: Int)

    fun read(ttcIndex: Int): OpenTypeFontMetadata {
        val tables = tables(ttcIndex)
        val rawAxes = tables[FVAR]?.let(::axes).orEmpty()
        val wantedNames = setOf(1, 2, 4, 6, 16, 17) + rawAxes.map { it.nameId }
        val names = tables[NAME]?.let { names(it, wantedNames) }.orEmpty()
        return OpenTypeFontMetadata(names[16] ?: names[1], names[17] ?: names[2], names[4], names[6],
            rawAxes.map { OpenTypeVariationAxis(it.tag, it.minimum, it.defaultValue, it.maximum, names[it.nameId], it.hidden) })
    }

    private fun tables(ttcIndex: Int): Map<Int, Table> {
        if (ttcIndex < 0 || !contains(0, 12)) return emptyMap()
        val sfntStart = if (int(0) == TTC) {
            if (u16(4) !in 1..2) return emptyMap()
            val count = u32(8)
            if (ttcIndex.toLong() >= count || !contains(12, count * 4)) return emptyMap()
            u32(12 + ttcIndex.toLong() * 4)
        } else {
            if (ttcIndex != 0) return emptyMap()
            0L
        }
        if (!contains(sfntStart, 12) || int(sfntStart) !in listOf(TRUE_TYPE, CFF)) return emptyMap()
        val count = u16(sfntStart + 4)
        if (!contains(sfntStart + 12, count.toLong() * 16)) return emptyMap()
        val result = mutableMapOf<Int, Table>()
        val duplicateTags = mutableSetOf<Int>()
        repeat(count) { index ->
            val record = sfntStart + 12 + index.toLong() * 16
            val tag = int(record)
            if (tag == NAME || tag == FVAR) {
                val table = Table(u32(record + 8), u32(record + 12))
                if (contains(table.start, table.length)) {
                    if (result.put(tag, table) != null) duplicateTags += tag
                }
            }
        }
        duplicateTags.forEach(result::remove)
        return result
    }

    private fun names(table: Table, wanted: Set<Int>): Map<Int, String> {
        if (!table.contains(0, 6)) return emptyMap()
        val format = u16(table.start)
        if (format !in 0..1) return emptyMap()
        val count = u16(table.start + 2)
        val storage = u16(table.start + 4).toLong()
        val recordsEnd = 6L + count.toLong() * 12
        if (!table.contains(6, count.toLong() * 12)) return emptyMap()
        val languageTagCount = if (format == 1) {
            if (!table.contains(recordsEnd, 2)) return emptyMap()
            u16(table.start + recordsEnd)
        } else 0
        val headerEnd = recordsEnd + if (format == 1) 2 + languageTagCount.toLong() * 4 else 0
        if (!table.contains(0, headerEnd) || storage < headerEnd || storage > table.length) return emptyMap()
        val selected = mutableMapOf<Int, NameValue>()
        repeat(count) { index ->
            val record = table.start + 6 + index.toLong() * 12
            val platform = u16(record)
            val encoding = u16(record + 2)
            val language = u16(record + 4)
            val id = u16(record + 6)
            if (id !in wanted || !(platform == 0 || platform == 3 && encoding in setOf(0, 1, 10))) return@repeat
            val languageTag = if (language >= 0x8000) {
                val languageIndex = language - 0x8000
                if (format != 1 || languageIndex >= languageTagCount) return@repeat
                val tagRecord = table.start + recordsEnd + 2 + languageIndex.toLong() * 4
                unicode(table, storage + u16(tagRecord + 2), u16(tagRecord)) ?: return@repeat
            } else null
            val preference = when {
                languageTag?.equals("en-US", ignoreCase = true) == true || platform == 3 && language == 0x0409 -> 4
                languageTag?.substringBefore('-')?.equals("en", ignoreCase = true) == true ||
                    platform == 3 && language < 0x8000 && language and 0x03ff == 9 -> 3
                platform == 0 && language == 0 -> 2
                else -> 1
            }
            val value = unicode(table, storage + u16(record + 10), u16(record + 8)) ?: return@repeat
            val previous = selected[id]
            if (previous == null || preference > previous.preference ||
                preference == previous.preference && value < previous.value) selected[id] = NameValue(value, preference)
        }
        return selected.mapValues { it.value.value }
    }

    private fun unicode(table: Table, relative: Long, byteCount: Int): String? {
        // Font labels and axis names are short. Bound allocations even for malformed metadata.
        if (byteCount == 0 || byteCount > 4096 || byteCount % 2 != 0 || !table.contains(relative, byteCount.toLong())) return null
        val source = buffer.duplicate().apply {
            position((table.start + relative).toInt())
            limit((table.start + relative + byteCount).toInt())
        }
        val decoded = try {
            Charsets.UTF_16BE.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(source).toString()
        } catch (_: CharacterCodingException) { return null }
        val value = decoded.trim { it.isWhitespace() || it == '\u0000' }
        return value.takeIf { it.isNotEmpty() && it.none { char -> Character.isISOControl(char) } }
    }

    private fun axes(table: Table): List<RawAxis> {
        if (!table.contains(0, 16) || u16(table.start) != 1) return emptyList()
        val offset = u16(table.start + 4).toLong()
        val count = u16(table.start + 8)
        val stride = u16(table.start + 10)
        if (count == 0 || offset < 16 || stride < 20 || !table.contains(offset, count.toLong() * stride)) return emptyList()
        val result = ArrayList<RawAxis>(count)
        val tags = mutableSetOf<String>()
        repeat(count) { index ->
            val record = table.start + offset + index.toLong() * stride
            val tagValue = int(record)
            val tag = (3 downTo 0).map { ((tagValue ushr (it * 8)) and 0xff).toChar() }.joinToString("")
            if (tag.any { it.code !in 0x20..0x7e } || !tags.add(tag)) return emptyList()
            val minimum = int(record + 4) / 65536f
            val defaultValue = int(record + 8) / 65536f
            val maximum = int(record + 12) / 65536f
            if (minimum > defaultValue || defaultValue > maximum) return emptyList()
            result += RawAxis(tag, minimum, defaultValue, maximum, u16(record + 18), u16(record + 16) and 1 != 0)
        }
        return result
    }

    private fun contains(offset: Long, length: Long) = offset >= 0 && length >= 0 &&
        offset <= buffer.limit().toLong() && length <= buffer.limit().toLong() - offset
    private fun u16(offset: Long) = buffer.getShort(offset.toInt()).toInt() and 0xffff
    private fun int(offset: Long) = buffer.getInt(offset.toInt())
    private fun u32(offset: Long) = int(offset).toLong() and 0xffffffffL

    private companion object {
        const val TTC = 0x74746366
        const val TRUE_TYPE = 0x00010000
        const val CFF = 0x4f54544f
        const val NAME = 0x6e616d65
        const val FVAR = 0x66766172
    }
}
