package ing.ovenl.toast.favorites

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import ing.ovenl.toast.ui.ToastChrome
import android.content.Context
import android.graphics.Insets
import android.view.View
import android.view.WindowInsets as NativeInsets
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.toArgb
import ing.ovenl.toast.data.StorageError
import ing.ovenl.toast.ui.ToastChromeTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FavoritesScreenHostTest {
    @get:Rule val compose = createComposeRule()

    @Test fun empty_and_search_empty_describe_manual_persistence_without_history_controls() {
        var state by mutableStateOf(FavoritesUiState(loading = false))
        compose.setContent { FavoritesTestTheme { FavoritesScreen(state, {}, {}, {}, {}, {}, {}) } }
        compose.onNodeWithText("Saved until you remove them").assertDoesNotExist()
        compose.onNodeWithText("No favorites yet").assertIsDisplayed()
        compose.onNodeWithTag("clear-history-button").assertDoesNotExist()
        compose.runOnIdle { state = state.copy(query = "missing") }
        compose.onNodeWithText("No matching favorites").assertIsDisplayed()
    }
    @Test fun exact_snapshot_thumbnail_actions_search_and_immediate_removal_with_undo_are_accessible() {
        val row = favorite("1", " 00427\n\nMeet here ", 1736094600000)
        var state by mutableStateOf(FavoritesUiState(entries = listOf(row), loading = false))
        var restored: String? = null; var query = ""; var confirmations = 0
        compose.setContent { FavoritesTestTheme { FavoritesScreen(state, { query = it }, { restored = it },
            { confirmations++; state = state.copy(entries = emptyList(), undoToken = ing.ovenl.toast.data.FavoriteUndoToken(row.id, Long.MAX_VALUE, 1), notice = FavoriteNotice.Removed) },
            { state = state.copy(entries = listOf(row), undoToken = null, notice = null) }, {}, {}) } }
        compose.onNodeWithTag("favorites-search").performTextInput("Meet"); assertEquals("Meet", query)
        compose.onNodeWithTag("favorites-restore-1").performClick(); assertEquals("1", restored)
        compose.onNodeWithTag("favorites-thumbnail-1", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Remove from favorites: ${row.sign.message}").performClick()
        assertEquals(1, confirmations)
        compose.onNodeWithText("Remove this favorite?").assertDoesNotExist()
        compose.onNodeWithTag("favorites-restore-1").assertDoesNotExist()
        compose.onNodeWithText("Favorite removed").assertIsDisplayed()
        compose.onNodeWithTag("favorites-undo").performClick()
        compose.onNodeWithTag("favorites-restore-1").assertIsDisplayed()
    }

    @Test fun removal_is_an_ephemeral_snackbar_and_expiry_leaves_no_label() {
        var state by mutableStateOf(FavoritesUiState(loading = false, notice = FavoriteNotice.Removed,
            undoToken = ing.ovenl.toast.data.FavoriteUndoToken("1", Long.MAX_VALUE, 1)))
        compose.setContent { FavoritesTestTheme { FavoritesScreen(state, {}, {}, {}, {}, {}, {}) } }
        compose.onNodeWithTag("favorites-removal-snackbar").assertIsDisplayed()
        compose.onNodeWithTag("favorites-undo").assertIsDisplayed().assertIsEnabled()
        compose.runOnIdle { state = state.copy(undoToken = null, notice = FavoriteNotice.UndoExpired) }
        compose.onNodeWithTag("favorites-removal-snackbar").assertDoesNotExist()
        compose.onNodeWithText("Favorite removed").assertDoesNotExist()
        compose.onNodeWithText("Undo expired").assertDoesNotExist()
        compose.onNodeWithText("Undo time has ended.").assertDoesNotExist()
    }
    @Test @Config(sdk = [36], qualifiers = "w280dp-h720dp-mdpi")
    fun snackbar_action_is_separate_from_text_and_has_readable_inverse_surface_color() {
        var font by mutableFloatStateOf(1f)
        lateinit var view: View
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,font)) { view=LocalView.current; FavoritesTestTheme { FavoritesScreen(FavoritesUiState(loading = false,
            notice = FavoriteNotice.Removed, undoToken = ing.ovenl.toast.data.FavoriteUndoToken("1", Long.MAX_VALUE, 1)),
            {}, {}, {}, {}, {}, {}) } } }
        for(scale in listOf(1f,2f)) {
            compose.runOnIdle { font=scale }
            val message = compose.onNodeWithText("Favorite removed").fetchSemanticsNode().boundsInRoot
            val action = compose.onNodeWithTag("favorites-undo").fetchSemanticsNode().boundsInRoot
            assertTrue("Snackbar action must not overlap message at $scale: $message / $action", message.right <= action.left)
            assertTrue("Undo retains a full accessible target", action.width >= 48f && action.height >= 48f)
            val container=compose.onNodeWithTag("favorites-removal-snackbar").fetchSemanticsNode().boundsInRoot
            assertTrue("Wrapped label and Undo stay inside Snackbar", message.top>=container.top && message.bottom<=container.bottom && action.right<=container.right)
            val textLayout=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            compose.onNodeWithText("Favorite removed").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(textLayout) }
            assertTrue("Every wrapped text line stays visible at $scale", message.height>=textLayout.single().size.height-1f)
            val readableAction = compose.runOnIdle {
                val root=view.rootView
                val bitmap=android.graphics.Bitmap.createBitmap(root.width,root.height,android.graphics.Bitmap.Config.ARGB_8888)
                try {
                    root.draw(android.graphics.Canvas(bitmap))
                    (action.top.toInt().coerceAtLeast(0) until action.bottom.toInt().coerceAtMost(bitmap.height)).any { y ->
                        (action.left.toInt().coerceAtLeast(0) until action.right.toInt().coerceAtMost(bitmap.width)).any { x ->
                            bitmap.getPixel(x,y)==ToastChrome.DisabledPrimary.toArgb()
                        }
                    }
                } finally { bitmap.recycle() }
            }
            assertTrue("Undo uses the readable inverse-primary color on the light snackbar", readableAction)
            screenshot(view, if(scale==2f) "favorites-snackbar-narrow-font2.png" else "favorites-snackbar-narrow.png")
        }
    }

    @Test fun read_failure_never_looks_like_empty_success_and_retry_is_accessible() {
        var retries = 0
        compose.setContent { FavoritesTestTheme { FavoritesScreen(FavoritesUiState(loading = false, readError = StorageError.ReadFailure), {}, {}, {}, {}, { retries++ }, {}) } }
        compose.onNodeWithText("No favorites yet").assertDoesNotExist()
        compose.onNodeWithText("Favorites could not be loaded. Your saved favorites have been kept.")
            .assertIsDisplayed().assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNodeWithText("Retry").performClick(); assertEquals(1, retries)
    }
    @Test fun failed_removal_keeps_row_and_retry_without_false_success() {
        val row = favorite("1", "Keep me", 1); var retries = 0
        compose.setContent { FavoritesTestTheme { FavoritesScreen(FavoritesUiState(entries = listOf(row), loading = false,
            deleteError = StorageError.WriteFailure), {}, {}, {}, {}, {}, {}, onRetryDelete = { retries++ }) } }
        compose.onNodeWithText("This favorite could not be removed. Try again.").assertIsDisplayed()
        compose.onNodeWithTag("favorites-restore-1").assertIsDisplayed()
        compose.onNodeWithText("Favorite removed").assertDoesNotExist()
        compose.onNodeWithTag("favorites-retry-remove").performClick(); assertEquals(1, retries)
    }
    @Test fun large_font_long_list_keeps_last_favorite_reachable_and_produces_host_evidence() {
        lateinit var view: android.view.View
        val rows = (0 until 650).map { favorite("$it", "Saved sign $it", 1736094600000 + it) }
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
            view = LocalView.current
            FavoritesTestTheme { FavoritesScreen(FavoritesUiState(entries = rows, loading = false), {}, {}, {}, {}, {}, {}) }
        } }
        compose.onNodeWithTag("favorites-search").assertIsDisplayed()
        screenshot(view, "favorites-200-percent.png")
        compose.onNodeWithTag("favorites-list").performScrollToKey("649")
        compose.onNodeWithTag("favorites-restore-649").assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithTag("favorites-remove-649").assertIsDisplayed().assertHasClickAction()
        screenshot(view, "favorites-long-list.png")
    }
    @Test @Config(sdk = [36], qualifiers = "w850dp-h393dp-mdpi")
    fun landscape_large_font_keeps_restore_and_remove_reachable() {
        lateinit var view: View
        val rows = (0 until 12).map { favorite("$it", "Long saved message $it", 1736094600000 + it) }
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
            view = LocalView.current
            FavoritesTestTheme { FavoritesScreen(FavoritesUiState(entries = rows, loading = false), {}, {}, {}, {}, {}, {}) }
        } }
        compose.onNodeWithTag("favorites-list").performScrollToKey("11")
        compose.onNodeWithTag("favorites-restore-11").assertIsDisplayed()
        compose.onNodeWithTag("favorites-remove-11").assertIsDisplayed()
        screenshot(view, "favorites-landscape-200-percent.png")
    }
    @Test @Config(sdk = [36], qualifiers = "w850dp-h393dp-mdpi")
    fun landscape_large_font_undo_stays_visible_and_accessible_with_a_long_list() {
        lateinit var view: View; var undos = 0
        val rows = (0 until 30).map { favorite("$it", "Saved sign $it", 1736094600000 + it) }
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
            view = LocalView.current
            FavoritesTestTheme { FavoritesScreen(FavoritesUiState(entries = rows, loading = false,
                notice = FavoriteNotice.Removed, undoToken = ing.ovenl.toast.data.FavoriteUndoToken("removed", Long.MAX_VALUE, 1)),
                {}, {}, {}, { undos++ }, {}, {}) }
        } }
        screenshot(view, "favorites-landscape-undo-before-assert.png")
        val rootBounds=compose.onNodeWithTag("favorites-root").fetchSemanticsNode().boundsInRoot
        val snackbarBounds=compose.onNodeWithTag("favorites-removal-snackbar").fetchSemanticsNode().boundsInRoot
        val undoBounds=compose.onNodeWithTag("favorites-undo").fetchSemanticsNode().boundsInRoot
        assertTrue("Undo must be inside the screen: root=$rootBounds snackbar=$snackbarBounds undo=$undoBounds", undoBounds.height>=48f && undoBounds.top>=rootBounds.top && undoBounds.bottom<=rootBounds.bottom)
        compose.onNodeWithTag("favorites-undo").assertIsDisplayed().assertIsEnabled().performClick()
        assertEquals(1, undos)
        screenshot(view, "favorites-landscape-undo-200-percent.png")
    }
    @Test @Config(sdk = [36], qualifiers = "w393dp-h850dp-mdpi")
    fun keyboard_and_system_insets_keep_search_and_row_actions_inside_safe_screen() {
        val insets = InsetView(androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>())
        lateinit var view: View
        val row = favorite("1", "Meet me here", 1736094600000)
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(1f), LocalView provides insets) {
                FavoritesTestTheme { FavoritesScreen(FavoritesUiState(entries = listOf(row), loading = false), {}, {}, {}, {}, {}, {}) }
            }
        }
        compose.runOnIdle { insets.dispatch(24, 28, 300) }
        val root = compose.onNodeWithTag("favorites-root").fetchSemanticsNode().boundsInRoot
        assertEquals(24f, root.top, .1f); assertEquals(550f, root.bottom, .1f)
        compose.onNodeWithTag("favorites-search").assertIsDisplayed()
        compose.onNodeWithTag("favorites-remove-1").performScrollTo().assertIsDisplayed()
        val remove = compose.onNodeWithTag("favorites-remove-1").fetchSemanticsNode().boundsInRoot
        assertTrue(remove.top >= root.top && remove.bottom <= root.bottom)
        screenshot(view, "favorites-keyboard-insets.png")
    }
    private class InsetView(context: Context) : View(context) {
        private var insets = NativeInsets.Builder().build()
        override fun getRootWindowInsets() = insets
        fun dispatch(top: Int, bottom: Int, ime: Int) {
            insets = NativeInsets.Builder()
                .setInsets(NativeInsets.Type.statusBars(), Insets.of(0, top, 0, 0))
                .setInsets(NativeInsets.Type.navigationBars(), Insets.of(0, 0, 0, bottom))
                .setInsets(NativeInsets.Type.ime(), Insets.of(0, 0, 0, ime))
                .setVisible(NativeInsets.Type.systemBars(), true).setVisible(NativeInsets.Type.ime(), ime > 0).build()
            dispatchApplyWindowInsets(insets)
        }
    }
    private fun screenshot(view: android.view.View, name: String) = compose.runOnIdle {
        val root = view.rootView
        val bitmap = android.graphics.Bitmap.createBitmap(root.width, root.height, android.graphics.Bitmap.Config.ARGB_8888)
        root.draw(android.graphics.Canvas(bitmap))
        val file = File("build/reports/native-host/favorites/$name"); file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
    }
}

@Composable
private fun FavoritesTestTheme(content: @Composable () -> Unit) {
    ToastChromeTheme { Surface(Modifier.fillMaxSize(), color = ToastChrome.Background) { content() } }
}
