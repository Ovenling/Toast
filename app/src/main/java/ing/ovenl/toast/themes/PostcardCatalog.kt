package ing.ovenl.toast.themes

import ing.ovenl.toast.model.GradientStop
import ing.ovenl.toast.model.LayerSpec
import ing.ovenl.toast.model.MotionSpec
import ing.ovenl.toast.model.ThemeSnapshot

/** Each scene is an editable pattern over a sky gradient. The pattern kind travels
 * with the saved layer even when the user moves it to another theme. */
internal object PostcardCatalog {
    private fun scene(id: String, name: String, seed: Long, text: Long, sky: Long, horizon: Long,
                      inks: List<Long>, speed: Float? = null, direction: Float = 0f) =
        ThemePreset(id, name, ThemeFamily.Postcards, ThemeSnapshot(
            presetId = id, presetVersion = ThemeCatalog.CURRENT_PRESET_VERSION, seed = seed,
            textColor = text, palette = listOf(sky, text),
            layers = listOf(
                LayerSpec.Solid(sky, 1f),
                LayerSpec.Gradient(listOf(GradientStop(0f, sky), GradientStop(1f, horizon)), 90f, .5f, .5f, .55f),
                LayerSpec.Pattern(id, inks, .7f, 1f, 0f, 0f),
            ),
            motion = MotionSpec(enabled = speed != null, speed = speed ?: .5f, density = 1f,
                intensity = .75f, directionDegrees = direction),
        ))

    val presets = listOf(
        scene("alpine-glow", "Alpine Glow", 4001, 0xFF17132C, 0xFFFFC6BC, 0xFFFFF1D1,
            listOf(0xFFFFFFF0, 0xFFF2AD95, 0xFFD99289, 0xFFAB89A1, 0xFF8392AC)),
        scene("red-mesa", "Red Mesa", 4002, 0xFFFFFCF1, 0xFF39182E, 0xFFAD4632,
            listOf(0xFFBB4D23, 0xFFA73A29, 0xFF702036, 0xFF441633, 0xFF250E24)),
        scene("blue-hour", "Blue Hour", 4004, 0xFFFFFAEE, 0xFF111743, 0xFF5F4382,
            listOf(0xFFA74F23, 0xFF694980, 0xFF3E3874, 0xFF272556, 0xFF101430)),
        scene("lemon-grove", "Lemon Grove", 4005, 0xFF172A25, 0xFFFFF5CA, 0xFFFFE5AE,
            listOf(0xFFFFD24B, 0xFFFFA742, 0xFF82B781, 0xFF72A69A, 0xFFFFFBE1)),
        scene("harbor-lights", "Harbor Lights", 4006, 0xFFFFFCED, 0xFF101A3D, 0xFF425980,
            listOf(0xFF964E30, 0xFF305977, 0xFF1D435D, 0xFF0C1631, 0xFF67435D), speed = .55f, direction = 0f),
        scene("sky-lanterns", "Sky Lanterns", 4007, 0xFFFFFAEE, 0xFF200F33, 0xFF90384A,
            listOf(0xFFB25131, 0xFFA82F32, 0xFF73335B, 0xFF4A2046, 0xFF210E2D), speed = .47f, direction = 270f),
        scene("meteor-lake", "Meteor Lake", 4008, 0xFFF4FFF9, 0xFF090D2E, 0xFF304579,
            listOf(0xFF246888, 0xFF44437D, 0xFF211B50, 0xFF0C1330, 0xFF28637E), speed = .76f, direction = 143f),
        scene("cloud-nine", "Cloud Nine", 4009, 0xFF202039, 0xFF90CFF2, 0xFFFFE7D4,
            listOf(0xFFFFFAF3, 0xFFB6DDF1, 0xFFF09184, 0xFFFFC060, 0xFF9392C4), speed = .42f, direction = 0f),
        scene("firefly-fen", "Firefly Fen", 4010, 0xFFFCFFEB, 0xFF052732, 0xFF126059,
            listOf(0xFF82691E, 0xFF32654C, 0xFF174940, 0xFF04292D, 0xFF03191E), speed = .5f, direction = 15f),
    )
}
