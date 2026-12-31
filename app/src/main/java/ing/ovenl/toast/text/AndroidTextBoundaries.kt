package ing.ovenl.toast.text

import android.icu.text.BreakIterator
import java.util.Locale

/** Android ICU is authoritative; supported-cluster fixtures must run on each supported API gate. */
class AndroidTextBoundaries : TextBoundaries {
    override fun graphemeEnds(text: String): IntArray {
        require(isWellFormedUnicode(text)) { "Malformed surrogate pairs cannot be segmented" }
        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(text)
        val ends = mutableListOf<Int>()
        iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            ends.add(end)
            end = iterator.next()
        }
        return ends.toIntArray()
    }
}
