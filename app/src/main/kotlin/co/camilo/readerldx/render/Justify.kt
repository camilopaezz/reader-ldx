package co.camilo.readerldx.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontStyle

/**
 * Justification done by the reader, not the platform.
 *
 * Paragraphs are measured left-aligned, which gives natural line breaks (the platform's justified
 * breaker squeezes spaces) and positions that match the glyphs (its justified positions don't).
 * Each justified line is then drawn in pieces: every word shifted right by [Spread.word] for each
 * space before it, and, on lines too loose for word spacing alone, every letter by [Spread.letter] for
 * each letter gap before it. Hit testing, highlights and handles go through the same shift, so they
 * always land on the glyphs.
 */
object Justify {
    /**
     * How far past the page a justified paragraph may be broken (see [Typesetter.measure]): lines past the
     * edge get their spaces tightened, the rest are stretched. Fuller lines mean fewer loose ones.
     */
    val OverfillSteps = floatArrayOf(0f, .01f, .02f, .03f, .04f, .05f)

    /** Spaces never tighten by more than this fraction of their width. */
    private const val MaxShrink = .25f

    /** The measure a justified layout is set to: its minimum width; it may have been broken wider. */
    fun target(l: TextLayoutResult) = l.layoutInput.constraints.minWidth.toFloat()

    /**
     * TeX-style badness of a justified layout: per line, the cube of its stretch (in space widths), with
     * shrinking weighted against its smaller allowance. Infinite if any line must shrink past [MaxShrink].
     */
    fun badness(l: TextLayoutResult): Float {
        val text = l.layoutInput.text
        val target = target(l)
        val em = with(l.layoutInput.density) { l.layoutInput.style.fontSize.toPx() }
        var total = 0f
        for (line in 0 until l.lineCount) {
            val start = l.getLineStart(line)
            val endAll = l.getLineEnd(line)
            val end = l.getLineEnd(line, visibleEnd = true)
            val extra = target - l.getLineRight(line)
            val last = line == l.lineCount - 1 || endAll > 0 && text[endAll - 1] == '\n'
            if (last && extra >= 0f) continue
            var spaces = 0
            var spaceWidth = 0f
            for (i in start until end) if (text[i] == ' ') { spaces++; spaceWidth += l.getBoundingBox(i).width }
            if (spaces == 0) { if (extra < 0f) return Float.POSITIVE_INFINITY; total += 8f; continue }
            val r = extra / spaces / (spaceWidth / spaces).coerceAtLeast(em * .15f)
            if (r < -MaxShrink) return Float.POSITIVE_INFINITY
            val x = if (r < 0f) -r / MaxShrink * .5f else r
            total += x * x * x
        }
        return total
    }

    /** Word spaces stretch up to this much (in ems) before letters start to take the rest. */
    const val MaxWordStretchEm = .4f

    /** Letter gaps never open wider than this (in ems); whatever is left after that goes to spaces. */
    const val MaxLetterStretchEm = .02f

    /** Extra width per space and per letter gap on one line. */
    data class Spread(val word: Float, val letter: Float) {
        val isNone get() = word == 0f && letter == 0f
        companion object { val None = Spread(0f, 0f) }
    }

    /**
     * Whether a letter gap may open before [i]: only between two letters or digits, so punctuation that
     * kerns under its neighbour ("r.", "y,") is never cut; not in italics, whose glyphs overhang; and not
     * inside "f…" pairs or "Th", which fonts draw as ligatures.
     */
    private fun gapBefore(text: AnnotatedString, i: Int, lineStart: Int): Boolean {
        if (i <= lineStart || i >= text.length) return false
        val a = text[i - 1]
        val b = text[i]
        if (!a.isLetterOrDigit() || !b.isLetterOrDigit()) return false
        if (a == 'f' || (a == 'T' && b == 'h')) return false
        if (text.spanStyles.any { it.start < i && it.end > i - 1 && it.item.fontStyle == FontStyle.Italic }) return false
        return true
    }

    fun spread(l: TextLayoutResult, line: Int, justified: Boolean): Spread {
        if (!justified) return Spread.None
        val text = l.layoutInput.text
        val start = l.getLineStart(line)
        val endAll = l.getLineEnd(line)
        val end = l.getLineEnd(line, visibleEnd = true)
        var spaces = 0
        for (i in start until end) if (text[i] == ' ') spaces++
        val extra = target(l) - l.getLineRight(line)
        // Past the edge (any line, even a paragraph's last): tighten the spaces.
        if (extra < 0f) return if (spaces > 0) Spread(extra / spaces, 0f) else Spread.None
        if (line >= l.lineCount - 1 || endAll > 0 && text[endAll - 1] == '\n' || extra == 0f) return Spread.None
        val em = with(l.layoutInput.density) { l.layoutInput.style.fontSize.toPx() }
        // Word spacing first; a line it can't fill comfortably borrows a little from letter spacing.
        if (spaces > 0 && extra / spaces <= MaxWordStretchEm * em) return Spread(extra / spaces, 0f)
        var gaps = 0
        for (i in start until end) if (gapBefore(text, i, start)) gaps++
        if (gaps == 0) return if (spaces == 0) Spread.None else Spread(extra / spaces, 0f)
        val wordPart = spaces * MaxWordStretchEm * em
        val letter = ((extra - wordPart) / gaps).coerceIn(0f, MaxLetterStretchEm * em)
        if (spaces == 0) return Spread(0f, letter)
        return Spread((extra - letter * gaps) / spaces, letter)
    }

    /** Shift of the character at [offset] on a line starting at [lineStart]. */
    private fun shift(text: AnnotatedString, lineStart: Int, offset: Int, s: Spread): Float {
        var spaces = 0
        var gaps = 0
        for (i in lineStart..offset.coerceAtMost(text.length - 1)) {
            if (i < offset && text[i] == ' ') spaces++
            if (s.letter != 0f && gapBefore(text, i, lineStart)) gaps++
        }
        return s.word * spaces + s.letter * gaps
    }

    /** Box of the character at [offset] as drawn. */
    fun box(l: TextLayoutResult, offset: Int, justified: Boolean): Rect {
        val box = l.getBoundingBox(offset)
        val line = l.getLineForOffset(offset)
        val s = spread(l, line, justified)
        if (s.isNone) return box
        val text = l.layoutInput.text
        val shift = shift(text, l.getLineStart(line), offset, s)
        val grow = if (offset < text.length && text[offset] == ' ') s.word else 0f
        return Rect(box.left + shift, box.top, box.right + shift + grow, box.bottom)
    }

    /** Character offset under [point] (layout coordinates). */
    fun offsetAt(l: TextLayoutResult, point: Offset, justified: Boolean): Int {
        val line = l.getLineForVerticalPosition(point.y)
        if (spread(l, line, justified).isNone) return l.getOffsetForPosition(point)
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
        // Always per-line rectangles: the platform's path leaves a gap before a line-end hyphen.
        val path = Path()
        rects(l, start, end, justified).forEach(path::addRect)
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
            val left = box(l, s, justified).left
            var right = box(l, e - 1, justified).right
            // Running on past the line (a hyphenated or wrapped word): reach the drawn line end, hyphen included.
            if (end > e && e == l.getLineEnd(line, visibleEnd = true)) {
                val lineEnd = if (justified && !spread(l, line, true).isNone) target(l) else l.getLineRight(line)
                right = maxOf(right, lineEnd)
            }
            out += Rect(left, l.getLineTop(line), right, l.getLineBottom(line))
        }
        return out
    }

    /**
     * Pieces of [line] with the shift each is drawn at, as (clip left, clip right, shift). Words are cut
     * through the middle of their spaces (so italic overhangs survive); letters at their left edge.
     */
    inline fun forEachPiece(l: TextLayoutResult, line: Int, s: Spread, block: (Float, Float, Float) -> Unit) {
        val text = l.layoutInput.text
        val start = l.getLineStart(line)
        val end = l.getLineEnd(line, visibleEnd = true)
        var clipLeft = Float.NEGATIVE_INFINITY
        var spaces = 0
        var gaps = 0
        for (i in start until end) {
            val cut = when {
                text[i] == ' ' -> l.getBoundingBox(i).let { (it.left + it.right) / 2 }
                s.letter != 0f && gapAt(text, i, start) -> l.getBoundingBox(i).left
                else -> continue
            }
            block(clipLeft, cut, s.word * spaces + s.letter * gaps)
            clipLeft = cut
            if (text[i] == ' ') spaces++ else gaps++
        }
        block(clipLeft, Float.POSITIVE_INFINITY, s.word * spaces + s.letter * gaps)
    }

    /** Public for the inline drawing loop. */
    fun gapAt(text: AnnotatedString, i: Int, lineStart: Int) = gapBefore(text, i, lineStart)
}
