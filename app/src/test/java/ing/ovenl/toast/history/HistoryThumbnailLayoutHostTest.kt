package ing.ovenl.toast.history

import android.content.Context
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.FontResolution
import ing.ovenl.toast.text.FontResolver
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HistoryThumbnailLayoutHostTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val measurer = TextMeasurer(createFontFamilyResolver(context), Density(1f), LayoutDirection.Ltr)
    private fun fit(sign: SignSnapshot): HistoryThumbnailLayout {
        val face = FontResolver(context).resolveForLayout(sign.theme.typography) as FontResolution.Ready
        return measureHistoryThumbnail(sign, measurer, face.fontFamily, Rect(0f, 0f, 640f, 387f))
    }

    @Test fun entire_multiline_message_fits_without_ellipsis_or_changing_saved_text() {
        val message = (1..12).joinToString("\n") { "Line $it: Hello world" }
        val sign = SignSnapshot(message, ThemeSnapshot())
        val result = fit(sign)
        assertEquals(message, result.text.layoutInput.text.text)
        assertFalse(result.text.didOverflowWidth)
        assertFalse(result.text.didOverflowHeight)
        assertEquals(message, sign.message)
        assertTrue(result.origin.y >= result.textRect.top)
        assertTrue(result.origin.y + result.text.size.height <= result.textRect.bottom)
    }

    @Test fun thumbnail_preserves_serif_weight_direction_alignment_and_effect_allowance() {
        val theme = ThemeSnapshot(
            typography = Typography(fontId = "serif", weight = 400, direction = TextDirection.Rtl,
                letterSpacingEm = .05f, lineHeightEm = 1.4f),
            layout = LayoutPreferences(horizontal = HorizontalAlignment.End, vertical = VerticalAlignment.Bottom,
                paddingDp = 24, outlineWidthDp = 2, shadowRadiusDp = 3, borderWidthDp = 2),
        )
        val result = fit(SignSnapshot("مرحبا بالعالم", theme))
        assertEquals(androidx.compose.ui.text.font.FontWeight.Normal, result.text.layoutInput.style.fontWeight)
        assertEquals(androidx.compose.ui.text.style.TextDirection.Rtl, result.text.layoutInput.style.textDirection)
        assertEquals(androidx.compose.ui.text.style.TextAlign.End, result.text.layoutInput.style.textAlign)
        assertEquals(37f, result.textRect.left, 0f)
        assertEquals(result.textRect.bottom, result.origin.y + result.text.size.height, .01f)
        assertEquals(2f, result.effects.outlinePx, 0f)
        assertEquals(3f, result.effects.shadowRadiusPx, 0f)
    }

    @Test fun short_message_only_protects_its_letters_so_theme_motifs_remain_visible() {
        val result = fit(SignSnapshot("I", ThemeSnapshot()))
        assertTrue(result.textBounds.width < result.textRect.width / 2f)
        assertTrue(result.textBounds.left > result.textRect.left)
        assertTrue(result.textBounds.right < result.textRect.right)
    }

    @Test fun indivisible_wide_ligature_stays_inside_thumbnail_text_area() {
        val result = fit(SignSnapshot("\uFDFD", ThemeSnapshot()))
        assertEquals(1, result.text.getLineEnd(result.text.lineCount - 1, visibleEnd = false))
        for (line in 0 until result.text.lineCount) {
            assertTrue(result.text.getLineLeft(line) >= 0f)
            assertTrue(result.text.getLineRight(line) <= result.textRect.width)
        }
    }
}
