package ing.ovenl.toast.themes

import ing.ovenl.toast.model.*
import java.util.Collections

/** Append-only original Canvas compositions. IDs, seeds and recipes are persisted identity. */
internal object ExpandedThemeCatalog {
    private const val WHITE = 0xFFF6F4EEL

    private fun gradient(vararg stops: Pair<Float, Long>, angle: Float = 90f,
                         x: Float = .5f, y: Float = .5f, scale: Float = 1f) =
        LayerSpec.Gradient(stops.map { GradientStop(it.first, it.second) }, angle, x, y, scale)

    private fun pattern(kind: String, vararg colors: Long, density: Float = .45f,
                        scale: Float = 1f, angle: Float = 0f, softness: Float = .55f) =
        LayerSpec.Pattern(kind, colors.toList(), density, scale, angle, softness)

    private fun motifs(kind: String, color: Long, count: Int, size: Float,
                       opacity: Float = .65f, x: Float = .5f, y: Float = .5f) =
        LayerSpec.Motifs(kind, color, size, count, x, y, opacity)

    private fun recipe(id: String, name: String, family: ThemeFamily, seed: Long, base: Long,
                       extras: List<LayerSpec>, text: Long = WHITE, renderer: String = "layered",
                       animated: Boolean = false, speed: Float = .3f, direction: Float = 0f) =
        ThemePreset(id, name, family, ThemeSnapshot(
            presetId = id, presetVersion = ThemeCatalog.CURRENT_PRESET_VERSION,
            rendererId = renderer, rendererVersion = 1, seed = seed, textColor = text,
            palette = listOf(base, text), layers = listOf(LayerSpec.Solid(base, 1f)) + extras,
            motion = MotionSpec(enabled = animated, speed = speed, density = .75f,
                intensity = .4f, directionDegrees = direction),
        ))

    val presets: List<ThemePreset> = Collections.unmodifiableList(listOf(
        recipe("blueprint-grid", "Blueprint Grid", ThemeFamily.Essentials, 1001, 0xFF071D2D,
            extras = listOf(
                pattern("grid", 0xFF3F6F86, 0xFF285064, density = .55f, scale = .85f, softness = .68f),
                pattern("grid", 0xFF326779, density = .12f, scale = 2.3f, softness = .8f),
            ), text = 0xFFE6F5F4),
        recipe("linen-ledger", "Linen Ledger", ThemeFamily.Essentials, 1002, 0xFFF2EADD,
            extras = listOf(
                pattern("weave", 0xFFBCAB8D, 0xFFDED2BC, density = .64f, scale = .75f, softness = .74f),
                pattern("grain", 0xFFB9A98F, density = .5f, scale = .7f, softness = .85f),
            ), text = 0xFF302C27),
        recipe("ivory-corners", "Ivory Corners", ThemeFamily.Essentials, 1003, 0xFFF5F0E4,
            extras = listOf(pattern("brackets", 0xFF9F957B, 0xFFCABEAA,
                density = .22f, scale = 1.25f, softness = .64f)), text = 0xFF282D2B),

        recipe("opal-pools", "Opal Pools", ThemeFamily.Gradients, 1004, 0xFFF7F0E9,
            extras = listOf(
                gradient(0f to 0xD0B9D7D0, 1f to 0x00B9D7D0, x = .05f, y = .18f, scale = 1.05f),
                gradient(0f to 0xC7D6B8D5, 1f to 0x00D6B8D5, x = .97f, y = .28f, scale = .9f),
                gradient(0f to 0xB3ECD3A9, 1f to 0x00ECD3A9, x = .5f, y = 1f, scale = .85f),
            ), text = 0xFF2F303D, renderer = "radial"),
        recipe("ember-rim", "Ember Rim", ThemeFamily.Gradients, 1005, 0xFF211018,
            extras = listOf(gradient(0f to 0xFF140C20, .38f to 0xFF271325,
                .66f to 0xFF633342, .8f to 0xFF834434, 1f to 0xFF271225,
                x = .4f, y = .35f, scale = 1.05f)), text = 0xFFFFECDD, renderer = "radial"),
        recipe("truchet-garden", "Truchet Garden", ThemeFamily.Generative, 1007, 0xFF102922,
            extras = listOf(pattern("truchet", 0xFF53816B, 0xFF345E51,
                density = .55f, scale = 1.25f, softness = .52f))),
        recipe("circuit-loom", "Circuit Loom", ThemeFamily.Generative, 1008, 0xFF0E1B2E,
            extras = listOf(pattern("circuits", 0xFF35677B, 0xFF4E517D, 0xFF426C67,
                density = .72f, scale = .8f, softness = .52f))),
        recipe("petal-lattice", "Petal Lattice", ThemeFamily.Generative, 1009, 0xFF321C37,
            extras = listOf(pattern("rosettes", 0xFF76506F, 0xFF8B5D70,
                density = .48f, scale = 1.15f, angle = 15f, softness = .62f))),

        recipe("runway-lights", "Runway Lights", ThemeFamily.TaxiTravel, 1010, 0xFF0B1829,
            extras = listOf(pattern("runway", 0xFF567581, 0xFF8F835C, 0xFF284455,
                density = .42f, scale = 1f, softness = .42f)), text = 0xFFF0F5E9),
        recipe("metro-lines", "Metro Lines", ThemeFamily.TaxiTravel, 1011, 0xFF182831,
            extras = listOf(
                pattern("grid", 0xFF34434A, density = .38f, scale = .75f, softness = .82f),
                pattern("circuits", 0xFF85704C, 0xFF427C7A, 0xFF885D63,
                    density = .18f, scale = 1.8f, angle = 0f, softness = .45f),
            )),
        recipe("bat-roost", "Bat Roost", ThemeFamily.Halloween, 1013, 0xFF251831,
            extras = listOf(
                gradient(0f to 0xFF59435F, .17f to 0xFF59435F, .19f to 0xFF30203E,
                    1f to 0xFF251831, x = .84f, y = .17f, scale = .95f),
                motifs("bat", 0xFF8E709B, 17, .15f, .55f),
            ), text = 0xFFF5E9D6, renderer = "radial"),
        recipe("bubbling-brew", "Bubbling Brew", ThemeFamily.Halloween, 1014, 0xFF112C2B,
            extras = listOf(
                motifs("potion", 0xFF80AD76, 14, .16f, .57f),
                motifs("bubble", 0xFF6DADA1, 18, .04f, .42f),
            ), text = 0xFFEFF5D9),
        recipe("candle-crypt", "Candle Crypt", ThemeFamily.Halloween, 1015, 0xFF261B2D,
            extras = listOf(
                pattern("mist", 0xFF58425E, 0xFF47364F, density = .2f, scale = 1.4f, softness = .8f),
                motifs("candle", 0xFFB5956F, 12, .16f, .62f),
            ), text = 0xFFFFF0D7, animated = true, speed = .14f, direction = 0f),

        recipe("present-parade", "Present Parade", ThemeFamily.Christmas, 1017, 0xFF3D1D35,
            extras = listOf(
                pattern("candy", 0xFF542C44, 0xFF4A263F, density = .24f, scale = 1.3f, angle = 35f, softness = .78f),
                motifs("gift", 0xFFC79880, 17, .17f, .62f),
            ), text = 0xFFFFF1DC),
        recipe("winter-tapestry", "Winter Tapestry", ThemeFamily.Christmas, 1018, 0xFF203744,
            extras = listOf(
                pattern("weave", 0xFF476470, 0xFF344D5B, density = .72f, scale = .65f, softness = .72f),
                motifs("evergreen", 0xFF6E9297, 17, .12f, .48f),
                motifs("snow", 0xFFA9C0CB, 22, .03f, .48f),
            )),

        recipe("balloon-parade", "Balloon Parade", ThemeFamily.Celebration, 1019, 0xFF37253F,
            extras = listOf(
                motifs("balloon", 0xFFBD869C, 14, .16f, .58f),
                motifs("balloon", 0xFFAA986F, 9, .1f, .56f),
            ), animated = true, speed = .18f, direction = 270f),
        recipe("gilded-medallions", "Gilded Medallions", ThemeFamily.Celebration, 1021, 0xFF26262D,
            extras = listOf(
                pattern("rosettes", 0xFF81704C, 0xFF665B48, density = .15f, scale = 2.1f, angle = 30f, softness = .65f),
                motifs("star", 0xFFBEAC7C, 15, .04f, .6f),
                motifs("confetti", 0xFF8A765C, 12, .02f, .55f),
            ), text = 0xFFFFF2D1),

        recipe("rain-on-glass", "Rain on Glass", ThemeFamily.AmbientMotion, 1022, 0xFF0F2434,
            extras = listOf(
                gradient(0f to 0xFF102B3E, 1f to 0xFF0E1D2D, angle = 105f),
                pattern("rain", 0xFF5C8C9A, 0xFF385B70, density = .6f, scale = .95f, angle = 14f, softness = .62f),
            ), animated = true, speed = .38f, direction = 100f),
        recipe("kinetic-lattice", "Kinetic Lattice", ThemeFamily.AmbientMotion, 1023, 0xFF162A35,
            extras = listOf(
                pattern("truchet", 0xFF366775, 0xFF465B7C, density = .22f, scale = 2.1f, angle = 20f, softness = .65f),
                pattern("rosettes", 0xFF40646F, density = .5f, scale = .7f, angle = 0f, softness = .85f),
            ), animated = true, speed = .32f, direction = 35f),
        recipe("velvet-current", "Velvet Current", ThemeFamily.AmbientMotion, 1024, 0xFF28253E,
            extras = listOf(
                pattern("weave", 0xFF504669, 0xFF3E435B, density = .68f, scale = 1.4f, angle = 28f, softness = .8f),
                pattern("waves", 0xFF6A567A, 0xFF416675, density = .12f, scale = 1.8f, angle = 15f, softness = .75f),
            ), animated = true, speed = .3f, direction = 15f),
    ))
}
