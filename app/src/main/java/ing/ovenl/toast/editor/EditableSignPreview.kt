package ing.ovenl.toast.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import ing.ovenl.toast.R
import ing.ovenl.toast.display.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.InputDecision
import ing.ovenl.toast.policy.InputError
import ing.ovenl.toast.text.AdmissionResult
import ing.ovenl.toast.text.FontResolver
import ing.ovenl.toast.text.FontResolution
import ing.ovenl.toast.text.rememberSystemFontReadiness
import ing.ovenl.toast.text.paintSignText
import ing.ovenl.toast.themes.*
import ing.ovenl.toast.themes.layercake.*
import kotlin.math.roundToInt

/** A single native field shares the sign's actual coordinate space and fitted typography.
 * The verified surface remains visible during editing; native caret, selection and IME use the
 * same text geometry. Focus never swaps the theme for a separate editing appearance.
 */
@Composable
internal fun EditableSignPreview(state:EditorState,onValueChange:(TextFieldValue)->Unit,
    focusRequester:FocusRequester,onResult:(SignSnapshot,AdmissionResult?)->Unit,
    playback:ThemePlayback?,active:Boolean,signAdmission:ing.ovenl.toast.text.SignAdmission?=null,showRecovery:Boolean=true,
    modifier:Modifier=Modifier.fillMaxWidth().aspectRatio(16f/9f),matchPreviewAspect:Boolean=false) {
    val retainedPlayback=playback ?: remember(state.draft.theme) { ThemePlayback() }
    BoxWithConstraints(modifier) {
    val density=LocalDensity.current
    val canonicalWidth=with(density) { 640.dp.roundToPx() }
    // Integer canonical pixels make the proof, painter and native hit-test transform agree.
    // A changed aspect/inset gets a new fit instead of stretching or reusing a 16:9 proof.
    val canonicalHeight=if(matchPreviewAspect)
        (canonicalWidth.toDouble()*constraints.maxHeight/constraints.maxWidth.coerceAtLeast(1)).roundToInt().coerceAtLeast(1)
        else with(density) { 360.dp.roundToPx() }
    // The 16:9 surface can round to e.g. 360 x 203 physical pixels. It still
    // uses the canonical 640 x 360 proof and uniform scale, not an accidental 361px key.
    val previewViewport=PreviewViewport(canonicalWidth,canonicalHeight)
    val theme=state.draft.theme
    val supported=ThemeRenderer.supports(theme)
    val sign=(state.inputDecision as? InputDecision.Accepted)?.takeIf { supported }?.let { SignSnapshot(it.message,theme) }
    val fit=rememberPreviewFit(sign,true,onResult,signAdmission,prepareForEditing=true,previewViewport=previewViewport)
    val result=fit.result
    val candidate=fit.candidate
    var onScreen by remember { mutableStateOf(false) }
    val view=LocalView.current
    val time by rememberThemeTime(retainedPlayback,theme,active && onScreen && supported)
    val layout=result?.layout
    val routeFrames=LocalPreviewFrames.current
    val locales=LocalConfiguration.current.locales.toLanguageTags()
    var backgroundReady by remember(theme) { mutableStateOf(false) }
    val gpuRequested=supported && !retainedPlayback.failed && LayercakeCatalog.id(theme)!=null
    val held=if(gpuRequested && !backgroundReady && sign!=null)
        routeFrames?.read(sign,true,density,locales,previewViewport) else null
    SideEffect {
        if((!gpuRequested || backgroundReady) && result?.canShow==true)
            routeFrames?.retain(result,true,density,locales,previewViewport)
    }
    val verified=sign!=null && layout!=null && candidate?.textLayout===layout.textLayout
    val foreground=if(supported) Color(theme.textColor.toInt()) else Color.White
    val label=stringResource(R.string.message_label)
    val placeholder=stringResource(R.string.message_hint)
    val measurer=rememberTextMeasurer(cacheSize=0)
    val context=LocalContext.current.applicationContext
    val fontResolver=remember(context) { FontResolver(context) }
    val fontState=rememberSystemFontReadiness(theme.typography.fontId)
    val editingFont=remember(fontResolver,theme.typography,fontState) {
        if(fontState.ready) fontResolver.resolveForLayout(theme.typography) else null
    }
    val geometry=remember(density,previewViewport) { previewViewport.geometry(density) }
    val viewport=remember(theme,geometry) { displayFitTarget(SignSnapshot(state.value.text,theme),geometry)?.viewport }
    val textRect=viewport?.textRectPx ?: Rect(16f*density.density,16f*density.density,previewViewport.widthPx-16f*density.density,
        (previewViewport.heightPx-previewViewport.bottomInsetPx)-16f*density.density)
    // The current edit owns its immediate geometry. Background raster fallback may find a
    // different safe Display layout, but must never resize an already visible edit later.
    // Display admission still requires its complete raster and minimum-viewport proofs.
    val preparedLayout=candidate?.textLayout
    val editingLayout=remember(state.value.text,theme,density,preparedLayout,textRect,editingFont,placeholder) {
        preparedLayout ?: run {
            // Composition and rejected input have no admitted candidate, but must still use
            // the exact selected system face. An editing fallback is explicitly explained below
            // if the selected font cannot load; it never establishes permission to Show.
            val family=(editingFont as? FontResolution.Ready)?.fontFamily ?: FontFamily.Default
            val weight=if(editingFont is FontResolution.Ready) FontWeight(theme.typography.weight) else FontWeight.Normal
            val style=TextStyle(color=foreground,fontFamily=family,fontWeight=weight,fontSynthesis=FontSynthesis.None,
                letterSpacing=theme.typography.letterSpacingEm.em,lineHeight=theme.typography.lineHeightEm.em,
                textAlign=when(theme.layout.horizontal) { HorizontalAlignment.Start->TextAlign.Start; HorizontalAlignment.Center->TextAlign.Center; HorizontalAlignment.End->TextAlign.End },
                textDirection=when(theme.typography.direction) { TextDirection.Auto->androidx.compose.ui.text.style.TextDirection.Content; TextDirection.Ltr->androidx.compose.ui.text.style.TextDirection.Ltr; TextDirection.Rtl->androidx.compose.ui.text.style.TextDirection.Rtl },
                shadow=if(theme.layout.shadowRadiusDp>0) Shadow(Color(theme.decoration.shadowColor.toInt()),Offset.Zero,theme.layout.shadowRadiusDp*density.density) else null,
                lineBreak=LineBreak.Simple,hyphens=Hyphens.None,platformStyle=PlatformTextStyle(includeFontPadding=true))
            val constraints=Constraints(minWidth=textRect.width.toInt(),maxWidth=textRect.width.toInt(),maxHeight=textRect.height.toInt())
            fun measure(size:Float)=measurer.measure(AnnotatedString(state.value.text),style.copy(fontSize=size.sp),
                overflow=TextOverflow.Visible,constraints=constraints,density=density,skipCache=true)
            if(state.inputDecision is InputDecision.Rejected && InputError.ByteLimit in state.inputDecision.reasons) {
                // Keep an oversized paste available for native editing, without repeatedly shaping
                // a candidate that admission has already rejected before Unicode segmentation.
                measure(28f)
            } else {
                var low=8f;var high=if(state.value.text.isEmpty()) 44f else theme.typography.maxSizeSp.coerceIn(8f,512f)
                var best=measure(low)
                repeat(12) {
                    val size=(low+high)/2f;val candidate=measure(size)
                    val hintFits=state.value.text.isNotEmpty() || measurer.measure(AnnotatedString(placeholder),
                        style.copy(fontSize=size.sp),softWrap=false,maxLines=1,overflow=TextOverflow.Clip,
                        constraints=constraints,density=density,skipCache=true).let { !it.didOverflowWidth && !it.didOverflowHeight }
                    if(!candidate.didOverflowWidth && !candidate.didOverflowHeight && hintFits) { best=candidate;low=size } else high=size
                }
                best
            }
        }
    }
    val textOrigin=candidate?.originPx ?: Offset(textRect.left,textRect.top+when(theme.layout.vertical) {
        VerticalAlignment.Top->0f;VerticalAlignment.Center->(textRect.height-editingLayout.size.height)/2f;VerticalAlignment.Bottom->textRect.height-editingLayout.size.height
    })
    val transform=remember(preparedLayout,state.value.text) {
        val offsetMap=candidate?.displayToOriginal
        val displayText=preparedLayout?.layoutInput?.text
        if(offsetMap==null || displayText==null) VisualTransformation.None else VisualTransformation {
            // Admission normalizes CRLF/CR, but the native edit buffer must remain byte-for-byte
            // intact. Compose its normalization map with tab/emergency-wrap display offsets.
            val normalizedToRaw=mutableListOf<Int>()
            var raw=0
            while(raw<state.value.text.length) {
                normalizedToRaw.add(raw)
                raw+=if(state.value.text[raw]=='\r' && state.value.text.getOrNull(raw+1)=='\n') 2 else 1
            }
            normalizedToRaw.add(state.value.text.length)
            val offsets=offsetMap.map { normalizedToRaw[it] }.toIntArray()
            TransformedText(displayText,object:OffsetMapping {
                override fun originalToTransformed(offset:Int):Int {
                    val index=offsets.indexOfFirst { it>=offset }
                    return if(index<0) offsets.lastIndex else index
                }
                override fun transformedToOriginal(offset:Int)=offsets[offset.coerceIn(0,offsets.lastIndex)]
            })
        }
    }
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(4.dp))
        .background(Color.Black).testTag("editor-preview").onGloballyPositioned { coordinates ->
            val bounds=coordinates.boundsInWindow()
            onScreen=view.isShown && bounds.width>0 && bounds.height>0 && bounds.overlaps(Rect(0f,0f,view.width.toFloat(),view.height.toFloat()))
        }) {
        Layout(content={
            Box(Modifier.fillMaxSize()) {
                val gpu = supported && !retainedPlayback.failed && LayercakeCatalog.id(theme) != null
                if (gpu) LayercakeBackground(theme,time,Modifier.matchParentSize(),onReady={ backgroundReady=it }) {
                    retainedPlayback.diagnostics?.failure(it)
                    retainedPlayback.renderingFailed()
                }
                if(supported) Canvas(Modifier.fillMaxSize()
                    .testTag(if(held!=null) "editor-preview-pending" else if(verified) "editor-preview-sign" else "editor-preview-background")
                    .semantics { if(verified) contentDescription=requireNotNull(sign).message; hideFromAccessibility() }) {
                    retainedPlayback.diagnostics?.draw(time,drawContext.canvas.nativeCanvas.isHardwareAccelerated)
                    // Use one painter before and after admission. Swapping BasicTextField ink
                    // for Canvas ink after proof can itself look like a delayed resize.
                    val status=ThemeRenderer.drawRecovering(this,theme,Rect(0f,0f,size.width,size.height),time,retainedPlayback.failed,gpu) { retainedPlayback.diagnostics?.failure(it) }
                    viewport?.inkLimitRectPx?.let { ThemeRenderer.drawBorder(this,theme,it,density.density) }
                    candidate?.let {
                        val color=theme.textColor
                        paintSignText(it.textLayout,it.originPx,it.effects,Color(color.toInt()),
                            Color(theme.decoration.outlineColor.toInt()),Color(theme.decoration.shadowColor.toInt()))
                    }
                    if(status!=ThemeRenderResult.Rendered && !retainedPlayback.failed) retainedPlayback.renderingFailed()
                }
                CompositionLocalProvider(LocalLayoutDirection provides editingLayout.layoutInput.layoutDirection) {
                BasicTextField(value=state.value,onValueChange=onValueChange,readOnly=state.showInFlight || !fontState.ready,
                    modifier=Modifier.fillMaxSize().focusRequester(focusRequester).testTag("message-input").semantics { contentDescription=label },
                    textStyle=editingLayout.layoutInput.style.copy(color=if(candidate!=null || !fontState.ready) Color.Transparent else foreground,
                        shadow=if(candidate==null && theme.layout.shadowRadiusDp>0) Shadow(Color(theme.decoration.shadowColor.toInt()),Offset.Zero,theme.layout.shadowRadiusDp*density.density) else Shadow.None),
                    visualTransformation=transform,cursorBrush=SolidColor(if(fontState.ready) foreground else Color.Transparent),maxLines=Int.MAX_VALUE,
                    keyboardOptions=KeyboardOptions(capitalization=KeyboardCapitalization.None,autoCorrectEnabled=false),
                    decorationBox={ innerTextField ->
                        Layout(content={
                            innerTextField()
                            if(state.value.text.isEmpty()) BasicText(placeholder,
                                style=editingLayout.layoutInput.style.copy(color=foreground.copy(alpha=.45f),shadow=Shadow.None,
                                    textDirection=if(editingLayout.getParagraphDirection(0)==androidx.compose.ui.text.style.ResolvedTextDirection.Rtl)
                                        androidx.compose.ui.text.style.TextDirection.Rtl else androidx.compose.ui.text.style.TextDirection.Ltr),
                                softWrap=false,maxLines=1,overflow=TextOverflow.Clip)
                        },modifier=Modifier.fillMaxSize()) { children,constraints ->
                            val text=children.first().measure(Constraints.fixed(editingLayout.size.width,editingLayout.size.height))
                            val hint=children.getOrNull(1)?.measure(Constraints(minWidth=editingLayout.size.width,
                                maxWidth=editingLayout.size.width,maxHeight=constraints.maxHeight))
                            layout(constraints.maxWidth,constraints.maxHeight) {
                                // The placeholder shares the native field's origin, face and actual
                                // baseline. It cannot drift when font metrics or the viewport change.
                                val x=textOrigin.x.toInt(); val y=textOrigin.y.toInt()
                                hint?.placeWithLayer(x,y+text[FirstBaseline]-hint[FirstBaseline]) {
                                    translationX=textOrigin.x-x; translationY=textOrigin.y-y
                                }
                                text.placeWithLayer(x,y) {
                                    translationX=textOrigin.x-x; translationY=textOrigin.y-y
                                }
                            }
                        }
                    })
                }
            }
        },modifier=Modifier.fillMaxSize()) { children,constraints ->
            val width=previewViewport.widthPx;val height=previewViewport.heightPx
            val child=children.single().measure(Constraints.fixed(width,height))
            val scale=minOf(constraints.maxWidth.toFloat()/width,constraints.maxHeight.toFloat()/height)
            layout(constraints.maxWidth,constraints.maxHeight) {
                child.placeWithLayer(0,0) { scaleX=scale;scaleY=scale;transformOrigin=TransformOrigin(0f,0f) }
            }
        }
        held?.layout?.let { previous ->
            VerifiedPreviewSurface(held.sign,previous,true,time,retainedPlayback,Modifier.matchParentSize(),decorative=true,previewViewport=previewViewport)
        }
        if(!fontState.ready) Text(stringResource(R.string.font_loading_selected),
            color=Color.White,fontSize=14.sp,modifier=Modifier.align(Alignment.BottomCenter)
                .background(Color.Black).padding(8.dp).testTag("editing-font-loading"))
        if(editingFont is FontResolution.Unavailable) Text(stringResource(R.string.fit_font_unavailable),
            color=Color.White,fontSize=14.sp,lineHeight=20.sp,
            modifier=Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black)
                .padding(horizontal=12.dp,vertical=8.dp).testTag("editing-font-unavailable"))
    }
    }
    if(showRecovery) PreviewRendererRecovery(retainedPlayback)
}
