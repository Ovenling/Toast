package ing.ovenl.toast.text

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection as ComposeTextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import ing.ovenl.toast.display.encloses
import ing.ovenl.toast.display.valid
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.DisplayText
import ing.ovenl.toast.policy.InputDecision
import ing.ovenl.toast.policy.InputPolicy
import java.util.concurrent.CancellationException
import kotlin.math.floor

/** Serialized adapter. Full proofs run off the UI thread; editing may use bounded metric preparation. */
class ComposeSignFitter(
    private val measurer: TextMeasurer,
    private val fontResolver: FontResolver,
    private val inkVerifier: InkBoundsVerifier=InkBoundsVerifier(),
    private val isCancelled: () -> Boolean={ Thread.currentThread().isInterrupted },
): SignFitter {
    private val policy=InputPolicy()
    private val boundaries=AndroidTextBoundaries()
    /** No historical message layouts are retained by a fitter; the current admission owns reuse. */
    val cachedLayoutCount: Int get()=0

    @Synchronized override fun fit(request: FitRequest): FitResult = fit(request,minimumOnly=false)
    @Synchronized override fun fitForAdmission(request: FitRequest): FitResult = fit(request,minimumOnly=true)

    /** Bounded metric work only: no raster scan or exhaustive fallback on the editing thread. */
    @Synchronized fun prepareCandidate(request:FitRequest):SignLayoutCandidate? =
        select(request,minimumOnly=false,proofRequired=false).candidate

    @Synchronized override fun fitPrepared(request:FitRequest,candidate:SignLayoutCandidate):FitResult {
        checkCancellation()
        if(candidate.matches(request)) {
            // UI preparation acquires a face but cannot authorize glyph coverage. Validate the
            // complete original input here before any raster proof or publication.
            val fonts=fontResolver.resolve(request.sign.theme.typography,request.sign.message,request.localeTags)
            if(fonts is FontResolution.Unavailable) return fontFailure(fonts)
            fonts as FontResolution.Ready
            if(fonts.key==candidate.fontKey) prove(request,candidate)?.let { return FitResult.Fits(it) }
        }
        // An unsafe or obsolete proposal is never publication authority. Preserve full recovery.
        return fit(request,minimumOnly=false)
    }

    private data class Selection(val candidate:SignLayoutCandidate?=null,val proof:VerifiedLayout?=null,val failure:FitResult.Rejected?=null)
    private fun fit(request: FitRequest,minimumOnly: Boolean): FitResult {
        val selected=select(request,minimumOnly,proofRequired=true)
        return selected.proof?.let(FitResult::Fits) ?: requireNotNull(selected.failure)
    }
    private fun select(request:FitRequest,minimumOnly:Boolean,proofRequired:Boolean):Selection {
        checkCancellation()
        val rect=request.viewport.textRectPx
        val ink=request.viewport.inkLimitRectPx
        val preferences=request.sign.theme.layout
        val typography=request.sign.theme.typography
        if(!rect.valid() || !ink.valid() || !ink.encloses(rect) || request.density<=0 || !request.density.isFinite() ||
            request.fontScale<=0 || !request.fontScale.isFinite() || request.viewport.orientationDegrees !in listOf(0,90,180,270) ||
            !listOf(typography.letterSpacingEm,typography.lineHeightEm,typography.maxSizeSp).all(Float::isFinite) || typography.lineHeightEm<=0 ||
            listOf(preferences.borderWidthDp,preferences.outlineWidthDp,preferences.shadowRadiusDp,preferences.paddingDp).any { it<0 })
            return Selection(failure=FitResult.Rejected(FitFailure.UnsafeGeometry,"The current text geometry or typography is invalid."))
        if(!supportsMinimum(rect,request.density)) return Selection(failure=FitResult.Rejected(FitFailure.TooSmallViewport,"Make this window larger to show the complete message."))
        val input=policy.validate(request.sign.message,false,boundaries)
        if(input !is InputDecision.Accepted || input.message!=request.sign.message)
            return Selection(failure=FitResult.Rejected(FitFailure.UnsafeGeometry,"The complete draft must pass input validation before fitting."))
        val fonts=if(proofRequired) fontResolver.resolve(typography,request.sign.message,request.localeTags)
            else fontResolver.resolveForLayout(typography)
        if(fonts is FontResolution.Unavailable) return Selection(failure=fontFailure(fonts))
        fonts as FontResolution.Ready
        val density=Density(request.density,request.fontScale)
        val effects=TextEffects(preferences.outlineWidthDp*request.density,preferences.shadowRadiusDp*request.density)
        val allowance=effectAllowancePx(preferences,request.density)
        if(!ink.encloses(rect.inflate(allowance))) return Selection(failure=FitResult.Rejected(FitFailure.UnsafeGeometry,"Reserve the text outline, shadow, and border allowance once before fitting."))
        val direction=if(typography.direction==TextDirection.Rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
        val constraints=try { Constraints(minWidth=floor(rect.width).toInt(),maxWidth=floor(rect.width).toInt(),maxHeight=floor(rect.height).toInt()) }
            catch(_: IllegalArgumentException) { return Selection(failure=FitResult.Rejected(FitFailure.UnsafeGeometry,"The render target is too large to verify safely.")) }
        val localeList=try { LocaleList(request.localeTags) }
            catch(_: IllegalArgumentException) { return Selection(failure=FitResult.Rejected(FitFailure.UnsafeGeometry,"The text locale is invalid.")) }
        val style=TextStyle(color=Color.White,fontFamily=fonts.fontFamily,fontWeight=FontWeight(typography.weight),fontSynthesis=FontSynthesis.None,
            letterSpacing=typography.letterSpacingEm.em,lineHeight=typography.lineHeightEm.em,
            textDirection=when(typography.direction) { TextDirection.Auto->ComposeTextDirection.Content; TextDirection.Ltr->ComposeTextDirection.Ltr; TextDirection.Rtl->ComposeTextDirection.Rtl },
            textAlign=when(preferences.horizontal) { HorizontalAlignment.Start->TextAlign.Start; HorizontalAlignment.Center->TextAlign.Center; HorizontalAlignment.End->TextAlign.End },
            localeList=localeList,lineBreak=LineBreak.Simple,hyphens=Hyphens.None,platformStyle=PlatformTextStyle(includeFontPadding=true))
        var hadMetricCandidate=false
        var proof:VerifiedLayout?=null
        fun attempt(display: DisplayText, pass: WrappingPass): SignLayoutCandidate? {
            val graphemeEnds=boundaries.graphemeEnds(display.text).toSet()
            val lineIterator=android.icu.text.BreakIterator.getLineInstance(java.util.Locale.forLanguageTag(request.localeTags.substringBefore(',')))
            lineIterator.setText(display.text)
            val safeLineEnds=mutableSetOf<Int>()
            var boundary=lineIterator.first()
            while(boundary!=android.icu.text.BreakIterator.DONE) {
                safeLineEnds.add(boundary)
                boundary=lineIterator.next()
            }
            val allowedLineEnds = WrappingPolicy.allowedEnds(
                safeLineEnds, EmergencyBreaks.safeOffsets(display.text,boundaries), pass,
            )
            fun measure(size: Float): TextLayoutResult? {
                checkCancellation()
                val layout=measurer.measure(AnnotatedString(display.text),style.copy(fontSize=size.sp),TextOverflow.Visible,
                    softWrap=true,maxLines=Int.MAX_VALUE,constraints=constraints,layoutDirection=direction,density=density,skipCache=true)
                return layout.takeIf { completeMetrics(it,rect,display.text.length,graphemeEnds,allowedLineEnds) }
                    .also { if(it!=null) hadMetricCandidate=true }
            }
            fun proposal(size:Float,layout:TextLayoutResult):SignLayoutCandidate {
                val origin=Offset(rect.left,rect.top+when(preferences.vertical) {
                    VerticalAlignment.Top->0f; VerticalAlignment.Center->(rect.height-layout.size.height)/2f; VerticalAlignment.Bottom->rect.height-layout.size.height
                })
                return SignLayoutCandidate(request,layout,size,display.displayToOriginal,fonts.key,origin,effects,density,direction)
            }
            if(!proofRequired) return CandidateSearch.candidate(typography.maxSizeSp,::measure)?.let { (size,layout) -> proposal(size,layout) }
            var selected:SignLayoutCandidate?=null
            val verify:(Float,TextLayoutResult)->TextLayoutResult? = verify@ { size,layout ->
                val candidate=proposal(size,layout)
                val verified=prove(request,candidate) ?: return@verify null
                selected=candidate; proof=verified
                layout
            }
            if(minimumOnly) CandidateSearch.supporting(typography.maxSizeSp,::measure,verify)
            else CandidateSearch.nearLargest(typography.maxSizeSp,::measure,verify)
            return selected
        }
        val normal=policy.displayText(request.sign.message)
        // Editing only proposes normal wrapping. A rare missed island/emergency wrap stays on
        // the cancellable background path, preserving the existing normal-before-emergency rule.
        val candidate=if(!proofRequired) attempt(normal,WrappingPass.Normal) else WrappingPolicy.firstAdmissible(
            normal = { attempt(normal, WrappingPass.Normal) },
            emergency = { EmergencyBreaks.derive(normal,boundaries)?.let { attempt(it, WrappingPass.Emergency) } },
        )
        checkCancellation()
        if(candidate!=null) return Selection(candidate,proof)
        val failure=if(hadMetricCandidate)
            FitResult.Rejected(FitFailure.UnsafeGeometry,"The complete text ink and effects cannot be proved inside the safe area within the raster verification budget. Adjust the font, effects, or complex marks.")
        else FitResult.Rejected(FitFailure.BelowMinimumSize,"The complete message cannot fit with safe word or shaping boundaries at the 8 sp minimum. Shorten the message or adjust typography.")
        return Selection(failure=failure)
    }
    private fun prove(request:FitRequest,candidate:SignLayoutCandidate):VerifiedLayout? {
        checkCancellation()
        if(!candidate.matches(request)) return null
        val evidence=inkVerifier.verify(candidate.textLayout,candidate.originPx,request.viewport.inkLimitRectPx,
            candidate.effects,candidate.density,candidate.layoutDirection) ?: return null
        checkCancellation()
        // The exact prepared layout is immutable and uses an already-resolved Typeface. No
        // second search or final reshape can move native text after successful verification.
        return VerifiedLayout(request.revision,candidate.textLayout,candidate.fontSizeSp,evidence.boundsPx,
            request.sign.message,candidate.displayToOriginal,request.viewport.inkLimitRectPx,candidate.fontKey,
            candidate.originPx,request.viewport.textRectPx,candidate.effects,candidate.density,candidate.layoutDirection,
            request.sign.theme.typography,request.sign.theme.layout,request.localeTags,request.viewport.orientationDegrees)
    }
    private fun fontFailure(fonts:FontResolution.Unavailable)=
        FitResult.Rejected(if(fonts.coverageFailure) FitFailure.UnsupportedGlyph else FitFailure.FontUnavailable,fonts.reason)
    private fun checkCancellation() { if(isCancelled()) throw CancellationException("Obsolete fit") }
    private fun completeMetrics(layout: TextLayoutResult,rect: Rect,length: Int,ends: Set<Int>,safeLineEnds: Set<Int>): Boolean {
        if(layout.didOverflowWidth || layout.didOverflowHeight || layout.size.width>rect.width || layout.size.height>rect.height || layout.lineCount<1 ||
            layout.getLineEnd(layout.lineCount-1,visibleEnd=false)!=length) return false
        for(line in 0 until layout.lineCount) {
            val end=layout.getLineEnd(line,visibleEnd=false)
            if(layout.isLineEllipsized(line) || layout.getLineLeft(line)<0f || layout.getLineRight(line)>rect.width ||
                layout.getLineTop(line)<0f || layout.getLineBottom(line)>rect.height || (end!=0 && (end !in ends || end !in safeLineEnds))) return false
        }
        return true
    }
}

internal fun supportsMinimum(rect: Rect,density: Float): Boolean =
    (rect.width>=200f*density && rect.height>=120f*density) || (rect.width>=120f*density && rect.height>=200f*density)
