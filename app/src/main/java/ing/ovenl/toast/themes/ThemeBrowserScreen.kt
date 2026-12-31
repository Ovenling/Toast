package ing.ovenl.toast.themes

import android.content.res.Configuration

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import ing.ovenl.toast.ui.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.settings.captureDialogProperties
import ing.ovenl.toast.settings.capturePopupProperties
import ing.ovenl.toast.R
import ing.ovenl.toast.editor.EditorPreview
import ing.ovenl.toast.editor.PreviewRendererRecovery
import ing.ovenl.toast.history.HistoryThemeThumbnail
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.AdmissionResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ThemeBrowserScreen(owner: ThemeEditorViewModel,state: ThemeEditorState,message: String,active: Boolean,
                       onCustomize:()->Unit,onApply:()->Unit,onCancel:()->Unit) {
    var selectedFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val hasPersonal=state.personalThemes.isNotEmpty()
    var previouslyHadPersonal by rememberSaveable { mutableStateOf(hasPersonal) }
    val initialFilter=if(hasPersonal) "mine" else ThemeFamily.Essentials.name
    val validFilter=selectedFilter?.takeIf { it=="mine" || ThemeFamily.entries.any { family -> family.name==it } }
    val filter=validFilter ?: initialFilter
    // Wait for the initial repository read, and never replace a deliberate family choice.
    // An explicitly opened empty My themes tab remains reachable; losing its last row
    // returns to Essentials instead of leaving the user on a stale personal selection.
    LaunchedEffect(state.loading,hasPersonal,selectedFilter) {
        if(!state.loading) {
            if(validFilter==null) selectedFilter=initialFilter
            else if(filter=="mine" && previouslyHadPersonal && !hasPersonal) selectedFilter=ThemeFamily.Essentials.name
            previouslyHadPersonal=hasPersonal
        }
    }
    val fallbackName=stringResource(R.string.custom_theme)
    val previewName=compactThemeName(state.displayName ?: fallbackName,compact=state.selectedPersonalId==null)
    val previewMessage=remember(previewName,fallbackName) { themeNamePreviewText(previewName,fallbackName) }
    val listedSelection=if(state.selectedPersonalId!=null) state.personalThemes.any {it.id==state.selectedPersonalId && it.snapshot==state.working}
        else ThemeCatalog.presets.any {ThemeCatalog.matches(it,state.working)}
    val showCurrentMenu=state.supported && !listedSelection
    val currentMenu:@Composable RowScope.()->Unit={
        if(showCurrentMenu) ThemeMenu("current",state.displayName ?: fallbackName,!state.saving,onCustomize)
    }
    val browserScroll=rememberScrollState()
    val compactBrowserScroll=rememberLazyListState()
    val scope=rememberCoroutineScope()
    var admission by remember(state.working,previewMessage) { mutableStateOf<AdmissionResult?>(null) }
    val preview:@Composable ()->Unit={
        if(state.supported) EditorPreview(SignSnapshot(previewMessage,state.working),true,{ _,result -> admission=result },owner.playback,active,state.paused,showRecovery=false)
    }
    val landscape=LocalConfiguration.current.orientation==Configuration.ORIENTATION_LANDSCAPE
    if(landscape) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding().testTag("themes-root")) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    CompanionHeader(stringResource(R.string.browse_themes),onCancel,compact=true,hasAction=showCurrentMenu,action=currentMenu)
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                        Box(Modifier.width(minOf(maxWidth,maxHeight*16f/9f))) { preview() }
                    }
                    ThemeActionFooter(state,onApply,onCancel)
                }
                ThemeBrowserChoices(owner,state,message,admission,filter,{selectedFilter=it},browserScroll,onCustomize,
                    Modifier.weight(1f).fillMaxHeight().testTag("theme-browser-list-pane"))
            }
        }
    } else {
        ThemePage("themes-root",R.string.browse_themes,state,onApply,onCancel,headerHasAction=showCurrentMenu,headerAction=currentMenu) {
            BoxWithConstraints(Modifier.weight(1f)) {
                val density=LocalDensity.current
                val choiceHeight=with(density) { maxOf(64.dp,23.sp.toDp()+20.dp) }
                // Categories occupy fixed space above the rows; reserve both before pinning.
                val categoryHeight=with(density) { maxOf(48.dp,20.sp.toDp()+16.dp) }
                val canPin=!state.supported || maxHeight>=maxWidth*9f/16f+categoryHeight+choiceHeight
                if(canPin) Column(Modifier.fillMaxSize()) {
                    preview()
                    ThemeBrowserChoices(owner,state,message,admission,filter,{selectedFilter=it},browserScroll,onCustomize,Modifier.weight(1f))
                } else LazyColumn(Modifier.fillMaxSize().testTag("theme-browser-content"),state=compactBrowserScroll) {
                    // On short screens the preview can scroll away, but categories remain
                    // pinned while the user browses the rows below them.
                    item("preview") { preview() }
                    stickyHeader("categories") {
                        ThemeBrowserFilters(filter) {
                            selectedFilter=it
                            scope.launch { compactBrowserScroll.scrollToItem(1) }
                        }
                    }
                    item("choices") { ThemeBrowserRows(owner,state,message,admission,filter,onCustomize) }
                }
            }
        }
    }
}

@Composable
private fun ThemeBrowserChoices(owner:ThemeEditorViewModel,state:ThemeEditorState,message:String,admission:AdmissionResult?,
                                filter:String,onFilter:(String)->Unit,scroll:ScrollState,onCustomize:()->Unit,modifier:Modifier=Modifier) {
    LaunchedEffect(filter) { scroll.scrollTo(0) }
    Column(modifier) {
        ThemeBrowserFilters(filter,onFilter)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
            ThemeBrowserRows(owner,state,message,admission,filter,onCustomize)
        }
    }
}

@Composable
private fun ThemeBrowserFilters(filter:String,onFilter:(String)->Unit) {
    Box(Modifier.fillMaxWidth().background(ToastChrome.Background).testTag("theme-filters").padding(horizontal=16.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterChip(filter=="mine",{ onFilter("mine") },label={ Text(stringResource(R.string.my_themes)) },modifier=Modifier.testTag("filter-mine"))
            ThemeFamily.entries.forEach { family -> FilterChip(filter==family.name,{ onFilter(family.name) },label={ Text(stringResource(family.label())) },modifier=Modifier.testTag("filter-${family.name}")) }
        }
    }
}

@Composable
private fun ThemeBrowserRows(owner:ThemeEditorViewModel,state:ThemeEditorState,message:String,admission:AdmissionResult?,filter:String,onCustomize:()->Unit) {
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        if(state.supported) PreviewRendererRecovery(owner.playback)
        ThemePreviewDetails(owner,state,message,admission)
        if(filter=="mine") {
            val themes=state.personalThemes
            if(state.loading) Text(stringResource(R.string.loading_themes))
            else if(themes.isEmpty() && state.error!=ThemeEditError.Storage) CompanionEmpty(stringResource(R.string.no_personal_themes),stringResource(R.string.no_personal_themes_help),R.drawable.ic_tune,Modifier.fillMaxWidth())
            themes.forEach { personal -> key(personal.id) {
                ThemeTile(personal.id,personal.name,personal.snapshot,
                    state.selectedPersonalId==personal.id && state.working==personal.snapshot,
                    { owner.select(personal.snapshot,personal.id) },
                    { owner.select(personal.snapshot,personal.id); onCustomize() },
                    onDelete={pendingDeleteId=personal.id},enabled=!state.saving && !deleting,compact=false)
            } }
        } else {
            ThemeCatalog.presets.filter { it.family.name==filter }.forEach { preset ->
                val selected=state.selectedPersonalId==null && ThemeCatalog.matches(preset,state.working)
                ThemeTile(preset.id,preset.name,if(selected) state.working else preset.snapshot,selected,
                    { owner.select(preset.snapshot) },
                    { if(!selected) owner.select(preset.snapshot); onCustomize() },enabled=!state.saving && !deleting)
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    val pending=state.personalThemes.firstOrNull {it.id==pendingDeleteId}
    if(pending!=null) ToastAlertDialog(onDismissRequest={if(!deleting) pendingDeleteId=null},
        title={Text(stringResource(R.string.personal_delete_title,pending.name))},
        text={Column {Text(stringResource(R.string.personal_delete_help));ThemeError(state.error,owner::retry)}},
        confirmButton={TextButton(onClick={if(!deleting) {deleting=true;scope.launch {
            try {owner.deletePersonal(pending.id);pendingDeleteId=null}
            catch(e:CancellationException) {throw e}
            catch(_:Exception) { /* Keep the confirmation and repository error. */ }
            finally {deleting=false}
        }}},enabled=!deleting,modifier=Modifier.testTag("personal-delete-confirm")) {Text(stringResource(R.string.delete),color=ToastChrome.Coral)}},
        dismissButton={TextButton(onClick={pendingDeleteId=null},enabled=!deleting,modifier=Modifier.testTag("personal-delete-cancel")) {Text(stringResource(R.string.cancel))}})

}

@Composable
private fun ThemeTile(id:String,name:String,theme:ThemeSnapshot,selected:Boolean,onSelect:()->Unit,
                      onCustomize:()->Unit,onDelete:(()->Unit)?=null,enabled:Boolean=true,compact:Boolean=true) {
    val displayName=compactThemeName(name,compact)
    val fallbackName=stringResource(R.string.custom_theme)
    // Each row owns its name, independent of the editor draft or selected preview.
    // Include name and recipe so renames and appearance edits invalidate the thumbnail.
    val previewSign=remember(displayName,fallbackName,theme) {
        SignSnapshot(themeNamePreviewText(displayName,fallbackName),theme)
    }
    HorizontalDivider(color=ToastChrome.Divider)
    Row(Modifier.fillMaxWidth().background(if(selected) ToastChrome.Surface else ToastChrome.Background),
        verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min=56.dp).clickable(enabled=enabled,role=Role.Button,onClick=onSelect)
            .testTag("theme-tile-$id").semantics(mergeDescendants=true) { this.selected=selected }.padding(vertical=8.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            val thumbnailModifier=Modifier.size(64.dp,36.dp).clip(RoundedCornerShape(4.dp)).border(1.dp,ToastChrome.Outline,RoundedCornerShape(4.dp))
            HistoryThemeThumbnail(previewSign,thumbnailModifier)
            Column(Modifier.weight(1f)) {
                Text(displayName,fontSize=16.sp,lineHeight=22.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                if(theme.motion.enabled) Text(stringResource(R.string.animated_theme),fontSize=12.sp,color=ToastChrome.Secondary)
            }
            if(selected) Icon(painterResource(R.drawable.ic_check),stringResource(R.string.selected_theme),Modifier.size(20.dp),tint=ToastChrome.Primary)
        }
        ThemeMenu(id,name,enabled,onCustomize,onDelete)
    }
}

@Composable
private fun ThemeMenu(id:String,name:String,enabled:Boolean,onCustomize:()->Unit,onDelete:(()->Unit)?=null) {
    var menu by rememberSaveable(id) { mutableStateOf(false) }
    val deleteLabel=stringResource(R.string.theme_delete_accessibility,name)
    Box {
        IconButton(onClick={menu=true},enabled=enabled,modifier=Modifier.size(48.dp).testTag("theme-menu-$id")) {
            Icon(painterResource(R.drawable.ic_more_vert),stringResource(R.string.theme_options_accessibility,name),Modifier.size(24.dp),tint=ToastChrome.Secondary)
        }
        DropdownMenu(expanded=menu,onDismissRequest={menu=false},properties=capturePopupProperties()) {
            DropdownMenuItem(text={Text(stringResource(R.string.customize_theme))},onClick={menu=false;onCustomize()},
                leadingIcon={Icon(painterResource(R.drawable.ic_tune),null)},modifier=Modifier.testTag("theme-customize"))
            if(onDelete!=null) DropdownMenuItem(text={Text(stringResource(R.string.delete),color=ToastChrome.Coral)},
                onClick={menu=false;onDelete()},leadingIcon={Icon(painterResource(R.drawable.ic_delete_outline),null,tint=ToastChrome.Coral)},
                modifier=Modifier.testTag("delete-personal-$id").semantics {contentDescription=deleteLabel})
        }
    }
}

@Composable
internal fun ThemePage(tag:String,title:Int,state:ThemeEditorState,onApply:()->Unit,onCancel:()->Unit,
                       onBack:()->Unit=onCancel,backLabel:String=stringResource(R.string.back_editor_accessibility),
                       backModifier:Modifier=Modifier,headerHasAction:Boolean=false,headerAction:@Composable RowScope.()->Unit={},actionLabel:Int=R.string.apply_theme,actionTag:String="theme-apply",footerDivider:Boolean=false,content:@Composable ColumnScope.()->Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding().testTag(tag)) {
        val compact=maxHeight<600.dp
        Column(Modifier.fillMaxSize()) {
            CompanionHeader(stringResource(title),onBack,backLabel,compact,backModifier,hasAction=headerHasAction,action=headerAction)
            content()
            if(footerDivider) HorizontalDivider(color=ToastChrome.Divider)
            ThemeActionFooter(state,onApply,onCancel,actionLabel,actionTag)
        }
    }
}

@Composable
internal fun ThemeActionFooter(state:ThemeEditorState,onApply:()->Unit,onCancel:()->Unit,actionLabel:Int=R.string.apply_theme,actionTag:String="theme-apply") {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stackActions=maxWidth<360.dp && LocalDensity.current.fontScale>1.3f
        val footer=Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=12.dp)
        val cancel:@Composable (Modifier)->Unit={modifier ->
            OutlinedButton(onClick=onCancel,shape=RoundedCornerShape(10.dp),modifier=modifier.heightIn(min=50.dp).testTag("theme-cancel"),colors=ButtonDefaults.outlinedButtonColors(contentColor=ToastChrome.Secondary)) {Text(stringResource(R.string.cancel),fontSize=18.sp,fontWeight=FontWeight.SemiBold)}
        }
        val apply:@Composable (Modifier)->Unit={modifier ->
            Button(onClick=onApply,enabled=state.supported && !state.saving,shape=RoundedCornerShape(10.dp),modifier=modifier.heightIn(min=50.dp).testTag(actionTag)) {Text(stringResource(actionLabel),fontSize=18.sp,fontWeight=FontWeight.SemiBold)}
        }
        if(stackActions) Column(footer,verticalArrangement=Arrangement.spacedBy(8.dp)) {cancel(Modifier.fillMaxWidth());apply(Modifier.fillMaxWidth())}
        else Row(footer,horizontalArrangement=Arrangement.spacedBy(10.dp)) {cancel(Modifier.weight(1f));apply(Modifier.weight(1f))}
    }
}

@Composable
internal fun ThemeSelectedPreview(owner:ThemeEditorViewModel,state:ThemeEditorState,message:String,active:Boolean,
                                  titleAction:@Composable RowScope.()->Unit={}) {
    val previewMessage=message.ifBlank { stringResource(R.string.theme_sample) }
    var admission by remember(state.working,previewMessage) { mutableStateOf<AdmissionResult?>(null) }
    if(state.supported) {
        EditorPreview(SignSnapshot(previewMessage,state.working),true,{ _,result -> admission=result },owner.playback,active,state.paused)
        ThemeSelectedTitle(state,titleAction=titleAction)
    }
    ThemePreviewDetails(owner,state,message,admission)
}

@Composable
internal fun ThemeSelectedTitle(state:ThemeEditorState,maxLines:Int=Int.MAX_VALUE,titleAction:@Composable RowScope.()->Unit={}) {
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min=40.dp)) {
        val label=compactThemeName(state.displayName ?: stringResource(R.string.custom_theme),compact=state.selectedPersonalId==null)
        if(maxWidth<330.dp || LocalDensity.current.fontScale>1.3f) Column {
            Text(label,fontSize=20.sp,lineHeight=26.sp,fontWeight=FontWeight.SemiBold,maxLines=maxLines,overflow=TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End,content=titleAction)
        } else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(label,fontSize=20.sp,lineHeight=26.sp,fontWeight=FontWeight.SemiBold,maxLines=maxLines,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f))
            titleAction()
        }
    }
}

@Composable
internal fun ThemePreviewDetails(owner:ThemeEditorViewModel,state:ThemeEditorState,message:String,admission:AdmissionResult?) {
    if(state.supported) {
        if(admission?.canShow==false) Text(stringResource(R.string.theme_fit_warning),modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite })
    }
    ThemeRecovery(owner,state)
    ThemeError(state.error,owner::retry)
}

@Composable
internal fun ThemeError(error:ThemeEditError?,retry:()->Unit) {
    error?.let { Text(stringResource(when(it) {
        ThemeEditError.Hex -> R.string.theme_hex_error
        ThemeEditError.Value -> R.string.theme_value_error
        ThemeEditError.LayerLimit -> R.string.theme_layer_limit
        ThemeEditError.Storage -> R.string.theme_storage_error
        ThemeEditError.Name -> R.string.theme_name_error
        ThemeEditError.Missing -> R.string.personal_missing
        ThemeEditError.Conflict -> R.string.personal_conflict
    }),modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite }) }
    if(error==ThemeEditError.Storage) TextButton(onClick=retry) { Text(stringResource(R.string.retry)) }
}

@Composable
internal fun ThemeRecovery(owner:ThemeEditorViewModel,state:ThemeEditorState) {
    var show by remember(state.working.rendererId,state.working.rendererVersion) { mutableStateOf(!state.supported) }
    if(!state.supported) {
        if(show) ToastAlertDialog(properties=captureDialogProperties(),onDismissRequest={ show=false },title={ Text(stringResource(R.string.theme_recovery_title)) },text={ Text(stringResource(R.string.theme_recovery_body)) },
            confirmButton={ TextButton(onClick={ owner.recoverClassic(); show=false },modifier=Modifier.testTag("recovery-confirm")) { Text(stringResource(R.string.theme_use_classic)) } },
            dismissButton={ TextButton(onClick={ show=false },modifier=Modifier.testTag("recovery-keep")) { Text(stringResource(R.string.theme_keep_original)) } })
        else Box(Modifier.fillMaxWidth().padding(16.dp)) { TextButton(onClick={ show=true },modifier=Modifier.testTag("theme-recover")) { Text(stringResource(R.string.theme_recovery_title)) } }
    }
}

private fun ThemeFamily.label()=when(this) {
    ThemeFamily.Essentials -> R.string.family_essentials; ThemeFamily.Gradients -> R.string.family_gradients
    ThemeFamily.Generative -> R.string.family_generative; ThemeFamily.TaxiTravel -> R.string.family_taxi
    ThemeFamily.Halloween -> R.string.family_halloween; ThemeFamily.Christmas -> R.string.family_christmas
    ThemeFamily.Celebration -> R.string.family_celebration; ThemeFamily.AmbientMotion -> R.string.family_ambient
    ThemeFamily.Postcards -> R.string.family_postcards
}
