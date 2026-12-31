package ing.ovenl.toast.themes

import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.layout.onSizeChanged
import ing.ovenl.toast.editor.EditorPreview
import ing.ovenl.toast.editor.PreviewRendererRecovery
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.text.AdmissionResult

import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import ing.ovenl.toast.ui.*
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.settings.captureDialogProperties
import ing.ovenl.toast.settings.capturePopupProperties
import ing.ovenl.toast.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ThemeEditorScreen(owner:ThemeEditorViewModel,state:ThemeEditorState,message:String,active:Boolean,
                      onBrowse:()->Unit,onCancel:()->Unit) {
    var section by rememberSaveable { mutableStateOf(ThemeSection.Text) }
    var saveDialog by rememberSaveable { mutableStateOf(false) }
    var colorPickerId by rememberSaveable { mutableStateOf<String?>(null) }
    val settingsScroll=rememberScrollState()
    val compactSettingsScroll=rememberLazyListState()
    val scope=rememberCoroutineScope()
    val fallbackName=stringResource(R.string.custom_theme)
    val previewName=compactThemeName(state.customizationDisplayName ?: fallbackName,
        compact=state.selectedPersonalId==null)
    val previewMessage=remember(previewName,fallbackName) { themeNamePreviewText(previewName,fallbackName) }
    var admission by remember(state.working,previewMessage) { mutableStateOf<AdmissionResult?>(null) }
    val preview:@Composable ()->Unit={
        if(state.supported) EditorPreview(SignSnapshot(previewMessage,state.working),true,{ _,result -> admission=result },
            owner.playback,active,state.paused,showRecovery=false)
    }
    if(LocalConfiguration.current.orientation==Configuration.ORIENTATION_LANDSCAPE) {
        Row(Modifier.fillMaxSize().safeDrawingPadding().imePadding().testTag("theme-editor-root")) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                var headerHeightPx by remember { mutableIntStateOf(0) }
                var footerHeightPx by remember { mutableIntStateOf(0) }
                val leftScroll=rememberScrollState()
                val scrollChrome=with(LocalDensity.current) { maxHeight.roundToPx()<headerHeightPx+footerHeightPx+64.dp.roundToPx() }
                val previewWidth=minOf(maxWidth,maxHeight*16f/9f)
                Column(Modifier.fillMaxSize().then(if(scrollChrome) Modifier.verticalScroll(leftScroll) else Modifier)) {
                    // Measure chrome at its natural height, even while a keyboard constrains
                    // the window. If it consumes the preview, only the left pane scrolls.
                    Box(Modifier.fillMaxWidth().wrapContentHeight(unbounded=true).onSizeChanged {headerHeightPx=it.height}) {
                        CompanionHeader(stringResource(R.string.customize_theme),onBrowse,stringResource(R.string.back_to_themes),
                            compact=true,backModifier=Modifier.testTag("theme-back-browser"),hasAction=true) {
                            ThemeCustomizerOptions(owner,state,section)
                        }
                    }
                    if(scrollChrome) Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
                        Box(Modifier.width(previewWidth)) { preview() }
                    } else BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                        // Constrain width before measuring to retain 16:9 preview geometry.
                        Box(Modifier.width(minOf(maxWidth,maxHeight*16f/9f))) { preview() }
                    }
                    Box(Modifier.fillMaxWidth().wrapContentHeight(unbounded=true).onSizeChanged {footerHeightPx=it.height}) {
                        Column {
                            HorizontalDivider(color=ToastChrome.Divider)
                            ThemeActionFooter(state,{saveDialog=true},onCancel,R.string.save_as_new_theme,"theme-save-personal")
                        }
                    }
                }
            }
            ThemeEditorSettings(owner,state,message,admission,section,{section=it},settingsScroll,{colorPickerId=it},
                Modifier.weight(1f).fillMaxHeight())
        }
    } else {
        ThemePage("theme-editor-root",R.string.customize_theme,state,{saveDialog=true},onCancel,onBack=onBrowse,
            backLabel=stringResource(R.string.back_to_themes),backModifier=Modifier.testTag("theme-back-browser"),
            headerHasAction=true,headerAction={ThemeCustomizerOptions(owner,state,section)},
            actionLabel=R.string.save_as_new_theme,actionTag="theme-save-personal",footerDivider=true) {
            BoxWithConstraints(Modifier.weight(1f)) {
                val density=LocalDensity.current
                val settingsMinimum=with(density) { maxOf(120.dp,23.sp.toDp()*2+48.dp) }
                val canPin=!state.supported || maxHeight>=maxWidth*9f/16f+settingsMinimum
                if(canPin) Column(Modifier.fillMaxSize()) {
                    preview()
                    ThemeEditorSettings(owner,state,message,admission,section,{section=it},settingsScroll,{colorPickerId=it},Modifier.weight(1f))
                } else LazyColumn(Modifier.fillMaxSize().testTag("theme-editor-settings"),state=compactSettingsScroll) {
                    // In a short viewport the full-width preview may scroll away, while the
                    // section navigation stays pinned and every control remains reachable.
                    item("preview") { preview() }
                    stickyHeader("sections") {
                        ThemeSectionTabs(section) {
                            section=it
                            scope.launch { compactSettingsScroll.scrollToItem(1) }
                        }
                    }
                    item("controls") { ThemeEditorSettingsContent(owner,state,message,admission,section,{colorPickerId=it}) }
                }
            }
        }
    }
    // One stable dialog callsite preserves partial color edits across responsive layout changes.
    colorPickerId?.let {id ->
        ThemeControls.descriptors(state.working).firstOrNull {it.id==id && it.kind==ControlKind.Color}?.let {descriptor ->
            val label=stringResource(descriptor.labelResource)
            ColorPicker((owner.value(id) as ControlValue.Color).value,id,id=="layers[0].color",label,
                stringResource(R.string.theme_hex_accessibility,controlAccessibleLabel(descriptor)),
                {hex -> owner.setHex(id,hex).also {if(it) colorPickerId=null}},{colorPickerId=null})
        }
    }
    if(saveDialog) PersonalThemeDialog(owner,state) { saveDialog=false }
}

@Composable
private fun ThemeSectionTabs(section:ThemeSection,onSection:(ThemeSection)->Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(ToastChrome.Background).testTag("theme-sections").padding(horizontal=10.dp)) {
        val compactTabs=maxWidth>=350.dp && LocalDensity.current.fontScale<=1.3f
        val tabSize=if(compactTabs && maxWidth<410.dp) 15.sp else 16.sp
        Row(if(compactTabs) Modifier.fillMaxWidth() else Modifier.horizontalScroll(rememberScrollState())) {
            ThemeSection.entries.forEach {entry ->
                Column(if(compactTabs) Modifier.weight(1f) else Modifier.width(IntrinsicSize.Max)) {
                    TextButton(onClick={onSection(entry)},contentPadding=PaddingValues(horizontal=if(compactTabs) 2.dp else 10.dp),
                        modifier=Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("section-${entry.name}").semantics {selected=section==entry},
                        colors=ButtonDefaults.textButtonColors(contentColor=if(section==entry) ToastChrome.Primary else ToastChrome.Secondary)) {
                        Text(stringResource(entry.label()),fontSize=tabSize,fontWeight=if(section==entry) FontWeight.SemiBold else FontWeight.Normal)
                    }
                    HorizontalDivider(thickness=2.dp,color=if(section==entry) ToastChrome.Primary else ToastChrome.Divider)
                }
            }
        }
    }
}

@Composable
private fun ThemeEditorSettings(owner:ThemeEditorViewModel,state:ThemeEditorState,message:String,admission:AdmissionResult?,
                                section:ThemeSection,onSection:(ThemeSection)->Unit,scroll:ScrollState,onPickColor:(String)->Unit,
                                modifier:Modifier=Modifier) {
    LaunchedEffect(section) { scroll.scrollTo(0) }
    Column(modifier.testTag("theme-editor-settings")) {
        ThemeSectionTabs(section,onSection)
        ThemeEditorSettingsContent(owner,state,message,admission,section,onPickColor,Modifier.weight(1f).verticalScroll(scroll))
    }
}

@Composable
private fun ThemeEditorSettingsContent(owner:ThemeEditorViewModel,state:ThemeEditorState,message:String,admission:AdmissionResult?,
                                       section:ThemeSection,onPickColor:(String)->Unit,modifier:Modifier=Modifier) {
    var spacingExpanded by rememberSaveable { mutableStateOf(false) }
    Column(modifier.padding(horizontal=18.dp)) {
        if(state.supported) PreviewRendererRecovery(owner.playback)
        ThemePreviewDetails(owner,state,message,admission)
        val descriptors=ThemeControls.descriptors(state.working).filter { it.section==section }
        if(section==ThemeSection.Text) {
            val primary=listOf("typography.fontId","textColor","typography.weight")
            primary.forEach { id -> descriptors.firstOrNull {it.id==id}?.let { descriptor ->
                key(descriptor.id) {ThemeControl(descriptor,owner.value(descriptor.id),owner::set,onPickColor)}
            } }
            val centered=state.working.layout.horizontal==ing.ovenl.toast.model.HorizontalAlignment.Center &&
                state.working.layout.vertical==ing.ovenl.toast.model.VerticalAlignment.Center
            val alignment=if(centered) stringResource(R.string.theme_centered) else
                "${state.working.layout.horizontal} · ${state.working.layout.vertical}"
            val summary=stringResource(R.string.theme_spacing_summary,alignment,state.working.layout.paddingDp.toString())
            Row(Modifier.fillMaxWidth().heightIn(min=76.dp).clickable(role=Role.Button) {spacingExpanded=!spacingExpanded}
                .testTag("theme-spacing-layout").padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    Text(stringResource(R.string.theme_spacing_layout),fontSize=17.sp,fontWeight=FontWeight.SemiBold)
                    Text(summary,fontSize=14.sp,color=ToastChrome.Secondary)
                }
                Icon(painterResource(R.drawable.ic_expand_more),null,
                    Modifier.size(24.dp).then(if(spacingExpanded) Modifier.rotate(180f) else Modifier),tint=ToastChrome.Secondary)
            }
            HorizontalDivider(color=ToastChrome.Divider)
            if(spacingExpanded) descriptors.filter {it.id !in primary}.forEach { descriptor ->
                key(descriptor.id) {ThemeControl(descriptor,owner.value(descriptor.id),owner::set,onPickColor)}
            }
        } else descriptors.forEach { descriptor ->
            key(descriptor.id) {ThemeControl(descriptor,owner.value(descriptor.id),owner::set,onPickColor)}
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ThemeCustomizerOptions(owner:ThemeEditorViewModel,state:ThemeEditorState,section:ThemeSection) {
    var expanded by remember {mutableStateOf(false)}
    Box {
        IconButton(onClick={expanded=true},modifier=Modifier.size(48.dp).testTag("theme-customize-options")) {
            Icon(painterResource(R.drawable.ic_more_vert),stringResource(R.string.theme_customize_options),
                Modifier.size(24.dp),tint=ToastChrome.Secondary)
        }
        DropdownMenu(expanded,{expanded=false},properties=capturePopupProperties()) {
            DropdownMenuItem(text={Text(stringResource(R.string.reset_section))},onClick={expanded=false;owner.resetSection(section)},
                modifier=Modifier.testTag("theme-reset-section"))
            DropdownMenuItem(text={Text(stringResource(R.string.reset_theme))},onClick={expanded=false;owner.resetTheme()},
                modifier=Modifier.testTag("theme-reset-all"))
            if(state.canUndo) DropdownMenuItem(text={Text(stringResource(R.string.undo))},onClick={expanded=false;owner.undoReset()},
                modifier=Modifier.testTag("theme-undo"))
        }
    }
}

@Composable
private fun controlAccessibleLabel(d:ControlDescriptor):String {
    val label=stringResource(d.labelResource)
    val indices=Regex("\\[(\\d+)]").findAll(d.id).map {it.groupValues[1].toInt()+1}.toList()
    if(indices.isEmpty()) return label
    return "$label, " + stringResource(R.string.theme_layer_number,indices[0]) +
        if(indices.size>1) " · " + stringResource(if(".stops[" in d.id) R.string.theme_stop_number else R.string.theme_color_number,indices[1]) else ""
}

@Composable
private fun ThemeControl(d:ControlDescriptor,value:ControlValue,set:(String,ControlValue)->Unit,onPickColor:(String)->Unit) {
    val label=stringResource(d.labelResource)
    val indices=Regex("\\[(\\d+)]").findAll(d.id).map { it.groupValues[1].toInt()+1 }.toList()
    val context=if(indices.isEmpty()) label else stringResource(R.string.theme_layer_number,indices[0]) +
        if(indices.size>1) " · " + stringResource(if(".stops[" in d.id) R.string.theme_stop_number else R.string.theme_color_number,indices[1]) else ""
    val accessibleLabel=if(indices.isEmpty()) label else "$label, $context"
    val numericLabel=stringResource(R.string.theme_numeric_accessibility,accessibleLabel)
    Column(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        // Indexed field context remains visible and spoken so repeated layer controls are distinct.
        if(d.id.startsWith("layers[")) Text(context,style=MaterialTheme.typography.bodySmall,color=ToastChrome.Secondary)
        when(value) {
            is ControlValue.Number -> ThemeNumberControl(d,value,label,accessibleLabel,numericLabel,set)
            is ControlValue.Color -> {
                val pickerLabel=stringResource(R.string.theme_picker_accessibility,accessibleLabel)
                ThemeControlRow(label) {modifier ->
                    OutlinedButton(onClick={onPickColor(d.id)},shape=RoundedCornerShape(6.dp),
                        modifier=modifier.heightIn(min=44.dp).testTag("picker-${d.id}").semantics {contentDescription=pickerLabel},
                        colors=ButtonDefaults.outlinedButtonColors(contentColor=ToastChrome.Text),
                        contentPadding=PaddingValues(horizontal=10.dp,vertical=8.dp)) {
                        Box(Modifier.size(24.dp).border(1.dp,ToastChrome.Outline,RoundedCornerShape(5.dp))
                            .background(Color(value.value.toInt()),RoundedCornerShape(5.dp)))
                        Spacer(Modifier.width(10.dp))
                        Text(colorLabel(value.value),fontSize=16.sp,modifier=Modifier.weight(1f))
                        Icon(painterResource(R.drawable.ic_expand_more),null,Modifier.size(24.dp),tint=ToastChrome.Secondary)
                    }
                }
            }
            is ControlValue.Choice -> {
                var expanded by remember {mutableStateOf(false)}
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val stacked=maxWidth<330.dp || LocalDensity.current.fontScale>1.3f
                    val menu:@Composable (Modifier)->Unit={modifier ->
                        Box(modifier) {
                            OutlinedButton(onClick={expanded=true},shape=RoundedCornerShape(6.dp),modifier=Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("choice-${d.id}").semantics {contentDescription=accessibleLabel},
                                colors=ButtonDefaults.outlinedButtonColors(contentColor=ToastChrome.Text),contentPadding=PaddingValues(horizontal=12.dp,vertical=8.dp)) {
                                Text(if(d.id=="layers") stringResource(R.string.add_layer) else choiceLabel(d.id,value.value),fontSize=16.sp,modifier=Modifier.weight(1f))
                                Icon(painterResource(R.drawable.ic_expand_more),null,Modifier.size(24.dp),tint=ToastChrome.Secondary)
                            }
                            if(d.id=="typography.fontId") {
                                if(expanded) SystemFontPicker(value.value,{choice -> set(d.id,ControlValue.Choice(choice));expanded=false},{expanded=false})
                            } else DropdownMenu(expanded,{expanded=false},properties=capturePopupProperties()) {d.choices.forEach {choice ->
                                DropdownMenuItem(text={Text(choiceLabel(d.id,choice))},onClick={set(d.id,ControlValue.Choice(choice));expanded=false},modifier=Modifier.testTag("option-${d.id}-$choice"))
                            }}
                        }
                    }
                    if(stacked) Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {Text(label,fontSize=16.sp,fontWeight=FontWeight.SemiBold);menu(Modifier.fillMaxWidth())}
                    else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Text(label,fontSize=16.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f));menu(Modifier.weight(1.2f))
                    }
                }
            }
            is ControlValue.Toggle -> Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(label,fontSize=16.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
                Switch(value.value,{set(d.id,ControlValue.Toggle(it))},modifier=Modifier.testTag("toggle-${d.id}").semantics {contentDescription=accessibleLabel})
            }
        }
    }
    HorizontalDivider(color=ToastChrome.Divider)
}

@Composable
private fun ThemeControlRow(label:String,content:@Composable (Modifier)->Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if(maxWidth<300.dp || LocalDensity.current.fontScale>1.3f) Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(label,fontSize=16.sp,fontWeight=FontWeight.SemiBold)
            content(Modifier.fillMaxWidth())
        } else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(label,fontSize=16.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
            content(Modifier.weight(1.2f))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeNumberControl(d:ControlDescriptor,value:ControlValue.Number,label:String,accessibleLabel:String,numericLabel:String,
                               set:(String,ControlValue)->Unit) {
    var expanded by remember {mutableStateOf(false)}
    var editing by remember {mutableStateOf(false)}
    val weight=d.id=="typography.weight"
    ThemeControlRow(label) {modifier ->
        Box(modifier) {
            OutlinedButton(onClick={if(weight) expanded=true else editing=true},shape=RoundedCornerShape(6.dp),
                modifier=Modifier.fillMaxWidth().heightIn(min=44.dp).testTag(if(weight) "choice-${d.id}" else "number-edit-${d.id}")
                    .semantics {contentDescription=accessibleLabel},
                colors=ButtonDefaults.outlinedButtonColors(contentColor=ToastChrome.Text),contentPadding=PaddingValues(horizontal=10.dp,vertical=8.dp)) {
                Text(if(weight) weightLabel(value.value.roundToInt()) else formatNumber(value.value),fontSize=16.sp,modifier=Modifier.weight(1f))
                Icon(painterResource(R.drawable.ic_expand_more),null,Modifier.size(24.dp),tint=ToastChrome.Secondary)
            }
            if(weight) DropdownMenu(expanded,{expanded=false},properties=capturePopupProperties()) {
                (100..900 step 100).forEach {number ->
                    DropdownMenuItem(text={Text(weightLabel(number))},onClick={set(d.id,ControlValue.Number(number.toFloat()));expanded=false},
                        modifier=Modifier.testTag("option-${d.id}-$number"))
                }
                DropdownMenuItem(text={Text(stringResource(R.string.theme_exact_value))},onClick={expanded=false;editing=true},
                    modifier=Modifier.testTag("number-edit-${d.id}"))
            }
        }
    }
    if(d.id.endsWith(".position")) Text(stringResource(R.string.theme_stop_order_help),style=MaterialTheme.typography.bodySmall)
    val sliderModifier=Modifier.fillMaxWidth().testTag("slider-${d.id}").semantics {contentDescription=accessibleLabel}
    if(weight) Slider(value=value.value.coerceIn(100f,900f),onValueChange={
        set(d.id,ControlValue.Number((it/100f).roundToInt().coerceIn(1,9)*100f))
    },valueRange=100f..900f,steps=7,modifier=sliderModifier,
        thumb={
            Canvas(Modifier.size(22.dp)) {
                drawCircle(ToastChrome.Background)
                drawCircle(ToastChrome.Primary,radius=10.dp.toPx(),style=Stroke(2.dp.toPx()))
                drawCircle(ToastChrome.Primary,radius=6.dp.toPx())
            }
        },track={
            Canvas(Modifier.fillMaxWidth().height(20.dp)) {
                drawLine(ToastChrome.Primary,Offset(0f,center.y),Offset(size.width,center.y),strokeWidth=2.dp.toPx())
                repeat(9) {index ->drawCircle(ToastChrome.Primary,3.2f.dp.toPx(),Offset(size.width*index/8f,center.y))}
            }
        })
    else Slider(value.value.coerceIn(d.minimum!!,d.maximum!!),{set(d.id,ControlValue.Number(it))},
        valueRange=d.minimum..d.maximum,enabled=d.minimum<d.maximum,
        steps=if(d.step==1f && d.maximum-d.minimum<=64) (d.maximum-d.minimum).toInt()-1 else 0,
        modifier=sliderModifier)
    if(weight) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
        Text("100",fontSize=13.sp,color=ToastChrome.Secondary)
        Text(stringResource(R.string.theme_weight_count),fontSize=12.sp,color=ToastChrome.Secondary)
        Text("900",fontSize=13.sp,color=ToastChrome.Secondary)
    }
    if(editing) {
        var text by remember {mutableStateOf(formatNumber(value.value))}
        var invalid by remember {mutableStateOf(false)}
        fun applyValue() {
            val number=text.toFloatOrNull()
            if(number==null || !number.isFinite()) {invalid=true;return}
            set(d.id,ControlValue.Number(number));editing=false
        }
        ToastAlertDialog(properties=captureDialogProperties(),onDismissRequest={editing=false},title={Text(label)},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(text,{text=it;invalid=false},singleLine=true,label={Text(stringResource(R.string.numeric_value))},
                    isError=invalid,supportingText={Text("${formatNumber(requireNotNull(d.minimum))} – ${formatNumber(requireNotNull(d.maximum))}")},
                    keyboardOptions=KeyboardOptions(keyboardType=if(d.step==1f) KeyboardType.Number else KeyboardType.Decimal,imeAction=ImeAction.Done),
                    keyboardActions=KeyboardActions(onDone={applyValue()}),
                    modifier=Modifier.fillMaxWidth().testTag("number-${d.id}").semantics {contentDescription=numericLabel})
            }
        },confirmButton={TextButton(onClick={applyValue()},modifier=Modifier.testTag("number-apply-${d.id}")) {Text(stringResource(R.string.set_value))}},
            dismissButton={TextButton(onClick={editing=false}) {Text(stringResource(R.string.cancel))}})
    }
}

@Composable
private fun weightLabel(weight:Int):String {
    val resource=when(weight) {
        100->R.string.theme_weight_100;200->R.string.theme_weight_200;300->R.string.theme_weight_300
        400->R.string.theme_weight_400;500->R.string.theme_weight_500;600->R.string.theme_weight_600
        700->R.string.theme_weight_700;800->R.string.theme_weight_800;900->R.string.theme_weight_900
        else->R.string.theme_color_custom
    }
    return "$weight · ${stringResource(resource)}"
}

@Composable
private fun colorLabel(color:Long):String=when(color) {
    0xFFFFFFFFL -> stringResource(R.string.theme_color_white)
    0xFF000000L -> stringResource(R.string.theme_color_black)
    0xFFFFBF00L,0xFFFFBF47L,0xFFFFBF48L,0xFFFFBE47L,0xFFFFC247L -> stringResource(R.string.theme_color_amber)
    else -> RgbaColor.format(color)
}

@Composable
private fun PersonalThemeDialog(owner:ThemeEditorViewModel,state:ThemeEditorState,onDismiss:()->Unit) {
    val existing=state.customizationTarget
    var invalidTarget by rememberSaveable {mutableStateOf(false)}
    val cannotUpdate=invalidTarget || state.error==ThemeEditError.Missing || state.error==ThemeEditError.Conflict
    var chosenMode by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(state.error) {
        if(state.error==ThemeEditError.Missing || state.error==ThemeEditError.Conflict) {
            invalidTarget=true
            chosenMode="new"
        }
    }
    val update=existing!=null && !cannotUpdate && chosenMode!="new"
    var updateName by rememberSaveable { mutableStateOf(existing?.name ?: "") }
    var copyName by rememberSaveable { mutableStateOf(existing?.let {availablePersonalCopyName(it.name,state.personalThemes)} ?: "") }
    var updateNameEdited by rememberSaveable { mutableStateOf(false) }
    var copyNameEdited by rememberSaveable { mutableStateOf(false) }
    // A delayed initial repository read may identify the source. Never replace typed input.
    LaunchedEffect(existing?.id) {
        if(existing!=null) {
            if(!updateNameEdited) updateName=existing.name
            if(!copyNameEdited) copyName=availablePersonalCopyName(existing.name,state.personalThemes)
        }
    }
    val name=if(update) updateName else copyName
    val action=if(update) R.string.personal_update else if(existing!=null) R.string.personal_save_new else R.string.save_as_new_theme
    val scope=rememberCoroutineScope()
    fun save() {
        if(state.saving || name.isBlank()) return
        if(!update && existing!=null) {
            chosenMode="new"
            if(cannotUpdate) invalidTarget=true
        }
        scope.launch {
            try {owner.savePersonal(if(update) existing?.id else null,name,selectForEditor=true);onDismiss()}
            catch(e:CancellationException) {throw e}
            catch(_:Exception) { /* Preserve both name drafts and the form's error. */ }
        }
    }
    ToastAlertDialog(properties=captureDialogProperties(),onDismissRequest={if(!state.saving) onDismiss()},
        title={Text(stringResource(R.string.save_as_new_theme))},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(existing!=null) {
                    listOf(true,false).forEach {isUpdate ->
                        val enabled=!state.saving && (!isUpdate || !cannotUpdate)
                        Row(Modifier.fillMaxWidth().heightIn(min=48.dp)
                            .selectable(selected=update==isUpdate,enabled=enabled,role=Role.RadioButton,onClick={chosenMode=if(isUpdate) "update" else "new"})
                            .testTag(if(isUpdate) "personal-mode-update" else "personal-mode-new"),verticalAlignment=Alignment.CenterVertically) {
                            RadioButton(selected=update==isUpdate,onClick=null,enabled=enabled)
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(if(isUpdate) R.string.personal_update else R.string.personal_save_new))
                        }
                    }
                }
                OutlinedTextField(name,{if(update) {updateName=it;updateNameEdited=true} else {copyName=it;copyNameEdited=true}},
                    label={Text(stringResource(R.string.personal_theme_name))},enabled=!state.saving,singleLine=true,
                    keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),keyboardActions=KeyboardActions(onDone={save()}),
                    modifier=Modifier.fillMaxWidth().testTag("personal-name"))
                ThemeError(state.error,owner::retry)
                if(state.saving) Text(stringResource(R.string.saving_personal_theme))
            }
        },confirmButton={TextButton(onClick={save()},enabled=!state.saving && name.isNotBlank(),modifier=Modifier.testTag("personal-save-confirm")) {Text(stringResource(action))}},
        dismissButton={TextButton(onClick=onDismiss,enabled=!state.saving) {Text(stringResource(R.string.cancel))}})
}

private fun formatNumber(value:Float)=if(value%1f==0f) value.toLong().toString() else "%.2f".format(Locale.ROOT,value)
private fun ThemeSection.label()=when(this) {
    ThemeSection.Text -> R.string.section_text; ThemeSection.Background -> R.string.section_background
    ThemeSection.Decorations -> R.string.section_decorations; ThemeSection.Motion -> R.string.section_motion
}

@Composable
private fun choiceLabel(id:String,value:String):String {
    if(id=="typography.fontId") return systemFontLabel(value)
    if(id.endsWith(".kind")) PostcardCatalog.presets.firstOrNull { it.id==value }?.let { return it.name }
    val resource=when {
        id=="rendererId" && value=="layered" -> R.string.renderer_linear
        id=="rendererId" && value=="radial" -> R.string.renderer_radial
        else -> null
    }
    return resource?.let { stringResource(it) } ?: value.replaceFirstChar { it.titlecase() }
}
