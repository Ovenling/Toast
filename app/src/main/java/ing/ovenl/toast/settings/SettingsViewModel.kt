package ing.ovenl.toast.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ing.ovenl.toast.data.*
import ing.ovenl.toast.model.ThemeSnapshot
import ing.ovenl.toast.themes.ThemeCatalog
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** A saved default always carries a frozen snapshot. A new sign never depends on a mutable catalog or personal row. */
fun Preferences.newMessageTheme(): ThemeSnapshot = defaultThemeSnapshot ?: ThemeCatalog.classic

enum class SettingsError { Read, Write }
data class SettingsState(val preferences: Preferences=Preferences(),val ready:Boolean=false,val saving:Boolean=false,val error:SettingsError?=null,val readSuccessEpoch:Long=0)

/** Retained small write owner. UI observes durable preferences, never optimistic switches. */
class SettingsViewModel(private val repository:PreferencesRepository,workScope:CoroutineScope?=null):ViewModel() {
    private val scope=workScope ?: viewModelScope
    private val mutableState=MutableStateFlow(SettingsState())
    val state:StateFlow<SettingsState> = mutableState.asStateFlow()
    private var observer:Job?=null
    private var failedWrite:((Preferences)->Preferences)?=null
    init { observe() }
    private fun observe() {
        observer?.cancel()
        observer=scope.launch {
            var first=true
            try { repository.preferences.collect { prefs ->
                mutableState.update { it.copy(preferences=prefs,ready=true,error=if(it.error==SettingsError.Read) null else it.error,
                    readSuccessEpoch=it.readSuccessEpoch+if(first) 1 else 0) }
                first=false
            } }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { mutableState.update { it.copy(error=SettingsError.Read,ready=false) } }
        }
    }
    fun update(transform:(Preferences)->Preferences) {
        if(!state.value.ready || state.value.saving) return
        mutableState.update { it.copy(saving=true,error=null) }
        failedWrite=null
        scope.launch {
            try { repository.update(transform) }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { failedWrite=transform; mutableState.update { it.copy(error=SettingsError.Write) } }
            finally { mutableState.update { it.copy(saving=false) } }
        }
    }
    fun useTheme(theme:ThemeSnapshot,originId:String?=theme.presetId) = update { it.copy(defaultThemeId=originId,defaultThemeSnapshot=theme) }
    fun resetTheme() = update { it.copy(defaultThemeId=null,defaultThemeSnapshot=null) }
    fun retry() { if(state.value.error==SettingsError.Read) observe() else failedWrite?.let(::update) }
}
