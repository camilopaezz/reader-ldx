package co.camilo.readerldx.render

import org.jsoup.select.QueryParser
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.em
import java.util.IdentityHashMap
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * A chapter reduced to the blocks the native renderer understands. Structure comes from tags;
 * presentation from the publisher-CSS subset in [Css] (see docs/mvp.md → Native renderer).
 */
class Chapter(
    val index: Int,
    val href: String,
    val blocks: List<Block>,
    /** Element id → first block it produced (or the block it sits in, for an inline element). */
    val ids: Map<String, Int> = emptyMap(),
    /** Element id → block after the last one a block-level element produced. */
    val idEnds: Map<String, Int> = emptyMap(),
    /** Ids of elements marked as notes (epub:type footnote, endnote, rearnote; role doc-footnote, doc-endnote). */
    val noteIds: Set<String> = emptySet(),
) {
    /** Blocks produced by the element with [id]; an inline target covers the block it sits in. */
    fun blocksOf(id: String): IntRange? {
        val start = ids[id] ?: return null
        val end = idEnds[id]?.takeIf { it > start } ?: (start + 1)
        return start until end.coerceAtMost(blocks.size)
    }
}

/** String annotation tags on [TextBlock.text]: the raw `href` of an `<a>`, as written in the chapter. */
object LinkTags {
    const val Link = "href"
    /** A link that calls a note: marked as a noteref, or a short marker like "12", "[3]" or "*". */
    const val NoteRef = "noteref"
    /** A [NoteRef] that is surely one: marked by the book, or a raised marker. A bare "1984" or "12" may be a year or a page. */
    const val NoteCall = "notecall"
}

sealed interface Block

enum class BlockKind { Body, Heading1, Heading2, Heading3, Heading4, Quote, ListItem, Preformatted, Caption;
    val isHeading get() = this == Heading1 || this == Heading2 || this == Heading3 || this == Heading4
}

enum class BlockAlign { Start, Center, End, Justify }

data class TextBlock(
    val text: AnnotatedString,
    val kind: BlockKind,
    val align: BlockAlign? = null,
    /** From publisher CSS; null falls back to the convention (indent a body paragraph that follows another). */
    val textIndentEm: Float? = null,
    val conventionalIndent: Boolean = false,
    val startIndentEm: Float = 0f,
    val marginTopEm: Float? = null,
    val marginBottomEm: Float? = null,
    val fontScale: Float? = null,
    val pageBreakBefore: Boolean = false,
    /**
     * The list marker ("• ", "3. ") of an item whose text is in a paragraph of its own, drawn at the head of its
     * first line. It is not part of [text], so positions in the paragraph are the same with or without it.
     */
    val marker: String? = null,
) : Block

/**
 * Stands before a [TextBlock] that carries a [TextBlock.marker] and takes no space. The marker used to be a block
 * here; keeping its place keeps saved positions, highlights and bookmarks on the text they were made on.
 */
data object MarkerBlock : Block

/** [src] is publication-absolute after [BookContent] resolves it. */
data class ImageBlock(val src: String, val alt: String?, val pageBreakBefore: Boolean = false) : Block

data object RuleBlock : Block

object ChapterParser {
    private val headings = mapOf("h1" to BlockKind.Heading1, "h2" to BlockKind.Heading2, "h3" to BlockKind.Heading3, "h4" to BlockKind.Heading4, "h5" to BlockKind.Heading4, "h6" to BlockKind.Heading4)
    private val blockTags = setOf(
        "p", "div", "section", "article", "header", "footer", "aside", "main", "nav", "body",
        "blockquote", "ul", "ol", "li", "dl", "dt", "dd", "pre", "figure", "figcaption", "table", "tr", "td", "th",
        "thead", "tbody", "tfoot", "caption", "center", "address", "hgroup",
    ) + headings.keys
    private val stylesheetLinks = QueryParser.parse("link[rel~=(?i)stylesheet][href]")
    private val styleElements = QueryParser.parse("style")
    private val noteTypes = setOf("footnote", "endnote", "rearnote", "note")
    /** "12", "[3]", "(iv)", "*", "†", "a": what a note call looks like. */
    private val noteMarker = Regex("""^[\[(]?\s*(\d{1,4}|[ivxlcdm]{1,6}|[a-z]|[*†‡§¶#]{1,3})\s*[\])]?$""", RegexOption.IGNORE_CASE)
    private val skipTags = setOf("head", "script", "style", "noscript", "title", "math", "rt", "rp")

    /** A start tag closed with "/>", its attributes quoted or not; group 1 is the name, 2 the attributes. */
    private val selfClosedTag = Regex("""<([A-Za-z][\w:.-]*)((?:\s+[^\s/>"'=]+(?:\s*=\s*(?:"[^"]*"|'[^']*'|[^\s"'>]+))?)*)\s*/>""")
    /** HTML's void elements: the only ones that end where they start when the chapter is read as HTML. */
    private val voidTags = setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr")

    /**
     * Chapters are XHTML, where `<span/>` or `<a id="x"/>` is complete, but they're read with the HTML parser,
     * which ignores "/>" on anything but a void element and leaves it open around the rest of the chapter. A
     * self-closed page-break span then took the whole chapter with it (page breaks are skipped). So write out
     * the end tag first.
     */
    internal fun closeSelfClosed(xhtml: String): String {
        val out = StringBuilder(xhtml.length + 256)
        var from = 0
        // Few tags close themselves, so look for "/>" and check the tag before it rather than match at every tag.
        var close = xhtml.indexOf("/>")
        while (close >= 0) {
            val open = xhtml.lastIndexOf('<', close)
            val m = if (open >= from) selfClosedTag.matchEntire(xhtml.substring(open, close + 2)) else null
            if (m != null && m.groupValues[1].lowercase() !in voidTags) {
                out.append(xhtml, from, open).append('<').append(m.groupValues[1]).append(m.groupValues[2]).append("></").append(m.groupValues[1]).append('>')
                from = close + 2
            }
            close = xhtml.indexOf("/>", close + 2)
        }
        return if (from == 0) xhtml else out.append(xhtml, from, xhtml.length).toString()
    }

    /** [stylesheet] loads a linked stylesheet by its href attribute (relative to the chapter). */
    fun parse(index: Int, href: String, xhtml: String, stylesheet: (String) -> String? = { null }): Chapter {
        val doc = Jsoup.parse(closeSelfClosed(xhtml))
        val rules = mutableListOf<Css.Rule>()
        doc.select(stylesheetLinks).forEach { link -> stylesheet(link.attr("href"))?.let { rules += Css.sheet(it, rules.size) } }
        doc.select(styleElements).forEach { rules += Css.sheet(it.data(), rules.size) }
        val walker = Walker(Css.compute(doc, rules))
        walker.walk(doc.body(), Context())
        walker.flush()
        return Chapter(index, href, walker.blocks, walker.ids, walker.idEnds, walker.noteIds)
    }

    private data class Context(
        val kind: BlockKind = BlockKind.Body,
        val align: BlockAlign? = null,
        val indentEm: Float = 0f,
        val listOrdered: Boolean = false,
        val textIndentEm: Float? = null,
        val fontScale: Float? = null,
        val marginTopEm: Float? = null,
        val marginBottomEm: Float? = null,
        val pageBreakBefore: Boolean = false,
    )

    private class Walker(private val css: IdentityHashMap<Element, MutableMap<String, String>>) {
        val blocks = mutableListOf<Block>()
        val ids = mutableMapOf<String, Int>()
        val idEnds = mutableMapOf<String, Int>()
        val noteIds = mutableSetOf<String>()
        private var builder = AnnotatedString.Builder()
        private var context = Context()
        private var pendingSpace = false
        private var lastChar: Char? = null
        private var pendingBreak = false
        /** Inline styles still open; a block or image inside them splits the run and the next one reopens them. */
        private val openStyles = ArrayList<SpanStyle>()

        /** Length of the list marker the current run opens with. */
        private var markerLength = 0
        /** The marker of the item being read, as a block of its own, until the item's first text takes it. */
        private var heldMarker: TextBlock? = null

        /** Nothing came to share the held marker's line (an image did, or the item ended): it stands alone. */
        private fun releaseMarker() {
            val held = heldMarker ?: return
            heldMarker = null
            blocks[blocks.lastIndex] = held
            if (held.pageBreakBefore) pendingBreak = false
        }

        fun flush() {
            val text = builder.toAnnotatedString()
            if (markerLength > 0 && text.text.substring(markerLength).isBlank()) {
                val held = text.subSequence(0, text.text.trimEnd().length)
                heldMarker = TextBlock(
                    held, context.kind, context.align, context.textIndentEm, false, context.indentEm,
                    context.marginTopEm, context.marginBottomEm, context.fontScale, pendingBreak,
                )
                blocks += MarkerBlock
            } else if (text.text.isNotBlank()) {
                val marker = heldMarker
                heldMarker = null
                val final = text.subSequence(0, text.text.trimEnd().length)
                val previous = blocks.lastOrNull()
                val conventional = context.kind == BlockKind.Body && context.align == null &&
                    previous is TextBlock && previous.kind == BlockKind.Body && previous.align == null
                blocks += TextBlock(
                    final, context.kind, context.align, context.textIndentEm, conventional, context.indentEm,
                    listOfNotNull(context.marginTopEm, marker?.marginTopEm).maxOrNull(), context.marginBottomEm, context.fontScale,
                    context.pageBreakBefore || pendingBreak, marker?.let { "${it.text.text} " },
                )
                pendingBreak = false
                // Margins and breaks belong to the first block an element produces.
                context = context.copy(marginTopEm = null, pageBreakBefore = false)
            }
            builder = AnnotatedString.Builder()
            openStyles.forEach { builder.pushStyle(it) }
            markerLength = 0
            pendingSpace = false
            lastChar = null
        }

        fun walk(node: Node, ctx: Context) {
            when (node) {
                is TextNode -> appendText(node.wholeText, ctx.kind == BlockKind.Preformatted)
                is Element -> element(node, ctx)
            }
        }

        private fun element(el: Element, ctx: Context) {
            val tag = el.normalName()
            if (tag in skipTags) return
            val props = css[el].orEmpty()
            if (props["display"] == "none" || el.hasAttr("hidden")) return
            if (el.attr("epub:type").contains("pagebreak") || el.attr("role") == "doc-pagebreak") return
            val id = el.id().takeIf { it.isNotEmpty() && it !in ids }
            id?.let { ids[it] = blocks.size }
            if (id != null && isNote(el)) noteIds += id
            when (tag) {
                "br" -> { builder.append('\n'); lastChar = '\n'; pendingSpace = false; return }
                "hr" -> { flush(); releaseMarker(); blocks += RuleBlock; return }
                "svg" -> {
                    // Covers are often an SVG wrapper around one <image>; other SVG drawings are not supported yet.
                    el.getElementsByTag("image").forEach { element(it, ctx) }
                    return
                }
                "img", "image" -> {
                    val src = el.attr("src").ifEmpty { el.attr("xlink:href").ifEmpty { el.attr("href") } }
                    if (src.isNotEmpty()) {
                        flush()
                        releaseMarker()
                        blocks += ImageBlock(src, el.attr("alt").ifBlank { null }, pendingBreak || breakBefore(props))
                        pendingBreak = false
                    }
                    return
                }
            }
            if (tag in blockTags || props["display"] == "block") {
                block(el, tag, props, ctx)
                id?.let { idEnds[it] = blocks.size }
            } else inline(el, tag, props, ctx)
        }

        private fun isNote(el: Element): Boolean {
            val types = el.attr("epub:type").split(' ')
            return types.any { it in noteTypes } || el.attr("role") in setOf("doc-footnote", "doc-endnote")
        }

        private fun isMarkedNoteRef(el: Element) = "noteref" in el.attr("epub:type").split(' ') || el.attr("role") == "doc-noteref"

        private fun isRaised(el: Element) = el.selectFirst("sup") != null || el.parents().any { it.normalName() == "sup" }

        /** "[<sup>1</sup>]" is; "10<sup>2</sup>" is not. */
        private fun isAllRaised(el: Element) = isRaised(el) && (el.parents().any { it.normalName() == "sup" } ||
            el.select("sup").text().filter(Char::isLetterOrDigit) == el.text().filter(Char::isLetterOrDigit))

        private fun isNoteRef(el: Element): Boolean {
            if (isMarkedNoteRef(el)) return true
            val text = el.text().trim()
            if (!noteMarker.matches(text)) return false
            // Letters alone ("a", "iv") only count as a call when raised or bracketed; "mix" or "civil" is a word.
            return text.first().isDigit() || !text.first().isLetter() || isRaised(el)
        }

        private fun breakBefore(props: Map<String, String>) =
            props["page-break-before"] in setOf("always", "page", "left", "right") || props["break-before"] in setOf("always", "page", "left", "right")

        private fun block(el: Element, tag: String, props: Map<String, String>, parent: Context) {
            flush()
            if (breakBefore(props)) pendingBreak = true
            val align = when (props["text-align"]) {
                "center" -> BlockAlign.Center
                "right", "end" -> BlockAlign.End
                "left", "start" -> BlockAlign.Start
                "justify" -> BlockAlign.Justify
                else -> if (tag == "center") BlockAlign.Center else parent.align
            }
            val inherited = parent.copy(
                align = align,
                textIndentEm = Css.lengthEm(props["text-indent"]) ?: parent.textIndentEm,
                fontScale = Css.fontScale(props["font-size"])?.let { (parent.fontScale ?: 1f) * it } ?: parent.fontScale,
                marginTopEm = Css.marginSide(props, 0)?.coerceIn(0f, 4f),
                marginBottomEm = Css.marginSide(props, 2)?.coerceIn(0f, 4f),
                pageBreakBefore = false,
            )
            val ctx = when (tag) {
                in headings.keys -> inherited.copy(kind = headings.getValue(tag), align = align ?: BlockAlign.Center)
                "blockquote", "dd" -> inherited.copy(kind = BlockKind.Quote, indentEm = parent.indentEm + 1.5f)
                "ul", "ol" -> inherited.copy(listOrdered = tag == "ol", indentEm = parent.indentEm + 1.5f)
                "li" -> inherited.copy(kind = BlockKind.ListItem)
                "pre" -> inherited.copy(kind = BlockKind.Preformatted, align = BlockAlign.Start)
                "figcaption", "caption" -> inherited.copy(kind = BlockKind.Caption, align = align ?: BlockAlign.Center)
                else -> {
                    val extra = Css.marginSide(props, 3)?.coerceIn(0f, 6f) ?: 0f
                    inherited.copy(indentEm = parent.indentEm + extra)
                }
            }
            context = ctx
            if (tag == "li") {
                releaseMarker()
                val first = el.parent()?.attr("start")?.trim()?.toIntOrNull() ?: 1
                val marker = if (parent.listOrdered) "${first + el.elementSiblingIndex()}. " else "• "
                builder.append(marker)
                markerLength = builder.length
                lastChar = ' '
            }
            el.childNodes().forEach { walk(it, ctx) }
            flush()
            if (tag == "li") releaseMarker()
            // A bottom margin belongs to the last block an element produced.
            if (ctx.marginBottomEm != null) (blocks.lastOrNull() as? TextBlock)?.let { blocks[blocks.lastIndex] = it.copy(marginBottomEm = ctx.marginBottomEm) }
            context = parent.copy(marginTopEm = null, marginBottomEm = parent.marginBottomEm, pageBreakBefore = false)
        }

        private fun inline(el: Element, tag: String, props: Map<String, String>, ctx: Context) {
            val spans = buildList {
                val italic = tag in setOf("em", "i", "cite", "dfn", "var") || props["font-style"] == "italic" || props["font-style"] == "oblique"
                val bold = tag in setOf("strong", "b") || props["font-weight"].let { it == "bold" || it == "bolder" || (it?.toIntOrNull() ?: 0) >= 600 }
                if (props["font-style"] == "normal" && tag in setOf("em", "i")) add(SpanStyle(fontStyle = FontStyle.Normal))
                else if (italic) add(SpanStyle(fontStyle = FontStyle.Italic))
                if (bold) add(SpanStyle(fontWeight = FontWeight.SemiBold))
                if (props["font-weight"] == "normal" && tag in setOf("b", "strong")) add(SpanStyle(fontWeight = FontWeight.Normal))
                when (tag) {
                    "u", "ins" -> add(SpanStyle(textDecoration = TextDecoration.Underline))
                    "s", "del", "strike" -> add(SpanStyle(textDecoration = TextDecoration.LineThrough))
                    "sup" -> add(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 0.7.em))
                    "sub" -> add(SpanStyle(baselineShift = BaselineShift.Subscript, fontSize = 0.7.em))
                    "small" -> add(SpanStyle(fontSize = 0.85.em))
                    "code", "kbd", "samp", "tt" -> add(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 0.9.em))
                }
                if (props["font-variant"]?.contains("small-caps") == true || props["font-variant-caps"] == "small-caps") add(SpanStyle(fontFeatureSettings = "smcp, c2sc".takeIf { props["text-transform"] == "uppercase" } ?: "smcp"))
                Css.fontScale(props["font-size"])?.takeIf { it != 1f && tag !in setOf("sup", "sub", "small") }?.let { add(SpanStyle(fontSize = it.em)) }
            }
            spans.forEach { builder.pushStyle(it); openStyles += it }
            // A link is annotated once its text is in; one that a block or image split keeps only its last run.
            val target = el.attr("href").takeIf { tag == "a" && it.isNotBlank() }
            // The space before a link belongs outside it, or its underline would start one space early.
            if (target != null && pendingSpace && lastChar != null && lastChar != '\n' && lastChar != ' ') {
                builder.append(' '); lastChar = ' '; pendingSpace = false
            }
            val start = builder.length
            val runBuilder = builder
            el.childNodes().forEach { walk(it, ctx) }
            if (target != null && builder === runBuilder && builder.length > start) {
                builder.addStringAnnotation(LinkTags.Link, target.trim(), start, builder.length)
                if (isNoteRef(el)) {
                    builder.addStringAnnotation(LinkTags.NoteRef, target.trim(), start, builder.length)
                    if (isMarkedNoteRef(el) || isAllRaised(el)) builder.addStringAnnotation(LinkTags.NoteCall, target.trim(), start, builder.length)
                }
            }
            repeat(spans.size) { builder.pop(); openStyles.removeAt(openStyles.lastIndex) }
        }

        private fun appendText(raw: String, preformatted: Boolean) {
            if (preformatted) { builder.append(raw); lastChar = raw.lastOrNull() ?: lastChar; return }
            // Appended in runs, not characters: single spaces between words go in with them.
            fun collapses(ch: Char) = ch.isWhitespace() && ch != '\u00A0'
            var i = 0
            while (i < raw.length) {
                if (collapses(raw[i])) { pendingSpace = true; i++; continue }
                var end = i + 1
                while (end < raw.length && (!collapses(raw[end]) || raw[end] == ' ' && end + 1 < raw.length && !collapses(raw[end + 1]))) end++
                if (pendingSpace && lastChar != null && lastChar != '\n' && lastChar != ' ') builder.append(' ')
                pendingSpace = false
                builder.append(raw, i, end)
                lastChar = raw[end - 1]
                i = end
            }
        }
    }
}
