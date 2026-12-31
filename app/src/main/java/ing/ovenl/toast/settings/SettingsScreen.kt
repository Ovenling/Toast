package ing.ovenl.toast.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ing.ovenl.toast.R
import ing.ovenl.toast.ui.*

private val SettingsInset = 20.dp

/** Repository-free Display and Messages settings. Durable owners preserve read/write/recovery behavior. */
@Composable
fun SettingsScreen(state:SettingsState,currentThemeLabel:String,defaultThemeLabel:String,onUpdate:((ing.ovenl.toast.data.Preferences)->ing.ovenl.toast.data.Preferences)->Unit,
                   onUseTheme:()->Unit,onResetTheme:()->Unit,onRetry:()->Unit,onBack:()->Unit,editorReadFailed:Boolean=false,editorReading:Boolean=false) {
    val p=state.preferences
    val enabled=state.ready && !state.saving
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().testTag("settings-root")) {
        val compact=maxHeight<600.dp
        Column(Modifier.fillMaxSize()) {
            CompanionHeader(stringResource(R.string.settings),onBack,compact=compact)
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                val inset = Modifier.padding(horizontal=SettingsInset)
                val heading = inset.padding(top=12.dp,bottom=6.dp).semantics { heading() }
                if(!state.ready && state.error==null) Text(stringResource(R.string.settings_loading),modifier=inset)
                state.error?.let { Text(stringResource(if(it==SettingsError.Read) R.string.settings_read_failure else R.string.settings_write_failure),modifier=inset.semantics { liveRegion=LiveRegionMode.Polite }) }
                if(editorReadFailed && state.error!=SettingsError.Read) Text(stringResource(R.string.settings_editor_read_failure),modifier=inset.semantics { liveRegion=LiveRegionMode.Polite })
                if(state.error!=null || editorReadFailed) TextButton(onClick=onRetry,enabled=!state.saving && !editorReading,modifier=inset.heightIn(min=48.dp)) { Text(stringResource(R.string.retry)) }
                Text(stringResource(R.string.settings_display),color=ToastChrome.Primary,fontSize=16.sp,fontWeight=FontWeight.SemiBold,modifier=heading)
                SettingSwitch("settings-brightness",R.string.settings_increase_brightness,R.string.settings_increase_brightness_help,p.increaseScreenBrightness,enabled,divider=false) { value -> onUpdate { it.copy(increaseScreenBrightness=value) } }
                Text(stringResource(R.string.settings_messages),color=ToastChrome.Primary,fontSize=16.sp,fontWeight=FontWeight.SemiBold,modifier=heading)
                SettingSwitch("settings-history",R.string.settings_history,R.string.settings_history_help,p.historyEnabled,enabled) { value -> onUpdate { it.copy(historyEnabled=value) } }
                SettingSwitch("settings-draft",R.string.settings_draft,R.string.settings_draft_help,p.draftRestoreEnabled,enabled) { value -> onUpdate { it.copy(draftRestoreEnabled=value) } }

            }
        }
    }
}

@Composable
private fun SettingSwitch(tag:String,@StringRes title:Int,@StringRes help:Int,checked:Boolean,enabled:Boolean,divider:Boolean=true,onChange:(Boolean)->Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min=76.dp)
            .toggleable(checked,enabled=enabled,role=Role.Switch,onValueChange=onChange)
            .testTag(tag).padding(horizontal=SettingsInset,vertical=20.dp),
        verticalAlignment=Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end=12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            Text(stringResource(title),fontSize=19.sp,lineHeight=25.sp)
            Text(stringResource(help),fontSize=13.sp,lineHeight=19.sp,color=ToastChrome.Secondary)
        }
        Switch(checked,onCheckedChange=null,enabled=enabled,colors=SwitchDefaults.colors(checkedThumbColor=ToastChrome.OnPrimary,checkedTrackColor=ToastChrome.Primary),modifier=Modifier.clearAndSetSemantics { })
    }
    if(divider) HorizontalDivider(modifier=Modifier.padding(horizontal=SettingsInset),color=ToastChrome.Divider)
}
