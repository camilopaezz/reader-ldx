package co.camilo.readerldx.render

import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.min

/** What the reader chose in the Aa panel; any change here re-paginates. */
data class ReaderStyle(
    val fontSize: TextUnit = 19.sp,
    val lineHeight: Float = 1.5f,
    val justify: Boolean = true,
    val hyphenate: Boolean = true,
)

/** Page area in pixels after margins, plus the density to convert ems and sps. */
data class PageGeometry(val size: IntSize, val density: Density)

sealed interface PageItem { val y: Float }

/** Lines [firstLine, lastLine] of a measured paragraph, drawn at [y] with the paragraph's own layout. */
class TextSlice(val layout: TextLayoutResult, val firstLine: Int, val lastLine: Int, val x: Float, override val y: Float) : PageItem {
    val top get() = layout.getLineTop(firstLine)
    val height get() = layout.getLineBottom(lastLine) - top
}

class ImageSlice(val src: String, val x: Float, override val y: Float, val width: Float, val height: Float) : PageItem

class RuleSlice(override val y: Float) : PageItem

/** One screen of a chapter. [anchor] is the first block and character it shows, used to restore positions. */
class Page(val chapter: Int, val items: List<PageItem>, val anchor: Anchor)

data class Anchor(val chapter: Int, val block: Int, val char: Int) : Comparable<Anchor> {
    override fun compareTo(other: Anchor) = compareValuesBy(this, other, Anchor::chapter, Anchor::block, Anchor::char)
}

/**
 * Lays a chapter's blocks out page by page. Each paragraph is measured once at the page width and a page
 * shows a window of its lines, so justification, indents and hyphenation stay exactly as measured.
 */
class Paginator(
    private val measurer: TextMeasurer,
    private val geometry: PageGeometry,
    private val style: ReaderStyle,
    private val locale: LocaleList?,
    /** Intrinsic pixel size of an image, or null when it cannot be decoded. */
    private val imageSize: (src: String) -> IntSize?,
) {
    private val width = geometry.size.width.toFloat()
    private val height = geometry.size.height.toFloat()
    private val em = with(geometry.density) { style.fontSize.toPx() }

    fun paginate(chapter: Chapter): List<Page> {
        val pages = mutableListOf<Page>()
        var items = mutableListOf<PageItem>()
        var anchor = Anchor(chapter.index, 0, 0)
        var y = 0f

        fun newPage(next: Anchor) {
            if (items.isNotEmpty()) pages += Page(chapter.index, items, anchor)
            items = mutableListOf()
            anchor = next
            y = 0f
        }

        chapter.blocks.forEachIndexed { index, block ->
            when (block) {
                is TextBlock -> {
                    val (before, after) = spacing(block.kind)
                    if (y > 0f) y += before
                    val indent = block.startIndentEm * em
                    val layout = measure(block, (width - indent).toInt().coerceAtLeast(1))
                    // Keep headings with what follows: start a new page if fewer than three body lines would fit after it.
                    if (block.kind.isHeading() && y > 0f && y + layout.size.height + 3 * em * style.lineHeight > height) newPage(Anchor(chapter.index, index, 0))
                    if (y == 0f && anchor.block != index) anchor = Anchor(chapter.index, index, 0)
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
                        items += TextSlice(layout, line, last, indent, y)
                        y += layout.getLineBottom(last) - top
                        line = last + 1
                        if (line < layout.lineCount) newPage(Anchor(chapter.index, index, layout.getLineStart(line)))
                    }
                    y += after
                }
                is ImageBlock -> {
                    val intrinsic = imageSize(block.src) ?: return@forEachIndexed
                    // One image pixel is one CSS px (dp), so ornaments stay small; large images shrink to fit the page.
                    val s = min(geometry.density.density, min(width / intrinsic.width, height / intrinsic.height))
                    val w = intrinsic.width * s
                    val h = intrinsic.height * s
                    if (y > 0f) y += em * .5f
                    if (y + h > height && y > 0f) newPage(Anchor(chapter.index, index, 0))
                    if (y == 0f && anchor.block != index) anchor = Anchor(chapter.index, index, 0)
                    items += ImageSlice(block.src, (width - w) / 2f, y, w, h)
                    y += h + em * .5f
                }
                RuleBlock -> {
                    if (y + em * 2 > height) newPage(Anchor(chapter.index, index, 0))
                    items += RuleSlice(y + em)
                    y += em * 2
                }
            }
        }
        newPage(anchor)
        if (pages.isEmpty()) pages += Page(chapter.index, emptyList(), Anchor(chapter.index, 0, 0))
        return pages
    }

    private fun measure(block: TextBlock, maxWidth: Int): TextLayoutResult =
        measurer.measure(
            text = block.text,
            style = textStyle(block),
            constraints = Constraints(maxWidth = maxWidth),
            density = geometry.density,
            skipCache = true,
        )

    private fun textStyle(block: TextBlock): TextStyle {
        val scale = when (block.kind) {
            BlockKind.Heading1 -> 1.6f
            BlockKind.Heading2 -> 1.35f
            BlockKind.Heading3 -> 1.15f
            BlockKind.Heading4 -> 1.05f
            BlockKind.Caption -> .85f
            BlockKind.Preformatted -> .85f
            else -> 1f
        }
        val heading = block.kind.isHeading()
        val align = when (block.align) {
            BlockAlign.Center -> TextAlign.Center
            BlockAlign.End -> TextAlign.End
            BlockAlign.Justify -> TextAlign.Justify
            BlockAlign.Start -> TextAlign.Start
            null -> if (style.justify && !heading) TextAlign.Justify else TextAlign.Start
        }
        return TextStyle(
            fontFamily = ReaderFonts.Body,
            fontSize = style.fontSize * scale,
            fontWeight = if (heading) FontWeight.Medium else FontWeight.Normal,
            lineHeight = (if (heading) 1.25f else style.lineHeight).em,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
            textAlign = align,
            textIndent = if (block.indentFirstLine) TextIndent(firstLine = 1.5.em) else TextIndent.None,
            hyphens = if (style.hyphenate && !heading) Hyphens.Auto else Hyphens.None,
            lineBreak = if (heading) LineBreak.Heading else LineBreak.Paragraph,
            localeList = locale,
            letterSpacing = 0.sp,
        )
    }

    private fun spacing(kind: BlockKind): Pair<Float, Float> = when (kind) {
        BlockKind.Heading1 -> em * 2f to em * 1.2f
        BlockKind.Heading2 -> em * 1.6f to em
        BlockKind.Heading3, BlockKind.Heading4 -> em * 1.2f to em * .6f
        BlockKind.Quote, BlockKind.Preformatted, BlockKind.Caption -> em * .6f to em * .6f
        BlockKind.ListItem -> em * .25f to em * .25f
        BlockKind.Body -> 0f to 0f
    }

    private fun BlockKind.isHeading() = this == BlockKind.Heading1 || this == BlockKind.Heading2 || this == BlockKind.Heading3 || this == BlockKind.Heading4
}
