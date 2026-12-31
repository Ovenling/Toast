package ing.ovenl.toast.history

import androidx.compose.foundation.shape.RoundedCornerShape
import ing.ovenl.toast.ui.ToastChrome
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.settings.captureDialogProperties
import ing.ovenl.toast.ui.ToastAlertDialog
import ing.ovenl.toast.R
import ing.ovenl.toast.data.StorageError

@Composable
fun ClearHistoryDialog(count: Int, inFlight: Boolean, error: StorageError?, onCancel: () -> Unit,
                       onConfirm: () -> Unit) {
    val cancelFocus = remember { FocusRequester() }
    val title = stringResource(R.string.clear_history_title)
    ToastAlertDialog(onDismissRequest = { if (!inFlight) onCancel() },
        properties = captureDialogProperties(dismissOnBackPress = !inFlight, dismissOnClickOutside = !inFlight),
        modifier = Modifier.semantics { paneTitle = title; isTraversalGroup = true },
        title = { Text(title, modifier = Modifier.semantics { heading(); traversalIndex = 0f }) },
        text = { androidx.compose.foundation.layout.Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(pluralStringResource(R.plurals.clear_history_body, count, count))
            if (error != null) Text(stringResource(R.string.clear_history_failure), color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (inFlight) Text(stringResource(R.string.clearing_history), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        } },
        confirmButton = { TextButton(onClick = onConfirm, enabled = !inFlight,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.heightIn(min = 48.dp).testTag("clear-history-confirm").semantics { traversalIndex = 2f }) { Text(stringResource(if (error == null) R.string.clear_history else R.string.retry)) } },
        dismissButton = { OutlinedButton(onClick = onCancel, enabled = !inFlight,
            modifier = Modifier.heightIn(min = 48.dp).focusProperties { canFocus = true }.focusRequester(cancelFocus).semantics { traversalIndex = 1f }) { Text(stringResource(R.string.cancel)) }
            // AlertDialog subcomposes buttons during layout. Request only after this target is attached.
            LaunchedEffect(Unit) { if (!inFlight) cancelFocus.requestFocus() }
        })
}
