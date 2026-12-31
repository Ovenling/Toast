package ing.ovenl.toast.themes

import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.editor.EditorAction
import ing.ovenl.toast.model.Destination
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Device gates: compiled in cloud; require a real connected Android runtime to execute. */
class ThemeCustomizationTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    private fun revealFilters() {
        if(compose.onAllNodesWithTag("theme-browser-content").fetchSemanticsNodes().isNotEmpty())
            compose.onNodeWithTag("theme-browser-content").performScrollToNode(hasTestTag("theme-filters"))
        compose.onNodeWithTag("theme-filters").assertIsDisplayed()
    }
    private fun customize() {
        if(compose.onAllNodesWithTag("theme-menu-current").fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithTag("theme-menu-current").performClick()
            compose.onNodeWithTag("theme-customize").performClick()
            return
        }
        val tag=compose.onAllNodes(isSelected()).fetchSemanticsNodes().mapNotNull {
            it.config.getOrNull(SemanticsProperties.TestTag)
        }.first {it.startsWith("theme-tile-")}
        val id=tag.removePrefix("theme-tile-")
        if(compose.onAllNodesWithTag("theme-browser-content").fetchSemanticsNodes().isNotEmpty())
            compose.onNodeWithTag("theme-browser-content").performScrollToNode(hasTestTag("theme-menu-$id"))
        compose.onNodeWithTag("theme-menu-$id").performScrollTo().performClick()
        compose.onNodeWithTag("theme-customize").assertIsDisplayed().performClick()
    }
    @Test fun apply_preserves_message_selection_and_composition() {
        compose.waitUntil { compose.activity.editor.state.value.hydrated }
        val value=TextFieldValue(" 00427\nCafé ",TextRange(3,5),TextRange(8,11))
        compose.runOnIdle { compose.activity.editor.onAction(EditorAction.Edit(value)) }
        compose.onNodeWithTag("browse-themes").performScrollTo().performClick()
        revealFilters(); compose.onNodeWithTag("filter-TaxiTravel").performScrollTo().performClick()
        compose.onNodeWithTag("theme-tile-taxi-yellow").performScrollTo().performClick()
        compose.onNodeWithTag("theme-apply").performClick()
        compose.runOnIdle {
            assertEquals(value,compose.activity.editor.state.value.value)
            assertEquals(ThemeCatalog.presets[12].snapshot,compose.activity.editor.state.value.draft.theme)
            assertEquals(Destination.Editor,compose.activity.navigation.destination)
        }
    }
    @Test fun cancel_after_customization_does_not_apply() {
        compose.waitUntil { compose.activity.editor.state.value.hydrated }; val original=compose.activity.editor.state.value.draft.theme
        compose.onNodeWithTag("browse-themes").performScrollTo().performClick()
        customize()
        compose.onNodeWithTag("theme-apply").assertDoesNotExist()
        compose.onNodeWithTag("theme-save-personal").assertTextEquals("Save")
        compose.onNodeWithTag("theme-spacing-layout").performScrollTo().performClick()
        compose.onNodeWithTag("number-edit-layout.paddingDp").performScrollTo().performClick()
        compose.onNodeWithTag("number-layout.paddingDp").performTextReplacement("64")
        compose.onNodeWithTag("number-apply-layout.paddingDp").performClick()
        compose.onNodeWithTag("theme-cancel").performClick()
        compose.runOnIdle { assertEquals(original,compose.activity.editor.state.value.draft.theme) }
    }
}
