package ing.ovenl.toast.themes

import ing.ovenl.toast.model.*
import java.util.Collections

/** Six append-only, deliberately simple, continuously translating Canvas backgrounds. */
internal object LoopingThemeCatalog {
    private const val TEXT = 0xFFF6F4EEL
    private fun recipe(id: String, name: String, seed: Long, base: Long, colors: List<Long>,
                       kind: String, angle: Float = 0f, direction: Float = 90f) = ThemePreset(
        id, name, ThemeFamily.AmbientMotion, ThemeSnapshot(
            presetId = id, presetVersion = ThemeCatalog.CURRENT_PRESET_VERSION, seed = seed,
            textColor = TEXT, palette = listOf(base, TEXT),
            layers = listOf(LayerSpec.Solid(base, 1f), LayerSpec.Pattern(kind, colors, .6f, 1f, angle, .12f)),
            motion = MotionSpec(true, .5f, 1f, .5f, direction),
        ))
    val presets: List<ThemePreset> = Collections.unmodifiableList(listOf(
        recipe("horizontal-drift", "Horizontal Drift", 2001, 0xFF112038, listOf(0xFF253751, 0xFF1B2D47), "loop-lines"),
        recipe("vertical-drift", "Vertical Drift", 2002, 0xFF10302F, listOf(0xFF1D4945, 0xFF183D39), "loop-lines", angle = 90f, direction = 180f),
        recipe("diagonal-drift", "Diagonal Drift", 2003, 0xFF321D37, listOf(0xFF513452, 0xFF422A48), "loop-lines", angle = 315f, direction = 45f),
        recipe("checker-glide", "Checker Glide", 2004, 0xFF1D2143, listOf(0xFF363C61, 0xFF292F53), "loop-checker", direction = 0f),
        recipe("crosshatch-drift", "Crosshatch Drift", 2005, 0xFF182A36, listOf(0xFF354957, 0xFF293D4B), "loop-grid", angle = 45f, direction = 45f),
        recipe("dot-matrix", "Dot Matrix", 2006, 0xFF102B24, listOf(0xFF315147, 0xFF244137), "loop-dots"),
    ))
}
