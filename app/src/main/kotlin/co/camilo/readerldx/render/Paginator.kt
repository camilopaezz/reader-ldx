package co.camilo.readerldx.render

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.util.Arrays
import java.util.Locale
import java.util.TreeSet
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min

/**
 * Hyphenation points of each word seen so far, as offsets into the word, per locale, font and size:
 * shared by every typesetter, so each chapter and each repagination only probes words it hasn't met.
 */
private val WordHyphens = ConcurrentHashMap<String, ConcurrentHashMap<String, IntArray>>()

/** Whether the word at [s] opens a sentence: nothing but quotes, brackets and spaces since the last full stop. */
private fun startsSentence(text: String, s: Int): Boolean {
    var k = s - 1
    while (k >= 0 && (text[k].isWhitespace() || text[k] in "“‘\"'([—")) k--
    return k < 0 || text[k] in ".!?:"
}

/** Words shorter than this are never hyphenated. */
private const val MinHyphenatedWord = 5

/** Line width (in ems) of the measure character positions are read from. */
private const val PositionChunkEms = 3f

/**
 * Type size the hyphenation probe runs at. Probe widths are in ems, so the points barely depend on size;
 * one fixed size makes them exactly the same at every size, so a size change reuses every probed word.
 */
private const val HyphenProbePx = 48f

/** Measures (in ems) the hyphenation probe breaks paragraphs at; two catch more of each word's break points. */
private val HyphenProbeWidths = floatArrayOf(2.6f, 3.4f)

/** Below this measure (in ems of the block's type) lines are set ragged. */
const val MinJustifiedMeasureEm = 14f

/** Most tracking (in ems) a loose justified line may take before its spaces open further. */
private const val MaxTrackingEm = .02f

/** Page area in pixels after margins, plus the density used to convert ems and sps. */
data class PageGeometry(val size: IntSize, val density: Density) {
    val key get() = "${size.width}x${size.height}@${density.density}/${density.fontScale}"
}

/** One positioned piece of a page. Text refers to a block's measured lines, so pages stay tiny. */
sealed interface PageItem { val y: Float }

data class TextItem(val block: Int, val firstLine: Int, val lastLine: Int, val startChar: Int, val endChar: Int, val x: Float, override val y: Float) : PageItem

data class ImageItem(val block: Int, val src: String, val x: Float, override val y: Float, val width: Float, val height: Float) : PageItem

data class RuleItem(override val y: Float) : PageItem

/** Where a page starts: chapter, block and character. Positions, bookmarks and highlights all use it. */
data class Anchor(val chapter: Int, val block: Int, val char: Int) : Comparable<Anchor> {
    override fun compareTo(other: Anchor) = compareValuesBy(this, other, Anchor::chapter, Anchor::block, Anchor::char)
}

/** One screen of a chapter. [chars] counts the text it shows, for time-left estimates. */
class Page(val chapter: Int, val items: List<PageItem>, val anchor: Anchor, val end: Anchor, val chars: Int)

/**
 * Measures blocks with exactly the same parameters for pagination and drawing, so a page's line window
 * always matches. One instance per thread: [TextMeasurer] is not shared. [forDrawing] also measures each
 * justified line on its own, which only drawing needs.
 */
class Typesetter(context: Context, private val geometry: PageGeometry, private val style: ReaderStyle, private val locale: LocaleList?, private val forDrawing: Boolean = false) {
    private val fonts = createFontFamilyResolver(context)
    private val measurer = TextMeasurer(fonts, LocaleList(Locale.getDefault().toLanguageTag()), geometry.density, LayoutDirection.Ltr, cacheSize = 0)
    private val em = with(geometry.density) { style.fontSize.sp.toPx() }
    val width = geometry.size.width.toFloat()
    val height = geometry.size.height.toFloat()
    val emPx get() = em

    /** Block indent in ems, clamped so nested publisher margins never squeeze the measure below 70%. */
    private fun startEm(block: TextBlock) = block.startIndentEm.coerceAtMost(width * .3f / em)

    /** A negative text-indent under a start margin is a hanging indent: the first line moves left into the margin. */
    private fun hangingEm(block: TextBlock) = (-(block.textIndentEm ?: 0f)).coerceIn(0f, startEm(block))

    fun indentPx(block: TextBlock) = (startEm(block) - hangingEm(block)) * em

    /**
     * Measures [block] at the page width. Justified paragraphs are set by [LineBreaker] over glyph positions
     * from one unwrapped measure; everything else is the platform's layout.
     */
    fun measure(block: TextBlock): TextBox {
        val w = (width - indentPx(block)).toInt().coerceAtLeast(1)
        val style = textStyle(block)
        val marker = block.marker ?: return measure(block, style, w)
        // The first line starts where the text would after the marker, as it does when both are in one run.
        val markerStyle = style.copy(textIndent = TextIndent.None, textAlign = TextAlign.Start)
        val room = measurer.measure(marker + "x", markerStyle, density = geometry.density, skipCache = true).getHorizontalPosition(marker.length, true)
        val fontPx = with(geometry.density) { style.fontSize.toPx() }
        val indent = style.textIndent ?: TextIndent.None
        val first = if (indent.firstLine.isEm) indent.firstLine.value else 0f
        val text = measure(block, style.copy(textIndent = TextIndent((first + room / fontPx).em, indent.restLine)), w)
        return MarkedText(text, measurer.measure(marker.trimEnd(), markerStyle, density = geometry.density, skipCache = true), first * fontPx)
    }

    private fun measure(block: TextBlock, style: TextStyle, w: Int): TextBox {
        if (!justified(block) || block.text.text.any(::isRtl)) {
            // Fixed width: centred and right-aligned lines align within the page, not their own text.
            return PlatformText(measurer.measure(block.text, style, constraints = Constraints(minWidth = w, maxWidth = w), density = geometry.density, skipCache = true))
        }
        return set(block, style, w.toFloat())
    }

    private fun isRtl(c: Char) = Character.getDirectionality(c).let {
        it == Character.DIRECTIONALITY_RIGHT_TO_LEFT || it == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
    }

    private val hyphenGlyphs = HashMap<TextStyle, TextLayoutResult>()

    private fun set(block: TextBlock, style: TextStyle, width: Float): TextBox {
        val text = block.text.text
        val runStyle = style.copy(textIndent = TextIndent.None, textAlign = TextAlign.Start, hyphens = Hyphens.None)
        val hyphen = hyphenGlyphs.getOrPut(runStyle) { measurer.measure("-", runStyle, density = geometry.density, skipCache = true) }
        val pos = positions(block, runStyle)
        val fontPx = with(geometry.density) { runStyle.fontSize.toPx() }
        val hyphens = if (this.style.hyphenate) hyphenationPoints(block) else emptySet()
        val firstX = with(geometry.density) { style.textIndent?.firstLine?.let { if (it.isEm) it.value * fontPx else it.toPx() } ?: 0f }
        val restX = with(geometry.density) { style.textIndent?.restLine?.let { if (it.isEm) it.value * fontPx else it.toPx() } ?: 0f }
        val lines = ArrayList<SetLine>()
        var from = 0
        while (true) {
            val stop = text.indexOf('\n', from).let { if (it < 0) text.length else it }
            val segment = LineBreaker.breakSegment(
                text, from, stop, pos, width, if (from == 0) firstX else restX, restX, hyphens, hyphen.size.width.toFloat(), lastIsParagraphEnd = true,
                letterMax = MaxTrackingEm * fontPx,
            )
            // A hard break's line continues after the break character.
            lines += if (stop < text.length) segment.dropLast(1) + segment.last().copy(next = stop + 1) else segment
            if (stop >= text.length) break
            from = stop + 1
        }
        val lineRuns = if (!forDrawing) null else Array(lines.size) { i ->
            val l = lines[i]
            val lineStyle = if (l.letter == 0f) runStyle else runStyle.copy(letterSpacing = (l.letter / fontPx).em)
            measurer.measure(block.text.subSequence(l.start, l.end), lineStyle, constraints = Constraints(), density = geometry.density, skipCache = true)
        }
        // Justified lines take their spacing from how wide they really draw, so each meets the margin exactly.
        val drawn = if (lineRuns == null) lines else lines.mapIndexed { i, l ->
            if (l.word == 0f) return@mapIndexed l
            val spaces = (l.start until l.end).count { text[it] == ' ' }
            if (spaces == 0) return@mapIndexed l
            val natural = lineRuns[i].getHorizontalPosition(l.end - l.start, true) + if (l.hyphen) hyphen.size.width else 0
            l.copy(word = (width - l.x - natural) / spaces)
        }
        return SetText(text, pos, hyphen, drawn, lineTops(block, runStyle, lines, hyphen.getLineBottom(0) - hyphen.getLineTop(0)), lineRuns)
    }

    /**
     * Where each line starts, then where the last ends: [lineHeight] apart, but a line with enlarged type is as
     * tall as it measures. Measured the same for pagination and drawing, so pages match what they show.
     */
    private fun lineTops(block: TextBlock, runStyle: TextStyle, lines: List<SetLine>, lineHeight: Float): FloatArray {
        val enlarged = block.text.spanStyles.filter { it.item.fontSize.isEm && it.item.fontSize.value > 1f }
        val tops = FloatArray(lines.size + 1)
        lines.forEachIndexed { i, l ->
            val height = if (enlarged.none { it.start < l.end && it.end > l.start }) lineHeight else {
                val run = measurer.measure(block.text.subSequence(l.start, l.end), runStyle, constraints = Constraints(), density = geometry.density, skipCache = true)
                maxOf(lineHeight, run.getLineBottom(0) - run.getLineTop(0))
            }
            tops[i + 1] = tops[i] + height
        }
        return tops
    }

    private val spaceAdvances = HashMap<TextStyle, Float>()

    /** The x of every character as if the paragraph were one line. */
    private fun positions(block: TextBlock, runStyle: TextStyle): FloatArray {
        return paintPositions(block, runStyle) ?: composePositions(block, runStyle)
    }

    private val runPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        locale?.let { list -> textLocales = android.os.LocaleList.forLanguageTags(list.localeList.joinToString(",") { it.toLanguageTag() }) }
    }
    private val faces = HashMap<Pair<FontWeight, FontStyle>, Typeface?>()

    /**
     * Positions straight from the platform paint, one shaping call per style run: much cheaper than a full
     * layout. Only for paragraphs whose spans change nothing but weight, slant or decoration; null otherwise.
     */
    private fun paintPositions(block: TextBlock, runStyle: TextStyle): FloatArray? {
        val annotated = block.text
        val text = annotated.text
        if (annotated.spanStyles.any { it.item.copy(fontStyle = null, fontWeight = null, textDecoration = null) != SpanStyle() }) return null
        val weights = Array(text.length) { runStyle.fontWeight ?: FontWeight.Normal }
        val slants = Array(text.length) { runStyle.fontStyle ?: FontStyle.Normal }
        for (r in annotated.spanStyles) for (i in r.start.coerceAtLeast(0) until r.end.coerceAtMost(text.length)) {
            r.item.fontWeight?.let { weights[i] = it }
            r.item.fontStyle?.let { slants[i] = it }
        }
        val paint = runPaint
        paint.textSize = with(geometry.density) { runStyle.fontSize.toPx() }
        val widths = FloatArray(text.length)
        var s = 0
        while (s < text.length) {
            var e = s + 1
            while (e < text.length && weights[e] == weights[s] && slants[e] == slants[s]) e++
            paint.typeface = faces.getOrPut(weights[s] to slants[s]) {
                fonts.resolve(runStyle.fontFamily, weights[s], slants[s]).value as? Typeface
            }
            val run = FloatArray(e - s)
            paint.getTextWidths(text, s, e, run)
            run.copyInto(widths, s)
            s = e
        }
        // A ligature's advance comes on its first character; share it out so a break inside one measures right.
        var i = 0
        while (i < text.length) {
            var j = i + 1
            while (j < text.length && widths[j] == 0f && text[j].isLetter()) j++
            if (j - i > 1 && text[i].isLetter()) { val share = widths[i] / (j - i); for (k in i until j) widths[k] = share }
            i = j
        }
        val pos = FloatArray(text.length + 1)
        for (k in text.indices) pos[k + 1] = pos[k] + if (text[k] == '\n') 0f else widths[k]
        return pos
    }

    /**
     * Positions from a full text layout, for paragraphs with spans the paint path can't follow (sizes,
     * families, features). Read from a measure wrapped at a few ems, as each position is measured from
     * its line's start.
     */
    private fun composePositions(block: TextBlock, runStyle: TextStyle): FloatArray {
        val text = block.text.text
        val fontPx = with(geometry.density) { runStyle.fontSize.toPx() }
        val space = spaceAdvances.getOrPut(runStyle) {
            measurer.measure("x x", runStyle, density = geometry.density, skipCache = true).let { it.getHorizontalPosition(2, true) - it.getHorizontalPosition(1, true) }
        }
        val chunks = measurer.measure(
            block.text, runStyle.copy(lineBreak = LineBreak.Simple),
            constraints = Constraints(maxWidth = (PositionChunkEms * fontPx).toInt()), density = geometry.density, skipCache = true,
        )
        val pos = FloatArray(text.length + 1)
        if (text.isEmpty()) return pos
        // One bulk query: [left, top, right, bottom] per character.
        val boxes = chunks.multiParagraph.fillBoundingBoxes(TextRange(0, text.length), FloatArray(text.length * 4), 0)
        var base = 0f
        for (k in 0 until chunks.lineCount) {
            val ls = chunks.getLineStart(k)
            val le = chunks.getLineEnd(k)
            if (le <= ls) continue
            val left = boxes[ls * 4]
            for (o in ls until le) pos[o] = base + boxes[o * 4] - left
            val lastChar = le - 1
            val advance = when (text[lastChar]) {
                ' ' -> space
                '\n' -> 0f
                else -> boxes[lastChar * 4 + 2] - boxes[lastChar * 4]
            }
            base = pos[lastChar] + advance
        }
        pos[text.length] = base
        return pos
    }

    private val probePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        locale?.let { list -> textLocales = android.os.LocaleList.forLanguageTags(list.localeList.joinToString(",") { it.toLanguageTag() }) }
    }

    /**
     * Where the platform's hyphenator (in the book's language) may break words, harvested from two narrow
     * probe layouts: a line ending inside a word that is wider than its characters (by the hyphen drawn
     * after them) marks a break point; a forced break inside an unbreakable word draws none. Capitalised
     * words (names) stay whole.
     */

    /**
     * Where words may hyphenate, as text offsets. Each distinct word is probed once: the platform sets it
     * alone at a few narrow widths, and any break that draws a hyphen is a hyphenation point.
     */
    private fun hyphenationPoints(block: TextBlock): Set<Int> {
        val text = block.text.text
        val key = "${locale?.localeList?.joinToString(",") { it.toLanguageTag() }}|${style.font}"
        val cache = WordHyphens.getOrPut(key) { ConcurrentHashMap() }
        val words = ArrayList<IntRange>()
        var i = 0
        while (i < text.length) {
            if (!text[i].isLetter()) { i++; continue }
            val s = i
            while (i < text.length && text[i].isLetter()) i++
            // Short words, sentence-opening words, and all-caps words are left whole; names mid-sentence may break.
            if (i - s >= MinHyphenatedWord && !(text[s].isUpperCase() && (startsSentence(text, s) || text[s + 1].isUpperCase()))) words += s until i
        }
        val missing = words.map { text.substring(it.first, it.last + 1) }.filter { !cache.containsKey(it) }.distinct()
        if (missing.isNotEmpty()) probe(missing).forEachIndexed { k, points -> cache[missing[k]] = points }
        val out = HashSet<Int>()
        for (w in words) cache[text.substring(w.first, w.last + 1)]?.forEach { out += w.first + it }
        return out
    }

    private fun probe(words: List<String>): List<IntArray> {
        val fontPx = HyphenProbePx
        probePaint.typeface = fonts.resolve(ReaderFonts.family(style.font)).value as? Typeface
        probePaint.textSize = fontPx
        val text = words.joinToString("\n")
        val starts = IntArray(words.size)
        var at = 0
        words.forEachIndexed { k, w -> starts[k] = at; at += w.length + 1 }
        val found = Array(words.size) { TreeSet<Int>() }
        for (ems in HyphenProbeWidths) {
            // Layout's constant equals LineBreaker's, which lint expects but needs API 29.
            @android.annotation.SuppressLint("WrongConstant")
            val l = StaticLayout.Builder.obtain(text, 0, text.length, probePaint, (ems * fontPx).toInt())
                .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_FULL)
                .setIncludePad(false)
                .build()
            for (line in 0 until l.lineCount - 1) {
                val e = l.getLineEnd(line)
                if (e <= 1 || e >= text.length || !text[e - 1].isLetter() || !text[e].isLetter()) continue
                // A drawn hyphen makes the line wider than its letters; a desperate break draws none.
                val drawn = l.getLineWidth(line)
                val chars = probePaint.measureText(text, l.getLineStart(line), e)
                if (drawn - chars < fontPx * .15f) continue
                var k = Arrays.binarySearch(starts, e)
                if (k < 0) k = -k - 2
                found[k] += e - starts[k]
            }
        }
        return found.map { it.toIntArray() }
    }

    fun scale(block: TextBlock): Float = block.typeScale

    /** Whether body text is set ragged even with justification on, because the measure is too narrow. */
    val bodyTooNarrowToJustify get() = width / em < MinJustifiedMeasureEm

    /**
     * Whether [block] is justified. Narrow measures (big type, deep indents) stay ragged: with few words a
     * line, justification opens rivers wider than any ragged edge.
     */
    fun justified(block: TextBlock): Boolean {
        if ((width - indentPx(block)) / (em * scale(block)) < MinJustifiedMeasureEm) return false
        return when (block.align) {
            BlockAlign.Justify -> style.justify
            null -> style.justify && !block.kind.isHeading
            else -> false
        }
    }

    private fun textStyle(block: TextBlock): TextStyle {
        val heading = block.kind.isHeading
        val align = when (block.align) {
            BlockAlign.Center -> TextAlign.Center
            BlockAlign.End -> TextAlign.End
            else -> TextAlign.Start
        }
        val hanging = hangingEm(block)
        val indent = block.firstLineIndentEm
        return TextStyle(
            fontFamily = ReaderFonts.family(style.font),
            fontSize = style.fontSize.sp * scale(block),
            fontWeight = if (heading) FontWeight.Medium else FontWeight.Normal,
            lineHeight = (if (heading) 1.25f else style.lineSpacing.multiplier).em,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
            textAlign = align,
            textIndent = when {
                hanging > 0f -> TextIndent(firstLine = 0.em, restLine = (hanging / scale(block)).em)
                indent > 0f -> TextIndent(firstLine = indent.coerceAtMost(4f).em)
                else -> TextIndent.None
            },
            hyphens = if (style.hyphenate && !heading) Hyphens.Auto else Hyphens.None,
            // Justified lines are filled as fully as hyphenation allows: balanced breaks shorten lines that justification
            // would then have to stretch. Ragged text keeps the balanced breaker for an even edge.
            lineBreak = when {
                heading -> LineBreak.Heading
                justified(block) -> LineBreak(LineBreak.Strategy.HighQuality, LineBreak.Strictness.Normal, LineBreak.WordBreak.Default)
                else -> LineBreak.Paragraph
            },
            localeList = locale,
            letterSpacing = 0.sp,
        )
    }

    /** Space before and after a block in pixels. */
    fun spacing(block: TextBlock): Pair<Float, Float> = block.spacingEm.let { (before, after) -> before * em to after * em }
}

/** A block's type size relative to the body text's. */
val TextBlock.typeScale: Float get() = fontScale ?: when (kind) {
    BlockKind.Heading1 -> 1.6f
    BlockKind.Heading2 -> 1.35f
    BlockKind.Heading3 -> 1.15f
    BlockKind.Heading4 -> 1.05f
    BlockKind.Caption, BlockKind.Preformatted -> .85f
    else -> 1f
}

/** First-line indent: the publisher's, else the convention for a body paragraph that follows another. Negative hangs. */
val TextBlock.firstLineIndentEm: Float get() = textIndentEm ?: if (conventionalIndent) 1.5f else 0f

/** Space before and after a block, in ems of the body text: publisher CSS when given, else per kind. */
val TextBlock.spacingEm: Pair<Float, Float> get() {
    val (before, after) = when (kind) {
        BlockKind.Heading1 -> 2f to 1.2f
        BlockKind.Heading2 -> 1.6f to 1f
        BlockKind.Heading3, BlockKind.Heading4 -> 1.2f to .6f
        BlockKind.Quote, BlockKind.Preformatted, BlockKind.Caption -> .6f to .6f
        BlockKind.ListItem -> .25f to .25f
        BlockKind.Body -> 0f to 0f
    }
    return (marginTopEm?.times(typeScale) ?: before) to (marginBottomEm?.times(typeScale) ?: after)
}

/**
 * Lays a chapter's blocks out page by page. A paragraph is measured once at the page width and a page
 * shows a window of its lines, so justification, indents and hyphenation stay exactly as measured.
 */
class Paginator(private val typesetter: Typesetter, private val imageSize: (src: String) -> IntSize?, private val density: Float) {
    private val width = typesetter.width
    private val height = typesetter.height
    private val em = typesetter.emPx

    /**
     * [measured] gives a text block's box, measured here unless the caller did it elsewhere. [onPages] sees the
     * pages so far each time one is finished; those never change afterwards.
     */
    suspend fun paginate(
        chapter: Chapter,
        measured: suspend (index: Int, block: TextBlock) -> TextBox = { _, block -> typesetter.measure(block) },
        onPages: suspend (List<Page>) -> Unit = {},
    ): List<Page> {
        val pages = mutableListOf<Page>()
        var items = mutableListOf<PageItem>()
        var anchor = Anchor(chapter.index, 0, 0)
        var chars = 0
        var y = 0f
        var lastEnd = anchor

        fun newPage(next: Anchor) {
            if (items.isNotEmpty()) {
                // A page holding a single image (a cover, a plate) is centred vertically.
                val only = items.singleOrNull() as? ImageItem
                val placed = if (only != null) listOf(only.copy(y = (height - only.height) / 2f)) else items
                pages += Page(chapter.index, placed, anchor, lastEnd, chars)
            }
            items = mutableListOf()
            anchor = next
            chars = 0
            y = 0f
        }

        /** Where the page that opens with block [index] starts: a list item's page includes the place of its marker. */
        fun startOf(index: Int) = Anchor(chapter.index, if (chapter.blocks.getOrNull(index - 1) == MarkerBlock) index - 1 else index, 0)

        var reported = 0
        chapter.blocks.forEachIndexed { index, block ->
            if (pages.size > reported) { reported = pages.size; onPages(pages) }
            when (block) {
                MarkerBlock -> Unit
                is TextBlock -> {
                    if (block.pageBreakBefore && y > 0f) newPage(startOf(index))
                    val (before, after) = typesetter.spacing(block)
                    if (y > 0f) y += before
                    val indent = typesetter.indentPx(block)
                    val layout = measured(index, block)
                    // Keep headings with what follows: start a new page if fewer than three body lines would fit after it.
                    if (block.kind.isHeading && y > 0f && y + layout.height + 3 * em * 1.5f > height) newPage(startOf(index))
                    if (items.isEmpty()) anchor = startOf(index)
                    var line = 0
                    while (line < layout.lineCount) {
                        val top = layout.lineTop(line)
                        var last = line
                        while (last + 1 < layout.lineCount && layout.lineBottom(last + 1) - top <= height - y) last++
                        // Widow control: a paragraph's last line never starts a page alone; one more line goes over.
                        if (last + 2 == layout.lineCount && last - 1 > line) last--
                        val fits = layout.lineBottom(last) - top <= height - y
                        val remaining = layout.lineCount - line
                        // Orphan control: don't leave a single line of a multi-line paragraph at the bottom of a page.
                        val orphan = last == line && remaining > 1 && y > 0f
                        if ((!fits || orphan) && y > 0f) {
                            newPage(if (line == 0) startOf(index) else Anchor(chapter.index, index, layout.lineStart(line)))
                            continue
                        }
                        val start = layout.lineStart(line)
                        val end = layout.lineNext(last)
                        items += TextItem(index, line, last, start, end, indent, y)
                        chars += end - start
                        lastEnd = Anchor(chapter.index, index, end)
                        y += layout.lineBottom(last) - top
                        line = last + 1
                        if (line < layout.lineCount) newPage(Anchor(chapter.index, index, layout.lineStart(line)))
                    }
                    y += after
                }
                is ImageBlock -> {
                    val intrinsic = imageSize(block.src) ?: return@forEachIndexed
                    if (block.pageBreakBefore && y > 0f) newPage(Anchor(chapter.index, index, 0))
                    // One image pixel is one CSS px (dp), so ornaments stay small; large images shrink to fit the page.
                    val s = min(density, min(width / intrinsic.width, height / intrinsic.height))
                    val w = intrinsic.width * s
                    val h = intrinsic.height * s
                    if (y > 0f) y += em * .5f
                    if (y + h > height && y > 0f) newPage(Anchor(chapter.index, index, 0))
                    if (y == 0f && items.isEmpty()) anchor = Anchor(chapter.index, index, 0)
                    items += ImageItem(index, block.src, (width - w) / 2f, y, w, h)
                    lastEnd = Anchor(chapter.index, index, 0)
                    y += h + em * .5f
                }
                RuleBlock -> {
                    if (y + em * 2 > height) newPage(Anchor(chapter.index, index, 0))
                    items += RuleItem(y + em)
                    y += em * 2
                }
            }
        }
        newPage(anchor)
        if (pages.isEmpty()) pages += Page(chapter.index, emptyList(), Anchor(chapter.index, 0, 0), Anchor(chapter.index, 0, 0), 0)
        return pages
    }
}
