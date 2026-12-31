package ing.ovenl.toast.themes

import org.junit.Assert.*
import org.junit.Test

class SeasonalThemeCatalogTest {
    @Test fun removed_recipes_are_absent_but_current_customization_motifs_remain_available() {
        val removed = setOf("bunting-party", "holly-garland", "arrivals-board", "compass-bearing", "prism-split",
            "moonlit-cats", "witching-hour", "spider-silk", "ornament-waltz", "gingerbread-kitchen", "sleigh-bells", "rice-terraces")
        assertTrue(ThemeCatalog.presets.none { it.id in removed })
        assertTrue(ThemeControls.motifKinds.containsAll(listOf("cat", "witch-hat", "spider", "ornament", "gingerbread", "bells")))
    }
}
