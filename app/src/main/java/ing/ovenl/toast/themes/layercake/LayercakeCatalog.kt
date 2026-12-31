package ing.ovenl.toast.themes.layercake

import ing.ovenl.toast.model.*
import ing.ovenl.toast.themes.ThemeFamily
import ing.ovenl.toast.themes.ThemePreset
import java.util.Collections

/** Versioned exact shader recipes. Palette/base are loading/recovery backing, not quantized uniforms. */
object LayercakeCatalog {
    val ids: List<String> = Collections.unmodifiableList(listOf(
        "ink_weather",
        "aurora",
        "velvet_light",
        "silk_current",
        "dune_light",
        "prism_drift",
        "eclipse_halo",
        "chromatic_weave",
        "paper_fold",
        "porcelain_pulse",
        "topographic_drift",
        "lava_lagoon",
        "orbiting_arcs",
        "pentagon_tunnel",
        "swirly_tunnel",
        "synthwave",
))
    fun id(theme: ThemeSnapshot): String? = theme.rendererId.removePrefix("layercake:")
        .takeIf { theme.rendererVersion == 1 && theme.rendererId.startsWith("layercake:") && it in ids }

    /** Family is browsing metadata only: shader/preset IDs and frozen snapshots stay unchanged. */
    private fun family(id: String): ThemeFamily = when (id) {
        "velvet_light", "dune_light", "prism_drift", "porcelain_pulse" -> ThemeFamily.Gradients
        "ink_weather", "chromatic_weave", "paper_fold", "topographic_drift", "pentagon_tunnel", "swirly_tunnel" -> ThemeFamily.Generative
        "aurora", "silk_current", "eclipse_halo", "lava_lagoon", "orbiting_arcs", "synthwave" -> ThemeFamily.AmbientMotion
        else -> error("Unknown native preset family: $id")
    }

    private fun recipe(id: String, name: String, base: Long, text: Long, seed: Long) = ThemePreset(
        "layercake-$id", name, family(id),
        ThemeSnapshot(presetId="layercake-$id",presetVersion=2,rendererId="layercake:$id",rendererVersion=1,
            textColor=text,palette=listOf(base,text),layers=listOf(LayerSpec.Solid(base,1f)),seed=seed,
            motion=MotionSpec(enabled=true,speed=1f)))
    val presets: List<ThemePreset> = Collections.unmodifiableList(listOf(
        recipe("ink_weather", "Ink Weather", 0xFF010105L, 0xFFFFFFFFL, 0L),
        recipe("aurora", "Aurora", 0xFF0B0E0FL, 0xFFFFFFFFL, 0L),
        recipe("velvet_light", "Velvet Light", 0xFF030408L, 0xFFFFFFFFL, 7L),
        recipe("silk_current", "Silk Current", 0xFF02060BL, 0xFFFFFFFFL, 9L),
        recipe("dune_light", "Dune Light", 0xFFFFDEB8L, 0xFF201D25L, 4L),
        recipe("prism_drift", "Prism Drift", 0xFF03050DL, 0xFFFFFFFFL, 21L),
        recipe("eclipse_halo", "Eclipse Halo", 0xFF010203L, 0xFFFFFFFFL, 23L),
        recipe("chromatic_weave", "Chromatic Weave", 0xFF010204L, 0xFFFFFFFFL, 19L),
        recipe("paper_fold", "Paper Fold", 0xFFFCF5E6L, 0xFF201D25L, 17L),
        recipe("porcelain_pulse", "Porcelain Pulse", 0xFFF5EEE6L, 0xFF201D25L, 37L),
        recipe("topographic_drift", "Topographic Drift", 0xFF090C0EL, 0xFFFFFFFFL, 41L),
        recipe("lava_lagoon", "Lava Lagoon", 0xFF150E18L, 0xFFFFFFFFL, 43L),
        recipe("orbiting_arcs", "Orbiting Arcs", 0xFF101315L, 0xFFFFFFFFL, 47L),
        recipe("pentagon_tunnel", "Pentagon Tunnel", 0xFF0F1011L, 0xFFFFFFFFL, 7L),
        recipe("swirly_tunnel", "Swirly Tunnel", 0xFF0A0B0BL, 0xFFFFFFFFL, 7L),
        recipe("synthwave", "Synthwave", 0xFF070218L, 0xFFFFFFFFL, 17L),
    ))
}
