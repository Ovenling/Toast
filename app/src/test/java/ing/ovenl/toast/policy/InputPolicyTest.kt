package ing.ovenl.toast.policy

import ing.ovenl.toast.text.TextBoundaries
import org.junit.Assert.*
import org.junit.Test

class InputPolicyTest {
    private val policy = InputPolicy()
    // Deliberately small deterministic fixtures. Unicode segmentation is tested on Android ICU.
    private val boundaries = TextBoundaries { text ->
        val result = mutableListOf<Int>()
        var offset = 0
        while (offset < text.length) {
            offset += Character.charCount(text.codePointAt(offset))
            while (offset < text.length && Character.getType(text.codePointAt(offset)) == Character.NON_SPACING_MARK.toInt()) {
                offset += Character.charCount(text.codePointAt(offset))
            }
            result.add(offset)
        }
        result.toIntArray()
    }
    private fun accepted(raw: String) = policy.validate(raw, false, boundaries) as InputDecision.Accepted
    private fun reasons(raw: String) = (policy.validate(raw, false, boundaries) as InputDecision.Rejected).reasons

    @Test fun preserves_message_and_normalizes_only_line_endings() {
        assertEquals(" 00427\nA  B ", accepted(" 00427\r\nA  B ").message)
        assertEquals("a\nb\nc\n\n", accepted("a\rb\r\nc\n\n").message)
        assertEquals("MiXeD\t CAFE\u0301 ", accepted("MiXeD\t CAFE\u0301 ").message)
        assertArrayEquals(intArrayOf(1, 2, 3), accepted("A B").graphemeEnds)
    }
    @Test fun preserves_over_limit_paste() {
        val draft = "A".repeat(241)
        assertTrue(policy.validate(draft, false, boundaries) is InputDecision.Rejected)
        assertEquals("A".repeat(241), draft)
        assertTrue(reasons(draft).contains(InputError.CharacterLimit))
    }
    @Test fun does_not_validate_uncommitted_ime() {
        val mustNotRun = TextBoundaries { error("Boundary analysis must wait for IME commit") }
        assertEquals(InputDecision.Composing, policy.validate("A".repeat(241), true, mustNotRun))
        assertEquals(InputDecision.Composing, policy.validate("\uD800", true, mustNotRun))
    }
    @Test fun enforces_character_limit_at_240_and_241() {
        assertTrue(policy.validate("A".repeat(240), false, boundaries) is InputDecision.Accepted)
        assertTrue(reasons("A".repeat(241)).contains(InputError.CharacterLimit))
    }
    @Test fun enforces_12_and_13_explicit_lines_including_blank_lines() {
        assertEquals("A" + "\n".repeat(11), accepted("A" + "\n".repeat(11)).message)
        assertTrue(reasons("A" + "\n".repeat(12)).contains(InputError.LineLimit))
    }
    @Test fun independently_enforces_8192_and_8193_utf8_bytes() {
        assertNull(policy.checkByteLimit("A".repeat(8192)))
        assertEquals(InputError.ByteLimit, policy.checkByteLimit("A".repeat(8193)))
        assertNull(policy.checkByteLimit("\u00e9".repeat(4096)))
        assertEquals(InputError.ByteLimit, policy.checkByteLimit("\u00e9".repeat(4096) + "A"))
    }
    @Test fun independently_enforces_64_and_65_scalars_per_cluster() {
        val atLimit = "a" + "\u0301".repeat(63)
        val overLimit = atLimit + "\u0301"
        assertNull(policy.checkClusterLimit(atLimit, intArrayOf(atLimit.length)))
        assertEquals(InputError.ClusterLimit, policy.checkClusterLimit(overLimit, intArrayOf(overLimit.length)))
        val supplementary = "\uD83D\uDE00" + "\u0301".repeat(63)
        assertNull(policy.checkClusterLimit(supplementary, intArrayOf(supplementary.length)))
    }
    @Test fun keeps_invalid_controls_until_explicit_removal() {
        for (control in listOf('\u0000', '\u000b', '\u000c', '\u001b', '\u007f', '\u0085', '\u009f')) {
            val draft = "A${control}B"
            assertTrue(reasons(draft).contains(InputError.UnsupportedControl))
            assertEquals("AB", policy.removeUnsupportedControls(draft))
        }
        assertEquals("A\tB\nC", accepted("A\tB\nC").message)
        assertEquals("A\r\nB\tC", policy.removeUnsupportedControls("A\r\nB\u0000\tC"))
    }
    @Test fun preserves_bidi_controls_and_warns_only_for_directional_overrides() {
        val legitimate = "A\u200E\u200F\u061C\u202A\u202B\u202C\u2066\u2067\u2068\u2069"
        assertEquals(legitimate, accepted(legitimate).message)
        assertTrue(accepted(legitimate).warnings.isEmpty())
        val override = "A\u202E42\u202C\u202D"
        assertEquals(override, accepted(override).message)
        assertEquals(setOf(InputWarning.DirectionalOverrides), accepted(override).warnings)
        assertEquals(override, policy.removeUnsupportedControls(override))
    }
    @Test fun rejects_blank_only_and_malformed_unicode() {
        for (blank in listOf("", " \t\n", "\u00a0", "\u2003", "\u202E\u202C")) {
            assertTrue(reasons(blank).contains(InputError.BlankInput))
        }
        val mustNotRun = TextBoundaries { error("Malformed Unicode must be rejected before segmentation") }
        for (malformed in listOf("\uD800", "\uDC00", "A\uD800B", "\uDC00\uD800")) {
            assertEquals(listOf(InputError.MalformedUnicode), (policy.validate(malformed, false, mustNotRun) as InputDecision.Rejected).reasons)
        }
    }
    @Test fun tabs_expand_only_for_display_and_map_to_original_utf16_offsets() {
        val original = "A\t\uD83D\uDE00\tB"
        val display = policy.displayText(original)
        assertEquals("A    \uD83D\uDE00    B", display.text)
        assertEquals("A\t\uD83D\uDE00\tB", accepted(original).message)
        assertArrayEquals(intArrayOf(0, 1, 1, 1, 1, 2, 3, 4, 4, 4, 4, 5, 6), display.displayToOriginal)
    }
    @Test fun does_not_treat_a_supplementary_scalar_as_two_characters() {
        assertTrue(policy.validate("\uD83D\uDE00".repeat(240), false, boundaries) is InputDecision.Accepted)
        assertTrue(reasons("\uD83D\uDE00".repeat(241)).contains(InputError.CharacterLimit))
    }
}
