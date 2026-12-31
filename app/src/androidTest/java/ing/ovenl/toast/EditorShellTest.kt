package ing.ovenl.toast

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Before
import ing.ovenl.toast.editor.EditorAction
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorShellTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Before fun emptyEditorFixture() {
        // Draft recovery is now durable. Each instrumented case supplies its own empty fixture.
        compose.waitUntil(15_000) { compose.activity.editor.state.value.hydrated }
        compose.runOnIdle { compose.activity.exitDisplay(); compose.activity.editor.onAction(EditorAction.ClearText) }
    }

    @Test fun empty_editor_has_the_exact_hint() {
        compose.onNodeWithText("Toast").assertIsDisplayed()
        compose.onNodeWithTag("editor-preview").performScrollTo()
        compose.onNodeWithText("Your message").assertIsDisplayed()
        compose.onNodeWithTag("message-input").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")),
        )
    }

    @Test fun invalid_paste_remains_complete() {
        val draft = "A".repeat(241)
        compose.onNodeWithTag("editor-preview").performScrollTo()
        compose.onNodeWithTag("message-input").performTextInput(draft)
        compose.onNodeWithTag("message-input").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(draft)),
        )
        compose.onNodeWithText("Use at most 240 characters. Your complete draft has been kept.").performScrollTo().assertIsDisplayed()
    }
}
