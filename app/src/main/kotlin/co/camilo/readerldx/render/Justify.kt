package co.camilo.readerldx.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.TextLayoutResult

/**
 * Justification done by the reader, not the platform.
 *
 * Paragraphs are measured left-aligned, which gives natural line breaks (the platform's justified
 * breaker squeezes spaces) and positions that match the glyphs (its justified positions don't).
 * Each justified line is then drawn word by word, every word shifted right by [per] for each space
 * before it on the line. Hit testing, highlights and handles go through the same shift, so they
 * always land on the glyphs.
 */
object Justify {
    /** Lines that would need more than this much extra space per gap, in ems, stay ragged. */
    const val MaxStretchEm = 1f

    /** Extra width added to each space on [line], or 0 when the line is drawn as measured. */
    fun per(l: TextLayoutResult, line: Int, justified: Boolean): Float {
        if (!justified || line >= l.lineCount - 1) return 0f
        val text = l.layoutInput.text.text
        val start = l.getLineStart(line)
        val endAll = l.getLineEnd(line)
        if (endAll > 0 && text[endAll - 1] == '\n') return 0f
        val end = l.getLineEnd(line, visibleEnd = true)
        var spaces = 0
        for (i in start until end) if (text[i] == ' ') spaces++
        if (spaces == 0) return 0f
        val extra = l.size.width - l.getLineRight(line)
        if (extra <= 0f) return 0f
        val per = extra / spaces
        val em = with(l.layoutInput.density) { l.layoutInput.style.fontSize.toPx() }
        return if (per > MaxStretchEm * em) 0f else per
    }

    private fun spacesBefore(text: String, from: Int, offset: Int): Int {
        var n = 0
        for (i in from until offset.coerceAtMost(text.length)) if (text[i] == ' ') n++
        return n
    }

    /** Box of the character at [offset] as drawn. */
    fun box(l: TextLayoutResult, offset: Int, justified: Boolean): Rect {
        val box = l.getBoundingBox(offset)
        val line = l.getLineForOffset(offset)
        val per = per(l, line, justified)
        if (per == 0f) return box
        val text = l.layoutInput.text.text
        val shift = per * spacesBefore(text, l.getLineStart(line), offset)
        val grow = if (offset < text.length && text[offset] == ' ') per else 0f
        return Rect(box.left + shift, box.top, box.right + shift + grow, box.bottom)
    }

    /** Character offset under [point] (layout coordinates). */
    fun offsetAt(l: TextLayoutResult, point: Offset, justified: Boolean): Int {
        val line = l.getLineForVerticalPosition(point.y)
        if (per(l, line, justified) == 0f) return l.getOffsetForPosition(point)
        val start = l.getLineStart(line)
        val end = l.getLineEnd(line, visibleEnd = true)
        for (o in start until end) {
            val b = box(l, o, justified)
            if (point.x < (b.left + b.right) / 2) return o
        }
        return end
    }

    /** Highlight shape for [start, end) as drawn. */
    fun path(l: TextLayoutResult, start: Int, end: Int, justified: Boolean): Path {
        if (!justified) return l.getPathForRange(start, end)
        val path = Path()
        rects(l, start, end, true).forEach(path::addRect)
        return path
    }

    /** One rectangle per line covered by [start, end), as drawn. */
    fun rects(l: TextLayoutResult, start: Int, end: Int, justified: Boolean): List<Rect> {
        val out = mutableListOf<Rect>()
        val first = l.getLineForOffset(start)
        val last = l.getLineForOffset((end - 1).coerceAtLeast(start))
        for (line in first..last) {
            val s = maxOf(start, l.getLineStart(line))
            val e = minOf(end, l.getLineEnd(line, visibleEnd = true))
            if (s >= e) continue
            val left = box(l, s, true).left
            val right = box(l, e - 1, true).right
            out += Rect(left, l.getLineTop(line), right, l.getLineBottom(line))
        }
        return out
    }

    /** Space-separated runs on [line] with the shift each is drawn at, as (clip left, clip right, shift). */
    inline fun forEachWord(l: TextLayoutResult, line: Int, per: Float, block: (Float, Float, Float) -> Unit) {
        val text = l.layoutInput.text.text
        val start = l.getLineStart(line)
        val end = l.getLineEnd(line, visibleEnd = true)
        var clipLeft = Float.NEGATIVE_INFINITY
        var k = 0
        for (i in start until end) {
            if (text[i] != ' ') continue
            // Cut through the middle of the space so glyph overhangs (italics) are never clipped.
            val b = l.getBoundingBox(i)
            val mid = (b.left + b.right) / 2
            block(clipLeft, mid, per * k)
            clipLeft = mid
            k++
        }
        block(clipLeft, Float.POSITIVE_INFINITY, per * k)
    }
}
