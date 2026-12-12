package co.camilo.readerldx.dictionary

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeVisitor

internal enum class LineKind { Pronunciation, Heading, Meaning, Detail, Paragraph }

internal data class DefinitionLine(
    val text: AnnotatedString,
    val kind: LineKind,
    val marker: String? = null,
)

/** Keep the first meaning with its pronunciation and grammar label in the first matching dictionary. */
internal fun List<DefinitionLine>.previewSize(): Int {
    val first = indexOfFirst { it.kind == LineKind.Meaning || it.kind == LineKind.Paragraph }
    return if (first < 0) 1 else (first + 1).coerceAtMost(4)
}

internal fun definitionLines(raw: String, type: Char): List<DefinitionLine> {
    if (type !in "hgxk") {
        val kind = if (type == 't') LineKind.Pronunciation else LineKind.Paragraph
        return if (raw.isBlank()) emptyList() else listOf(DefinitionLine(AnnotatedString(raw.trim()), kind))
    }
    // Read structure only. Dictionary CSS, scripts and linked resources never reach the UI.
    val body = Jsoup.parseBodyFragment(raw).body()
    body.select("script, style, template").remove()
    val lines = mutableListOf<DefinitionLine>()
    val lists = mutableListOf<Int>()
    val blocks = setOf("p", "div", "li", "ol", "ul", "def", "tr", "dt", "dd", "br", "h1", "h2", "h3", "h4", "blockquote")
    var text = AnnotatedString.Builder()
    var marker: String? = null
    var bold = 0
    var italic = 0
    var heading = false

    fun flush() {
        if (text.length == 0) return
        val full = text.toAnnotatedString()
        val start = full.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        val content = full.subSequence(start, full.indexOfLast { !it.isWhitespace() } + 1)
        text = AnnotatedString.Builder()
        if (content.isEmpty()) return
        val kind = when {
            lists.size > 1 -> LineKind.Detail
            marker != null -> LineKind.Meaning
            lines.isEmpty() && content.startsWith("[") && content.endsWith("]") -> LineKind.Pronunciation
            heading -> LineKind.Heading
            else -> LineKind.Paragraph
        }
        lines += DefinitionLine(content, kind, marker)
        marker = null
        heading = false
    }

    body.traverse(object : NodeVisitor {
        override fun head(node: Node, depth: Int) {
            if (node is TextNode) {
                val value = node.text()
                if (text.length == 0 && value.isBlank()) return
                if (text.length == 0 && bold > 0) heading = true
                val start = text.length
                text.append(value)
                if (bold > 0 || italic > 0) text.addStyle(SpanStyle(
                    fontWeight = if (bold > 0) FontWeight.Bold else null,
                    fontStyle = if (italic > 0) FontStyle.Italic else null,
                ), start, text.length)
                return
            }
            if (node !is Element) return
            val tag = node.normalName()
            if (tag in blocks) flush()
            when (tag) {
                "ol", "ul" -> lists.add(node.attr("start").toIntOrNull() ?: 1)
                "li" -> {
                    marker = if (node.parent()?.normalName() == "ol" && lists.size == 1) {
                        val number = node.attr("value").toIntOrNull() ?: lists[0]
                        lists[0] = number + 1
                        "$number."
                    } else "•"
                }
                "b", "strong", "h1", "h2", "h3", "h4" -> bold++
                "i", "em" -> italic++
                "td", "th" -> if (text.length > 0) text.append(" ")
            }
        }

        override fun tail(node: Node, depth: Int) {
            if (node !is Element) return
            val tag = node.normalName()
            if (tag in blocks) flush()
            when (tag) {
                "ol", "ul" -> lists.removeAt(lists.lastIndex)
                "li" -> marker = null
                "b", "strong", "h1", "h2", "h3", "h4" -> bold--
                "i", "em" -> italic--
            }
        }
    })
    flush()
    return lines
}
