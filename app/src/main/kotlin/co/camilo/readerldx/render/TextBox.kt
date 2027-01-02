package co.camilo.readerldx.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import kotlin.math.abs

/**
 * A measured paragraph as the pages use it: lines, their character ranges and heights, where each
 * character is drawn, and drawing a window of lines. Coordinates are relative to the paragraph's top left.
 *
 * Ragged text and headings are the platform's layout ([PlatformText]); justified paragraphs are set by
 * the reader itself ([SetText]) so that line breaks are chosen for even spacing over the whole paragraph.
 */
sealed interface TextBox {
    val lineCount: Int
    val height: Float
    fun lineStart(line: Int): Int
    /** Where the next line starts (after any trailing space). */
    fun lineNext(line: Int): Int
    fun lineTop(line: Int): Float
    fun lineBottom(line: Int): Float
    fun lineForOffset(offset: Int): Int

    /** The character at [offset] as drawn. */
    fun box(offset: Int): Rect

    /** The character offset under [point]. */
    fun offsetAt(point: Offset): Int

    /** Lines [first, last] in [color]. */
    fun draw(scope: DrawScope, first: Int, last: Int, color: Color)

    /** One rectangle per line covered by [start, end), reaching a line's drawn end where the range runs on. */
    fun rects(start: Int, end: Int): List<Rect> {
        val out = mutableListOf<Rect>()
        if (end <= start) return out
        for (line in lineForOffset(start)..lineForOffset(end - 1)) {
            val s = maxOf(start, lineStart(line))
            val e = minOf(end, visibleEnd(line))
            if (s >= e) continue
            var right = box(e - 1).right
            if (end > e && e == visibleEnd(line)) right = maxOf(right, drawnRight(line))
            out += Rect(box(s).left, lineTop(line), right, lineBottom(line))
        }
        return out
    }

    fun path(start: Int, end: Int): Path = Path().also { p -> rects(start, end).forEach(p::addRect) }

    /** End of the line's visible text (before trailing spaces). */
    fun visibleEnd(line: Int): Int

    /** Right edge of what the line draws, a line-end hyphen included. */
    fun drawnRight(line: Int): Float
}

/** The platform's layout, for ragged, centred and right-aligned text. */
class PlatformText(val layout: TextLayoutResult) : TextBox {
    override val lineCount get() = layout.lineCount
    override val height get() = layout.size.height.toFloat()
    override fun lineStart(line: Int) = layout.getLineStart(line)
    override fun lineNext(line: Int) = layout.getLineEnd(line)
    override fun visibleEnd(line: Int) = layout.getLineEnd(line, visibleEnd = true)
    override fun lineTop(line: Int) = layout.getLineTop(line)
    override fun lineBottom(line: Int) = layout.getLineBottom(line)
    override fun lineForOffset(offset: Int) = layout.getLineForOffset(offset)
    override fun drawnRight(line: Int) = layout.getLineRight(line)
    override fun box(offset: Int) = layout.getBoundingBox(offset)
    override fun offsetAt(point: Offset) = layout.getOffsetForPosition(point)
    override fun draw(scope: DrawScope, first: Int, last: Int, color: Color) = with(scope) {
        clipRect(left = -size.width, top = lineTop(first), right = size.width * 2, bottom = lineBottom(last)) {
            drawText(layout, color = color)
        }
    }
}

/** A list item's paragraph with its [marker] drawn at [x], in the room its first line leaves for it. */
class MarkedText(private val box: TextBox, private val marker: TextLayoutResult, private val x: Float) : TextBox by box {
    override fun draw(scope: DrawScope, first: Int, last: Int, color: Color) {
        box.draw(scope, first, last, color)
        if (first == 0) scope.drawText(marker, color = color, topLeft = Offset(x, box.lineTop(0)))
    }
}

/**
 * A paragraph set by [LineBreaker]: [pos] is every character's x as if the paragraph were one line, which
 * places lines and answers hit tests; each line is drawn from its own measure, its spaces widened or
 * narrowed to fill the measure.
 */
class SetText(
    private val text: String,
    private val pos: FloatArray,
    private val hyphen: TextLayoutResult,
    private val lines: List<SetLine>,
    /** Top of each line, then the last one's bottom. A line with enlarged type (a chapter's big initial) is taller than the rest. */
    private val tops: FloatArray,
    /** Each line measured on its own, for drawing: slicing [run] at a line's ends would cut overhanging glyphs. */
    private val lineRuns: Array<TextLayoutResult>?,
) : TextBox {

    override val lineCount get() = lines.size
    override val height get() = tops.last()
    override fun lineStart(line: Int) = lines[line].start
    override fun lineNext(line: Int) = lines[line].next
    override fun visibleEnd(line: Int) = lines[line].end
    override fun lineTop(line: Int) = tops[line]
    override fun lineBottom(line: Int) = tops[line + 1]
    override fun lineForOffset(offset: Int): Int {
        var lo = 0
        var hi = lines.lastIndex
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (lines[mid].start <= offset) lo = mid else hi = mid - 1
        }
        return lo
    }

    private fun spacesBefore(l: SetLine, offset: Int): Int {
        var n = 0
        for (i in l.start until offset.coerceAtMost(l.end)) if (text[i] == ' ') n++
        return n
    }

    /**
     * Drawn x of the left edge of [offset] on [line]: from the line's own measure when drawing (a word
     * broken inside a ligature or kerning pair is narrower or wider on its own), else from [pos].
     */
    private fun x(line: Int, offset: Int): Float {
        val l = lines[line]
        val o = offset.coerceIn(l.start, l.end)
        val natural = lineRuns?.get(line)?.getHorizontalPosition(o - l.start, true) ?: (pos[o] - pos[l.start])
        return l.x + natural + l.word * spacesBefore(l, o)
    }

    override fun drawnRight(line: Int): Float {
        val l = lines[line]
        return x(line, l.end) + if (l.hyphen) hyphen.size.width else 0
    }

    override fun box(offset: Int): Rect {
        val line = lineForOffset(offset)
        val l = lines[line]
        val o = offset.coerceIn(0, text.length)
        val left = x(line, o)
        val width = when {
            o >= l.end -> 0f
            else -> x(line, o + 1) - left + if (text[o] == ' ' && o + 1 == l.end) l.word else 0f
        }
        return Rect(left, lineTop(line), left + width.coerceAtLeast(0f), lineBottom(line))
    }

    override fun offsetAt(point: Offset): Int {
        val line = lines.indices.firstOrNull { point.y < lineBottom(it) } ?: lines.lastIndex
        val l = lines[line]
        for (o in l.start until l.end) {
            val b = box(o)
            if (point.x < (b.left + b.right) / 2) return o
        }
        return l.end
    }

    override fun draw(scope: DrawScope, first: Int, last: Int, color: Color) = with(scope) {
        val runs = lineRuns ?: return@with
        for (line in first..last) {
            val l = lines[line]
            val lr = runs[line]
            val top = lineTop(line)
            val bottom = lineBottom(line)
            val dy = top - lr.getLineTop(0)
            fun px(o: Int) = lr.getHorizontalPosition(o - l.start, true)
            if (l.word == 0f) {
                clipRect(left = -size.width, top = top, right = size.width * 2, bottom = bottom) { translate(l.x, dy) { drawText(lr, color = color) } }
            } else {
                // Each word is its own slice, cut through the middle of the spaces around it (italic overhangs survive).
                var shift = l.x
                var clipLeft = -size.width
                for (i in l.start..l.end) {
                    if (i < l.end && text[i] != ' ') continue
                    val clipRight = if (i == l.end) size.width * 2 else (px(i) + px(i + 1)) / 2
                    clipRect(left = clipLeft + shift, top = top, right = clipRight + shift, bottom = bottom) { translate(shift, dy) { drawText(lr, color = color) } }
                    clipLeft = clipRight
                    shift += l.word
                }
            }
            if (l.hyphen) translate(x(line, l.end), dy + lr.firstBaseline - hyphen.firstBaseline) { drawText(hyphen, color = color) }
        }
    }
}

/**
 * One set line: characters [start, end) drawn from [x], extra [word] per space, a hyphen after if [hyphen].
 * [letter] is tracking added to every character (px) when spaces alone would gape.
 */
data class SetLine(val start: Int, val end: Int, val next: Int, val x: Float, val word: Float, val hyphen: Boolean, val letter: Float = 0f)

/**
 * Knuth–Plass line breaking: chooses all of a paragraph's breaks together so that its spacing is as even
 * as it can be, preferring a hyphen to a loose line and avoiding a tight line beside a loose one.
 *
 * Spaces stretch by up to [Stretch] of their width before a line counts as loose and shrink by at most
 * [Shrink]; a hyphen costs a little, two in a row cost more, capitalised words are never hyphenated.
 */
object LineBreaker {
    private fun lettersBefore(text: String, i: Int, start: Int): Int { var k = i; while (k > start && text[k - 1].isLetter()) k--; return i - k }
    private fun lettersAfter(text: String, i: Int, stop: Int): Int { var k = i; while (k < stop && text[k].isLetter()) k++; return k - i }

    private const val Stretch = .6f
    private const val Shrink = .15f
    private const val HyphenPenalty = 50f
    private const val ExplicitHyphenPenalty = 30f
    private const val DoubleHyphenDemerits = 10000f
    /** A hyphen on a paragraph's second-to-last line leaves a stub of a word alone on the last. */
    private const val FinalHyphenDemerits = 8000f
    /** Letters a hyphenated word keeps before and after the break. */
    private const val MinHead = 2
    private const val MinTail = 3
    private const val FitnessDemerits = 3000f
    private const val LinePenalty = 10f
    /** Spaces take a loose line's slack alone up to this share of their width; past it letters share it. */
    private const val SpacesFirst = .3f

    private enum class Kind { Space, Hyphen, AfterDash, End }

    /** A place a line may end: its visible end, where the next line starts, and what kind of break it is. */
    private class Breakpoint(val end: Int, val next: Int, val kind: Kind)

    private class Node(val bp: Int, val line: Int, val fitness: Int, val demerits: Float, val prev: Node?, val ratio: Float)

    /**
     * Breaks text [start, stop) (no hard breaks inside). [pos] are glyph x positions from the run, [width]
     * the measure, [firstX] the first line's indent and [restX] the others', [hyphens] candidate offsets.
     */
    fun breakSegment(
        text: String, start: Int, stop: Int, pos: FloatArray, width: Float, firstX: Float, restX: Float,
        hyphens: Set<Int>, hyphenWidth: Float, lastIsParagraphEnd: Boolean,
        /** Most tracking (px per character) a loose line may take; 0 keeps letters as drawn. */
        letterMax: Float = 0f,
    ): List<SetLine> {
        val bps = ArrayList<Breakpoint>()
        bps += Breakpoint(start, start, Kind.Space) // paragraph start
        var i = start
        while (i < stop) {
            val c = text[i]
            if (c == ' ') {
                var j = i
                while (j < stop && text[j] == ' ') j++
                if (i > start && j < stop) bps += Breakpoint(i, j, Kind.Space)
                i = j
                continue
            }
            if ((c == '-' || c == '‐' || c == '–' || c == '—') && i > start && i + 1 < stop && text[i - 1].isLetter() && text[i + 1].isLetter()) {
                bps += Breakpoint(i + 1, i + 1, Kind.AfterDash)
            } else if (i in hyphens && i > start && lettersBefore(text, i, start) >= MinHead && lettersAfter(text, i, stop) >= MinTail) {
                bps += Breakpoint(i, i, Kind.Hyphen)
            }
            i++
        }
        bps += Breakpoint(trimEnd(text, start, stop), stop, Kind.End)

        // Prefix sums over spaces, so a line's space count and width are O(1).
        val spaceCount = IntArray(stop - start + 1)
        val spaceWidth = FloatArray(stop - start + 1)
        for (k in start until stop) {
            val sp = text[k] == ' '
            spaceCount[k - start + 1] = spaceCount[k - start] + if (sp) 1 else 0
            spaceWidth[k - start + 1] = spaceWidth[k - start] + if (sp) pos[k + 1] - pos[k] else 0f
        }
        fun spaces(a: Int, b: Int) = spaceCount[b - start] - spaceCount[a - start]
        fun spaceW(a: Int, b: Int) = spaceWidth[b - start] - spaceWidth[a - start]
        // Tracking is added after every character but the last, so a line of n letters gains n - 1 gaps.
        fun letterGaps(a: Int, b: Int) = ((b - a) - spaces(a, b) - 1).coerceAtLeast(0)

        fun solve(tolerance: Float): Node? {
            var active = mutableListOf(Node(0, 0, 1, 0f, null, 0f))
            for (b in 1 until bps.size) {
                val bp = bps[b]
                val best = arrayOfNulls<Node>(4)
                val keep = ArrayList<Node>(active.size)
                for (a in active) {
                    val from = bps[a.bp].next
                    val x = if (a.line == 0) firstX else restX
                    val avail = width - x
                    val natural = pos[bp.end] - pos[from] + if (bp.kind == Kind.Hyphen) hyphenWidth else 0f
                    val sw = spaceW(from, bp.end)
                    val last = bp.kind == Kind.End && lastIsParagraphEnd
                    val stretch = sw * Stretch + letterGaps(from, bp.end) * letterMax
                    val ratio = when {
                        natural <= avail && last -> 0f
                        natural <= avail -> if (stretch > 0f) (avail - natural) / stretch else if (avail - natural < 1f) 0f else 1e4f
                        else -> if (sw > 0f) (avail - natural) / (sw * Shrink) else -1e4f
                    }
                    // Too long even fully shrunk: this node can't reach any later breakpoint either.
                    if (ratio < -1f) continue
                    keep += a
                    if (ratio > tolerance && bp.kind != Kind.End) continue
                    val badness = 100f * abs(ratio).let { it * it * it }.coerceAtMost(1e4f)
                    var d = (LinePenalty + badness).let { it * it }
                    when (bp.kind) {
                        Kind.Hyphen -> d += HyphenPenalty * HyphenPenalty
                        Kind.AfterDash -> d += ExplicitHyphenPenalty * ExplicitHyphenPenalty
                        else -> {}
                    }
                    val prevKind = bps[a.bp].kind
                    if ((bp.kind == Kind.Hyphen || bp.kind == Kind.AfterDash) && (prevKind == Kind.Hyphen || prevKind == Kind.AfterDash) && a.bp != 0) d += DoubleHyphenDemerits
                    if (last && prevKind == Kind.Hyphen && a.bp != 0) d += FinalHyphenDemerits
                    val fitness = when {
                        ratio < -.5f -> 0
                        ratio <= .5f -> 1
                        ratio <= 1f -> 2
                        else -> 3
                    }
                    if (a.bp != 0 && abs(fitness - a.fitness) > 1) d += FitnessDemerits
                    val total = a.demerits + d
                    val current = best[fitness]
                    if (current == null || total < current.demerits) best[fitness] = Node(b, a.line + 1, fitness, total, a, ratio)
                }
                active = keep
                best.filterNotNull().let { active.addAll(it) }
                if (active.isEmpty()) return null
            }
            return active.filter { it.bp == bps.lastIndex }.minByOrNull { it.demerits }
        }

        val end = solve(1f) ?: solve(1.5f) ?: solve(2.5f) ?: solve(Float.POSITIVE_INFINITY)
            ?: return greedy(text, start, stop, pos, width, firstX, restX)

        val chosen = generateSequence(end) { it.prev }.toList().reversed().drop(1)
        val out = ArrayList<SetLine>(chosen.size)
        var from = start
        chosen.forEachIndexed { index, node ->
            val bp = bps[node.bp]
            val x = if (index == 0) firstX else restX
            val natural = pos[bp.end] - pos[from] + if (bp.kind == Kind.Hyphen) hyphenWidth else 0f
            val n = spaces(from, bp.end)
            val last = bp.kind == Kind.End && lastIsParagraphEnd
            val extra = width - x - natural
            // The last line keeps natural spacing unless it would overrun the measure.
            val loose = extra > 0f && !last
            val gaps = letterGaps(from, bp.end)
            val letter = if (!loose || gaps == 0 || letterMax == 0f) 0f
                else ((extra - spaceW(from, bp.end) * SpacesFirst) / gaps).coerceIn(0f, letterMax)
            val rest = extra - letter * gaps
            val word = if (n == 0 || last && extra >= 0f) 0f else rest / n
            out += SetLine(from, bp.end, bp.next, x, word, bp.kind == Kind.Hyphen, letter)
            from = bp.next
        }
        return out
    }

    private fun trimEnd(text: String, start: Int, stop: Int): Int {
        var e = stop
        while (e > start && text[e - 1] == ' ') e--
        return e
    }

    /** Last resort for text no break sequence can fit (a word wider than the page): break anywhere. */
    private fun greedy(text: String, start: Int, stop: Int, pos: FloatArray, width: Float, firstX: Float, restX: Float): List<SetLine> {
        val out = ArrayList<SetLine>()
        var from = start
        while (from < stop || out.isEmpty()) {
            val x = if (out.isEmpty()) firstX else restX
            var e = from
            var lastSpace = -1
            while (e < stop && pos[e + 1] - pos[from] <= width - x) { if (text[e] == ' ') lastSpace = e; e++ }
            if (e < stop && lastSpace > from) e = lastSpace
            if (e == from && from < stop) e = from + 1
            var next = e
            while (next < stop && text[next] == ' ') next++
            out += SetLine(from, trimEnd(text, from, e), next, x, 0f, false)
            if (next >= stop) break
            from = next
        }
        return out
    }
}
