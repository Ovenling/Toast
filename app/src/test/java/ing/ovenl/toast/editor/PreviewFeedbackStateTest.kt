package ing.ovenl.toast.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.data.*
import ing.ovenl.toast.history.HistoryTestRepository
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.*
import ing.ovenl.toast.themes.ThemeCatalog
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Pending proof work is not a new feedback verdict. These tests exercise the real VM without
 * allowing a Compose snapshot fixture to silently omit its production feedback callback. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@OptIn(ExperimentalCoroutinesApi::class)
class PreviewFeedbackStateTest {
    private fun TestScope.editor():EditorViewModel {
        val drafts=object:DraftRepository {
            override val draft=MutableStateFlow<Draft?>(Draft("feedback-state","123456789",ThemeCatalog.classic,true,0))
            override suspend fun save(draft:Draft) { this.draft.value=draft }
            override suspend fun clear() { draft.value=null }
        }
        val preferences=object:PreferencesRepository {
            override val preferences=MutableStateFlow(Preferences(historyNoticeSeen=true,draftRestoreEnabled=true))
            override suspend fun update(transform:(Preferences)->Preferences) { preferences.value=transform(preferences.value) }
        }
        return EditorViewModel(drafts,preferences,HistoryTestRepository(),AndroidTextBoundaries(),backgroundScope).also { runCurrent() }
    }
    private fun sign(editor:EditorViewModel)=SignSnapshot(editor.state.value.draft.message,editor.state.value.draft.theme)
    private fun proof(sign:SignSnapshot,small:Boolean=true):AdmissionResult {
        val size=if(small) 20f else 48f
        val measurer=TextMeasurer(createFontFamilyResolver(ApplicationProvider.getApplicationContext()),Density(1f),LayoutDirection.Ltr)
        val text=measurer.measure(AnnotatedString(sign.message),TextStyle(fontSize=size.sp),constraints=Constraints(maxWidth=600,maxHeight=900))
        val rect=Rect(0f,0f,600f,900f)
        val verified=VerifiedLayout(1,text,size,Rect(0f,0f,200f,60f),sign.message,(0..sign.message.length).toList().toIntArray(),
            rect,FontResolver.currentFontKey(sign.theme.typography),Offset.Zero,rect,TextEffects(0f,0f),Density(1f),LayoutDirection.Ltr,
            sign.theme.typography,sign.theme.layout,"en-US",0)
        return AdmissionResult(sign,1,verified,null,small)
    }
    private fun publishSmall(editor:EditorViewModel):AdmissionResult = proof(sign(editor)).also { editor.previewResult(it.sign,it) }
    private fun assertNoOldFeedback(editor:EditorViewModel) {
        assertNull("An input/theme change invalidates the previous preview verdict",editor.state.value.fitResult)
        assertFalse("An input/theme change removes the previous sign's warning immediately",editor.state.value.warnsSmallType)
    }

    @Test fun resize_pending_does_not_remove_the_last_complete_warning_or_fit()=runTest {
        val editor=editor();val result=publishSmall(editor)
        val completed=editor.state.value.fitResult
        repeat(12) { editor.previewResult(result.sign,null) }
        assertSame(completed,editor.state.value.fitResult)
        assertTrue(editor.state.value.warnsSmallType)
        editor.previewResult(result.sign,proof(result.sign,small=false))
        assertFalse("A completed new verdict can remove the warning",editor.state.value.warnsSmallType)
    }

    @Test fun resize_pending_does_not_remove_a_complete_rejection()=runTest {
        val editor=editor();val sign=sign(editor)
        val rejected=FitResult.Rejected(FitFailure.BelowMinimumSize,"The complete message cannot fit.")
        editor.previewResult(sign,AdmissionResult(sign,1,null,rejected,false))
        repeat(12) { editor.previewResult(sign,null) }
        assertSame(rejected,editor.state.value.fitResult)
        editor.previewResult(sign,proof(sign,small=false))
        assertTrue("A completed success replaces the rejection",editor.state.value.fitResult is FitResult.Fits)
    }

    @Test fun selection_only_preserves_feedback_but_changed_text_invalidates_it()=runTest {
        val editor=editor();val old=publishSmall(editor)
        val completed=editor.state.value.fitResult
        editor.onAction(EditorAction.Edit(TextFieldValue("123456789",TextRange(2,6))))
        assertSame(completed,editor.state.value.fitResult)
        assertTrue(editor.state.value.warnsSmallType)
        editor.onAction(EditorAction.Edit(TextFieldValue("Hi")))
        assertNoOldFeedback(editor)
        editor.previewResult(old.sign,old)
        assertNoOldFeedback(editor)
    }

    @Test fun starting_ime_composition_immediately_invalidates_previous_warning()=runTest {
        val editor=editor();val old=publishSmall(editor)
        editor.onAction(EditorAction.Edit(TextFieldValue("123456789",TextRange(9),TextRange(8,9))))
        assertNoOldFeedback(editor)
        editor.previewResult(old.sign,old)
        assertNoOldFeedback(editor)
    }

    @Test fun theme_change_and_confirmed_history_restore_invalidate_previous_warning()=runTest {
        val editor=editor();publishSmall(editor)
        editor.onAction(EditorAction.ApplyTheme(ThemeCatalog.classic.copy(textColor=0xffffbf47)))
        assertNoOldFeedback(editor)
        publishSmall(editor)
        val restoredSign=SignSnapshot("Hello",ThemeCatalog.classic)
        val entry=HistoryEntry("restore","key",restoredSign,0,0,1,null)
        editor.onAction(EditorAction.Restore(entry))
        assertNotNull(editor.state.value.pendingReplace)
        editor.onAction(EditorAction.ConfirmReplace(true))
        assertEquals("Hello",editor.state.value.value.text)
        assertNoOldFeedback(editor)
    }

    @Test fun clearing_and_undoing_cannot_resurrect_old_warning_before_new_proof()=runTest {
        val editor=editor();publishSmall(editor)
        editor.onAction(EditorAction.ClearText)
        assertNoOldFeedback(editor)
        editor.onAction(EditorAction.UndoClear)
        assertEquals("123456789",editor.state.value.value.text)
        assertNoOldFeedback(editor)
    }
}
