package ing.ovenl.toast.text

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import android.graphics.fonts.FontVariationAxis
import android.os.Build
import android.os.LocaleList
import java.io.File
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Real fonts come from Robolectric's host-only native runtime dependency, never app resources. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeFontInventoryHostTest {
    @Test fun repeated_ttc_construction_retains_exact_faces_after_transient_typefaces_are_collected() {
        val bytes = fixture("NotoSansCJK-Regular.ttc")
        val fonts = listOf(Font.Builder(bytes).setTtcIndex(0).build(), Font.Builder(bytes).setTtcIndex(4).build())
        val entries = SystemFontInventory(fonts).entries.values.sortedBy { it.font.ttcIndex }
        val sample = "iiii WWWW Japan 日本語"
        val expected = entries.map { ink(direct(it.font, 400), sample) }
        repeat(64) { iteration ->
            if (iteration % 4 == 0) {
                System.gc()
                Thread.sleep(15)
            }
            entries.forEachIndexed { index, entry ->
                val face = entry.typeface(400)
                assertEquals(400, face.weight)
                assertEquals(entry.font.style.slant == FontStyle.FONT_SLANT_ITALIC, face.isItalic)
                val actual = ink(face, sample)
                if (!expected[index].contentEquals(actual)) {
                    ink(face, sample, "ttc-repeat-$iteration-face${entry.font.ttcIndex}")
                    ink(direct(entry.font, 400), sample, "ttc-repeat-$iteration-direct${entry.font.ttcIndex}")
                }
                assertArrayEquals("TTC face ${entry.font.ttcIndex}, construction $iteration", expected[index], actual)
            }
        }
    }

    @Test fun condensed_italic_option_renders_the_exact_font_instead_of_a_guessed_family() {
        val source = Font.Builder(fixture("RobotoCondensed-Italic.ttf")).build()
        val inventory = SystemFontInventory(listOf(source))
        assertEquals(0, inventory.skipped)
        val entry = inventory.entries.values.single()
        assertSame(source, entry.font)
        assertEquals("RobotoCondensed-Italic", entry.metadata.postScriptName)
        assertTrue(entry.option.label.contains("Roboto Condensed"))
        assertEquals(FontStyle.FONT_SLANT_ITALIC, source.style.slant)
        val sample = "WWWW iii Toast 012345"
        val actual = entry.typeface(source.style.weight)
        val expected = direct(source, source.style.weight)
        val generic = Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), source.style.weight, true)
        assertEquals(paint(expected).measureText(sample), paint(actual).measureText(sample), 0.001f)
        assertFalse("A named condensed source must not silently map to generic sans",
            kotlin.math.abs(paint(generic).measureText(sample) - paint(actual).measureText(sample)) < 0.01f)
        val pixels = ink(actual, sample, "condensed-italic")
        assertArrayEquals(ink(expected, sample), pixels)
        assertFalse(ink(generic, sample).contentEquals(pixels))
    }

    @Test fun ttc_members_have_stable_distinct_ids_and_render_the_selected_member() {
        val bytes = fixture("NotoSansCJK-Regular.ttc")
        val proportional = Font.Builder(bytes).setTtcIndex(0).build()
        val monospace = Font.Builder(bytes).setTtcIndex(4).build()
        val inventory = SystemFontInventory(listOf(proportional, monospace, proportional))
        assertEquals(2, inventory.entries.size)
        val first = inventory.entries.values.single { it.font.ttcIndex == 0 }
        val fourth = inventory.entries.values.single { it.font.ttcIndex == 4 }
        assertNotEquals(first.option.id, fourth.option.id)
        assertEquals("NotoSansCJKjp-Regular", first.metadata.postScriptName)
        assertEquals("NotoSansMonoCJKjp-Regular", fourth.metadata.postScriptName)
        val independentCopy = Font.Builder(fixture("NotoSansCJK-Regular.ttc")).setTtcIndex(4).build()
        assertEquals(fourth.option.id, SystemFontInventory(listOf(independentCopy)).entries.keys.single())
        val sample = "iiii WWWW Japan 日本語"
        val selectedInk = ink(fourth.typeface(400), sample, "ttc-monospace")
        assertArrayEquals(ink(direct(monospace, 400), sample, "ttc-monospace-direct"), selectedInk)
        assertFalse("TTC index must not silently collapse to face zero", ink(first.typeface(400), sample).contentEquals(selectedInk))
    }

    @Test fun configured_variable_coordinates_affect_identity_and_retain_native_width() {
        val bytes = fixture("NotoSansKhmer-VF.ttf")
        fun font(weight: Float, width: Float, declaredWeight: Int = 400, reverse: Boolean = false): Font {
            val axes = arrayOf(FontVariationAxis("wght", weight), FontVariationAxis("wdth", width))
            return Font.Builder(bytes).setFontVariationSettings(if (reverse) axes.reversedArray() else axes)
                .setWeight(declaredWeight).setSlant(FontStyle.FONT_SLANT_UPRIGHT).build()
        }
        val narrow = font(90f, 75f)
        val wide = font(90f, 100f)
        val inventory = SystemFontInventory(listOf(narrow, wide))
        assertEquals(2, inventory.entries.size)
        val entry = inventory.entries.values.single { it.font === narrow }
        assertEquals(entry.option.id, SystemFontInventory(listOf(font(90f, 75f, reverse = true))).entries.keys.single())
        val weightAxis = entry.metadata.axes.single { it.tag == "wght" }
        assertEquals(26f, weightAxis.minimum, 0f)
        assertEquals(190f, weightAxis.maximum, 0f)
        assertTrue(entry.option.label.contains("wdth=75"))
        val sample = "ខ្មែរ កម្ពុជា សួស្តី"
        val actual = ink(entry.typeface(400), sample, "khmer-variable-narrow")
        assertArrayEquals(ink(direct(narrow, 400), sample), actual)
        assertFalse("Selecting the configured instance must retain its wdth coordinate",
            ink(direct(wide, 400), sample).contentEquals(actual))
        val heavy = font(151f, 75f, 700)
        val heavyEntry = SystemFontInventory(listOf(heavy)).entries.values.single()
        assertNotEquals(entry.option.id, heavyEntry.option.id)
        assertArrayEquals(ink(direct(heavy, 700), sample), ink(heavyEntry.typeface(700), sample))
        assertFalse("Distinct configured variable instances must produce their own native ink",
            ink(heavyEntry.typeface(700), sample).contentEquals(actual))
    }

    @Test fun nonstandard_weight_coordinate_scale_preserves_the_configured_source_instead_of_forcing_axis_maximum() {
        val bytes = fixture("NotoSansKhmer-VF.ttf")
        val defaultSource = Font.Builder(bytes).build()
        println("API ${Build.VERSION.SDK_INT} Khmer default Font.style.weight=${defaultSource.style.weight}; " +
            "fvar default=${OpenTypeFontMetadata.read(bytes).axes.single { it.tag == "wght" }.defaultValue}")
        val source = Font.Builder(bytes).setFontVariationSettings(arrayOf(
            FontVariationAxis("wght", 90f), FontVariationAxis("wdth", 75f)))
            .setWeight(400).setSlant(FontStyle.FONT_SLANT_UPRIGHT).build()
        val entry = SystemFontInventory(listOf(source)).entries.values.single()
        val sample = "ខ្មែរ កម្ពុជា សួស្តី"
        for (requested in listOf(400, 700)) {
            val expected = direct(source, requested)
            val actual = entry.typeface(requested)
            assertEquals(requested, actual.weight)
            assertFalse(actual.isItalic)
            assertArrayEquals("The declared CSS weight and fvar coordinate use different scales",
                ink(expected, sample), ink(actual, sample, "khmer-preserved-$requested"))
        }
        val forcedMaximum = Font.Builder(bytes).setFontVariationSettings(arrayOf(
            FontVariationAxis("wght", 190f), FontVariationAxis("wdth", 75f)))
            .setWeight(400).setSlant(FontStyle.FONT_SLANT_UPRIGHT).build()
        assertFalse("The default source must not silently become the heaviest axis instance",
            ink(direct(forcedMaximum, 400), sample).contentEquals(ink(entry.typeface(400), sample)))
    }

    private fun fixture(name: String): ByteBuffer {
        val bytes = requireNotNull(javaClass.classLoader?.getResourceAsStream("fonts/$name")) {
            "Robolectric native runtime font fixture is missing: $name"
        }.use { it.readBytes() }
        return ByteBuffer.allocateDirect(bytes.size).apply { put(bytes); rewind() }
    }

    private fun direct(font: Font, weight: Int): Typeface = Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build())
        .setSystemFallback("sans-serif").setStyle(FontStyle(weight, font.style.slant)).build()

    private fun paint(face: Typeface) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = face; textSize = 64f; color = Color.WHITE; textLocales = LocaleList.forLanguageTags("en-US")
    }

    private fun ink(face: Typeface, text: String, evidenceName: String? = null): IntArray {
        val bitmap = Bitmap.createBitmap(1200, 160, Bitmap.Config.ARGB_8888)
        return try {
            val textPaint = paint(face)
            Canvas(bitmap).drawText(text, 16f, 105f, textPaint)
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            // Keep detailed font selection evidence for a failed lifetime regression only.
            if (evidenceName?.startsWith("ttc-repeat-") == true) {
                println("TTC diagnostic api=${Build.VERSION.SDK_INT} name=$evidenceName " +
                    "thread=${Thread.currentThread().name} faceWeight=${face.weight} italic=${face.isItalic} " +
                    "advance=${textPaint.measureText(text)} pixels=${pixels.contentHashCode()}")
                if (Build.VERSION.SDK_INT >= 31) {
                    val glyphs = android.graphics.text.TextRunShaper.shapeTextRun(text, 0, text.length,
                        0, text.length, 0f, 0f, false, textPaint)
                    println((0 until glyphs.glyphCount()).joinToString("; ") { index ->
                        val font = glyphs.getFont(index)
                        val metadata = OpenTypeFontMetadata.read(font.buffer, font.ttcIndex)
                        "${glyphs.getGlyphId(index)}@${glyphs.getGlyphX(index)} " +
                            "${font.file?.name}/${font.ttcIndex}/${metadata.postScriptName}/src${font.sourceIdentifier}"
                    })
                }
            }
            assertTrue("Native fixture must produce visible glyphs", pixels.any { it ushr 24 != 0 })
            if (evidenceName != null) File("build/reports/system-font-inventory/$evidenceName-api${Build.VERSION.SDK_INT}.png").apply {
                parentFile!!.mkdirs()
            }.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            pixels
        } finally { bitmap.recycle() }
    }
}
