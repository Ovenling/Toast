package ing.ovenl.toast.text

/** End offsets (UTF-16) of complete extended grapheme clusters; empty input has no ends. */
fun interface TextBoundaries {
    fun graphemeEnds(text: String): IntArray
}

internal fun isWellFormedUnicode(text: String): Boolean {
    var offset = 0
    while (offset < text.length) {
        val char = text[offset]
        if (Character.isHighSurrogate(char)) {
            if (offset + 1 >= text.length || !Character.isLowSurrogate(text[offset + 1])) return false
            offset += 2
        } else {
            if (Character.isLowSurrogate(char)) return false
            offset++
        }
    }
    return true
}
