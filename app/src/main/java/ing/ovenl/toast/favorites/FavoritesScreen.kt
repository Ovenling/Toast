package ing.ovenl.toast.favorites

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.R
import ing.ovenl.toast.history.SavedSignRow
import ing.ovenl.toast.model.ThemeSnapshot
import ing.ovenl.toast.themes.ThemeCatalog
import ing.ovenl.toast.ui.*

@Composable
fun FavoritesScreen(state: FavoritesUiState, onSearch: (String) -> Unit, onRestore: (String) -> Unit,
                    onRemove: (String) -> Unit, onUndo: () -> Unit,
                    onRetry: () -> Unit, onBack: () -> Unit, themeLabel: (ThemeSnapshot) -> String? = { null }, onRetrySave: () -> Unit = {}, onRetryDelete: () -> Unit = {}) {
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding().testTag("favorites-root")) {
        val compact = maxHeight < 600.dp
        Column(Modifier.fillMaxSize()) {
            CompanionHeader(stringResource(R.string.favorites), onBack, compact = compact)
            LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("favorites-list"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
                item("search") {
                    val searchLabel = stringResource(R.string.favorites_search)
                    OutlinedTextField(value = state.query, onValueChange = onSearch, singleLine = true,
                        placeholder = { Text(searchLabel) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_search), null, Modifier.size(26.dp), tint = ToastChrome.Secondary) },
                        shape = RoundedCornerShape(8.dp), colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = ToastChrome.Surface),
                        modifier = Modifier.fillMaxWidth().testTag("favorites-search").semantics { contentDescription = searchLabel })
                }
                item("spacing") { Spacer(Modifier.height(12.dp)) }
                if (state.loading) item("loading") { Text(stringResource(R.string.favorites_loading)) }
                if (state.readError != null || state.saveError != null) item("error") { FavoriteFeedback(state.readError, state.saveError, onRetry, onRetrySave) }
                if (!state.loading && state.entries.isEmpty() && state.readError == null) item("empty") {
                    val noMatches = state.query.isNotEmpty()
                    Box(Modifier.fillMaxWidth().heightIn(min = if (compact) 180.dp else 460.dp), contentAlignment = Alignment.Center) {
                        CompanionEmpty(stringResource(if (noMatches) R.string.favorites_no_matches else R.string.favorites_empty),
                            stringResource(if (noMatches) R.string.favorites_no_matches_help else R.string.favorites_empty_help), R.drawable.ic_star_outline)
                    }
                }
                items(state.entries, key = { it.id }) { entry ->
                    val label = compactThemeName(themeLabel(entry.sign.theme) ?: stringResource(if (entry.sign.theme == ThemeCatalog.classic) R.string.classic_theme else R.string.custom_theme))
                    SavedSignRow(entry.id, entry.sign, entry.createdAt, label, entry.id !in state.busyIds && !state.undoInFlight,
                        { onRestore(entry.id) }, { onRemove(entry.id) }, tagPrefix = "favorites",
                        removeLabel = stringResource(R.string.favorite_remove_accessibility, entry.sign.message))
                }
            }
            FavoriteRemovalFeedback(state, onRetryDelete)
            if (state.undoToken != null) RemovalUndoSnackbar(stringResource(R.string.favorite_removed), "favorites",
                !state.undoInFlight && state.busyIds.isEmpty() && state.savingSigns.isEmpty(), onUndo)
        }
    }
}
