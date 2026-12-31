package ing.ovenl.toast.settings

import ing.ovenl.toast.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private class Repository:PreferencesRepository {
        val saved=MutableStateFlow(Preferences())
        var failRead=false
        var failWrite=false
        var writes=0
        var gate:CompletableDeferred<Unit>?=null
        override val preferences:Flow<Preferences> get()=flow { if(failRead) throw StorageException(StorageError.ReadFailure); emitAll(saved) }
        override suspend fun update(transform:(Preferences)->Preferences) {
            writes++; gate?.await(); if(failWrite) throw StorageException(StorageError.Full)
            saved.value=transform(saved.value)
        }
    }
    @Test fun failed_read_keeps_defaults_and_retry_loads_the_existing_choice()=runTest {
        val repo=Repository().apply { failRead=true; saved.value=Preferences(increaseScreenBrightness=false) }
        val vm=SettingsViewModel(repo,backgroundScope); runCurrent()
        assertFalse(vm.state.value.ready); assertEquals(SettingsError.Read,vm.state.value.error)
        assertTrue(vm.state.value.preferences.increaseScreenBrightness)
        vm.update { it.copy(historyEnabled=false) }; runCurrent(); assertEquals(0,repo.writes)
        repo.failRead=false; vm.retry(); runCurrent()
        assertTrue(vm.state.value.ready); assertFalse(vm.state.value.preferences.increaseScreenBrightness); assertNull(vm.state.value.error)
    }
    @Test fun failed_write_retry_transforms_the_latest_preferences_without_reverting_other_fields()=runTest {
        val repo=Repository(); val vm=SettingsViewModel(repo,backgroundScope); runCurrent()
        repo.failWrite=true; vm.update { it.copy(historyEnabled=false) }; runCurrent()
        assertTrue(vm.state.value.preferences.historyEnabled); assertEquals(SettingsError.Write,vm.state.value.error)
        repo.saved.value=repo.saved.value.copy(draftRestoreEnabled=true,increaseScreenBrightness=false); runCurrent()
        repo.failWrite=false; vm.retry(); runCurrent()
        assertFalse(vm.state.value.preferences.historyEnabled); assertTrue(vm.state.value.preferences.draftRestoreEnabled)
        assertFalse(vm.state.value.preferences.increaseScreenBrightness); assertEquals(2,repo.writes)
    }
    @Test fun repeated_changes_cannot_start_competing_pending_writes()=runTest {
        val repo=Repository(); val vm=SettingsViewModel(repo,backgroundScope); runCurrent()
        repo.gate=CompletableDeferred(); vm.update { it.copy(historyEnabled=false) }; runCurrent()
        vm.update { it.copy(historyEnabled=false) }; vm.retry(); runCurrent()
        assertEquals(1,repo.writes); assertTrue(vm.state.value.saving); assertTrue(vm.state.value.preferences.historyEnabled)
        repo.gate!!.complete(Unit); runCurrent()
        assertFalse(vm.state.value.saving); assertFalse(vm.state.value.preferences.historyEnabled)
    }
}
