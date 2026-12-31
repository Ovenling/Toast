package ing.ovenl.toast.themes

import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.ComposeTestRule

/** Compact browser headers scroll into place; normal portrait/landscape headers are fixed. */
internal fun ComposeTestRule.revealThemeFilters() {
    if(onAllNodesWithTag("theme-browser-content").fetchSemanticsNodes().isNotEmpty())
        onNodeWithTag("theme-browser-content").performScrollToNode(hasTestTag("theme-filters"))
    onNodeWithTag("theme-filters").assertIsDisplayed()
}

/** Menu controls are separate from selection, in the same row. */
internal fun ComposeTestRule.openThemeMenu(id:String) {
    if(onAllNodesWithTag("theme-browser-content").fetchSemanticsNodes().isNotEmpty())
        onNodeWithTag("theme-browser-content").performScrollToNode(hasTestTag("theme-menu-$id"))
    onNodeWithTag("theme-menu-$id").performScrollTo().performClick()
}
internal fun ComposeTestRule.customizeSelectedTheme() {
    if(onAllNodesWithTag("theme-menu-current").fetchSemanticsNodes().isNotEmpty()) {
        onNodeWithTag("theme-menu-current").performClick()
        onNodeWithTag("theme-customize").performClick()
        return
    }
    val tag=onAllNodes(isSelected()).fetchSemanticsNodes().mapNotNull {
        it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)
    }.first {it.startsWith("theme-tile-")}
    openThemeMenu(tag.removePrefix("theme-tile-"))
    onNodeWithTag("theme-customize").performClick()
}

internal fun ComposeTestRule.expandThemeSpacing() {
    if(onAllNodesWithTag("slider-layout.paddingDp").fetchSemanticsNodes().isEmpty()) {
        if(onAllNodesWithTag("theme-spacing-layout").fetchSemanticsNodes().isEmpty())
            onNodeWithTag("theme-editor-settings").performScrollToNode(hasTestTag("theme-spacing-layout"))
        onNodeWithTag("theme-spacing-layout").performScrollTo().performClick()
    }
}
internal fun ComposeTestRule.openThemeNumber(id:String) {
    if(id!="typography.weight" && (id.startsWith("typography.") || id=="layout.paddingDp")) expandThemeSpacing()
    if(id=="typography.weight") {
        onNodeWithTag("choice-$id").performScrollTo().performClick()
        onNodeWithTag("number-edit-$id").performClick()
    } else onNodeWithTag("number-edit-$id").performScrollTo().performClick()
}
internal fun ComposeTestRule.openThemeOptions() {onNodeWithTag("theme-customize-options").performClick()}
