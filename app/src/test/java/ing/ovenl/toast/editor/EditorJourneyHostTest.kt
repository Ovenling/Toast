package ing.ovenl.toast.editor

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.data.StorageError
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Host rendering only. Does not verify a device keyboard, accessibility service, or sensors. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorJourneyHostTest {
    @get:Rule val compose=createComposeRule()
    private val empty=EditorState(Draft("test","",ThemeSnapshot(),true,0),InputDecision.Rejected(listOf(InputError.BlankInput)),hydrated=true)
    @Test fun empty_editor_has_exact_hint_without_removed_notice_or_actions() {
        compose.setContent { MaterialTheme { EditorScreen(empty,{}) } }
        compose.onNodeWithText("Your message").assertIsDisplayed()
        compose.onNodeWithTag("message-input").assertTextContains("")
        compose.onNodeWithText("Messages you show are saved on this device. Change this in Settings.").assertDoesNotExist()
        listOf("Got it","Clear text","New message").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        compose.onNodeWithText("Show",useUnmergedTree=true).assertIsDisplayed()
    }
    @Test fun show_is_reachable_at_200_percent_font_scale() {
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,2f)) { MaterialTheme { EditorScreen(empty,{}) } } }
        compose.onNodeWithTag("show-button").assertIsDisplayed().assertIsNotEnabled()
    }
    @Test fun removed_save_choice_and_first_use_notice_stay_absent() {
        compose.setContent { MaterialTheme { EditorScreen(empty,{}) } }
        compose.onNodeWithText("Messages you show are saved on this device. Change this in Settings.").assertDoesNotExist()
        compose.onNodeWithText("Don't save this message").assertDoesNotExist()
        compose.onNodeWithTag("show-button").assertIsDisplayed()
    }
    @Test fun show_reachable_without_save_choice_at_200_percent_in_ime_sized_viewport() {
        lateinit var view:android.view.View
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,2f)) {
            view=LocalView.current
            MaterialTheme { Box(Modifier.requiredSize(320.dp,280.dp)) { EditorScreen(empty,{}) } }
        } }
        compose.onNodeWithText("Don't save this message").assertDoesNotExist()
        compose.onNodeWithTag("show-button").assertIsDisplayed()
        compose.runOnIdle {
            val root=view.rootView
            val bitmap=android.graphics.Bitmap.createBitmap(root.width,root.height,android.graphics.Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(bitmap))
            val file=java.io.File("build/reports/native-host/host-rendering/editor-200-percent-constrained.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
            bitmap.recycle()
        }
    }
    @Test fun save_error_has_retry_private_show_cancel_and_accurate_capacity_explanation() {
        compose.setContent { MaterialTheme { EditorDialogs(empty.copy(error=EditorError.SaveFailed(StorageError.HistoryCapacityReserved)),{}) } }
        compose.onNodeWithText("Retry").assertIsDisplayed()
        compose.onNodeWithText("Show without saving").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithText("History is temporarily full while deleted messages can still be undone. Try again after Undo expires.").assertIsDisplayed()
    }
    @Test fun cancelled_by_clear_has_no_retry() {
        compose.setContent { MaterialTheme { EditorDialogs(empty.copy(error=EditorError.CancelledByClear),{}) } }
        compose.onNodeWithText("Retry").assertDoesNotExist()
        compose.onNodeWithText("Show without saving").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
    }
    @Test fun restore_replacement_is_explicit() {
        val entry=HistoryEntry("1","key",SignSnapshot("Ada",ThemeSnapshot()),0,0,1,null)
        compose.setContent { MaterialTheme { EditorDialogs(empty.copy(pendingReplace=entry),{}) } }
        compose.onNodeWithText("Replace your current message?").assertIsDisplayed()
        compose.onNodeWithText("Keep editing").assertIsDisplayed()
        compose.onNodeWithText("Replace").assertIsDisplayed()
    }
}
