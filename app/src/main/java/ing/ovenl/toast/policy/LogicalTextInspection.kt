package ing.ovenl.toast.policy

/** ASCII-only, unambiguous logical order. This derived view is never used for storage or fitting. */
internal fun logicalTextInspection(original: String): String = buildString {
    var offset=0
    while(offset<original.length) {
        val scalar=original.codePointAt(offset)
        append(when {
            scalar==92 -> "\\\\"
            scalar in 0x21..0x7E -> scalar.toChar().toString()
            scalar<=0xFFFF -> "\\u"+scalar.toString(16).uppercase().padStart(4,'0')
            else -> "\\u{"+scalar.toString(16).uppercase()+"}"
        })
        offset+=Character.charCount(scalar)
    }
}

/** Unicode bidi formatting/mark names, in first-occurrence order in the original. */
internal fun directionalControlDescriptions(original: String): List<String> {
    val names=mapOf('\u061C' to "ARABIC LETTER MARK",'\u200E' to "LEFT-TO-RIGHT MARK",'\u200F' to "RIGHT-TO-LEFT MARK",
        '\u202A' to "LEFT-TO-RIGHT EMBEDDING",'\u202B' to "RIGHT-TO-LEFT EMBEDDING",'\u202C' to "POP DIRECTIONAL FORMATTING",
        '\u202D' to "LEFT-TO-RIGHT OVERRIDE",'\u202E' to "RIGHT-TO-LEFT OVERRIDE",'\u2066' to "LEFT-TO-RIGHT ISOLATE",
        '\u2067' to "RIGHT-TO-LEFT ISOLATE",'\u2068' to "FIRST STRONG ISOLATE",'\u2069' to "POP DIRECTIONAL ISOLATE")
    return original.toList().distinct().mapNotNull { char -> names[char]?.let { "U+"+char.code.toString(16).uppercase().padStart(4,'0')+" "+it } }
}
