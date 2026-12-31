package ing.ovenl.toast.themes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.R
import ing.ovenl.toast.settings.captureDialogProperties
import ing.ovenl.toast.ui.ToastAlertDialog
import ing.ovenl.toast.ui.ToastChrome
import kotlin.math.ceil
import kotlin.math.roundToInt

private val ColorDraftSaver=listSaver<ColorPickerDraft,Any>(
    save={listOf(it.argb,it.hex,it.hue,it.saturation,it.value)},
    restore={ColorPickerDraft(it[0] as Long,it[1] as String,it[2] as Float,it[3] as Float,it[4] as Float)})

/** Edits stay inside this dialog until Set. Its caller still owns the outer Save/Cancel transaction. */
@Composable
internal fun ColorPicker(original:Long,id:String,opaque:Boolean,label:String,hexLabel:String,
                         onHexApply:(String)->Boolean,onCancel:()->Unit) {
    var draft by rememberSaveable(id,original,stateSaver=ColorDraftSaver) {mutableStateOf(ColorPickerDraft.fromColor(original))}
    var invalid by rememberSaveable(id) {mutableStateOf(false)}
    val visibleColor=if(opaque) draft.argb or 0xFF000000L else draft.argb
    fun visual(next:ColorPickerDraft) {draft=if(opaque) next.withAlpha(1f) else next;invalid=false}
    fun apply() {invalid=!draft.isValid || !onHexApply(draft.hex)}
    val hueLabel=stringResource(R.string.color_hue)
    val alphaLabel=stringResource(R.string.color_opacity)
    ToastAlertDialog(properties=captureDialogProperties(),onDismissRequest=onCancel,
        title={Text(label)},text={
            Column(Modifier.verticalScroll(rememberScrollState()).testTag("color-picker-content"),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                SaturationValuePicker(draft,id,{visual(it)})
                ColorAxisSlider(hueLabel,"${draft.hue.roundToInt()}°",draft.hue,0f..360f,"color-hue-$id",true,
                    {visual(draft.withHue(it))},listOf(Color.Red,Color.Yellow,Color.Green,Color.Cyan,Color.Blue,Color.Magenta,Color.Red))
                ColorAxisSlider(alphaLabel,"${if(opaque) 100 else ((draft.argb shr 24)*100f/255f).roundToInt()}%",
                    if(opaque) 1f else (draft.argb shr 24)/255f,0f..1f,"color-alpha-$id",!opaque,
                    {visual(draft.withAlpha(it))},listOf(Color((draft.argb and 0xFFFFFFL).toInt()),Color((draft.argb or 0xFF000000L).toInt())),checkerboard=true)
                if(opaque) Text(stringResource(R.string.opaque_base_help),style=MaterialTheme.typography.bodySmall)
                Canvas(Modifier.fillMaxWidth().height(32.dp).clip(RoundedCornerShape(6.dp)).testTag("color-sample-$id")) {
                    drawCheckerboard();drawRect(Color(visibleColor.toInt()))
                }
                OutlinedTextField(draft.hex,{draft=draft.editHex(it);invalid=false},singleLine=true,isError=invalid,
                    label={Text(stringResource(R.string.theme_rgba_label),maxLines=1)},
                    supportingText={Text(stringResource(if(invalid) R.string.theme_hex_error else R.string.theme_rgba_hint))},
                    keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done,autoCorrectEnabled=false),
                    keyboardActions=KeyboardActions(onDone={apply()}),
                    modifier=Modifier.fillMaxWidth().testTag("hex-$id").semantics {contentDescription=hexLabel})
                Text(stringResource(R.string.color_presets),style=MaterialTheme.typography.labelLarge)
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    listOf(R.string.theme_color_white to 0xFFFFFFFFL,R.string.theme_color_black to 0xFF000000L,
                        R.string.theme_color_amber to 0xFFFFBF47L,R.string.theme_color_red to 0xFFFF0000L,
                        R.string.theme_color_green to 0xFF00FF00L,R.string.theme_color_blue to 0xFF0000FFL).forEach {(name,color)->
                        val nameText=stringResource(name)
                        val description=stringResource(R.string.color_preset,nameText)
                        OutlinedButton(onClick={visual(draft.withColor(color))},contentPadding=PaddingValues(horizontal=10.dp,vertical=6.dp),
                            modifier=Modifier.heightIn(min=48.dp).testTag("color-preset-$id-$color").semantics {contentDescription=description}) {
                            Box(Modifier.size(16.dp).border(1.dp,ToastChrome.Outline,RoundedCornerShape(3.dp)).background(Color(color.toInt()),RoundedCornerShape(3.dp)))
                            Spacer(Modifier.width(6.dp));Text(nameText)
                        }
                    }
                }
            }
        },confirmButton={TextButton(onClick={apply()},modifier=Modifier.testTag("color-picker-confirm")) {Text(stringResource(R.string.set_value))}},
        dismissButton={TextButton(onClick=onCancel,modifier=Modifier.testTag("color-picker-cancel")) {Text(stringResource(R.string.cancel))}})
}

@Composable
private fun SaturationValuePicker(draft:ColorPickerDraft,id:String,onChange:(ColorPickerDraft)->Unit) {
    val latestDraft by rememberUpdatedState(draft)
    val latestChange by rememberUpdatedState(onChange)
    val label=stringResource(R.string.color_surface)
    val state=stringResource(R.string.color_surface_state,(draft.saturation*100).roundToInt(),(draft.value*100).roundToInt())
    val moreS=stringResource(R.string.color_more_saturation);val lessS=stringResource(R.string.color_less_saturation)
    val moreV=stringResource(R.string.color_more_brightness);val lessV=stringResource(R.string.color_less_brightness)
    Canvas(Modifier.fillMaxWidth().height(176.dp).clip(RoundedCornerShape(8.dp)).testTag("color-sv-$id")
        .semantics {
            contentDescription=label;stateDescription=state
            customActions=listOf(
                CustomAccessibilityAction(moreS) {onChange(draft.withSaturation(draft.saturation+.05f));true},
                CustomAccessibilityAction(lessS) {onChange(draft.withSaturation(draft.saturation-.05f));true},
                CustomAccessibilityAction(moreV) {onChange(draft.withValue(draft.value+.05f));true},
                CustomAccessibilityAction(lessV) {onChange(draft.withValue(draft.value-.05f));true})
        }.onKeyEvent {event ->
            if(event.type!=KeyEventType.KeyDown) false else when(event.key) {
                Key.DirectionLeft -> {onChange(draft.withSaturation(draft.saturation-.02f));true}
                Key.DirectionRight -> {onChange(draft.withSaturation(draft.saturation+.02f));true}
                Key.DirectionUp -> {onChange(draft.withValue(draft.value+.02f));true}
                Key.DirectionDown -> {onChange(draft.withValue(draft.value-.02f));true}
                else -> false
            }
        }.focusable().pointerInput(id) {
            awaitEachGesture {
                val down=awaitFirstDown();down.consume()
                fun update(position:Offset) {
                    latestChange(latestDraft.withSaturationValue((position.x/size.width).coerceIn(0f,1f),1f-(position.y/size.height).coerceIn(0f,1f)))
                }
                update(down.position)
                do {
                    val change=awaitPointerEvent().changes.firstOrNull {it.id==down.id} ?: break
                    update(change.position);change.consume()
                } while(change.pressed)
            }
        }) {
        drawRect(Brush.horizontalGradient(listOf(Color.White,Color.hsv(draft.hue.coerceIn(0f,360f),1f,1f))))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent,Color.Black)))
        val inset=11.dp.toPx()
        val point=Offset((draft.saturation*size.width).coerceIn(inset,size.width-inset),
            ((1f-draft.value)*size.height).coerceIn(inset,size.height-inset))
        drawCircle(Color.Black,9.dp.toPx(),point,style=Stroke(3.dp.toPx()))
        drawCircle(Color.White,9.dp.toPx(),point,style=Stroke(1.5f.dp.toPx()))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColorAxisSlider(label:String,display:String,value:Float,range:ClosedFloatingPointRange<Float>,tag:String,
                            enabled:Boolean,onChange:(Float)->Unit,colors:List<Color>,checkerboard:Boolean=false) {
    val trackColors=if(LocalLayoutDirection.current==LayoutDirection.Rtl) colors.reversed() else colors
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        Text(label,style=MaterialTheme.typography.labelLarge);Text(display,style=MaterialTheme.typography.bodySmall)
    }
    Slider(value,onChange,valueRange=range,enabled=enabled,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp).testTag(tag).semantics {contentDescription=label},
        thumb={Canvas(Modifier.size(22.dp)) {
            drawCircle(ToastChrome.Background);drawCircle(Color.White,9.dp.toPx(),style=Stroke(2.dp.toPx()))
        }},track={Canvas(Modifier.fillMaxWidth().height(20.dp).clip(RoundedCornerShape(10.dp))) {
            if(checkerboard) drawCheckerboard()
            drawRect(Brush.horizontalGradient(trackColors))
        }})
}

private fun DrawScope.drawCheckerboard() {
    val tile=8.dp.toPx();val cols=ceil(size.width/tile).toInt();val rows=ceil(size.height/tile).toInt()
    drawRect(Color(0xFFE2E2E2))
    for(y in 0 until rows) for(x in 0 until cols) if((x+y)%2==0)
        drawRect(Color(0xFF999999),Offset(x*tile,y*tile),Size(tile,tile))
}
