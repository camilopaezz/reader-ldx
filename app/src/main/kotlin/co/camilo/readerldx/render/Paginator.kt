package co.camilo.readerldx.render

import android.content.Context
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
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
import kotlin.math.min

/** A justified paragraph this even (about one line at double spacing) is kept without trying wider breaks. */
private const val GoodEnoughBadness = 1f

/** Below this measure (in ems of the block's type) lines are set ragged. */
const val MinJustifiedMeasureEm = 14f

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
 * always matches. One instance per thread: [TextMeasurer] is not shared.
 */
class Typesetter(context: Context, private val geometry: PageGeometry, private val style: ReaderStyle, private val locale: LocaleList?) {
    private val measurer = TextMeasurer(createFontFamilyResolver(context), geometry.density, LayoutDirection.Ltr, cacheSize = 0)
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
     * Measures [block] at the page width. A justified paragraph is also tried broken slightly past the
     * measure (its spaces then tighten a little) and the version with the evenest spacing is kept.
     */
    fun measure(block: TextBlock): TextLayoutResult {
        val w = (width - indentPx(block)).toInt().coerceAtLeast(1)
        if (!justified(block)) return measureAt(block, w, w)
        var best: TextLayoutResult? = null
        var bestScore = Float.POSITIVE_INFINITY
        for (overfill in Justify.OverfillSteps) {
            val l = measureAt(block, w, (w * (1 + overfill)).toInt())
            val score = Justify.badness(l)
            if (best == null || score < bestScore) { best = l; bestScore = score }
            if (score < GoodEnoughBadness) break
        }
        return best!!
    }

    // Fixed width for ragged text: centred and right-aligned lines align within the page, not their own text.
    private fun measureAt(block: TextBlock, min: Int, max: Int) = measurer.measure(
        text = block.text,
        style = textStyle(block),
        constraints = Constraints(minWidth = min, maxWidth = max),
        density = geometry.density,
        skipCache = true,
    )

    fun scale(block: TextBlock): Float = block.fontScale ?: when (block.kind) {
        BlockKind.Heading1 -> 1.6f
        BlockKind.Heading2 -> 1.35f
        BlockKind.Heading3 -> 1.15f
        BlockKind.Heading4 -> 1.05f
        BlockKind.Caption, BlockKind.Preformatted -> .85f
        else -> 1f
    }

    /**
     * Whether [block] is justified. Narrow measures (big type, deep indents) stay ragged: with few words a
     * line, justification opens rivers wider than any ragged edge.
     */
    /** Whether body text is set ragged even with justification on, because the measure is too narrow. */
    val bodyTooNarrowToJustify get() = width / em < MinJustifiedMeasureEm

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
        val indent = block.textIndentEm ?: if (block.conventionalIndent) 1.5f else 0f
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

    /** Space before and after a block in pixels: publisher CSS when given, else per kind. */
    fun spacing(block: TextBlock): Pair<Float, Float> {
        val (before, after) = when (block.kind) {
            BlockKind.Heading1 -> 2f to 1.2f
            BlockKind.Heading2 -> 1.6f to 1f
            BlockKind.Heading3, BlockKind.Heading4 -> 1.2f to .6f
            BlockKind.Quote, BlockKind.Preformatted, BlockKind.Caption -> .6f to .6f
            BlockKind.ListItem -> .25f to .25f
            BlockKind.Body -> 0f to 0f
        }
        val s = scale(block)
        return (block.marginTopEm?.times(s) ?: before) * em to (block.marginBottomEm?.times(s) ?: after) * em
    }
}

/**
 * Lays a chapter's blocks out page by page. A paragraph is measured once at the page width and a page
 * shows a window of its lines, so justification, indents and hyphenation stay exactly as measured.
 */
class Paginator(private val typesetter: Typesetter, private val imageSize: (src: String) -> IntSize?, private val density: Float) {
    private val width = typesetter.width
    private val height = typesetter.height
    private val em = typesetter.emPx

    fun paginate(chapter: Chapter): List<Page> {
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

        chapter.blocks.forEachIndexed { index, block ->
            when (block) {
                is TextBlock -> {
                    if (block.pageBreakBefore && y > 0f) newPage(Anchor(chapter.index, index, 0))
                    val (before, after) = typesetter.spacing(block)
                    if (y > 0f) y += before
                    val indent = typesetter.indentPx(block)
                    val layout = typesetter.measure(block)
                    // Keep headings with what follows: start a new page if fewer than three body lines would fit after it.
                    if (block.kind.isHeading && y > 0f && y + layout.size.height + 3 * em * 1.5f > height) newPage(Anchor(chapter.index, index, 0))
                    if (items.isEmpty()) anchor = Anchor(chapter.index, index, 0)
                    var line = 0
                    while (line < layout.lineCount) {
                        val top = layout.getLineTop(line)
                        var last = line
                        while (last + 1 < layout.lineCount && layout.getLineBottom(last + 1) - top <= height - y) last++
                        val fits = layout.getLineBottom(last) - top <= height - y
                        val remaining = layout.lineCount - line
                        // Orphan control: don't leave a single line of a multi-line paragraph at the bottom of a page.
                        val orphan = last == line && remaining > 1 && y > 0f
                        if ((!fits || orphan) && y > 0f) {
                            newPage(Anchor(chapter.index, index, layout.getLineStart(line)))
                            continue
                        }
                        val start = layout.getLineStart(line)
                        val end = layout.getLineEnd(last)
                        items += TextItem(index, line, last, start, end, indent, y)
                        chars += end - start
                        lastEnd = Anchor(chapter.index, index, end)
                        y += layout.getLineBottom(last) - top
                        line = last + 1
                        if (line < layout.lineCount) newPage(Anchor(chapter.index, index, layout.getLineStart(line)))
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
