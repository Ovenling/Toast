package ing.ovenl.toast.themes

import ing.ovenl.toast.model.*
import java.util.Collections

enum class ThemeFamily { Essentials, Gradients, Generative, TaxiTravel, Halloween, Christmas, Celebration, AmbientMotion, Postcards }
data class ThemePreset(val id: String, val name: String, val family: ThemeFamily, val snapshot: ThemeSnapshot)

/** Labels never enter history identity. */
object ThemeCatalog {
    internal const val CURRENT_PRESET_VERSION = 2
    private const val WHITE = 0xFFFFFFFFL
    private const val BLACK = 0xFF000000L
    private fun gradient(vararg colors: Long, angle: Float = 90f) = LayerSpec.Gradient(
        colors.mapIndexed { i, color -> GradientStop(i.toFloat() / (colors.size - 1), color) }, angle, .5f, .5f, 1f)
    private fun pattern(kind: String, vararg colors: Long, density: Float = .5f, scale: Float = 1f,
                        angle: Float = 0f, softness: Float = .4f) = LayerSpec.Pattern(kind, colors.toList(), density, scale, angle, softness)
    private fun motifs(kind: String, color: Long, count: Int = 24, size: Float = .08f, opacity: Float = .8f) =
        LayerSpec.Motifs(kind, color, size, count, .5f, .5f, opacity)
    private fun recipe(id: String, name: String, family: ThemeFamily, seed: Long, base: Long,
                       text: Long = WHITE, extras: List<LayerSpec> = emptyList(),
                       animated: Boolean = false, speed: Float = .5f, direction: Float = 90f,
                       border: BorderStyle = BorderStyle.None, borderColor: Long = text,
                       renderer: String = "layered", version: Int = CURRENT_PRESET_VERSION) = ThemePreset(id, name, family, ThemeSnapshot(
        presetId = id, presetVersion = version, seed = seed, rendererId = renderer, textColor = text,
        palette = listOf(base, text), layers = listOf(LayerSpec.Solid(base, 1f)) + extras,
        layout = LayoutPreferences(borderWidthDp = if (border == BorderStyle.None) 0 else 2),
        decoration = DecorationSpec(borderStyle = border, borderColor = borderColor),
        motion = MotionSpec(enabled = animated, speed = speed, density = .6f, intensity = .5f, directionDegrees = direction),
    ))
    private val basePresets: List<ThemePreset> = listOf(
        recipe("classic-white-on-black", "Classic White on Black", ThemeFamily.Essentials, 1, BLACK),
        recipe("black-on-white", "Black on White", ThemeFamily.Essentials, 2, WHITE, text = BLACK),
        recipe("amber-board", "Amber Board", ThemeFamily.Essentials, 3, 0xFF171008, text = 0xFFFFBE52, border = BorderStyle.Solid),
        recipe("ocean-blue", "Ocean Blue", ThemeFamily.Essentials, 4, 0xFF073A60, border = BorderStyle.Double, borderColor = 0xFF79D8EF),
        recipe("sunrise", "Sunrise", ThemeFamily.Gradients, 5, 0xFF501F42, extras = listOf(gradient(0xFF501F42, 0xFFC35558, 0xFFFFBA79, angle = 45f))),
        recipe("midnight", "Midnight", ThemeFamily.Gradients, 6, 0xFF080E2C, renderer = "radial", extras = listOf(gradient(0xFF405B92, 0xFF080E2C))),
        recipe("mint-sky", "Mint Sky", ThemeFamily.Gradients, 7, 0xFFD2F2E3, text = 0xFF113C39, extras = listOf(gradient(0xFFD2F2E3, 0xFF74BFD0, angle = 135f))),
        recipe("berry-glow", "Berry Glow", ThemeFamily.Gradients, 8, 0xFF340D3F, renderer = "radial", extras = listOf(gradient(0xFF9A427D, 0xFF340D3F))),
        recipe("soft-waves", "Soft Waves", ThemeFamily.Generative, 9, 0xFF0B3442, extras = listOf(pattern("waves", 0xFF27697A, 0xFF569C99))),
        recipe("contour-lines", "Contour Lines", ThemeFamily.Generative, 10, 0xFF102D29, extras = listOf(pattern("contours", 0xFF69A595, 0xFF417966, density = .7f))),
        recipe("paper-grain", "Paper Grain", ThemeFamily.Generative, 11, 0xFFF0E7D2, text = 0xFF322C23, extras = listOf(pattern("grain", 0xFF988A70, 0xFFC8BCA5, density = .85f, softness = .7f))),
        recipe("seeded-mosaic", "Seeded Mosaic", ThemeFamily.Generative, 12, 0xFF1D2347, extras = listOf(pattern("mosaic", 0xFF45568F, 0xFF8477A9, 0xFF317785))),
        recipe("taxi-yellow", "Taxi Yellow", ThemeFamily.TaxiTravel, 13, 0xFFFFCF24, text = BLACK, border = BorderStyle.Solid),
        recipe("checker-cab", "Checker Cab", ThemeFamily.TaxiTravel, 14, 0xFFFFD95E, text = 0xFF211A08, version = 3,
            extras = listOf(pattern("loop-checker", 0xFFFFD95E, 0xFFE9B936, density = .55f, softness = 0f))),
        recipe("night-pickup", "Night Pickup", ThemeFamily.TaxiTravel, 16, 0xFF111D35, text = 0xFFA8F2EF, extras = listOf(gradient(0xFF111D35, 0xFF18495A, angle = 20f)), border = BorderStyle.Double),
        recipe("pumpkin-night", "Pumpkin Night", ThemeFamily.Halloween, 17, 0xFF21112F, extras = listOf(motifs("pumpkin", 0xFFF68A35, 14, .1f))),
        recipe("friendly-ghosts", "Friendly Ghosts", ThemeFamily.Halloween, 18, 0xFF382659, extras = listOf(motifs("ghost", 0xFFD9D6EB, 16, .075f))),
        recipe("cobweb-corners", "Cobweb Corners", ThemeFamily.Halloween, 19, 0xFF1A1328, extras = listOf(motifs("cobweb", 0xFFB8A9D1, 4, .3f))),
        recipe("haunted-mist", "Haunted Mist", ThemeFamily.Halloween, 20, 0xFF20182F, extras = listOf(pattern("mist", 0xFF665B79, 0xFF473B62, softness = .8f)), animated = true, direction = 0f),
        recipe("evergreen", "Evergreen", ThemeFamily.Christmas, 21, 0xFF10382D, extras = listOf(motifs("evergreen", 0xFF639577, 18, .12f))),
        recipe("candy-cane", "Candy Cane", ThemeFamily.Christmas, 22, 0xFFFFF1E5, text = 0xFF59172B, version = 3,
            extras = listOf(pattern("loop-lines", 0xFFF1C5CF, 0xFFF9DBDF, density = .4f, scale = 1.2f, angle = 315f, softness = 0f))),
        recipe("snowfall", "Snowfall", ThemeFamily.Christmas, 23, 0xFF173C59, extras = listOf(motifs("snow", 0xFFF3FAFF, 48, .025f)), animated = true, speed = .4f),
        recipe("warm-lights", "Warm Lights", ThemeFamily.Christmas, 24, 0xFF302116, extras = listOf(motifs("lights", 0xFFFFCB70, 32, .035f)), animated = true, direction = 0f, speed = .25f),
        recipe("confetti", "Confetti", ThemeFamily.Celebration, 25, 0xFF292044, extras = listOf(motifs("confetti", 0xFFFFBA77, 48, .035f)), animated = true),
        recipe("party-ribbon", "Party Ribbon", ThemeFamily.Celebration, 26, 0xFF47234B, extras = listOf(pattern("ribbons", 0xFFA85A88, 0xFFE2989B, angle = 20f))),
        recipe("firework-glow", "Firework Glow", ThemeFamily.Celebration, 27, 0xFF111D38, extras = listOf(motifs("firework", 0xFFF4AE70, 8, .2f))),
        recipe("festival-lights", "Festival Lights", ThemeFamily.Celebration, 28, 0xFF152F37, extras = listOf(motifs("lights", 0xFF8DDAC0, 36, .04f)), animated = true, direction = 180f, speed = .3f),
        recipe("aurora-drift", "Aurora Drift", ThemeFamily.AmbientMotion, 29, 0xFF091F32, extras = listOf(pattern("aurora", 0xFF368D82, 0xFF656CAA, 0xFF73B696, softness = .7f)), animated = true, direction = 0f),
        recipe("gradient-flow", "Gradient Flow", ThemeFamily.AmbientMotion, 30, 0xFF202344, extras = listOf(gradient(0xFF3C3966, 0xFF347E88, 0xFF997C99, angle = 30f)), animated = true, direction = 40f),
        recipe("floating-bubbles", "Floating Bubbles", ThemeFamily.AmbientMotion, 31, 0xFF11394C, extras = listOf(motifs("bubble", 0xFF7ACAD4, 28, .09f, .55f)), animated = true, direction = 270f, speed = .3f),
        recipe("starfield", "Starfield", ThemeFamily.AmbientMotion, 32, 0xFF090E24, extras = listOf(motifs("star", 0xFFD6DFFF, 64, .015f)), animated = true, direction = 210f, speed = .2f),
    )
    val presets: List<ThemePreset> = Collections.unmodifiableList(
        basePresets + ing.ovenl.toast.themes.layercake.LayercakeCatalog.presets +
            ExpandedThemeCatalog.presets + LoopingThemeCatalog.presets + PostcardCatalog.presets
    )
    val classic: ThemeSnapshot get() = presets.first().snapshot
    /** Scattered objects can move on selection; Cobweb Corners intentionally keeps its four
     * corner anchors. Eligibility comes from the recipe, never a caller-provided preset ID.
     */
    internal fun variesPlacement(preset: ThemePreset): Boolean = preset.snapshot.layers.any {
        it is LayerSpec.Motifs && it.kind != "cobweb"
    }
    /** Scattered-object layouts vary by seed on selection. Every other property must still match:
     * retaining a preset ID alone never turns a customized snapshot into a catalog preset.
     */
    fun matches(preset: ThemePreset, theme: ThemeSnapshot): Boolean = preset.snapshot == theme ||
        (variesPlacement(preset) && preset.snapshot == theme.copy(seed = preset.snapshot.seed))
    /** Only the deliberate scattered-object seed variation is excluded from Custom detection. */
    fun nameOf(theme: ThemeSnapshot): String? = presets.firstOrNull { matches(it, theme) }?.name
}
