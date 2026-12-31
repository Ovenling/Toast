package ing.ovenl.toast.text

import ing.ovenl.toast.policy.DisplayText

/** Conservative shaping-safe fallback for upper-case ASCII order references and digits only.
 * Other scripts retain Android's normal wrapping; unreviewed shaping boundaries are never guessed.
 */
internal object EmergencyBreaks {
    fun derive(display: DisplayText,boundaries: TextBoundaries): DisplayText? {
        val breakAfter=safeOffsets(display.text,boundaries)
        if(breakAfter.isEmpty()) return null
        val text=StringBuilder(); val mapping=mutableListOf<Int>()
        display.text.forEachIndexed { index,char ->
            text.append(char); mapping.add(display.displayToOriginal[index])
            if(index+1 in breakAfter) { text.append('\u200B'); mapping.add(display.displayToOriginal[index+1]) }
        }
        mapping.add(display.displayToOriginal.last())
        return DisplayText(text.toString(),mapping.toIntArray())
    }
    internal fun safeOffsets(text: String,boundaries: TextBoundaries): Set<Int> {
        val ends=boundaries.graphemeEnds(text)
        val breakAfter=mutableSetOf<Int>()
        var start=0
        for(index in 0 until ends.lastIndex) {
            val end=ends[index]
            val next=ends[index+1]
            if(end-start==1 && next-end==1 && referenceCharacter(text[start]) && referenceCharacter(text[end])) breakAfter.add(end)
            start=end
        }
        return breakAfter
    }
    private fun referenceCharacter(char: Char)=char in 'A'..'Z' || char in '0'..'9'
}
