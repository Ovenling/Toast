package ing.ovenl.toast.editor

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.platform.app.InstrumentationRegistry
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.model.Destination
import ing.ovenl.toast.text.FitResult
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Compiled in cloud, unexecuted. Use a physical/API-30+ device held upright for Show tests. */
class EditorJourneyTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    @Before fun emptyFixture() {
        compose.waitUntil(15_000) { compose.activity.editor.state.value.hydrated }
        compose.runOnIdle {
            compose.activity.exitDisplay()
            compose.activity.editor.onAction(EditorAction.ClearText)
        }
    }
    @Test fun exact_hint_empty_content_and_reachable_show() {
        compose.onNodeWithTag("editor-preview").performScrollTo()
        compose.onNodeWithText("Your message").assertIsDisplayed()
        compose.onNodeWithTag("message-input").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText,AnnotatedString("")))
        compose.onNodeWithTag("show-button").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("Don't save this message").assertDoesNotExist()
    }
    @Test fun order_number_show_and_back_preserve_exact_editor_value() {
        val value=TextFieldValue(" 00427\n ",TextRange(2,5))
        compose.runOnIdle { compose.activity.editor.onAction(EditorAction.Edit(value)) }
        compose.waitUntil(30_000) { compose.activity.editor.state.value.fitResult is FitResult.Fits }
        compose.onNodeWithTag("show-button").performClick()
        compose.waitUntil(30_000) { compose.activity.navigation.destination==Destination.Display }
        compose.onNodeWithTag("display-sign").assertContentDescriptionEquals(value.text)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { assertEquals(value,compose.activity.editor.state.value.value) }
        compose.onNodeWithTag("message-input").assertTextContains(value.text)
    }
    @Test fun over_limit_paste_is_kept_with_keyboard_and_show_reachable() {
        compose.onNodeWithTag("editor-preview").performScrollTo()
        compose.onNodeWithTag("message-input").performClick().performTextInput("A".repeat(241))
        compose.onNodeWithTag("message-input").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText,AnnotatedString("A".repeat(241))))
        compose.onNodeWithTag("show-button").assertIsDisplayed().assertIsNotEnabled()
        // Repeat this instrumentation class with system font size set to 200%.
    }
    @Test fun configuration_recreation_keeps_composition_selection_and_editor_instance() {
        val old=compose.activity.editor
        val value=TextFieldValue("Café",TextRange(5),TextRange(3,5))
        compose.runOnIdle { old.onAction(EditorAction.Edit(value)) }
        compose.activityRule.scenario.recreate()
        compose.runOnIdle { assertSame(old,compose.activity.editor); assertEquals(value,compose.activity.editor.state.value.value) }
        compose.onNodeWithTag("show-button").assertIsNotEnabled()
    }
    @Test fun clear_and_undo_restore_the_complete_draft() {
        val value=TextFieldValue(" Ada\n\n ",TextRange(1,4))
        compose.runOnIdle { compose.activity.editor.onAction(EditorAction.Edit(value)) }
        compose.onNodeWithText("Clear text").performScrollTo().performClick()
        compose.onNodeWithText("Undo").performClick()
        compose.runOnIdle { assertEquals(value,compose.activity.editor.state.value.value) }
    }
}
