package ing.ovenl.toast.themes

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class RgbaColorTest {
    @Test fun rgba_shorthand_expands_each_channel_with_alpha_last() {
        assertEquals(0xDDAABBCCL, RgbaColor.parse("#AbCd"))
        assertEquals(0x8811AA33L, RgbaColor.parse("1a38"))
        assertEquals(0x00000000L, RgbaColor.parse("#0000"))
        assertEquals(0xFFFFFFFFL, RgbaColor.parse("ffff"))
    }

    @Test fun full_rgba_moves_only_alpha_to_the_android_high_byte() {
        assertEquals(0x78123456L, RgbaColor.parse("#12345678"))
        assertEquals(0x8034ABCDL, RgbaColor.parse("34aBcD80"))
        assertEquals(0x00123456L, RgbaColor.parse("#12345600"))
    }

    @Test fun six_digit_rgb_is_an_opaque_convenience() {
        assertEquals(0xFF12AB34L, RgbaColor.parse("#12aB34"))
        assertEquals(0xFF000000L, RgbaColor.parse("000000"))
    }

    @Test fun invalid_or_partial_hex_is_rejected_without_trimming_or_signs() {
        for (text in listOf("", "#", "#1", "#12", "bad", "#123", "#12345", "#1234567",
            "#123456789", "##1234", "-123456", "+123456", "123g", "0x1234", " #1234", "#1234 ")) {
            assertNull("Must reject '$text'", RgbaColor.parse(text))
        }
    }

    @Test fun format_always_uses_eight_uppercase_rgba_digits_including_zero_alpha() {
        assertEquals("#12345678", RgbaColor.format(0x78123456L))
        assertEquals("#ABCDEF00", RgbaColor.format(0x00ABCDEFL))
        assertEquals("#000000FF", RgbaColor.format(0xFF000000L))
        assertEquals("#00000000", RgbaColor.format(0L))
    }

    @Test fun random_format_and_parse_round_trip_all_argb_channels_exactly() {
        val random = Random(913)
        repeat(4096) {
            val argb = random.nextLong(0x1_0000_0000L)
            val rgba = RgbaColor.format(argb)
            assertEquals(9, rgba.length)
            assertEquals(argb, RgbaColor.parse(rgba))
            assertEquals((argb shr 24) and 255, rgba.substring(7, 9).toLong(16))
            assertEquals((argb shr 16) and 255, rgba.substring(1, 3).toLong(16))
            assertEquals((argb shr 8) and 255, rgba.substring(3, 5).toLong(16))
            assertEquals(argb and 255, rgba.substring(5, 7).toLong(16))
        }
    }

    @Test fun draft_initializes_exact_color_and_hsv_without_losing_transparency() {
        val draft = ColorPickerDraft.fromColor(0x330080FFL)
        assertEquals(0x330080FFL, draft.argb)
        assertEquals("#0080FF33", draft.hex)
        assertEquals(209.88235f, draft.hue, .0001f)
        assertEquals(1f, draft.saturation, 0f)
        assertEquals(1f, draft.value, 0f)
        assertTrue(draft.isValid)
    }

    @Test fun partial_hex_preserves_exact_typing_and_last_valid_color_and_hsv() {
        val before = ColorPickerDraft.fromColor(0x80123456L)
        for (text in listOf("", "#", "#1", "#12", "#123", "#12345", "#1234567", "#oops")) {
            val draft = before.editHex(text)
            assertEquals(text, draft.hex)
            assertFalse(draft.isValid)
            assertEquals(before.argb, draft.argb)
            assertEquals(before.hue, draft.hue, 0f)
            assertEquals(before.saturation, draft.saturation, 0f)
            assertEquals(before.value, draft.value, 0f)
        }
    }

    @Test fun valid_hex_keeps_typed_case_and_shorthand_while_synchronizing_hsv() {
        val draft = ColorPickerDraft.fromColor(0xFFFFFFFFL).editHex("#0f08")
        assertEquals("#0f08", draft.hex)
        assertEquals(0x8800FF00L, draft.argb)
        assertEquals(120f, draft.hue, 0f)
        assertEquals(1f, draft.saturation, 0f)
        assertEquals(1f, draft.value, 0f)
        assertTrue(draft.isValid)
    }

    @Test fun hue_saturation_value_and_plane_changes_keep_the_exact_alpha_byte() {
        val random = Random(451)
        repeat(256) { alpha ->
            val draft = ColorPickerDraft.fromColor((alpha.toLong() shl 24) or 0x336699L)
                .withHue(random.nextFloat() * 360f)
                .withSaturation(random.nextFloat())
                .withValue(random.nextFloat())
                .withSaturationValue(random.nextFloat(), random.nextFloat())
            assertEquals(alpha.toLong(), draft.argb shr 24)
            assertEquals(draft.argb, RgbaColor.parse(draft.hex))
        }
    }

    @Test fun alpha_changes_preserve_exact_rgb_and_hsv_even_for_black() {
        val draft = ColorPickerDraft.fromColor(0xFF0080FFL).withValue(0f).withHue(217f)
        val half = draft.withAlpha(.5f)
        assertEquals(0x80000000L, half.argb)
        assertEquals(draft.hue, half.hue, 0f)
        assertEquals(draft.saturation, half.saturation, 0f)
        assertEquals(draft.value, half.value, 0f)
        assertEquals(0x00000000L, half.withAlpha(0f).argb)
        assertEquals(0xFF000000L, half.withAlpha(1f).argb)
    }

    @Test fun saturation_and_value_sliders_retain_latent_hue_and_saturation() {
        val blue = ColorPickerDraft.fromColor(0x610000FFL)
        val gray = blue.withSaturation(0f)
        assertEquals(240f, gray.hue, 0f)
        assertEquals(blue.argb, gray.withSaturation(1f).argb)
        val black = blue.withValue(0f).withHue(120f)
        assertEquals(1f, black.saturation, 0f)
        assertEquals(0x6100FF00L, black.withValue(1f).argb)
    }

    @Test fun hex_gray_and_black_keep_a_useful_latent_hue() {
        val blue = ColorPickerDraft.fromColor(0x610000FFL)
        val gray = blue.editHex("#80808061")
        assertEquals(240f, gray.hue, 0f)
        assertEquals(0f, gray.saturation, 0f)
        assertEquals(0x61000080L, gray.withSaturation(1f).argb)
        val black = blue.editHex("#00000061")
        assertEquals(240f, black.hue, 0f)
        assertEquals(1f, black.saturation, 0f)
        assertEquals(blue.argb, black.withValue(1f).argb)
    }

    @Test fun mixed_edits_recover_from_partial_input_and_keep_all_controls_synchronized() {
        val initial = ColorPickerDraft.fromColor(0xFFFFFFFFL)
        val draft = initial.editHex("#f008").editHex("#12")
            .withHue(120f).withSaturationValue(.5f, .8f).withAlpha(.25f)
        assertEquals(0x4066CC66L, draft.argb)
        assertEquals("#66CC6640", draft.hex)
        assertTrue(draft.isValid)
        assertEquals(120f, draft.hue, 0f)
        assertEquals(.5f, draft.saturation, 0f)
        assertEquals(.8f, draft.value, 0f)
        assertEquals(0xFFFFFFFFL, initial.argb)
        val selected = draft.withColor(0x00204060L)
        assertEquals(0x00204060L, selected.argb)
        assertEquals("#20406000", selected.hex)
        assertEquals(210f, selected.hue, .0001f)
        assertEquals(2f / 3f, selected.saturation, .0001f)
        assertEquals(96f / 255f, selected.value, .0001f)
    }

    @Test fun random_hsv_round_trip_and_opacity_only_edits_leave_rgb_exact() {
        val random = Random(320)
        repeat(4096) {
            val argb = random.nextLong(0x1_0000_0000L)
            val draft = ColorPickerDraft.fromColor(argb)
            assertEquals(argb, draft.withHue(draft.hue).argb)
            assertEquals(argb, draft.withSaturation(draft.saturation).argb)
            assertEquals(argb, draft.withValue(draft.value).argb)
            assertEquals(argb, draft.withSaturationValue(draft.saturation, draft.value).argb)
            assertEquals(argb, draft.withAlpha((argb shr 24).toFloat() / 255f).argb)
        }
    }

    @Test fun hue_selects_the_full_spectrum_and_wraps_at_the_end() {
        val red = ColorPickerDraft.fromColor(0x73FF0000L)
        for ((hue, rgb) in listOf(0f to 0xFF0000L, 30f to 0xFF8000L,
            60f to 0xFFFF00L, 120f to 0x00FF00L, 180f to 0x00FFFFL,
            240f to 0x0000FFL, 300f to 0xFF00FFL, 360f to 0xFF0000L)) {
            assertEquals("Hue $hue", 0x73000000L or rgb, red.withHue(hue).argb)
        }
    }

    @Test fun channel_controls_clamp_finite_values_and_ignore_nonfinite_input() {
        val draft = ColorPickerDraft.fromColor(0xFFFF0000L)
        assertEquals(360f, draft.withHue(400f).hue, 0f)
        assertEquals(0f, draft.withHue(-1f).hue, 0f)
        assertEquals(1f, draft.withSaturation(2f).saturation, 0f)
        assertEquals(0f, draft.withValue(-1f).value, 0f)
        assertEquals(0x00FF0000L, draft.withAlpha(-1f).argb)
        assertEquals(0xFFFF0000L, draft.withAlpha(2f).argb)
        assertEquals(draft, draft.withHue(Float.NaN))
        assertEquals(draft, draft.withSaturation(Float.POSITIVE_INFINITY))
        assertEquals(draft, draft.withValue(Float.NEGATIVE_INFINITY))
        assertEquals(draft, draft.withAlpha(Float.NaN))
        assertEquals(draft, draft.withSaturationValue(.5f, Float.NaN))
    }
}
