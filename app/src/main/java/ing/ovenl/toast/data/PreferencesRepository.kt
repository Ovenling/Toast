package ing.ovenl.toast.data

import ing.ovenl.toast.model.ThemeSnapshot
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable

@Serializable
data class Preferences(
    val historyEnabled: Boolean = true,
    val draftRestoreEnabled: Boolean = false,
    val defaultThemeId: String? = null,
    val defaultThemeSnapshot: ThemeSnapshot? = null,
    val historyNoticeSeen: Boolean = false,
    val increaseScreenBrightness: Boolean = true,
)
interface PreferencesRepository {
    val preferences: Flow<Preferences>
    suspend fun update(transform: (Preferences) -> Preferences)
}
class DataStorePreferencesRepository(private val store: LocalStateStore) : PreferencesRepository {
    override val preferences: Flow<Preferences> = store.data.map { it.preferences }.distinctUntilChanged()
    override suspend fun update(transform: (Preferences) -> Preferences) = store.update { state ->
        val preferences = transform(state.preferences)
        state.copy(preferences = preferences, draft = if (preferences.draftRestoreEnabled) state.draft else null)
    }
}
