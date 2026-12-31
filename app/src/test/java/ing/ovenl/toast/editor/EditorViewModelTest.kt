package ing.ovenl.toast.editor

import androidx.compose.ui.geometry.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.*
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.ToastNavigationState
import ing.ovenl.toast.data.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.InputDecision
import ing.ovenl.toast.text.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
class EditorViewModelTest {
    private val boundaries = object: TextBoundaries {
        override fun graphemeEnds(text: String) = (1..text.length).toList().toIntArray()
    }
    private class Drafts(initial: Draft? = null): DraftRepository {
        val stored = MutableStateFlow(initial)
        val writes = mutableListOf<Draft>()
        var gate: CompletableDeferred<Unit>? = null
        var saveGate: CompletableDeferred<Unit>? = null
        override val draft: Flow<Draft?> get() = flow { gate?.await(); emit(stored.value) }
        override suspend fun save(draft: Draft) { saveGate?.await(); writes += draft; stored.value=draft }
        override suspend fun clear() { stored.value=null }
    }
    private class Prefs(initial: Preferences=Preferences(draftRestoreEnabled=true)): PreferencesRepository {
        override val preferences=MutableStateFlow(initial)
        override suspend fun update(transform: (Preferences)->Preferences) { preferences.value=transform(preferences.value) }
    }
    private class History: HistoryRepository {
        var generation=4L; var reads=0; var result: HistoryWrite?=null
        var gate: CompletableDeferred<Unit>?=null
        val calls=mutableListOf<Pair<SignSnapshot,Long>>()
        override fun observe(query: String)=flowOf(emptyList<HistoryEntry>())
        override suspend fun generation(): Long { reads++; return generation }
        override suspend fun show(sign: SignSnapshot, expectedGeneration: Long, now: Long): HistoryWrite {
            calls += sign to expectedGeneration; gate?.await()
            return result ?: HistoryWrite.Saved(entry(sign))
        }
        override suspend fun delete(id:String,now:Long,undoMillis:Long):UndoToken?=null
        override suspend fun undo(token:UndoToken,now:Long)=UndoResult.Invalidated
        override suspend fun clear():ClearResult { generation++; return ClearResult.Cleared(generation) }
        override suspend fun purgeExpired(now:Long)=Unit
    }
    private fun TestScope.vm(d:Drafts=Drafts(),p:Prefs=Prefs(),h:History=History())=
        EditorViewModel(d,p,h,boundaries,backgroundScope) { 10L }
    private fun edit(vm:EditorViewModel,text:String) = vm.onAction(EditorAction.Edit(TextFieldValue(text,TextRange(text.length))))
    private fun show(vm:EditorViewModel):Long { vm.onAction(EditorAction.Show); assertNotNull("A deliberate valid Show creates a pending token",vm.state.value.pendingToken); return requireNotNull(vm.state.value.pendingToken) }
    private fun admitted(vm:EditorViewModel,token:Long,revision:Long=1) {
        vm.finalGeometryPending(token,revision)
        vm.finalAdmission(token,proof(requireNotNull(vm.state.value.pendingSign),revision))
    }
    private fun proof(sign:SignSnapshot,revision:Long):AdmissionResult {
        val measurer=TextMeasurer(createFontFamilyResolver(ApplicationProvider.getApplicationContext()),Density(1f),LayoutDirection.Ltr)
        val layout=measurer.measure(AnnotatedString(sign.message),TextStyle(fontSize=24.sp),constraints=Constraints(maxWidth=300,maxHeight=500))
        val rect=Rect(0f,0f,300f,500f)
        val verified=VerifiedLayout(revision,layout,24f,Rect(0f,0f,100f,30f),sign.message,(0..sign.message.length).toList().toIntArray(),rect,FontResolver.currentFontKey(sign.theme.typography),Offset.Zero,rect,TextEffects(0f,0f),Density(1f),LayoutDirection.Ltr,sign.theme.typography,sign.theme.layout,"en-US",0)
        return AdmissionResult(sign,revision,verified,null,false)
    }
    @Test fun fresh_default_matches_catalog_but_saved_custom_seed_is_unchanged() = runTest {
        val fresh = vm(); runCurrent()
        assertEquals(ing.ovenl.toast.themes.ThemeCatalog.classic, fresh.state.value.draft.theme)
        val custom = ThemeSnapshot(seed = 927)
        val restored = vm(d = Drafts(Draft("old", "saved", custom, true, 1))); runCurrent()
        assertEquals(custom, restored.state.value.draft.theme)
        val entry = entry(SignSnapshot("History", ThemeSnapshot(seed = 77)))
        fresh.onAction(EditorAction.Restore(entry)); runCurrent()
        assertNull(fresh.state.value.pendingReplace)
        assertEquals(entry.sign.theme, fresh.state.value.draft.theme)
    }
    @Test fun show_saves_once_then_displays_same_snapshot() = runTest {
        val h=History(); h.gate=CompletableDeferred(); val vm=vm(h=h); runCurrent()
        edit(vm," 00427\n "); val token=show(vm); vm.onAction(EditorAction.Show); runCurrent()
        assertTrue(h.calls.isEmpty()); admitted(vm,token); runCurrent()
        assertEquals(1,h.calls.size); assertNull(vm.state.value.displaySession)
        vm.onAction(EditorAction.Show); admitted(vm,token,2); runCurrent(); assertEquals(1,h.calls.size)
        h.gate!!.complete(Unit); runCurrent()
        assertEquals(h.calls.single().first,vm.state.value.displaySession?.sign)
        assertEquals(" 00427\n ",vm.state.value.draft.message); assertEquals(1,h.reads)
    }
    @Test fun private_show_bypasses_history_not_draft_policy() = runTest {
        val d=Drafts(); val h=History(); val vm=vm(d=d,h=h); runCurrent()
        edit(vm,"Private"); vm.onAction(EditorAction.SetSaveToHistory(false)); val token=show(vm); runCurrent(); admitted(vm,token); runCurrent()
        assertTrue(h.calls.isEmpty()); assertEquals("Private",d.stored.value?.message)
        assertEquals("Private",vm.state.value.displaySession?.sign?.message)
    }
    @Test fun history_shortcut_shows_the_saved_sign_and_keeps_the_open_draft() = runTest {
        val h=History()
        val vm=vm(h=h); runCurrent()
        val draft=TextFieldValue("Open draft",TextRange(2,5))
        vm.onAction(EditorAction.Edit(draft))
        val saved=SignSnapshot("  Ada\n00427 ",ThemeSnapshot(seed=77))
        var shown=0
        vm.showHistoryShortcut(load={ saved },onShown={ shown++ })
        runCurrent()
        val token=requireNotNull(vm.state.value.pendingToken)
        assertEquals(saved,vm.state.value.pendingSign)
        assertNull(vm.state.value.pendingReplace)
        assertNull(vm.state.value.displaySession)
        assertEquals(0,shown)
        admitted(vm,token); runCurrent()
        assertEquals(saved,vm.state.value.displaySession?.sign)
        assertEquals(1,shown)
        assertTrue(h.calls.isEmpty())
        vm.onAction(EditorAction.ReturnToEditor)
        assertEquals(draft,vm.state.value.value)
    }
    @Test fun save_failure_offers_three_actions() = runTest {
        val h=History(); h.result=HistoryWrite.Failed(StorageError.HistoryCapacityReserved)
        val vm=vm(h=h); runCurrent(); edit(vm,"Ada"); val token=show(vm); runCurrent(); admitted(vm,token); runCurrent()
        assertEquals(EditorError.SaveFailed(StorageError.HistoryCapacityReserved),vm.state.value.error)
        assertNull(vm.state.value.displaySession)
        vm.onAction(EditorAction.RetrySave); runCurrent(); assertEquals(2,h.calls.size); assertEquals(1,h.reads)
        vm.onAction(EditorAction.ShowWithoutSaving); runCurrent()
        assertEquals(h.calls.first().first,vm.state.value.displaySession?.sign)
        assertEquals(h.calls.first().second,h.calls.last().second)
    }
    @Test fun cancel_failed_save_keeps_exact_value_and_new_show_is_deliberate() = runTest {
        val h=History(); h.result=HistoryWrite.Failed(StorageError.Full); val vm=vm(h=h); runCurrent()
        val value=TextFieldValue(" Alice ",TextRange(1,5)); vm.onAction(EditorAction.Edit(value))
        val token=show(vm); runCurrent(); admitted(vm,token); runCurrent(); vm.onAction(EditorAction.CancelShow)
        assertEquals(value,vm.state.value.value); assertNull(vm.state.value.pendingToken); assertNull(vm.state.value.displaySession)
        assertNotEquals(token,show(vm))
    }
    @Test fun cancelled_by_clear_cannot_retry_with_a_new_generation() = runTest {
        val h=History(); h.result=HistoryWrite.CancelledByClear; val vm=vm(h=h); runCurrent(); edit(vm,"Taxi")
        val token=show(vm); runCurrent(); admitted(vm,token); runCurrent(); h.generation++
        vm.onAction(EditorAction.RetrySave); runCurrent(); assertEquals(1,h.calls.size); assertEquals(1,h.reads)
        assertEquals(EditorError.CancelledByClear,vm.state.value.error)
        vm.onAction(EditorAction.ShowWithoutSaving); runCurrent(); assertEquals("Taxi",vm.state.value.displaySession?.sign?.message)
    }
    @Test fun process_recreation_returns_editor() = runTest {
        val d=Drafts(); val vm=vm(d=d); runCurrent(); edit(vm,"00427"); val token=show(vm); runCurrent(); admitted(vm,token); runCurrent()
        val fresh=vm(d=d); runCurrent(); assertEquals("00427",fresh.state.value.draft.message)
        assertNull(fresh.state.value.displaySession); assertNull(fresh.state.value.pendingToken)
        assertEquals(Destination.Editor,ToastNavigationState().destination)
    }
    @Test fun disabled_recovery_never_restores_persisted_or_saved_state_text() = runTest {
        val d=Drafts(Draft("old","hidden",ThemeSnapshot(),true,1)); val vm=vm(d,Prefs(Preferences())); runCurrent()
        assertEquals("",vm.state.value.value.text); edit(vm,"not recovered"); advanceTimeBy(301); runCurrent(); assertTrue(d.writes.isEmpty())
    }
    @Test fun late_hydration_does_not_overwrite_edits_or_initial_empty_overwrite_storage() = runTest {
        val d=Drafts(Draft("old","saved",ThemeSnapshot(),true,1)); d.gate=CompletableDeferred(); val vm=vm(d=d)
        runCurrent(); assertTrue(d.writes.isEmpty()); edit(vm,"new edit"); advanceTimeBy(500); runCurrent(); assertTrue(d.writes.isEmpty())
        d.gate!!.complete(Unit); runCurrent(); advanceTimeBy(301); runCurrent()
        assertEquals("new edit",vm.state.value.value.text); assertEquals("new edit",d.stored.value?.message)
    }
    @Test fun ime_composition_is_preserved_but_never_committed() = runTest {
        val d=Drafts(); val vm=vm(d=d); runCurrent(); edit(vm,"A"); advanceTimeBy(301); runCurrent()
        val composing=TextFieldValue("Aé",TextRange(2),TextRange(1,2)); vm.onAction(EditorAction.Edit(composing)); advanceTimeBy(500); runCurrent()
        assertEquals(composing,vm.state.value.value); assertEquals(InputDecision.Composing,vm.state.value.inputDecision)
        vm.onAction(EditorAction.Show); assertNull(vm.state.value.pendingToken); assertEquals("A",d.stored.value?.message)
    }
    @Test fun over_limit_paste_remains_editable_and_clear_undo_restores_selection() = runTest {
        val vm=vm(); runCurrent(); val value=TextFieldValue("A".repeat(241),TextRange(8,13)); vm.onAction(EditorAction.Edit(value))
        assertEquals(value,vm.state.value.value); assertTrue(vm.state.value.inputDecision is InputDecision.Rejected)
        vm.onAction(EditorAction.Show); assertNull(vm.state.value.pendingToken)
        vm.onAction(EditorAction.ClearText); assertEquals("",vm.state.value.value.text)
        vm.onAction(EditorAction.UndoClear); assertEquals(value,vm.state.value.value)
    }
    @Test fun preview_theme_and_restore_never_save_history() = runTest {
        val h=History(); val vm=vm(h=h); runCurrent(); edit(vm,"Ada")
        vm.onAction(EditorAction.ApplyTheme(ThemeSnapshot(seed=99)))
        val sign=SignSnapshot(vm.state.value.draft.message,vm.state.value.draft.theme); vm.previewResult(sign,proof(sign,5))
        vm.onAction(EditorAction.Restore(entry(SignSnapshot("Old",ThemeSnapshot())))); assertNotNull(vm.state.value.pendingReplace)
        vm.onAction(EditorAction.ConfirmReplace(false)); assertEquals("Ada",vm.state.value.value.text)
        vm.onAction(EditorAction.Restore(entry(SignSnapshot("Old",ThemeSnapshot())))); vm.onAction(EditorAction.ConfirmReplace(true)); runCurrent()
        assertEquals("Old",vm.state.value.value.text); assertTrue(h.calls.isEmpty())
    }
    @Test fun stale_or_failed_final_fit_never_saves_or_displays() = runTest {
        val h=History(); val vm=vm(h=h); runCurrent(); edit(vm,"Ada"); val token=show(vm); runCurrent()
        vm.finalGeometryPending(token,2); vm.finalAdmission(token,proof(vm.state.value.pendingSign!!,1)); runCurrent()
        assertTrue(h.calls.isEmpty()); assertNull(vm.state.value.displaySession)
        vm.finalAdmission(token,AdmissionResult(vm.state.value.pendingSign!!,2,null,FitResult.Rejected(FitFailure.TooSmallViewport,"small"),false)); runCurrent()
        assertTrue(h.calls.isEmpty()); assertEquals(EditorError.FitFailed(FitFailure.TooSmallViewport),vm.state.value.error)
    }
    @Test fun resize_during_save_requires_fresh_proof_and_does_not_save_twice() = runTest {
        val h=History(); h.gate=CompletableDeferred(); val vm=vm(h=h); runCurrent(); edit(vm,"Ada"); val token=show(vm); runCurrent(); admitted(vm,token); runCurrent()
        vm.finalGeometryPending(token,2); h.gate!!.complete(Unit); runCurrent(); assertNull(vm.state.value.displaySession)
        vm.finalAdmission(token,proof(vm.state.value.pendingSign!!,2)); runCurrent()
        assertNotNull(vm.state.value.displaySession); assertEquals(1,h.calls.size)
    }
    @Test fun compatible_expansion_during_save_still_requires_current_revision_not_retained_or_late_proof() = runTest {
        val h=History(); h.gate=CompletableDeferred(); val vm=vm(h=h)
        runCurrent(); edit(vm,"00427"); val token=show(vm); runCurrent(); admitted(vm,token); runCurrent()
        val old=proof(vm.state.value.pendingSign!!,1)
        vm.finalGeometryPending(token,2)
        vm.finalAdmission(token,old)
        vm.finalAdmission(token,old.copy(layout=null,failure=FitResult.Rejected(FitFailure.UnsafeGeometry,"late failure")))
        h.gate!!.complete(Unit); runCurrent()
        assertNull(vm.state.value.displaySession); assertNull(vm.state.value.error)
        assertEquals(1,h.calls.size)
        vm.finalAdmission(token,proof(vm.state.value.pendingSign!!,2)); runCurrent()
        assertEquals("00427",vm.state.value.displaySession!!.sign.message)
        assertEquals(1,h.calls.size)
    }
    @Test fun generation_is_captured_before_a_slow_draft_flush() = runTest {
        val h=History(); val d=Drafts(); val vm=vm(d=d,h=h); runCurrent()
        d.saveGate=CompletableDeferred(); edit(vm,"Ada"); show(vm); runCurrent()
        assertEquals("Capture the clear generation before waiting for draft storage",1,h.reads)
        h.generation++; d.saveGate!!.complete(Unit); runCurrent()
    }
    @Test fun composition_only_during_hydration_never_overwrites_recovery_copy() = runTest {
        val saved=Draft("saved","previous committed",ThemeSnapshot(),true,1)
        val d=Drafts(saved); d.gate=CompletableDeferred(); val vm=vm(d=d); runCurrent()
        val composing=TextFieldValue("é",TextRange(1),TextRange(0,1))
        vm.onAction(EditorAction.Edit(composing)); d.gate!!.complete(Unit); runCurrent(); advanceTimeBy(301); runCurrent()
        assertEquals(composing,vm.state.value.value)
        assertEquals(saved,d.stored.value)
        assertTrue("Only a committed edit may replace the recovery copy",d.writes.isEmpty())
    }
    @Test fun selection_only_edit_keeps_current_verified_preview() = runTest {
        val vm=vm(); runCurrent(); edit(vm,"Ada")
        val sign=SignSnapshot(vm.state.value.draft.message,vm.state.value.draft.theme)
        vm.previewResult(sign,proof(sign,1)); assertTrue(vm.state.value.fitResult is FitResult.Fits)
        vm.onAction(EditorAction.Edit(TextFieldValue("Ada",TextRange(1))))
        assertTrue("Moving the caret must not strand Show without a new preview request",vm.state.value.fitResult is FitResult.Fits)
    }
    @Test fun equivalent_theme_and_restore_keep_verified_preview() = runTest {
        val vm=vm(); runCurrent(); edit(vm,"Ada")
        val sign=SignSnapshot(vm.state.value.draft.message,vm.state.value.draft.theme)
        vm.previewResult(sign,proof(sign,1))
        vm.onAction(EditorAction.ApplyTheme(sign.theme))
        assertTrue("Unchanged theme",vm.state.value.fitResult is FitResult.Fits)
        vm.onAction(EditorAction.Restore(entry(sign)))
        assertTrue("Unchanged restore",vm.state.value.fitResult is FitResult.Fits)
    }
    @Test fun unchanged_empty_field_callback_during_hydration_does_not_erase_saved_draft() = runTest {
        val saved=Draft("saved","keep me",ThemeSnapshot(),true,1)
        val d=Drafts(saved); d.gate=CompletableDeferred(); val vm=vm(d=d); runCurrent()
        vm.onAction(EditorAction.Edit(TextFieldValue("")))
        d.gate!!.complete(Unit); runCurrent(); advanceTimeBy(301); runCurrent()
        assertEquals("keep me",vm.state.value.value.text); assertEquals(saved,d.stored.value); assertTrue(d.writes.isEmpty())
    }
    @Test fun restoring_over_an_empty_but_customized_draft_requires_confirmation() = runTest {
        val vm=vm(); runCurrent(); vm.onAction(EditorAction.ApplyTheme(ThemeSnapshot(seed=77)))
        vm.onAction(EditorAction.Restore(entry(SignSnapshot("Taxi",ThemeSnapshot()))))
        assertNotNull(vm.state.value.pendingReplace); assertEquals(77L,vm.state.value.draft.theme.seed)
        vm.onAction(EditorAction.ConfirmReplace(false)); assertEquals("",vm.state.value.value.text)
    }
    @Test fun global_history_off_bypasses_generation_and_saves_only_permitted_draft() = runTest {
        val h=History(); val d=Drafts(); val vm=vm(d,Prefs(Preferences(historyEnabled=false,draftRestoreEnabled=true)),h); runCurrent()
        edit(vm,"Ada"); val token=show(vm); runCurrent(); admitted(vm,token); runCurrent()
        assertEquals(0,h.reads); assertTrue(h.calls.isEmpty()); assertEquals("Ada",d.stored.value?.message)
        assertEquals("Ada",vm.state.value.displaySession?.sign?.message)
    }
    @Test fun obsolete_geometry_callback_cannot_roll_back_the_pending_fit_revision() = runTest {
        val h=History(); val vm=vm(h=h); runCurrent(); edit(vm,"Ada"); val token=show(vm); runCurrent()
        vm.finalGeometryPending(token,2)
        vm.finalGeometryPending(token,1) // A late callback from the superseded target.
        vm.finalAdmission(token,proof(vm.state.value.pendingSign!!,1)); runCurrent()
        assertTrue("An old geometry callback must not re-admit a superseded proof",h.calls.isEmpty())
        assertNull(vm.state.value.displaySession)
    }
    companion object { private fun entry(sign:SignSnapshot)=HistoryEntry("1","key",sign,0,0,1,null) }
}
