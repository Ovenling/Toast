package ing.ovenl.toast.themes

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import ing.ovenl.toast.R
import ing.ovenl.toast.settings.captureDialogProperties
import ing.ovenl.toast.text.SystemFontCatalog
import ing.ovenl.toast.text.SystemFontOption
import ing.ovenl.toast.ui.ToastChrome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/** A bounded, searchable list: device font enumeration starts only while this dialog is open. */
@Composable
internal fun SystemFontPicker(selectedId:String,onSelect:(String)->Unit,onDismiss:()->Unit,
                              loadOptions:()->List<SystemFontOption> = SystemFontCatalog::options) {
    val generics=remember {listOf("sans-serif","serif","monospace").map {SystemFontOption(it,SystemFontCatalog.label(it))}}
    var options by remember {mutableStateOf(generics)}
    var query by rememberSaveable {mutableStateOf("")}
    var loading by remember {mutableStateOf(true)}
    var failed by remember {mutableStateOf(false)}
    var notice by remember {mutableStateOf<String?>(null)}
    var attempt by remember {mutableIntStateOf(0)}
    val currentLoader by rememberUpdatedState(loadOptions)
    LaunchedEffect(attempt) {
        loading=true
        failed=false
        try {
            val (available,inventoryNotice)=withContext(Dispatchers.IO) {currentLoader() to SystemFontCatalog.inventoryNotice()}
            options=generics+available.filter {it.id !in listOf("sans-serif","serif","monospace")}.distinctBy {it.id}
            notice=inventoryNotice
        } catch(e:CancellationException) {
            throw e
        } catch(_:Exception) {
            failed=true
        } finally {
            loading=false
        }
    }
    val search=query.trim()
    val shown=options.filter {search.isEmpty() || it.label.contains(search,ignoreCase=true)}
    val listState=rememberLazyListState()
    LaunchedEffect(search) {listState.scrollToItem(0)}
    Dialog(onDismissRequest=onDismiss,properties=captureDialogProperties()) {
        BoxWithConstraints(Modifier.fillMaxWidth().imePadding().padding(16.dp),contentAlignment=Alignment.Center) {
            Surface(Modifier.widthIn(max=560.dp).fillMaxWidth().heightIn(max=minOf(maxHeight,640.dp)),
                shape=RoundedCornerShape(24.dp),color=ToastChrome.Surface,contentColor=ToastChrome.Text) {
                Column(Modifier.padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Text(stringResource(R.string.theme_control_font),style=MaterialTheme.typography.titleLarge,
                            modifier=Modifier.weight(1f).semantics {heading()})
                        TextButton(onClick=onDismiss,modifier=Modifier.heightIn(min=48.dp).testTag("font-picker-close")) {
                            Text(stringResource(R.string.close_inspection))
                        }
                    }
                    OutlinedTextField(query,{query=it},singleLine=true,label={Text(stringResource(R.string.font_search))},
                        modifier=Modifier.fillMaxWidth().testTag("font-picker-search"))
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=false).selectableGroup().testTag("font-picker-list"),state=listState) {
                        if(search.isEmpty()) item(key="font-help") {
                            Text(stringResource(R.string.font_device_help),style=MaterialTheme.typography.bodySmall,
                                modifier=Modifier.padding(vertical=8.dp),color=ToastChrome.Secondary)
                        }
                        notice?.let {message -> item(key="font-notice") {
                            Text(message,style=MaterialTheme.typography.bodySmall,color=ToastChrome.Coral,
                                modifier=Modifier.padding(vertical=8.dp).testTag("font-picker-notice").semantics {liveRegion=LiveRegionMode.Polite})
                        }}
                        if(shown.isEmpty() && !loading && !failed) item(key="font-empty") {
                            Text(stringResource(R.string.font_no_matches),modifier=Modifier.padding(vertical=16.dp).testTag("font-picker-empty"),color=ToastChrome.Secondary)
                        }
                        items(shown,key={it.id}) {option ->
                            val selected=option.id==selectedId
                            Row(Modifier.fillMaxWidth().heightIn(min=48.dp)
                                .selectable(selected=selected,role=Role.RadioButton,onClick={onSelect(option.id)})
                                .testTag("option-typography.fontId-${option.id}").padding(horizontal=8.dp,vertical=8.dp),
                                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                RadioButton(selected=selected,onClick=null)
                                Text(systemFontLabel(option.id,option.label),modifier=Modifier.weight(1f))
                            }
                        }
                        if(loading) item(key="font-loading") {
                            Text(stringResource(R.string.font_loading),style=MaterialTheme.typography.bodySmall,color=ToastChrome.Secondary,
                                modifier=Modifier.padding(vertical=12.dp).testTag("font-picker-loading").semantics {liveRegion=LiveRegionMode.Polite})
                        }
                        if(failed) item(key="font-error") {
                            Column(Modifier.fillMaxWidth().padding(vertical=8.dp)) {
                                Text(stringResource(R.string.font_load_error),style=MaterialTheme.typography.bodySmall,color=ToastChrome.Coral,
                                    modifier=Modifier.testTag("font-picker-error").semantics {liveRegion=LiveRegionMode.Polite})
                                TextButton(onClick={attempt++},modifier=Modifier.heightIn(min=48.dp).testTag("font-picker-retry")) {
                                    Text(stringResource(R.string.retry))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun systemFontLabel(id:String,fallback:String?=null):String = when(id) {
    "sans-serif" -> stringResource(R.string.font_sans)
    "serif" -> stringResource(R.string.font_serif)
    "monospace" -> stringResource(R.string.font_monospace)
    else -> remember(id,fallback,SystemFontCatalog.revision) {fallback ?: SystemFontCatalog.label(id)}
}
