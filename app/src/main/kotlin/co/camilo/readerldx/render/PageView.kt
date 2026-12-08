package co.camilo.readerldx.render

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/** A range of book text between two anchors (end exclusive). */
data class TextSpan(val start: Anchor, val end: Anchor) {
    val isEmpty get() = start >= end
    operator fun contains(a: Anchor) = a >= start && a < end
}

/** A colored range drawn under the text: highlights, the selection, search hits. */
data class Mark(val span: TextSpan, val color: Color, val underline: Color? = null)

/**
 * Draws one page: each text item is its paragraph's measured layout, translated and clipped to its line
 * window. Colors come from the reader theme at draw time, so a theme switch never re-paginates.
 */
@Composable
fun PageView(page: Page, layout: BookLayout, textColor: Color, ruleColor: Color, marks: List<Mark>, modifier: Modifier = Modifier) {
    val measured by produceState<MeasuredChapter?>(null, page.chapter, layout) { value = layout.measure(page.chapter) }
    val bitmaps by produceState<Map<String, ImageBitmap>>(emptyMap(), page) {
        value = page.items.filterIsInstance<ImageItem>().mapNotNull { item -> layout.content.image(item.src)?.let { item.src to it } }.toMap()
    }
    val spoken = remember(page, measured) { measured?.let { PageText.of(page, it) }.orEmpty() }
    // A far jump can land on a chapter that is still being measured; say so instead of a blank page.
    if (measured == null) {
        Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator(color = textColor.copy(alpha = .5f)) }
        return
    }
    Canvas(modifier.semantics { text = AnnotatedString(spoken) }) {
        val m = measured ?: return@Canvas
        for (item in page.items) when (item) {
            is TextItem -> {
                val textLayout = m.layouts.getOrNull(item.block) ?: continue
                val top = textLayout.getLineTop(item.firstLine)
                val bottom = textLayout.getLineBottom(item.lastLine)
                val justified = m.justified(item.block)
                translate(item.x, item.y - top) {
                    for (mark in marks) {
                        val (s, e) = PageText.overlap(mark.span, page.chapter, item) ?: continue
                        drawPath(Justify.path(textLayout, s, e, justified), mark.color)
                        // A highlight with a note gets a thin rule under it.
                        mark.underline?.let { color ->
                            val stroke = 1.5f * density
                            Justify.rects(textLayout, s, e, justified).forEach { r ->
                                drawRect(color, Offset(r.left, r.bottom - stroke), androidx.compose.ui.geometry.Size(r.width, stroke))
                            }
                        }
                    }
                }
                // Lines drawn as measured go in runs; justified lines are drawn word by word.
                var run = item.firstLine
                fun flush(until: Int) {
                    if (until <= run) return
                    val t = textLayout.getLineTop(run)
                    val b = textLayout.getLineBottom(until - 1)
                    clipRect(top = item.y + t - top, bottom = item.y + b - top, left = -size.width, right = size.width * 2) {
                        translate(item.x, item.y - top) { drawText(textLayout, color = textColor) }
                    }
                }
                for (line in item.firstLine..item.lastLine) {
                    val spread = Justify.spread(textLayout, line, justified)
                    if (spread.isNone) continue
                    flush(line)
                    run = line + 1
                    val t = item.y + textLayout.getLineTop(line) - top
                    val b = item.y + textLayout.getLineBottom(line) - top
                    Justify.forEachPiece(textLayout, line, spread) { left, right, shift ->
                        clipRect(left = (item.x + left + shift).coerceAtLeast(-size.width), top = t, right = (item.x + right + shift).coerceAtMost(size.width * 2), bottom = b) {
                            translate(item.x + shift, item.y - top) { drawText(textLayout, color = textColor) }
                        }
                    }
                }
                flush(item.lastLine + 1)
            }
            is ImageItem -> bitmaps[item.src]?.let { bitmap ->
                drawImage(bitmap, dstOffset = IntOffset(item.x.roundToInt(), item.y.roundToInt()), dstSize = IntSize(item.width.roundToInt(), item.height.roundToInt()))
            }
            is RuleItem -> drawLine(ruleColor, Offset(size.width * .4f, item.y), Offset(size.width * .6f, item.y), strokeWidth = density)
        }
    }
}

/** Text queries over a laid-out page: hit testing, word ranges, selection rectangles, plain text. */
object PageText {
    fun of(page: Page, m: MeasuredChapter): String = page.items.filterIsInstance<TextItem>().joinToString(" ") { item ->
        (m.chapter.blocks.getOrNull(item.block) as? TextBlock)?.text?.text?.let { it.substring(item.startChar.coerceAtMost(it.length), item.endChar.coerceAtMost(it.length)) }.orEmpty()
    }

    /** Character range of [item] covered by [span], or null. */
    fun overlap(span: TextSpan, chapter: Int, item: TextItem): Pair<Int, Int>? {
        val itemStart = Anchor(chapter, item.block, item.startChar)
        val itemEnd = Anchor(chapter, item.block, item.endChar)
        if (span.end <= itemStart || span.start >= itemEnd) return null
        val s = if (span.start.chapter == chapter && span.start.block == item.block) maxOf(span.start.char, item.startChar) else item.startChar
        val e = if (span.end.chapter == chapter && span.end.block == item.block) minOf(span.end.char, item.endChar) else item.endChar
        return if (s < e) s to e else null
    }

    /** The text position under [point] (page coordinates), snapped to the nearest line on the page. */
    fun anchorAt(page: Page, m: MeasuredChapter, point: Offset): Anchor? {
        val items = page.items.filterIsInstance<TextItem>().filter { m.layouts.getOrNull(it.block) != null }
        if (items.isEmpty()) return null
        val item = items.minBy { item ->
            val l = m.layouts[item.block]!!
            val bottom = item.y + l.getLineBottom(item.lastLine) - l.getLineTop(item.firstLine)
            when {
                point.y < item.y -> item.y - point.y
                point.y > bottom -> point.y - bottom
                else -> 0f
            }
        }
        val l = m.layouts[item.block]!!
        val top = l.getLineTop(item.firstLine)
        val local = Offset(point.x - item.x, (point.y - item.y + top).coerceIn(top, l.getLineBottom(item.lastLine) - 1f))
        val offset = Justify.offsetAt(l, local, m.justified(item.block)).coerceIn(item.startChar, item.endChar)
        return Anchor(page.chapter, item.block, offset)
    }

    fun wordAt(m: MeasuredChapter, anchor: Anchor): TextSpan {
        val text = (m.chapter.blocks.getOrNull(anchor.block) as? TextBlock)?.text?.text.orEmpty()
        fun wordChar(i: Int) = i in text.indices && (text[i].isLetterOrDigit() || text[i] in "'’-" && i > 0 && i + 1 < text.length && text[i - 1].isLetterOrDigit() && text[i + 1].isLetterOrDigit())
        var s = anchor.char.coerceIn(0, text.length)
        if (!wordChar(s) && wordChar(s - 1)) s--
        var e = s
        while (wordChar(s - 1)) s--
        while (wordChar(e)) e++
        if (s == e && e < text.length) e++
        return TextSpan(Anchor(anchor.chapter, anchor.block, s), Anchor(anchor.chapter, anchor.block, e))
    }

    fun text(m: MeasuredChapter, span: TextSpan): String = buildString {
        for (b in span.start.block..span.end.block) {
            val text = (m.chapter.blocks.getOrNull(b) as? TextBlock)?.text?.text ?: continue
            val s = if (b == span.start.block) span.start.char else 0
            val e = if (b == span.end.block) span.end.char else text.length
            if (s < e) { if (isNotEmpty()) append("\n\n"); append(text, s.coerceIn(0, text.length), e.coerceIn(0, text.length)) }
        }
    }

    /** Bounding boxes (page coordinates) of the span's first and last characters on this page. */
    fun ends(page: Page, m: MeasuredChapter, span: TextSpan): Pair<Rect, Rect>? {
        var first: Rect? = null
        var last: Rect? = null
        for (item in page.items.filterIsInstance<TextItem>()) {
            val (s, e) = overlap(span, page.chapter, item) ?: continue
            val l = m.layouts.getOrNull(item.block) ?: continue
            val dy = item.y - l.getLineTop(item.firstLine)
            val justified = m.justified(item.block)
            if (first == null) first = Justify.box(l, s, justified).translate(item.x, dy)
            last = Justify.box(l, (e - 1).coerceAtLeast(s), justified).translate(item.x, dy)
        }
        return if (first != null && last != null) first to last else null
    }
}
