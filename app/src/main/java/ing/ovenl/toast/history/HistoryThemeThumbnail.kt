package ing.ovenl.toast.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.*
import ing.ovenl.toast.themes.ThemeRenderer
import ing.ovenl.toast.themes.layercake.LayercakeCatalog
import ing.ovenl.toast.themes.layercake.LayercakeThumbnail

/** Theme-only swatch for the theme picker and unsupported editor recovery. */
@Composable
fun HistoryThemeThumbnail(theme: ThemeSnapshot, modifier: Modifier = Modifier) {
    var failed by remember(theme) { mutableStateOf(false) }
    val gpu = LayercakeCatalog.id(theme) != null && !failed
    Box(modifier.clearAndSetSemantics { }) {
        if (gpu) LayercakeThumbnail(theme,Modifier.matchParentSize()) { failed = true }
        Canvas(Modifier.matchParentSize()) {
            val viewport = Rect(0f, 0f, size.width, size.height)
            ThemeRenderer.drawRecovering(this, theme, viewport, 0L, backgroundAlreadyDrawn=gpu)
            ThemeRenderer.drawBorder(this, theme, viewport.deflate(minOf(size.width, size.height) * .08f))
        }
    }
}

/** Frozen miniature of the saved sign. The row actions announce its complete original text.
 * Layout is cached until the sign or bounds change; scrolling never starts a proof or clock.
 * This small visual summary is not a verified layout and cannot authorize fullscreen Display.
 */
@Composable
fun HistoryThemeThumbnail(sign: SignSnapshot, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val fontState=rememberSystemFontReadiness(sign.theme.typography.fontId)
    if(!fontState.ready) { HistoryThemeThumbnail(sign.theme,modifier); return }
    val resolver = remember(context) { FontResolver(context) }
    val font = remember(resolver, sign.theme.typography, fontState) {
        (resolver.resolveForLayout(sign.theme.typography) as? FontResolution.Ready)?.fontFamily
            ?: if (sign.theme.typography.fontId == "serif") FontFamily.Serif else FontFamily.SansSerif
    }
    val measurer = rememberTextMeasurer(cacheSize = 0)
    var failed by remember(sign.theme) { mutableStateOf(false) }
    val gpu = LayercakeCatalog.id(sign.theme) != null && !failed
    Box(modifier.clearAndSetSemantics { }) {
    if (gpu) LayercakeThumbnail(sign.theme,Modifier.matchParentSize()) { failed = true }
    Spacer(Modifier.matchParentSize().drawWithCache {
        // Measure a full-size sign, then uniformly scale all text, effects and decorations.
        // The miniature does not inherit the device's accessibility text scale; row labels do.
        val factor = size.width / 640f
        val viewport = Rect(0f, 0f, 640f, if (factor > 0f) size.height / factor else 1f)
        val layout = measureHistoryThumbnail(sign, measurer, font, viewport)
        onDrawBehind {
            if (factor > 0f && size.height > 0f) clipRect {
                scale(factor, factor, Offset.Zero) {
                    val theme = sign.theme
                    ThemeRenderer.drawRecovering(this, theme, viewport, 0L, backgroundAlreadyDrawn=gpu)
                    ThemeRenderer.drawBorder(this, theme, layout.frame, 1f)
                    val color = theme.textColor
                    paintSignText(layout.text, layout.origin, layout.effects, Color(color.toInt()),
                        Color(theme.decoration.outlineColor.toInt()), Color(theme.decoration.shadowColor.toInt()))
                }
            }
        }
    })
    }
}

internal data class HistoryThumbnailLayout(val text: TextLayoutResult, val origin: Offset,
    val textRect: Rect, val frame: Rect, val effects: TextEffects, val textBounds: Rect)

/** Metric-only fitting keeps the entire saved message, including explicit line breaks and tabs.
 * Thumbnails may shrink below Display's readable minimum rather than truncating their contents.
 */
internal fun measureHistoryThumbnail(sign: SignSnapshot, measurer: TextMeasurer,
    family: FontFamily, viewport: Rect): HistoryThumbnailLayout {
    val theme = sign.theme
    val typography = theme.typography
    val frame = viewport.deflate(theme.layout.paddingDp.toFloat())
    val textRect = frame.deflate(effectAllowancePx(theme.layout, 1f))
    val width = textRect.width.toInt().coerceAtLeast(1)
    val height = textRect.height.toInt().coerceAtLeast(1)
    val constraints = Constraints(minWidth = width, maxWidth = width, maxHeight = height)
    val style = TextStyle(fontFamily = family, fontWeight = FontWeight(typography.weight), fontSynthesis = FontSynthesis.None,
        letterSpacing = typography.letterSpacingEm.em, lineHeight = typography.lineHeightEm.em,
        textAlign = when (theme.layout.horizontal) {
            HorizontalAlignment.Start -> TextAlign.Start; HorizontalAlignment.Center -> TextAlign.Center; HorizontalAlignment.End -> TextAlign.End
        },
        textDirection = when (typography.direction) {
            TextDirection.Auto -> androidx.compose.ui.text.style.TextDirection.Content
            TextDirection.Ltr -> androidx.compose.ui.text.style.TextDirection.Ltr
            TextDirection.Rtl -> androidx.compose.ui.text.style.TextDirection.Rtl
        },
        lineBreak = LineBreak.Simple, hyphens = Hyphens.None, platformStyle = PlatformTextStyle(includeFontPadding = true))
    val display = AnnotatedString(InputPolicy().displayText(sign.message).text)
    fun measure(size: Float) = measurer.measure(display, style.copy(fontSize = size.sp),
        overflow = TextOverflow.Visible, constraints = constraints, density = Density(1f, 1f),
        layoutDirection = if (typography.direction == TextDirection.Rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
        skipCache = true)
    fun fits(layout: TextLayoutResult): Boolean {
        if (layout.didOverflowWidth || layout.didOverflowHeight || layout.lineCount < 1 ||
            layout.getLineEnd(layout.lineCount - 1, visibleEnd = false) != display.length) return false
        // A constrained paragraph can report no overflow even when one indivisible glyph is wider.
        return (0 until layout.lineCount).all { line ->
            !layout.isLineEllipsized(line) && layout.getLineLeft(line) >= 0f && layout.getLineRight(line) <= width &&
                layout.getLineTop(line) >= 0f && layout.getLineBottom(line) <= height
        }
    }
    var low = .5f
    var high = typography.maxSizeSp.coerceIn(.5f, 512f)
    var best = measure(low)
    repeat(12) {
        val size = (low + high) / 2f
        val candidate = measure(size)
        if (fits(candidate)) { best = candidate; low = size } else high = size
    }
    val y = textRect.top + when (theme.layout.vertical) {
        VerticalAlignment.Top -> 0f
        VerticalAlignment.Center -> (textRect.height - best.size.height) / 2f
        VerticalAlignment.Bottom -> textRect.height - best.size.height
    }
    val origin = Offset(textRect.left, y)
    // Alignment requires a full-width paragraph, but decorations should avoid only its letters.
    // Metric boxes are sufficient for this decorative summary; they are not a raster ink proof.
    val boxes = display.text.indices.filter { !display.text[it].isWhitespace() }.map(best::getBoundingBox)
    val textBounds = if (boxes.isEmpty()) Rect.Zero else Rect(
        boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom },
    ).translate(origin)
    return HistoryThumbnailLayout(best, origin, textRect, frame,
        TextEffects(theme.layout.outlineWidthDp.toFloat(), theme.layout.shadowRadiusDp.toFloat()), textBounds)
}
