package ing.ovenl.toast.favorites

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.R
import ing.ovenl.toast.data.StorageError

@Composable
fun SaveFavoriteButton(saved: Boolean, saving: Boolean, enabled: Boolean, onSave: () -> Unit, messageFirst:Boolean=false) {
    val label = stringResource(when { saving && saved -> R.string.favorite_removing; saving -> R.string.favorite_saving; saved -> R.string.favorite_saved; else -> R.string.save_favorite })
    val actionLabel = stringResource(if (saved) R.string.favorite_remove_action else R.string.save_favorite)
    OutlinedButton(onClick = onSave, enabled = enabled && !saving,
        shape=if(messageFirst) androidx.compose.foundation.shape.RoundedCornerShape(13.dp) else ButtonDefaults.outlinedShape,
        colors=if(messageFirst) ButtonDefaults.outlinedButtonColors(contentColor=ing.ovenl.toast.ui.ToastChrome.Secondary)
            else ButtonDefaults.outlinedButtonColors(),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("save-favorite")
            .semantics { stateDescription = label; onClick(label = actionLabel, action = null) }) {
        Icon(painterResource(if (saved) R.drawable.ic_star_filled else R.drawable.ic_star_outline), null, Modifier.size(if(messageFirst) 24.dp else 22.dp))
        Spacer(Modifier.width(10.dp))
        Text(label,style=if(messageFirst) MaterialTheme.typography.titleMedium else LocalTextStyle.current)
    }
}

@Composable
fun FavoriteFeedback(readError: StorageError?, saveError: StorageError?, onRetryRead: () -> Unit, onRetrySave: () -> Unit) {
    if (readError != null) {
        Text(stringResource(R.string.favorites_read_failure), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        TextButton(onClick = onRetryRead, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.retry)) }
    }
    if (saveError != null) {
        Text(stringResource(R.string.favorite_save_failure), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        TextButton(onClick = onRetrySave, enabled = readError == null, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.retry)) }
    }
}

/** Errors remain actionable at every origin; removal confirmation belongs only to Favorites. */
@Composable
fun FavoriteRemovalFeedback(state: FavoritesUiState, onRetryDelete: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (state.deleteError != null || state.cleanupError != null) {
            Text(stringResource(if (state.deleteError != null) R.string.favorite_remove_failure else R.string.favorite_cleanup_failure),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            TextButton(onClick = onRetryDelete, enabled = state.busyIds.isEmpty() && !state.undoInFlight,
                modifier = Modifier.heightIn(min = 48.dp).testTag("favorites-retry-remove")) { Text(stringResource(R.string.retry)) }
        }
        if (state.undoError != null) Text(stringResource(R.string.favorite_undo_failure),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

/** The retained ViewModel owns the accessible deadline, so rotation cannot restart the timer. */
@Composable
fun RemovalUndoSnackbar(message: String, tagPrefix: String, enabled: Boolean, onUndo: () -> Unit) {
    // Snackbar's text/action baseline layout assumes separate slots and a capped content width.
    // A directly measured surface keeps the complete wrapping label and action visible together.
    Surface(modifier = Modifier.fillMaxWidth().padding(12.dp).testTag("$tagPrefix-removal-snackbar"),
        shape = MaterialTheme.shapes.extraSmall, color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface, shadowElevation = 6.dp) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(message, modifier = Modifier.weight(1f).padding(end = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite })
            TextButton(onClick = onUndo, enabled = enabled,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.inversePrimary),
                modifier = Modifier.heightIn(min = 48.dp).testTag("$tagPrefix-undo")) {
                Text(stringResource(R.string.undo))
            }
        }
    }
}
