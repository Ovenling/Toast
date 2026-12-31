package ing.ovenl.toast

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import ing.ovenl.toast.themes.layercake.PreviewBitmaps
import ing.ovenl.toast.data.*
import ing.ovenl.toast.history.HistoryShortcuts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Exactly one durable repository set for every Activity in this process. */
class ToastApplication: Application() {
    @Suppress("DEPRECATION") // Android 11–13 can still deliver the running pressure levels.
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level in ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE..ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            PreviewBitmaps.clear()
        }
    }

    val repositories: ToastRepositories by lazy { ToastRepositories(this) }
}
class ToastRepositories(context: Context) {
    private val storageScope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val database=ToastDatabase.open(context.applicationContext)
    private val localState=LocalStateStore.open(context.applicationContext,storageScope)
    val history=RoomHistoryRepository(database)
    val favorites: FavoritesRepository=RoomFavoritesRepository(database)
    val drafts: DraftRepository=DataStoreDraftRepository(localState)
    val preferences: PreferencesRepository=DataStorePreferencesRepository(localState)
    val personalThemes: PersonalThemeRepository=RoomPersonalThemeRepository(database)
    internal val historyShortcuts by lazy { HistoryShortcuts(context.applicationContext, history, storageScope) }

    internal fun recordHistoryShortcutShown(id: String) {
        val shownAt = System.currentTimeMillis()
        storageScope.launch {
            try {
                if (preferences.preferences.first().historyEnabled) {
                    history.recordReplay(id, shownAt)
                    historyShortcuts.reportReplay(id)
                }
            } catch (_: StorageException) {
                // The saved sign is already displaying. Recency is a best-effort update.
            }
        }
    }
}
