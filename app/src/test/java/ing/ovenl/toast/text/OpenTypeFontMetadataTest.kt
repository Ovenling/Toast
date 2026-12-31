package ing.ovenl.toast.text

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class OpenTypeFontMetadataTest {
    @Test fun typographic_names_take_precedence_and_full_and_postscript_names_are_retained() {
        val metadata = readNames(
            Name(1, "Legacy Light"), Name(2, "Regular"), Name(16, "Example Sans"),
            Name(17, "Light"), Name(4, "Example Sans Light"), Name(6, "ExampleSans-Light"))
        assertEquals("Example Sans", metadata.familyName)
        assertEquals("Light", metadata.subfamilyName)
        assertEquals("Example Sans Light", metadata.fullName)
        assertEquals("ExampleSans-Light", metadata.postScriptName)
    }

    @Test fun legacy_names_and_unicode_names_remain_usable_without_english() {
        val metadata = readNames(Name(1, "日本語フォント", platform = 0, language = 0), Name(2, "Regular"))
        assertEquals("日本語フォント", metadata.familyName)
        assertEquals("Regular", metadata.subfamilyName)
        assertNull(metadata.fullName)
        assertTrue(metadata.axes.isEmpty())
    }

    @Test fun english_name_wins_independent_of_record_order_and_unsupported_encodings_are_ignored() {
        val names = arrayOf(Name(1, "日本語", language = 0x0411), Name(1, "English"),
            Name(1, "Not Unicode", platform = 3, encoding = 3))
        assertEquals("English", readNames(*names).familyName)
        assertEquals("English", readNames(*names.reversedArray()).familyName)
    }

    @Test fun version_one_name_table_resolves_english_language_tags() {
        val table = names(listOf(Name(1, "日本語", platform = 0, language = 0x8000),
            Name(1, "Tagged English", platform = 0, language = 0x8001)), listOf("ja", "en-GB"))
        assertEquals("Tagged English", OpenTypeFontMetadata.read(sfnt("name" to table)).familyName)
    }

    @Test fun ttc_uses_selected_face_and_file_absolute_table_offsets() {
        val first = names(listOf(Name(1, "First Face")))
        val second = names(listOf(Name(1, "Second Face")))
        val collection = ByteBuffer.allocate(20 + 28 + 28 + first.size + second.size)
        collection.putInt(tag("ttcf")).putInt(0x00010000).putInt(2).putInt(20).putInt(48)
        writeDirectory(collection, 20, listOf(Triple("name", 76, first.size)))
        writeDirectory(collection, 48, listOf(Triple("name", 76 + first.size, second.size)))
        collection.position(76); collection.put(first).put(second); collection.rewind()
        assertEquals("First Face", OpenTypeFontMetadata.read(collection, 0).familyName)
        assertEquals("Second Face", OpenTypeFontMetadata.read(collection, 1).familyName)
        assertEquals(OpenTypeFontMetadata(), OpenTypeFontMetadata.read(collection, 2))
        assertEquals(OpenTypeFontMetadata(), OpenTypeFontMetadata.read(collection, -1))
    }

    @Test fun cff_table_directory_is_supported_but_noncollection_index_must_be_zero() {
        val buffer = sfnt("name" to names(listOf(Name(1, "CFF Face"))))
        buffer.putInt(0, tag("OTTO"))
        assertEquals("CFF Face", OpenTypeFontMetadata.read(buffer).familyName)
        assertEquals(OpenTypeFontMetadata(), OpenTypeFontMetadata.read(buffer, 1))
    }

    @Test fun fvar_exposes_signed_fractional_ranges_axis_names_and_hidden_flags() {
        val buffer = sfnt("name" to names(listOf(Name(1, "Variable Face"), Name(256, "Weight"), Name(257, "Slant"))),
            "fvar" to variations(Axis("wght", 100f, 400f, 900f, 256), Axis("slnt", -12.5f, 0f, 0f, 257, hidden = true)))
        val metadata = OpenTypeFontMetadata.read(buffer)
        assertEquals(listOf(OpenTypeVariationAxis("wght", 100f, 400f, 900f, "Weight", false),
            OpenTypeVariationAxis("slnt", -12.5f, 0f, 0f, "Slant", true)), metadata.axes)
    }

    @Test fun fvar_record_stride_is_honored_for_compatible_extensions() {
        val buffer = sfnt("fvar" to variations(Axis("wght", 100f, 400f, 900f, 256),
            Axis("wdth", 75f, 100f, 125f, 257), recordSize = 24))
        assertEquals(listOf("wght", "wdth"), OpenTypeFontMetadata.read(buffer).axes.map { it.tag })
    }

    @Test fun invalid_fvar_ranges_or_duplicate_tags_do_not_discard_valid_names() {
        for (table in listOf(
            variations(Axis("wght", 500f, 400f, 900f, 256)),
            variations(Axis("wght", 100f, 400f, 900f, 256), Axis("wght", 100f, 400f, 900f, 256)),
            variations(Axis("wght", 100f, 400f, 900f, 256)).also { ByteBuffer.wrap(it).putShort(10, 2) }
        )) {
            val metadata = OpenTypeFontMetadata.read(sfnt("name" to names(listOf(Name(1, "Still Here"))), "fvar" to table))
            assertEquals("Still Here", metadata.familyName)
            assertTrue(metadata.axes.isEmpty())
        }
    }

    @Test fun source_position_limit_byte_order_and_mark_are_unchanged() {
        val source = sfnt("name" to names(listOf(Name(1, "Untouched")))).asReadOnlyBuffer()
        source.order(ByteOrder.LITTLE_ENDIAN).position(5).mark().position(7)
        val limit = source.limit()
        assertEquals("Untouched", OpenTypeFontMetadata.read(source).familyName)
        assertEquals(7, source.position())
        assertEquals(limit, source.limit())
        assertEquals(ByteOrder.LITTLE_ENDIAN, source.order())
        source.reset(); assertEquals(5, source.position())
    }

    @Test fun missing_malformed_and_out_of_bounds_metadata_fail_softly() {
        assertEquals(OpenTypeFontMetadata(), OpenTypeFontMetadata.read(ByteBuffer.allocate(0)))
        assertEquals(OpenTypeFontMetadata(), OpenTypeFontMetadata.read(sfnt()))
        val valid = sfnt("name" to names(listOf(Name(1, "Bounded"))))
        for (offset in listOf(-1, Int.MAX_VALUE, valid.limit() - 1)) {
            val malformed = ByteBuffer.wrap(valid.array().clone()).putInt(20, offset)
            assertEquals(OpenTypeFontMetadata(), OpenTypeFontMetadata.read(malformed))
        }
        val oversizedLength = ByteBuffer.wrap(valid.array().clone()).putInt(24, -1)
        assertEquals(OpenTypeFontMetadata(), OpenTypeFontMetadata.read(oversizedLength))
        for (length in 0 until valid.limit()) {
            val truncated = valid.duplicate().apply { limit(length) }
            assertEquals("truncation $length", OpenTypeFontMetadata(), OpenTypeFontMetadata.read(truncated))
        }
    }

    @Test fun malformed_name_record_is_skipped_without_losing_other_names() {
        val table = names(listOf(Name(16, "Invalid preferred"), Name(1, "Valid legacy")))
        ByteBuffer.wrap(table).putShort(6 + 10, (-1).toShort())
        assertEquals("Valid legacy", OpenTypeFontMetadata.read(sfnt("name" to table)).familyName)
    }

    @Test fun name_strings_do_not_escape_their_table_or_expose_control_characters() {
        assertNull(readNames(Name(1, "Bad\nName")).familyName)
        assertEquals("Clean", readNames(Name(1, "\u0000  Clean \u0000")).familyName)
        val table = names(listOf(Name(1, "Outside")))
        ByteBuffer.wrap(table).putShort(4, table.size.toShort())
        assertNull(OpenTypeFontMetadata.read(sfnt("name" to table, "junk" to ByteArray(200))).familyName)
    }

    @Test fun deterministic_truncation_and_offset_mutations_never_escape_buffer_bounds() {
        val original = sfnt("name" to names(listOf(Name(1, "Mutation corpus"), Name(256, "Weight"))),
            "fvar" to variations(Axis("wght", 100f, 400f, 900f, 256))).array()
        val random = java.util.Random(0x544f415354L)
        repeat(3000) { iteration ->
            val bytes = original.clone()
            repeat(1 + random.nextInt(8)) { bytes[random.nextInt(bytes.size)] = random.nextInt(256).toByte() }
            val buffer = ByteBuffer.wrap(bytes).apply { limit(random.nextInt(bytes.size + 1)) }
            try {
                OpenTypeFontMetadata.read(buffer, if (iteration % 5 == 0) random.nextInt() else 0)
            } catch (failure: RuntimeException) {
                throw AssertionError("Malformed metadata escaped bounds at mutation $iteration", failure)
            }
        }
    }

    private data class Name(val id: Int, val text: String, val platform: Int = 3,
        val encoding: Int = 1, val language: Int = 0x0409)
    private data class Axis(val tag: String, val minimum: Float, val defaultValue: Float,
        val maximum: Float, val nameId: Int, val hidden: Boolean = false)

    private fun readNames(vararg records: Name) = OpenTypeFontMetadata.read(sfnt("name" to names(records.toList())))

    private fun names(records: List<Name>, languageTags: List<String> = emptyList()): ByteArray {
        val strings = records.map { it.text.toByteArray(Charsets.UTF_16BE) }
        val tags = languageTags.map { it.toByteArray(Charsets.UTF_16BE) }
        val storageOffset = 6 + records.size * 12 + if (tags.isEmpty()) 0 else 2 + tags.size * 4
        val buffer = ByteBuffer.allocate(storageOffset + strings.sumOf { it.size } + tags.sumOf { it.size })
        buffer.putShort(if (tags.isEmpty()) 0 else 1).putShort(records.size.toShort()).putShort(storageOffset.toShort())
        var offset = 0
        records.forEachIndexed { i, record ->
            buffer.putShort(record.platform.toShort()).putShort(record.encoding.toShort()).putShort(record.language.toShort())
                .putShort(record.id.toShort()).putShort(strings[i].size.toShort()).putShort(offset.toShort())
            offset += strings[i].size
        }
        if (tags.isNotEmpty()) {
            buffer.putShort(tags.size.toShort())
            tags.forEach { buffer.putShort(it.size.toShort()).putShort(offset.toShort()); offset += it.size }
        }
        strings.forEach(buffer::put); tags.forEach(buffer::put)
        return buffer.array()
    }

    private fun variations(vararg axes: Axis, recordSize: Int = 20): ByteArray {
        val buffer = ByteBuffer.allocate(16 + axes.size * recordSize)
        buffer.putShort(1).putShort(0).putShort(16).putShort(2).putShort(axes.size.toShort())
            .putShort(recordSize.toShort()).putShort(0).putShort((axes.size * 4 + 4).toShort())
        axes.forEachIndexed { index, axis ->
            buffer.position(16 + index * recordSize)
            buffer.putInt(tag(axis.tag)).putInt((axis.minimum * 65536).toInt()).putInt((axis.defaultValue * 65536).toInt())
                .putInt((axis.maximum * 65536).toInt()).putShort(if (axis.hidden) 1 else 0).putShort(axis.nameId.toShort())
        }
        return buffer.array()
    }

    private fun sfnt(vararg tables: Pair<String, ByteArray>): ByteBuffer {
        val buffer = ByteBuffer.allocate(12 + 16 * tables.size + tables.sumOf { it.second.size })
        var offset = 12 + 16 * tables.size
        writeDirectory(buffer, 0, tables.map { (tag, bytes) -> Triple(tag, offset, bytes.size).also { offset += bytes.size } })
        buffer.position(12 + 16 * tables.size); tables.forEach { buffer.put(it.second) }; buffer.rewind()
        return buffer
    }

    private fun writeDirectory(buffer: ByteBuffer, offset: Int, tables: List<Triple<String, Int, Int>>) {
        buffer.position(offset)
        buffer.putInt(0x00010000).putShort(tables.size.toShort()).putShort(0).putShort(0).putShort(0)
        tables.forEach { (tag, start, size) -> buffer.putInt(tag(tag)).putInt(0).putInt(start).putInt(size) }
    }

    private fun tag(text: String): Int = text.fold(0) { value, char -> (value shl 8) or char.code }
}
