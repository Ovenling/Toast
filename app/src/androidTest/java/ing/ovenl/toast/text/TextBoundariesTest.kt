package ing.ovenl.toast.text

import androidx.test.ext.junit.runners.AndroidJUnit4
import ing.ovenl.toast.policy.InputDecision
import ing.ovenl.toast.policy.InputError
import ing.ovenl.toast.policy.InputPolicy
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TextBoundariesTest {
    private val boundaries: TextBoundaries = AndroidTextBoundaries()
    @Test fun keeps_supported_unicode_clusters_intact() {
        val fixtures = listOf(
            "\uD83D\uDC69\uD83C\uDFFD\u200D\uD83D\uDCBB" to intArrayOf(7), // woman technologist, skin tone
            "\uD83C\uDDFA\uD83C\uDDF8\uD83C\uDDE8\uD83C\uDDE6" to intArrayOf(4, 8), // US + Canada flags
            "e\u0301" to intArrayOf(2),
            "\u0915\u093F" to intArrayOf(2), // Devanagari vowel sign
            "\u0915\u094D\u0937" to intArrayOf(3), // Devanagari conjunct
            "A\n\nB" to intArrayOf(1, 2, 3, 4),
            "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67" to intArrayOf(8),
        )
        for ((text, expected) in fixtures) assertArrayEquals(text, expected, boundaries.graphemeEnds(text))
        assertArrayEquals(intArrayOf(), boundaries.graphemeEnds(""))
    }
    @Test fun rejects_malformed_surrogate_pairs_without_replacement() {
        for (text in listOf("\uD800", "\uDC00", "A\uD800B", "\uDC00\uD800")) {
            assertThrows(IllegalArgumentException::class.java) { boundaries.graphemeEnds(text) }
            assertEquals(listOf(InputError.MalformedUnicode), (InputPolicy().validate(text, false, boundaries) as InputDecision.Rejected).reasons)
        }
    }
    @Test fun input_caps_count_whole_joined_emoji_clusters() {
        val emoji = "\uD83D\uDC69\uD83C\uDFFD\u200D\uD83D\uDCBB"
        assertTrue(InputPolicy().validate(emoji.repeat(240), false, boundaries) is InputDecision.Accepted)
        assertTrue((InputPolicy().validate(emoji.repeat(241), false, boundaries) as InputDecision.Rejected).reasons.contains(InputError.CharacterLimit))
    }
}
