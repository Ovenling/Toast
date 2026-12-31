package ing.ovenl.toast.text

import ing.ovenl.toast.policy.InputPolicy
import org.junit.Assert.*
import org.junit.Test

class EmergencyBreaksTest {
    private val scalarBoundaries=TextBoundaries { text -> (1..text.length).toList().toIntArray() }
    @Test fun emergency_reference_breaks_preserve_original_offsets_and_final_end() {
        val original="0007ABCDE"
        val source=InputPolicy().displayText(original)
        val result=EmergencyBreaks.derive(source,scalarBoundaries)
        assertNotNull(result)
        assertEquals(original,result!!.text.replace("\u200B",""))
        assertEquals(original.length,result.displayToOriginal.last())
        result.text.forEachIndexed { i,c -> if(c!='\u200B') assertEquals(c,original[result.displayToOriginal[i]]) }
    }
    @Test fun shaping_units_and_ordinary_ligatures_are_not_split() {
        for(text in listOf("office","نعم","नमस्ते","A\u0308","👩🏽‍🚀")) assertNull(EmergencyBreaks.derive(InputPolicy().displayText(text),scalarBoundaries))
    }
    @Test fun boundaries_must_be_provided_by_the_segmentation_port() {
        assertNull(EmergencyBreaks.derive(InputPolicy().displayText("AB"),TextBoundaries { intArrayOf(2) }))
    }
}
