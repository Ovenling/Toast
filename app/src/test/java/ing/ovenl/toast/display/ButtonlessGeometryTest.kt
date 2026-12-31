package ing.ovenl.toast.display

import androidx.compose.ui.geometry.Rect
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.text.effectAllowancePx
import ing.ovenl.toast.themes.ThemeCatalog
import org.junit.Assert.*
import org.junit.Test

/** Preview, preflight, and fullscreen use this same production target policy. */
class ButtonlessGeometryTest {
    @Test fun every_theme_has_equal_top_and_bottom_padding_without_a_vacant_control_strip() {
        for (preset in ThemeCatalog.presets) for (fontScale in listOf(1f, 2f)) {
            val sign = SignSnapshot("00427", preset.snapshot)
            val geometry = DisplayGeometry(Rect(0f, 0f, 640f, 360f), EdgeInsets(0f, 0f, 0f, 0f),
                null, 0, 0, 1f, fontScale)
            val viewport = requireNotNull(displayFitTarget(sign, geometry)).viewport
            val padding = sign.theme.layout.paddingDp.toFloat()
            val expected = geometry.boundsPx.deflate(padding)
            assertEquals("${preset.id}, fontScale=$fontScale: obsolete control strip", expected, viewport.inkLimitRectPx)
            assertEquals(expected.deflate(effectAllowancePx(sign.theme.layout, 1f)), viewport.textRectPx)
        }
    }

    @Test fun rotated_targets_keep_hardware_and_hinge_exclusion_without_reserving_invisible_controls() {
        val sign = SignSnapshot("00427", ThemeCatalog.presets[2].snapshot)
        for (physical in listOf(0, 90, 180, 270)) for (window in listOf(0, 90, 180, 270)) {
            val geometry = DisplayGeometry(Rect(0f, 0f, 1000f, 700f), EdgeInsets(12f, 24f, 18f, 36f),
                Rect(450f, 0f, 470f, 700f), physical, window, 1f, 2f)
            val target = requireNotNull(displayFitTarget(sign, geometry))
            val expected = SafeAreaPolicy.resolveTransformed(target.transform, geometry.insetsPx, geometry.hingePx,
                Rect.Zero, sign.theme.layout.paddingDp.toFloat(), effectAllowancePx(sign.theme.layout, 1f), physical)
            assertEquals("physical=$physical, window=$window", expected, target.viewport)
            val physicalInk = target.transform.logicalToWindow(target.viewport.inkLimitRectPx)
            assertTrue(Rect(12f, 24f, 982f, 664f).encloses(physicalInk))
            assertFalse(physicalInk.overlaps(requireNotNull(geometry.hingePx)))
        }
    }

    @Test fun font_scale_does_not_remove_available_sign_geometry() {
        val sign = SignSnapshot("00427", ThemeCatalog.presets.first { it.id == "starfield" }.snapshot)
        val geometry = DisplayGeometry(Rect(0f, 0f, 240f, 180f), EdgeInsets(0f, 0f, 0f, 0f),
            null, 0, 0, 1f, 1f)
        val viewport = requireNotNull(displayFitTarget(sign, geometry)).viewport
        assertEquals(Rect(16f, 16f, 224f, 164f), viewport.inkLimitRectPx)
        assertEquals(viewport, requireNotNull(displayFitTarget(sign, geometry.copy(fontScale = 2f))).viewport)
    }
}
