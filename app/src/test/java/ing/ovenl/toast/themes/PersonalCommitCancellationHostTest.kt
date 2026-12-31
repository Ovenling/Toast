package ing.ovenl.toast.themes

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import org.junit.Rule
import org.robolectric.annotation.GraphicsMode
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.data.*
import ing.ovenl.toast.model.Destination
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Actual Activity-scoped cancellation and retained production VM across a real Room commit.
 * This deliberately does not claim the host drove the Save dialog/IME or Android process death.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalCommitCancellationHostTest {
    @get:Rule val compose=createEmptyComposeRule()
    @Test fun activity_recreation_after_real_commit_keeps_personal_identity_for_update() = exercise(true)
    @Test fun activity_recreation_before_real_commit_finishes_one_deliberate_save() = exercise(false)
    @Test fun save_for_editor_recreation_after_commit_selects_the_committed_snapshot_once() = exercise(true,true)
    @Test fun save_for_editor_recreation_before_commit_selects_the_committed_snapshot_once() = exercise(false,true)
    private fun exercise(commitFirst:Boolean,selectForEditor:Boolean=false) {
        val previous=System.setProperty("robolectric.createActivityContexts","true")
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val database=ToastDatabase.open(context,"task10-personal-${java.util.UUID.randomUUID()}.db")
        val real=RoomPersonalThemeRepository(database)
        val committed=CompletableDeferred<Unit>(); val release=CompletableDeferred<Unit>()
        val repository=object:PersonalThemeRepository by real {
            override suspend fun save(theme:PersonalTheme) { if(commitFirst) real.save(theme); committed.complete(Unit); release.await(); if(!commitFirst) real.save(theme) }
        }
        val owner=ThemeEditorViewModel(repository)
        val activity=Robolectric.buildActivity(MainActivity::class.java)
        ViewModelProvider(activity.get(),object:ViewModelProvider.Factory {
            override fun <T:ViewModel> create(modelClass:Class<T>):T { @Suppress("UNCHECKED_CAST") return owner as T }
        })[ThemeEditorViewModel::class.java]
        activity.setup()
        try {
            await { !owner.state.value.loading && activity.get().editor.state.value.hydrated }
            val original=activity.get().editor.state.value.draft
            owner.begin(ThemeCatalog.presets[4].snapshot)
            activity.get().navigation.openThemes(); activity.get().navigation.customizeTheme()
            val caller=activity.get().lifecycleScope.launch { owner.savePersonal(null,"Synthetic saved theme",selectForEditor) }
            await { committed.isCompleted }
            val committedBefore=runBlocking(Dispatchers.IO) { real.observe().first() }
            assertEquals(if(commitFirst) 1 else 0,committedBefore.size)
            assertTrue(owner.state.value.saving)
            activity.recreate()
            assertSame(owner,activity.get().themes)
            release.complete(Unit)
            await { !owner.state.value.saving }
            assertTrue("The old Activity's caller really was cancelled",caller.isCancelled)
            val saved=runBlocking(Dispatchers.IO) { real.observe().first().single() }
            assertEquals("Committed personal save identity must survive caller cancellation",saved.id,owner.state.value.selectedPersonalId)
            if(selectForEditor) {
                await { activity.get().navigation.destination==Destination.Editor }
                assertEquals(saved.snapshot,activity.get().editor.state.value.draft.theme)
                assertEquals(original.message,activity.get().editor.state.value.draft.message)
                assertNull(owner.state.value.savedForEditor)
            } else {
                assertEquals(original,activity.get().editor.state.value.draft)
                assertEquals(Destination.ThemeEditor,activity.get().navigation.destination)
            }
            val update=activity.get().lifecycleScope.launch { owner.savePersonal(owner.state.value.selectedPersonalId,"Updated synthetic") }
            await { update.isCompleted }
            val rows=runBlocking(Dispatchers.IO) { real.observe().first() }
            assertEquals(1,rows.size); assertEquals(saved.id,rows.single().id); assertEquals("Updated synthetic",rows.single().name)
        } finally {
            release.complete(Unit); activity.pause().stop().destroy(); database.close()
            previous?.let { System.setProperty("robolectric.createActivityContexts",it) } ?: System.clearProperty("robolectric.createActivityContexts")
        }
    }
    private fun await(condition:()->Boolean) {
        val end=System.nanoTime()+10_000_000_000L
        while(!condition() && System.nanoTime()<end) { compose.waitForIdle(); shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(5) }
        assertTrue("Expected Activity/Room state within ten seconds",condition())
    }
}
