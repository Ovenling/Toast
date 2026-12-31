package ing.ovenl.toast.history

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.R
import ing.ovenl.toast.data.RecentHistory
import ing.ovenl.toast.data.RoomHistoryRepository
import ing.ovenl.toast.data.StorageException
import ing.ovenl.toast.policy.InputDecision
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.themes.ThemeRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

internal class HistoryShortcuts(
    private val context: Context,
    history: RoomHistoryRepository,
    scope: CoroutineScope,
) {
    private val refreshes = MutableSharedFlow<Unit>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val boundaries = AndroidTextBoundaries()

    init {
        scope.launch {
            val manager = context.getSystemService(ShortcutManager::class.java) ?: return@launch
            val policy = InputPolicy()
            refreshes.collectLatest {
                try {
                    val limit = manager.maxShortcutCountPerActivity.coerceIn(0, MAX_SHORTCUTS)
                    history.observeRecent(limit) { sign ->
                        ThemeRenderer.supports(sign.theme) &&
                            policy.validate(sign.message, composing = false, boundaries) is InputDecision.Accepted
                    }.catch { error ->
                        if (error !is StorageException) throw error
                        manager.removeAllDynamicShortcuts()
                    }.collect { publish(manager, it) }
                } catch (_: IllegalStateException) {
                    // ShortcutManager can be unavailable while the Android user is locked.
                }
            }
        }
    }

    fun refresh() {
        // Foreground entry retries publication after any background rate limit.
        refreshes.tryEmit(Unit)
    }

    fun reportReplay(id: String) {
        try {
            context.getSystemService(ShortcutManager::class.java)?.reportShortcutUsed(ID_PREFIX + id)
        } catch (_: IllegalStateException) {
            // The user can lock the device before replay bookkeeping finishes.
        }
    }

    private fun publish(manager: ShortcutManager, recent: RecentHistory) {
        val launcher = ComponentName(context, MainActivity::class.java)
        val desired = recent.entries.mapIndexed { rank, entry ->
            val intent = Intent(ACTION_SHOW_HISTORY)
                .setComponent(target(context))
                .putExtra(EXTRA_ENTRY_ID, entry.id)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            ShortcutInfo.Builder(context, ID_PREFIX + entry.id)
                .setActivity(launcher)
                .setRank(rank)
                .setShortLabel(label(entry.sign.message))
                .setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
                .setIntent(intent)
                .build()
        }

        val pinned = manager.pinnedShortcuts.filter { it.id.startsWith(ID_PREFIX) }
        val deleted = pinned.filter { it.isEnabled && it.id.removePrefix(ID_PREFIX) !in recent.activeIds }.map { it.id }
        if (deleted.isNotEmpty()) manager.disableShortcuts(deleted, context.getText(R.string.history_shortcut_unavailable))
        val restored = pinned.filter { !it.isEnabled && it.id.removePrefix(ID_PREFIX) in recent.activeIds }.map { it.id }
        if (restored.isNotEmpty()) manager.enableShortcuts(restored)

        val current = manager.dynamicShortcuts.sortedBy { it.rank }
        if (current.map { it.id to it.shortLabel.toString() } == desired.map { it.id to it.shortLabel.toString() }) return
        if (desired.isEmpty()) {
            manager.removeAllDynamicShortcuts()
        } else if (!manager.setDynamicShortcuts(desired)) {
            // Removal is available even when Android rate-limits new publications.
            val desiredIds = desired.mapTo(HashSet()) { it.id }
            val obsolete = current.map { it.id }.filterNot { it in desiredIds }
            if (obsolete.isNotEmpty()) manager.removeDynamicShortcuts(obsolete)
        }
    }

    private fun label(message: String): String {
        val oneLine = message.replace(labelControls, "").replace(labelWhitespace, " ").trim()
        if (oneLine.isEmpty()) return context.getString(R.string.history)
        if (oneLine.length <= MAX_LABEL_LENGTH) return oneLine
        val end = boundaries.graphemeEnds(oneLine).lastOrNull { it < MAX_LABEL_LENGTH } ?: 0
        return oneLine.take(end).trimEnd() + "…"
    }

    companion object {
        private const val MAX_SHORTCUTS = 7
        private const val MAX_LABEL_LENGTH = 48
        private const val ID_PREFIX = "history:"
        private const val ACTION_SHOW_HISTORY = "ing.ovenl.toast.action.SHOW_HISTORY"
        private const val EXTRA_ENTRY_ID = "ing.ovenl.toast.extra.HISTORY_ENTRY_ID"
        private val labelWhitespace = Regex("[\\p{Z}\\s]+")
        private val labelControls = Regex("[\u061C\u200E\u200F\u202A-\u202E\u2066-\u2069\uFFFE\uFFFF]")

        private fun target(context: Context) = ComponentName(context, "ing.ovenl.toast.HistoryShortcut")

        fun entryId(context: Context, intent: Intent?): String? {
            // Android launches the private alias as Toast. MainActivity's exported entry is for ordinary launches.
            if (intent == null || intent.component != target(context) || intent.action != ACTION_SHOW_HISTORY ||
                intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
            ) return null
            return intent.getStringExtra(EXTRA_ENTRY_ID)
        }
    }
}
