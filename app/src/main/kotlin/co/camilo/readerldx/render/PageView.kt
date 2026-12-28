package co.camilo.readerldx.render

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import co.camilo.readerldx.R
import co.camilo.readerldx.ui.common.AfterDelay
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
fun PageView(
    page: Page,
    layout: BookLayout,
    textColor: Color,
    ruleColor: Color,
    linkColor: Color,
    marks: List<Mark>,
    modifier: Modifier = Modifier,
    onLink: (PageText.PageLink) -> Unit = {},
    /** Set while the book is opening, on the page it opens at: called once that page shows. The app says it is waiting meanwhile. */
    onFirstShown: (() -> Unit)? = null,
    opening: Boolean = false,
) {
    // A page already measured draws in its first frame; nothing blinks when the pager is rebuilt around it.
    val measured by produceState(remember(page, layout) { layout.peek(page) }, page, layout) { value = layout.measure(page) }
    // A page without words is blank until its pictures are in, or turn out not to come.
    var visible by remember(page) { mutableStateOf(page.items.any { it is TextItem }) }
    val bitmaps by produceState(remember(page) { page.items.filterIsInstance<ImageItem>().mapNotNull { item -> layout.content.peekImage(item.src)?.let { item.src to it } }.toMap() }, page) {
        value = page.items.filterIsInstance<ImageItem>().mapNotNull { item -> layout.content.image(item.src, item.width.roundToInt())?.let { item.src to it } }.toMap()
        visible = true
    }
    val spoken = remember(page, measured) { measured?.let { PageText.of(page, it) }.orEmpty() }
    val links = remember(page, measured) { measured?.let { PageText.links(page, it) }.orEmpty() }
    // TalkBack reads the page as one text; its links are actions on it ("Footnote [12]").
    val resources = LocalContext.current.resources
    val currentOnLink by rememberUpdatedState(onLink)
    val linkActions = remember(links, resources) {
        links.map { link ->
            val label = resources.getString(if (link.noteRef) R.string.footnote_action else R.string.link_action, link.text)
            CustomAccessibilityAction(label) { currentOnLink(link); true }
        }
    }
    val shown = measured != null && visible
    LaunchedEffect(shown, onFirstShown != null) { if (shown) onFirstShown?.invoke() }
    // A far jump can land on a chapter that is still being measured; say so instead of a blank page.
    if (measured == null) {
        Box(modifier, contentAlignment = Alignment.Center) { if (!opening) AfterDelay { CircularProgressIndicator(color = textColor.copy(alpha = .5f)) } }
        return
    }
    Canvas(modifier.semantics { text = AnnotatedString(spoken); if (linkActions.isNotEmpty()) customActions = linkActions }) {
        val m = measured ?: return@Canvas
        for (item in page.items) when (item) {
            is TextItem -> {
                val box = m[item.block] ?: continue
                val top = box.lineTop(item.firstLine)
                translate(item.x, item.y - top) {
                    for (mark in marks) {
                        val (s, e) = PageText.overlap(mark.span, page.chapter, item) ?: continue
                        drawPath(box.path(s, e), mark.color)
                        // A highlight with a note gets a thin rule under it.
                        mark.underline?.let { color ->
                            val stroke = 1.5f * density
                            box.rects(s, e).forEach { r ->
                                drawRect(color, Offset(r.left, r.bottom - stroke), Size(r.width, stroke))
                            }
                        }
                    }
                    box.draw(this, item.firstLine, item.lastLine, textColor)
                    // Links are drawn again in the link color, clipped to their own characters.
                    for (link in links) {
                        val (s, e) = PageText.overlap(link.span, page.chapter, item) ?: continue
                        box.rects(s, e).forEach { r ->
                            clipRect(r.left, r.top, r.right, r.bottom) { box.draw(this, item.firstLine, item.lastLine, linkColor) }
                        }
                    }
                }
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
        val block = m.chapter.blocks.getOrNull(item.block) as? TextBlock
        val text = block?.text?.text.orEmpty()
        block?.marker?.takeIf { item.startChar == 0 }.orEmpty() + text.substring(item.startChar.coerceAtMost(text.length), item.endChar.coerceAtMost(text.length))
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
        val items = page.items.filterIsInstance<TextItem>().filter { m[it.block] != null }
        if (items.isEmpty()) return null
        val item = items.minBy { item ->
            val l = m[item.block]!!
            val bottom = item.y + l.lineBottom(item.lastLine) - l.lineTop(item.firstLine)
            when {
                point.y < item.y -> item.y - point.y
                point.y > bottom -> point.y - bottom
                else -> 0f
            }
        }
        val l = m[item.block]!!
        val top = l.lineTop(item.firstLine)
        val local = Offset(point.x - item.x, (point.y - item.y + top).coerceIn(top, l.lineBottom(item.lastLine) - 1f))
        val offset = l.offsetAt(local).coerceIn(item.startChar, item.endChar)
        return Anchor(page.chapter, item.block, offset)
    }

    fun wordAt(m: MeasuredChapter, anchor: Anchor): TextSpan = wordAt(m.chapter, anchor)

    private fun textOf(chapter: Chapter, block: Int) = (chapter.blocks.getOrNull(block) as? TextBlock)?.text?.text.orEmpty()

    private fun isWordChar(text: String, i: Int) =
        i in text.indices && (text[i].isLetterOrDigit() || text[i] in "'’-" && i > 0 && i + 1 < text.length && text[i - 1].isLetterOrDigit() && text[i + 1].isLetterOrDigit())

    fun wordAt(chapter: Chapter, anchor: Anchor): TextSpan {
        val text = textOf(chapter, anchor.block)
        fun wordChar(i: Int) = isWordChar(text, i)
        var s = anchor.char.coerceIn(0, text.length)
        if (!wordChar(s) && wordChar(s - 1)) s--
        var e = s
        while (wordChar(s - 1)) s--
        while (wordChar(e)) e++
        // Between words, the character there; past the last one, that one.
        if (s == e) if (e < text.length) e++ else if (s > 0) s--
        return TextSpan(Anchor(anchor.chapter, anchor.block, s), Anchor(anchor.chapter, anchor.block, e))
    }

    /** The first word at or after [from] in its chapter; the whole word when [from] is inside one. */
    fun nextWord(chapter: Chapter, from: Anchor): TextSpan? {
        for (b in from.block until chapter.blocks.size) {
            val text = textOf(chapter, b)
            val i = ((if (b == from.block) from.char else 0) until text.length).firstOrNull { isWordChar(text, it) } ?: continue
            return wordAt(chapter, Anchor(chapter.index, b, i))
        }
        return null
    }

    /** The last word that starts before [to] in its chapter. */
    fun previousWord(chapter: Chapter, to: Anchor): TextSpan? {
        for (b in to.block downTo 0) {
            val text = textOf(chapter, b)
            val i = ((if (b == to.block) to.char.coerceAtMost(text.length) else text.length) - 1 downTo 0).firstOrNull { isWordChar(text, it) } ?: continue
            return wordAt(chapter, Anchor(chapter.index, b, i))
        }
        return null
    }

    /**
     * What a passage takes from one text block; [text] includes the block's list marker, except on the passage's first
     * block. [start] is where [text] begins in the block, below 0 by the length of the marker.
     */
    class Part(val chapter: Chapter, val index: Int, val text: String, val start: Int) {
        val block get() = chapter.blocks[index] as TextBlock
        fun withText(text: String) = Part(chapter, index, text, start)
    }

    /** The text blocks [span] covers, in order. [chapters] are the ones it reaches into. */
    fun parts(chapters: List<Chapter>, span: TextSpan): List<Part> = buildList {
        for (chapter in chapters) chapter.blocks.forEachIndexed { b, block ->
            if (block !is TextBlock) return@forEachIndexed
            val text = block.text.text
            val whole = TextSpan(Anchor(chapter.index, b, 0), Anchor(chapter.index, b, text.length))
            if (whole.start >= span.end || whole.end <= span.start) return@forEachIndexed
            val s = if (span.start > whole.start) span.start.char else 0
            val e = if (span.end < whole.end) span.end.char else text.length
            val marker = if (isEmpty()) "" else block.marker.orEmpty()
            add(Part(chapter, b, marker + text.substring(s, e), s - marker.length))
        }
    }

    fun text(chapters: List<Chapter>, span: TextSpan): String = parts(chapters, span).joinToString("\n\n") { it.text }

    /** A link on the page: where it sits in the text, its raw href, and whether it calls a note. */
    data class PageLink(val span: TextSpan, val href: String, val noteRef: Boolean, val text: String)

    /** Every link on the page, in reading order. */
    fun links(page: Page, m: MeasuredChapter): List<PageLink> = page.items.filterIsInstance<TextItem>().flatMap { item ->
        val text = (m.chapter.blocks.getOrNull(item.block) as? TextBlock)?.text ?: return@flatMap emptyList()
        val notes = text.getStringAnnotations(LinkTags.NoteRef, item.startChar, item.endChar).map { it.start }.toSet()
        text.getStringAnnotations(LinkTags.Link, item.startChar, item.endChar).map { a ->
            val span = TextSpan(Anchor(page.chapter, item.block, a.start), Anchor(page.chapter, item.block, a.end))
            PageLink(span, a.item, a.start in notes, text.text.substring(a.start, a.end).trim())
        }
    }.distinctBy { it.span }

    /**
     * The link under [point], or within [slop] px of it: note calls are a superscript digit or two, too
     * small to hit exactly. The nearest wins when several are in reach.
     */
    fun linkAt(page: Page, m: MeasuredChapter, point: Offset, slop: Float): PageLink? {
        var best: PageLink? = null
        var bestDistance = Float.MAX_VALUE
        for (link in links(page, m)) for (item in page.items.filterIsInstance<TextItem>()) {
            val (s, e) = overlap(link.span, page.chapter, item) ?: continue
            val l = m[item.block] ?: continue
            val dy = item.y - l.lineTop(item.firstLine)
            for (r in l.rects(s, e)) {
                val rect = r.translate(item.x, dy)
                val dx = maxOf(rect.left - point.x, 0f, point.x - rect.right)
                val dyy = maxOf(rect.top - point.y, 0f, point.y - rect.bottom)
                val d = maxOf(dx, dyy)
                if (d <= slop && d < bestDistance) { best = link; bestDistance = d }
            }
        }
        return best
    }

    /** Whether [span] begins, and whether it ends, on [page] rather than on another one. */
    fun startsOn(page: Page, span: TextSpan) = span.start >= page.anchor && span.start < page.end
    fun endsOn(page: Page, span: TextSpan) = span.end > page.anchor && span.end <= page.end

    /** Bounding boxes (page coordinates) of the span's first and last characters on this page. */
    fun ends(page: Page, m: MeasuredChapter, span: TextSpan): Pair<Rect, Rect>? {
        var first: Rect? = null
        var last: Rect? = null
        for (item in page.items.filterIsInstance<TextItem>()) {
            val (s, e) = overlap(span, page.chapter, item) ?: continue
            val l = m[item.block] ?: continue
            val dy = item.y - l.lineTop(item.firstLine)
            if (first == null) first = l.box(s).translate(item.x, dy)
            last = l.box((e - 1).coerceAtLeast(s)).translate(item.x, dy)
        }
        return if (first != null && last != null) first to last else null
    }
}
