package ing.ovenl.toast.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import ing.ovenl.toast.settings.captureDialogProperties

/** Real native AlertDialog with explicit, centered, bounded content inside a capture-allowed window.
 * Avoid platform minimum-width negotiation; retain native scrim, focus and dismissal ownership. */
@Composable
fun ToastAlertDialog(onDismissRequest:()->Unit,confirmButton:@Composable ()->Unit,
                     modifier:Modifier=Modifier,dismissButton:(@Composable ()->Unit)?=null,
                     title:(@Composable ()->Unit)?=null,text:(@Composable ()->Unit)?=null,
                     properties:DialogProperties=captureDialogProperties()) {
    val margin=if(LocalConfiguration.current.screenWidthDp<360) 16.dp else 32.dp
    AlertDialog(onDismissRequest=onDismissRequest,confirmButton=confirmButton,dismissButton=dismissButton,title=title,text=text,
        modifier=modifier.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max=560.dp).padding(horizontal=margin),
        properties=captureDialogProperties(properties.dismissOnBackPress,properties.dismissOnClickOutside),
        containerColor=ToastChrome.Surface,titleContentColor=ToastChrome.Text,textContentColor=ToastChrome.Secondary,shape=RoundedCornerShape(24.dp))
}
