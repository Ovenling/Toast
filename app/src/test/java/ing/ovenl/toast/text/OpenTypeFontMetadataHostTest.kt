package ing.ovenl.toast.text

import android.graphics.fonts.SystemFonts
import android.os.Build
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OpenTypeFontMetadataHostTest {
    @Test fun public_font_inventory_is_inspected_when_available_and_host_omissions_are_recorded() {
        val fonts = SystemFonts.getAvailableFonts()
        val inventory = fonts.map { font -> font to OpenTypeFontMetadata.read(font.buffer, font.ttcIndex) }
        val report = buildString {
            appendLine("Robolectric API ${Build.VERSION.SDK_INT}: ${inventory.size} public Font instances; " +
                "${inventory.count { it.second.familyName != null }} named; " +
                "${inventory.count { it.second.axes.isNotEmpty() }} variable instances")
            appendLine("file\tttcIndex\tfamily\tsubfamily\tpostScript\tweight\tslant\tappliedAxes\tsupportedAxes")
            inventory.sortedWith(compareBy({ it.second.familyName.orEmpty() }, { it.first.file?.name.orEmpty() }, { it.first.ttcIndex }))
                .forEach { (font, metadata) ->
                    appendLine(listOf(font.file?.name.orEmpty(), font.ttcIndex, metadata.familyName.orEmpty(),
                        metadata.subfamilyName.orEmpty(), metadata.postScriptName.orEmpty(), font.style.weight,
                        font.style.slant, font.axes?.joinToString { "${it.tag}=${it.styleValue}" }.orEmpty(),
                        metadata.axes.joinToString { "${it.tag}=${it.minimum}..${it.maximum} (default ${it.defaultValue})" }).joinToString("\t"))
                }
        }
        File("build/reports/system-font-inventory/metadata-api${Build.VERSION.SDK_INT}.tsv").apply {
            parentFile!!.mkdirs(); writeText(report)
        }
        println(report.lineSequence().first())
        // Robolectric API 36 currently returns an empty native public inventory. Do not invent
        // device coverage: record that result, and test injected real Fonts separately.
        if (fonts.isEmpty()) {
            assertEquals("Only the documented API36 host currently lacks public enumeration", 36, Build.VERSION.SDK_INT)
            println("API36 host enumeration is empty; this test makes no real-device inventory claim. " +
                "NativeFontInventoryHostTest covers injected real Font sources separately.")
            return
        }
        assertTrue("Metadata must produce human names from installed fonts", inventory.any { it.second.familyName != null })
        val collections = inventory.groupBy { it.first.file?.absolutePath }.values
            .filter { entries -> entries.map { it.first.ttcIndex }.distinct().size > 1 }
        assertTrue("The host corpus should exercise TTC face selection", collections.isNotEmpty())
        assertTrue("At least one TTC must yield different face names", collections.any { entries ->
            entries.map { it.second.familyName to it.second.postScriptName }.distinct().size > 1
        })
    }
}
