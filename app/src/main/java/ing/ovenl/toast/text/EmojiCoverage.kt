package ing.ovenl.toast.text

internal enum class SequenceCoverageKind { Scalars, EmojiLigature, Tag }

/** Pure sequence classification; font availability is still checked on the resolved Android face. */
internal object EmojiCoverage {
    fun classify(text: String,hasEmojiScalar: Boolean): SequenceCoverageKind {
        val scalars=text.codePoints().toArray()
        // A tag-unaware fallback can ignore every tag and still report one black-flag glyph.
        // Classify tags before other sequences, regardless of base recognition or segmentation.
        if(scalars.any { it in 0xE0020..0xE007F }) return SequenceCoverageKind.Tag
        val ligature=scalars.size>1 && hasEmojiScalar &&
            scalars.any { it==0x200D || it==0xFE0F || it==0x20E3 || it in 0x1F3FB..0x1F3FF || it in 0x1F1E6..0x1F1FF }
        return if(ligature) SequenceCoverageKind.EmojiLigature else SequenceCoverageKind.Scalars
    }
}
