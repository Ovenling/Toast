package ing.ovenl.toast.history

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ShortcutManager
import android.os.Looper
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.ToastApplication
import ing.ovenl.toast.data.HistoryWrite
import ing.ovenl.toast.editor.EditorAction
import ing.ovenl.toast.editor.EditorError
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.model.ThemeSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class HistoryShortcutsHostTest {
    private val app get() = ApplicationProvider.getApplicationContext<ToastApplication>()
    private val history get() = app.repositories.history
    private val manager get() = app.getSystemService(ShortcutManager::class.java)!!

    private fun publish() = app.repositories.historyShortcuts.refresh()
    private fun shortcuts() = manager.dynamicShortcuts.sortedBy { it.rank }
    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!condition() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }
    private fun awaitLabels(vararg labels: String) {
        await { shortcuts().map { it.shortLabel.toString() } == labels.toList() }
        assertEquals(labels.toList(), shortcuts().map { it.shortLabel.toString() })
    }

    @Test fun recent_distinct_messages_follow_history_and_the_platform_limit() = runBlocking {
        val entries = (1..9).associateWith { number ->
            (history.show(SignSnapshot("Sign $number", ThemeSnapshot()), 0, number.toLong()) as HistoryWrite.Saved).entry
        }
        val latest = (history.show(SignSnapshot("Sign 9", ThemeSnapshot(seed = 33)), 0, 10) as HistoryWrite.Saved).entry
        publish()
        awaitLabels("Sign 9", "Sign 8", "Sign 7", "Sign 6", "Sign 5", "Sign 4", "Sign 3")
        assertEquals(latest.id, HistoryShortcuts.entryId(app, shortcuts().first().intent))

        shadowOf(manager).setMaxShortcutCountPerActivity(3)
        publish()
        awaitLabels("Sign 9", "Sign 8", "Sign 7")
        val deleted = entries.getValue(8)
        val token = requireNotNull(history.delete(deleted.id, 11, 1000))
        awaitLabels("Sign 9", "Sign 7", "Sign 6")
        assertNull(history.findActive(deleted.id))
        history.undo(token, 12)
        awaitLabels("Sign 9", "Sign 8", "Sign 7")
        val replayed = entries.getValue(7)
        history.recordReplay(replayed.id, 13)
        awaitLabels("Sign 7", "Sign 9", "Sign 8")
        assertEquals(2, history.findActive(replayed.id)?.useCount)
        history.clear()
        history.recordReplay(replayed.id, 14)
        awaitLabels()
        assertNull(history.findActive(replayed.id))
    }

    @Test fun shortcut_carries_an_id_to_a_private_entry_point_and_keeps_full_text_in_room() = runBlocking {
        val sign = SignSnapshot("  Ada\n\t00427  ", ThemeSnapshot(seed = 77))
        val saved = (history.show(sign, 0, 1) as HistoryWrite.Saved).entry
        publish()
        awaitLabels("Ada 00427")
        val shortcut = shortcuts().single()
        val intent = shortcut.intent!!
        val launcher = ComponentName(app, MainActivity::class.java)
        assertEquals(launcher, shortcut.activity)
        val target = app.packageManager.getActivityInfo(intent.component!!, 0)
        assertFalse(target.exported)
        assertEquals(launcher.className, target.targetActivity)
        assertEquals(saved.id, HistoryShortcuts.entryId(app, intent))
        assertNull(HistoryShortcuts.entryId(app, Intent(intent).setComponent(launcher)))
        assertNull(HistoryShortcuts.entryId(app, Intent(intent).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
        assertEquals(sign, history.findActive(saved.id)?.sign)
    }

    @Test fun cold_and_warm_shortcut_intents_prepare_fullscreen_and_reject_deleted_signs() {
        val coldSign = SignSnapshot("Pickup\n00427", ThemeSnapshot(seed = 23))
        val warmSign = SignSnapshot("Table 8", ThemeSnapshot(seed = 45))
        val warmEntry = runBlocking {
            val entry = (history.show(warmSign, 0, 1) as HistoryWrite.Saved).entry
            assertTrue(history.show(coldSign, 0, 2) is HistoryWrite.Saved)
            entry
        }
        publish()
        awaitLabels("Pickup 00427", "Table 8")
        val (coldIntent, warmIntent) = shortcuts().map { requireNotNull(it.intent) }
        val previousContextMode = System.setProperty("robolectric.createActivityContexts", "true")
        try {
            val host = Robolectric.buildActivity(MainActivity::class.java, coldIntent).create().start().resume()
            try {
                val activity = host.get()
                val editor = activity.editor
                await { editor.state.value.pendingSign == coldSign }
                assertEquals(coldSign, editor.state.value.pendingSign)
                activity.exitDisplay()
                val draft = TextFieldValue("My draft")
                editor.onAction(EditorAction.Edit(draft))
                host.newIntent(warmIntent)
                await { editor.state.value.pendingSign == warmSign }
                assertEquals(warmSign, editor.state.value.pendingSign)
                assertEquals(draft, editor.state.value.value)
                runBlocking { history.delete(warmEntry.id, 3, 1000) }
                host.newIntent(warmIntent)
                await { editor.state.value.error == EditorError.HistoryShortcutUnavailable }
                assertEquals(EditorError.HistoryShortcutUnavailable, editor.state.value.error)
                assertNull(editor.state.value.pendingSign)
                assertFalse(editor.state.value.openingHistoryShortcut)
                assertEquals(draft, editor.state.value.value)
            } finally { host.pause().stop().destroy() }
        } finally {
            if (previousContextMode == null) System.clearProperty("robolectric.createActivityContexts")
            else System.setProperty("robolectric.createActivityContexts", previousContextMode)
        }
    }
}
