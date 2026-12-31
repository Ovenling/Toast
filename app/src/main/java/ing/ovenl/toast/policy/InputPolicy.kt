package ing.ovenl.toast.policy

import ing.ovenl.toast.text.TextBoundaries
import ing.ovenl.toast.text.isWellFormedUnicode

sealed interface InputDecision {
    data class Accepted(val message: String, val graphemeEnds: IntArray, val warnings: Set<InputWarning>) : InputDecision
    data object Composing : InputDecision
    /** The caller retains its complete candidate, including when it is invalid. */
    data class Rejected(val reasons: List<InputError>) : InputDecision
}

enum class InputError { BlankInput, CharacterLimit, LineLimit, ByteLimit, ClusterLimit, MalformedUnicode, UnsupportedControl, UnsupportedGlyph }
enum class InputWarning { DirectionalOverrides, SmallFinalType }

/** UTF-16 display offsets, including the final insertion offset, mapped to the saved original. */
data class DisplayText(val text: String, val displayToOriginal: IntArray)

class InputPolicy {
    fun validate(raw: String, composing: Boolean, boundaries: TextBoundaries): InputDecision {
        if (composing) return InputDecision.Composing
        if (!isWellFormedUnicode(raw)) return InputDecision.Rejected(listOf(InputError.MalformedUnicode))
        val message = raw.replace("\r\n", "\n").replace('\r', '\n')
        val reasons = mutableListOf<InputError>()
        if (isBlankMessage(message)) reasons.add(InputError.BlankInput)
        if (message.any(::isUnsupportedControl)) reasons.add(InputError.UnsupportedControl)
        checkLineLimit(message)?.let(reasons::add)
        checkByteLimit(message)?.let(reasons::add)
        // Do not send an already over-byte-limit candidate through Unicode segmentation.
        if (reasons.isNotEmpty()) return InputDecision.Rejected(reasons.toList())
        val ends = boundaries.graphemeEnds(message)
        checkCharacterLimit(ends.size)?.let(reasons::add)
        checkClusterLimit(message, ends)?.let(reasons::add)
        if (reasons.isNotEmpty()) return InputDecision.Rejected(reasons.toList())
        val warnings = if (message.any { it == '\u202D' || it == '\u202E' }) {
            setOf(InputWarning.DirectionalOverrides)
        } else emptySet()
        return InputDecision.Accepted(message, ends.copyOf(), warnings)
    }

    fun checkCharacterLimit(graphemeCount: Int): InputError? =
        if (graphemeCount > 240) InputError.CharacterLimit else null

    /** Input is normalized storage text; trailing and consecutive LF each add an explicit line. */
    fun checkLineLimit(text: String): InputError? =
        if (text.count { it == '\n' } + 1 > 12) InputError.LineLimit else null

    fun checkByteLimit(text: String): InputError? =
        if (text.toByteArray(Charsets.UTF_8).size > 8192) InputError.ByteLimit else null

    fun checkClusterLimit(text: String, graphemeEnds: IntArray): InputError? {
        require(isWellFormedUnicode(text)) { "Cluster counting requires well-formed Unicode" }
        require((text.isEmpty() && graphemeEnds.isEmpty()) || graphemeEnds.lastOrNull() == text.length) {
            "Grapheme boundaries must cover the complete text"
        }
        var start = 0
        for (end in graphemeEnds) {
            require(end > start && end <= text.length) { "Grapheme boundaries must be strictly increasing" }
            require(end == text.length || !Character.isLowSurrogate(text[end])) { "A boundary cannot split a surrogate pair" }
            if (text.codePointCount(start, end) > 64) return InputError.ClusterLimit
            start = end
        }
        return null
    }

    /** Explicit user action only. Preserve valid raw CR line endings as well as LF and tabs. */
    fun removeUnsupportedControls(raw: String): String =
        raw.filterNot { it != '\r' && isUnsupportedControl(it) }

    fun displayText(message: String): DisplayText {
        val display = StringBuilder(message.length)
        val mapping = mutableListOf<Int>()
        message.forEachIndexed { offset, char ->
            if (char == '\t') {
                repeat(4) { display.append(' '); mapping.add(offset) }
            } else {
                display.append(char)
                mapping.add(offset)
            }
        }
        mapping.add(message.length)
        return DisplayText(display.toString(), mapping.toIntArray())
    }

    private fun isUnsupportedControl(char: Char): Boolean =
        (char.code in 0x00..0x1F && char != '\n' && char != '\t') || char.code in 0x7F..0x9F

    private fun isBlankMessage(text: String): Boolean {
        var offset = 0
        while (offset < text.length) {
            val scalar = text.codePointAt(offset)
            if (!Character.isWhitespace(scalar) && !Character.isSpaceChar(scalar) &&
                Character.getType(scalar) != Character.FORMAT.toInt() && !Character.isISOControl(scalar)
            ) return false
            offset += Character.charCount(scalar)
        }
        return true
    }
}
