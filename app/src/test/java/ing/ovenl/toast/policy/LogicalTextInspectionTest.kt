package ing.ovenl.toast.policy

import org.junit.Assert.*
import org.junit.Test

class LogicalTextInspectionTest {
    @Test fun inspection_exposes_exact_scalar_order_and_escapes_literal_backslashes() {
        val original=" A\\u202E\t\r\n\u05D0\u05D1\u202ECD\u202C\uD83D\uDE00 "
        assertEquals("\\u0020A\\\\u202E\\u0009\\u000D\\u000A\\u05D0\\u05D1\\u202ECD\\u202C\\u{1F600}\\u0020",logicalTextInspection(original))
        assertEquals(listOf("U+202E RIGHT-TO-LEFT OVERRIDE","U+202C POP DIRECTIONAL FORMATTING"),directionalControlDescriptions(original))
        assertEquals(" A\\u202E\t\r\n\u05D0\u05D1\u202ECD\u202C\uD83D\uDE00 ",original)
    }
    @Test fun all_bidi_controls_are_identified_without_reordering_or_deduplicating_the_original() {
        val controls="\u061C\u200E\u200F\u202A\u202B\u202C\u202D\u202E\u2066\u2067\u2068\u2069"
        val expected="\\u061C\\u200E\\u200F\\u202A\\u202B\\u202C\\u202D\\u202E\\u2066\\u2067\\u2068\\u2069"
        assertEquals(expected+expected,logicalTextInspection(controls+controls))
        assertEquals(12,directionalControlDescriptions(controls+controls).size)
        assertTrue(logicalTextInspection(controls).all { it.code in 0x20..0x7E })
    }
}
