package ing.ovenl.toast.data

import ing.ovenl.toast.model.*
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class StorageUnicodeTest {
    private fun freeTextThemes(value: String): List<ThemeSnapshot> = listOf(
        ThemeSnapshot(presetId = value),
        ThemeSnapshot(rendererId = value),
        ThemeSnapshot(layers = listOf(LayerSpec.Solid(0xFF000000L, 1f), LayerSpec.Pattern(value, listOf(0xFFFFFFFFL), .5f, 1f, 0f, .5f))),
        ThemeSnapshot(layers = listOf(LayerSpec.Solid(0xFF000000L, 1f), LayerSpec.Motifs(value, 0xFFFFFFFFL, .5f, 1, .5f, .5f, 1f))),
    )
    private fun themes(value: String) =
        freeTextThemes(value) + ThemeSnapshot(typography = Typography(fontId = value))

    @Test fun well_formed_unicode_does_not_make_an_unknown_font_id_valid() {
        val invalid = ThemeSnapshot(typography = Typography(fontId = "👩🏽‍🚀\n𝄞"))
        assertThrows(IllegalArgumentException::class.java) { StorageCodec.encode(invalid) }
        assertCorrupt { StorageCodec.decodeTheme(StorageCodec.json.encodeToString(invalid)) }
    }
    @Test fun escaped_lone_surrogates_in_all_theme_metadata_are_rejected() {
        for (escape in listOf("\\ud800", "\\udfff")) {
            for (theme in themes("METADATA_MARKER")) {
                val malformed = StorageCodec.json.encodeToString(theme).replace("METADATA_MARKER", escape)
                assertCorrupt { StorageCodec.decodeTheme(malformed) }
                assertCorrupt { StorageCodec.decodeSign("{\"message\":\"00427\",\"theme\":$malformed}") }
            }
        }
    }
    @Test fun malformed_unicode_in_typed_theme_and_message_writes_is_rejected() {
        for (surrogate in listOf("\uD800", "\uDFFF")) {
            for (theme in themes(surrogate)) assertCorrupt { StorageCodec.encode(theme) }
            assertCorrupt { StorageCodec.encode(SignSnapshot(surrogate, ThemeSnapshot())) }
        }
    }
    @Test fun valid_supplementary_metadata_and_escaped_newlines_round_trip_exactly() {
        for (theme in freeTextThemes("👩🏽‍🚀\n𝄞")) {
            val sign = SignSnapshot(" 00427\n\n👩🏽‍🚀\t ", theme)
            assertEquals(theme, StorageCodec.decodeTheme(StorageCodec.encode(theme)))
            assertEquals(sign, StorageCodec.decodeSign(StorageCodec.encode(sign)))
            val escapedPair = StorageCodec.encode(theme).replace("𝄞", "\\uD834\\uDD1E")
            assertEquals(theme, StorageCodec.decodeTheme(escapedPair))
        }
    }
    private fun assertCorrupt(block: () -> Unit) {
        try { block(); fail("Malformed Unicode must fail without replacement") }
        catch (error: StorageException) { assertEquals(StorageError.CorruptData, error.category); assertNull(error.cause) }
    }
}
