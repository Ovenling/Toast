package ing.ovenl.toast.text

import org.junit.Assert.*
import org.junit.Test

class EmojiCoverageTest {
    @Test fun supported_subdivision_forms_and_unsupported_california_require_tag_evidence() {
        for(tag in listOf("gbeng","gbsct","gbwls","usca")) {
            val sequence=tagFlag(tag)
            assertEquals(tag,SequenceCoverageKind.Tag,EmojiCoverage.classify(sequence,hasEmojiScalar=true))
        }
    }
    @Test fun tag_detection_does_not_depend_on_a_recognized_base_or_cluster_segmentation() {
        val tagA=String(Character.toChars(0xE0061))
        assertEquals(SequenceCoverageKind.Tag,EmojiCoverage.classify("hello$tagA",hasEmojiScalar=false))
        assertEquals(SequenceCoverageKind.Tag,EmojiCoverage.classify(String(Character.toChars(0xE007F)),hasEmojiScalar=false))
    }
    @Test fun ordinary_combining_text_and_unadorned_black_flag_are_not_ligature_requests() {
        assertEquals(SequenceCoverageKind.Scalars,EmojiCoverage.classify("A\u0308",hasEmojiScalar=false))
        assertEquals(SequenceCoverageKind.Scalars,EmojiCoverage.classify("🏴",hasEmojiScalar=true))
        assertEquals(SequenceCoverageKind.Scalars,EmojiCoverage.classify("नमस्ते",hasEmojiScalar=false))
    }
    @Test fun joined_modifier_regional_and_keycap_sequences_keep_their_existing_checks() {
        for(text in listOf("👩🏽‍🚀","🇬🇧","1️⃣")) assertEquals(SequenceCoverageKind.EmojiLigature,EmojiCoverage.classify(text,hasEmojiScalar=true))
    }
    private fun tagFlag(tag: String): String = buildString {
        appendCodePoint(0x1F3F4)
        tag.forEach { appendCodePoint(0xE0000+it.code) }
        appendCodePoint(0xE007F)
    }
}
