package ing.ovenl.toast.favorites

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.editor.EditorAction
import ing.ovenl.toast.model.Destination
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FavoritesActivityRetentionTest {
    private var previous: String? = null
    @Before fun nativeContext() { previous = System.setProperty("robolectric.createActivityContexts", "true") }
    @After fun restoreContext() { previous?.let { System.setProperty("robolectric.createActivityContexts", it) } ?: System.clearProperty("robolectric.createActivityContexts") }
    @Test fun rotation_retains_pending_removal_receipt_and_undo_restores_the_exact_favorite() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val before = controller.get()
            val repositories = (before.application as ing.ovenl.toast.ToastApplication).repositories
            val sign = ing.ovenl.toast.model.SignSnapshot("Rotation Undo", ing.ovenl.toast.model.ThemeSnapshot(seed = 871))
            val row = kotlinx.coroutines.runBlocking { repositories.favorites.add(sign, System.currentTimeMillis()) }
            await { before.favorites.state.value.savedSigns.contains(sign) }
            before.navigation.openFavorites(); before.favorites.requestDelete(row.id)
            await { before.favorites.state.value.undoToken != null }
            val token = before.favorites.state.value.undoToken
            controller.recreate(); val after = controller.get()
            assertSame(before.favorites, after.favorites)
            assertEquals(token, after.favorites.state.value.undoToken)
            assertFalse(sign in after.favorites.state.value.savedSigns)
            after.favorites.undo()
            await { sign in after.favorites.state.value.savedSigns }
            assertEquals(row, after.favorites.state.value.entries.single { it.id == row.id })
        } finally { controller.pause().stop().destroy() }
    }
    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 15_000_000_000L
        while (!condition() && System.nanoTime() < deadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(5)
        }
        assertTrue("Favorites did not reach the expected durable state", condition())
    }
    @Test fun activity_retains_favorites_search_editor_and_navigation_across_configuration() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val before = controller.get(); val favorites = before.favorites
            val editor = before.editor; val navigation = before.navigation
            val value = TextFieldValue("Café", TextRange(5), TextRange(3, 5))
            editor.onAction(EditorAction.Edit(value)); favorites.search("Cafe"); navigation.openFavorites()
            controller.recreate(); val after = controller.get()
            assertSame(favorites, after.favorites); assertSame(editor, after.editor); assertSame(navigation, after.navigation)
            assertEquals("Cafe", after.favorites.state.value.query)
            assertEquals(Destination.Favorites, after.navigation.destination); assertEquals(value, after.editor.state.value.value)
            assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER, after.requestedOrientation)
            assertEquals(0, after.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } finally { controller.pause().stop().destroy() }
    }
}
