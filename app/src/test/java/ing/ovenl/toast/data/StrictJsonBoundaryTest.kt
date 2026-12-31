package ing.ovenl.toast.data

import ing.ovenl.toast.model.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class StrictJsonBoundaryTest {
    private val theme = StorageCodec.encode(ThemeSnapshot())
    @Test fun equal_conflicting_and_escaped_equivalent_schema_keys_are_rejected_before_dispatch() {
        for (members in listOf(
            "\"schemaVersion\":99,\"schemaVersion\":2",
            "\"schemaVersion\":2,\"schemaVersion\":2",
            "\"schemaVersion\":2,\"\\u0073chemaVersion\":2",
        )) {
            val malformed = theme.replace("\"schemaVersion\":2", members)
            assertCorrupt { StorageCodec.decodeTheme(malformed) }
            assertCorrupt { StorageCodec.decodeSign("{\"message\":\"00427\",\"theme\":$malformed}") }
        }
    }
    @Test fun duplicates_at_every_nested_depth_and_inside_arrays_are_rejected() {
        for (json in listOf(
            """{"a":{"b":1,"b":1}}""",
            """[{"a":1,"a":2}]""",
            """{"a":[{"b":[{"x":null,"x":true}]}]}""",
            """{"x":1,"\u0078":1}""",
            """{"a/b":0,"a\/b":0}""",
            """{"𝄞":0,"\uD834\uDD1E":0}""",
        )) assertCorrupt { parse(json) }
    }
    @Test fun nested_duplicate_appearance_members_are_corruption() {
        for (malformed in listOf(
            theme.replace("\"fontId\":\"sans-serif\"", "\"fontId\":\"sans-serif\",\"fontId\":\"sans-serif\""),
            theme.replace("\"color\":4278190080", "\"color\":0,\"color\":4278190080"),
        )) assertCorrupt { StorageCodec.decodeTheme(malformed) }
    }
    @Test fun all_literal_string_controls_are_rejected() {
        for (control in listOf('\n') + (0..31).map(Int::toChar)) {
            val json = "{\"message\":\"a${control}b\",\"theme\":$theme}"
            assertCorrupt { StorageCodec.decodeSign(json) }
            assertCorrupt { parse("{\"a${control}b\":1}") }
        }
    }
    @Test fun malformed_numbers_escapes_separators_and_trailing_input_are_rejected() {
        for (json in listOf(
            "01", "+1", "1.", ".1", "1e", "--1", "NaN", "Infinity", "true false", "[1,]", "{\"a\":1,}",
            "[1 2]", "{\"a\" 1}", "{a:1}", "\"\\x41\"", "\"\\u12XZ\"", "\"unterminated", "/*x*/null", "null\u000B",
        )) assertCorrupt { parse(json) }
    }
    @Test fun valid_json_escapes_numbers_whitespace_and_distinct_keys_still_parse() {
        for (json in listOf(
            " \n\t\r{\"a\":[null,true,false,0,-0,12,-12,0.5,1e3,-1.25E-2]} \n",
            """{"text":"\"\\\/\b\f\n\r\t\u0041\uD834\uDD1E"}""",
            """{"a":1,"A":2,"é":3,"e\u0301":4}""",
            "[]", "{}", "0", "false", "\"\"",
        )) assertNotNull(parse(json))
    }
    @Test fun supported_defaults_and_single_unsupported_versions_keep_their_semantics() {
        assertEquals(ThemeSnapshot(), StorageCodec.decodeTheme("{\"schemaVersion\":2}"))
        try { StorageCodec.decodeTheme("{\"schemaVersion\":99}"); fail("Unsupported version must fail") }
        catch (error: StorageException) { assertEquals(StorageError.UnsupportedSchema, error.category) }
        val sign = SignSnapshot(" 00427\n\n👩🏽‍🚀\t ", ThemeSnapshot())
        assertEquals(sign, StorageCodec.decodeSign(StorageCodec.encode(sign)))
    }
    private fun parse(value: String): JsonElement = StorageCodec.decode { StorageCodec.parse(value) }
    private fun assertCorrupt(block: () -> Unit) {
        try { block(); fail("Ambiguous or invalid JSON must not be collapsed/normalized") }
        catch (error: StorageException) { assertEquals(StorageError.CorruptData, error.category); assertNull(error.cause) }
    }
}
