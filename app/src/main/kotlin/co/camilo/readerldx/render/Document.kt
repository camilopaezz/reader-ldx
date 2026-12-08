package co.camilo.readerldx.render

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.em
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * A chapter reduced to the blocks the native renderer understands. This is the supported subset:
 * structure comes from tags, presentation from a small set of inline `style` properties. Publisher
 * stylesheets are not applied yet (see docs/mvp.md → Native renderer).
 */
class Chapter(val index: Int, val href: String, val blocks: List<Block>)

sealed interface Block

enum class BlockKind { Body, Heading1, Heading2, Heading3, Heading4, Quote, ListItem, Preformatted, Caption }

enum class BlockAlign { Start, Center, End, Justify }

data class TextBlock(
    val text: AnnotatedString,
    val kind: BlockKind,
    val align: BlockAlign?,
    /** Typographic convention: a body paragraph that follows another body paragraph gets a first-line indent. */
    val indentFirstLine: Boolean,
    val startIndentEm: Float,
) : Block

/** [src] is resolved against the chapter href by the caller. */
data class ImageBlock(val src: String, val alt: String?) : Block

data object RuleBlock : Block

object ChapterParser {
    private val headings = mapOf("h1" to BlockKind.Heading1, "h2" to BlockKind.Heading2, "h3" to BlockKind.Heading3, "h4" to BlockKind.Heading4, "h5" to BlockKind.Heading4, "h6" to BlockKind.Heading4)
    private val blockTags = setOf(
        "p", "div", "section", "article", "header", "footer", "aside", "main", "nav", "body",
        "blockquote", "ul", "ol", "li", "dl", "dt", "dd", "pre", "figure", "figcaption", "table", "tr", "td", "th",
        "thead", "tbody", "tfoot", "caption", "center", "address", "hgroup",
    ) + headings.keys
    private val skipTags = setOf("head", "script", "style", "noscript", "title", "math", "rt", "rp")

    fun parse(index: Int, href: String, xhtml: String): Chapter {
        val doc = Jsoup.parse(xhtml)
        val out = Walker()
        out.walk(doc.body(), Context())
        out.flush()
        return Chapter(index, href, out.blocks)
    }

    private data class Context(
        val kind: BlockKind = BlockKind.Body,
        val align: BlockAlign? = null,
        val indentEm: Float = 0f,
        val listOrdered: Boolean = false,
    )

    private class Walker {
        val blocks = mutableListOf<Block>()
        private var builder = AnnotatedString.Builder()
        private var context = Context()
        private var pendingSpace = false
        private var lastChar: Char? = null

        fun flush() {
            val text = builder.toAnnotatedString()
            val trimmedEnd = text.text.trimEnd().length
            if (text.text.isNotBlank()) {
                val final = text.subSequence(0, trimmedEnd)
                val previous = blocks.lastOrNull()
                val indent = context.kind == BlockKind.Body && context.align == null &&
                    previous is TextBlock && previous.kind == BlockKind.Body && previous.align == null
                blocks += TextBlock(final, context.kind, context.align, indent, context.indentEm)
            }
            builder = AnnotatedString.Builder()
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
            if (el.attr("epub:type").contains("pagebreak") || el.attr("role") == "doc-pagebreak") return
            when (tag) {
                "br" -> { builder.append('\n'); lastChar = '\n'; pendingSpace = false; return }
                "hr" -> { flush(); blocks += RuleBlock; return }
                "svg" -> {
                    // Covers are often an SVG wrapper around one <image>; other SVG drawings are not supported yet.
                    el.getElementsByTag("image").forEach { element(it, ctx) }
                    return
                }
                "img", "image" -> {
                    val src = el.attr("src").ifEmpty { el.attr("xlink:href").ifEmpty { el.attr("href") } }
                    if (src.isNotEmpty()) { flush(); blocks += ImageBlock(src, el.attr("alt").ifBlank { null }) }
                    return
                }
            }
            if (tag in blockTags) block(el, tag, ctx) else inline(el, tag, ctx)
        }

        private fun block(el: Element, tag: String, parent: Context) {
            flush()
            val style = el.attr("style").lowercase()
            val align = when {
                tag == "center" || style.contains("text-align:center") || style.contains("text-align: center") -> BlockAlign.Center
                style.contains("text-align:right") || style.contains("text-align: right") -> BlockAlign.End
                else -> parent.align
            }
            val ctx = when (tag) {
                in headings.keys -> parent.copy(kind = headings.getValue(tag), align = align ?: BlockAlign.Center)
                "blockquote", "dd" -> parent.copy(kind = BlockKind.Quote, align = align, indentEm = parent.indentEm + 1.5f)
                "ul", "ol" -> parent.copy(listOrdered = tag == "ol", align = align, indentEm = parent.indentEm + 1.5f)
                "li" -> parent.copy(kind = BlockKind.ListItem, align = align)
                "pre" -> parent.copy(kind = BlockKind.Preformatted, align = BlockAlign.Start)
                "figcaption", "caption" -> parent.copy(kind = BlockKind.Caption, align = align ?: BlockAlign.Center)
                else -> parent.copy(align = align)
            }
            context = ctx
            if (tag == "li") {
                val number = el.elementSiblingIndex() + 1
                builder.append(if (parent.listOrdered) "$number. " else "• ")
                lastChar = ' '
            }
            el.childNodes().forEach { walk(it, ctx) }
            flush()
            context = parent
        }

        private fun inline(el: Element, tag: String, ctx: Context) {
            val style = el.attr("style").lowercase()
            val span = when {
                tag in setOf("em", "i", "cite", "dfn", "var") || style.contains("font-style:italic") || style.contains("font-style: italic") -> SpanStyle(fontStyle = FontStyle.Italic)
                tag in setOf("strong", "b") || style.contains("font-weight:bold") || style.contains("font-weight: bold") -> SpanStyle(fontWeight = FontWeight.SemiBold)
                tag == "u" || tag == "ins" -> SpanStyle(textDecoration = TextDecoration.Underline)
                tag == "s" || tag == "del" || tag == "strike" -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                tag == "sup" -> SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 0.7.em)
                tag == "sub" -> SpanStyle(baselineShift = BaselineShift.Subscript, fontSize = 0.7.em)
                tag == "small" -> SpanStyle(fontSize = 0.85.em)
                tag == "code" || tag == "kbd" || tag == "samp" || tag == "tt" -> SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 0.9.em)
                style.contains("small-caps") -> SpanStyle(fontFeatureSettings = "smcp")
                else -> null
            }
            if (span != null) builder.pushStyle(span)
            el.childNodes().forEach { walk(it, ctx) }
            if (span != null) builder.pop()
        }

        private fun appendText(raw: String, preformatted: Boolean) {
            if (preformatted) { builder.append(raw); lastChar = raw.lastOrNull() ?: lastChar; return }
            for (ch in raw) {
                if (ch.isWhitespace() && ch != ' ') {
                    pendingSpace = true
                } else {
                    if (pendingSpace && lastChar != null && lastChar != '\n' && lastChar != ' ') builder.append(' ')
                    pendingSpace = false
                    builder.append(ch)
                    lastChar = ch
                }
            }
        }
    }
}
