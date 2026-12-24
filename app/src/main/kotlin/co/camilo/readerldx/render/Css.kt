package co.camilo.readerldx.render

import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.select.Evaluator
import org.jsoup.select.QueryParser

/**
 * The publisher-CSS subset the renderer honours. Rules are matched with Jsoup's selector engine and
 * applied in specificity order, then the element's inline style. Unsupported selectors are skipped.
 */
object Css {
    data class Rule(val selector: String, val declarations: Map<String, String>, val specificity: Int, val order: Int)

    private val comment = Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL)
    private val pseudoElement = Regex("::?(before|after|first-letter|first-line|selection)")
    private val whitespace = Regex("\\s+")
    private val classLike = Regex("[.:\\[]")
    /** The last compound of a selector made only of names, classes, ids and combinators: its tag, then the rest. */
    private val plainSubject = Regex("^(?:[\\w\\s.#>+~-]*[\\s>+~])?([\\w-]*)((?:[.#][\\w-]+)*)$")
    private val combinator = Regex("[\\s>+~]+")
    private val inlineStyle = QueryParser.parse("[style]")

    /** Every chapter of a book links the same few stylesheets: each is parsed once. */
    private val sheets = ConcurrentHashMap<String, List<Rule>>()

    /** Compiled selectors (jsoup compiles a query string on every select); [Unsupported] marks ones it rejects. */
    private val selectors = ConcurrentHashMap<String, Any>()
    private object Unsupported
    /** [className] or else [tag] is one an element needs to match; both are null when that can't be told. */
    private class Selector(val evaluator: Evaluator, val className: String?, val tag: String?)

    /** [parse] for a whole stylesheet, cached by its text. */
    fun sheet(css: String, startOrder: Int): List<Rule> {
        val rules = sheets.getOrPut(css) { parse(css) }
        return if (startOrder == 0) rules else rules.map { it.copy(order = it.order + startOrder) }
    }

    fun parse(css: String, startOrder: Int = 0): List<Rule> {
        val text = css.replace(comment, "")
        val rules = mutableListOf<Rule>()
        var i = 0
        var order = startOrder
        while (i < text.length) {
            while (i < text.length && text[i].isWhitespace()) i++
            // Statement at-rules (@charset, @import, @namespace) end at a semicolon and have no block.
            if (text.startsWith("@", i)) {
                val semi = text.indexOf(';', i)
                val brace = text.indexOf('{', i)
                if (semi >= 0 && (brace < 0 || semi < brace)) { i = semi + 1; continue }
            }
            val open = text.indexOf('{', i)
            if (open < 0) break
            val prelude = text.substring(i, open).trim()
            val close = matchingBrace(text, open)
            val body = text.substring(open + 1, close)
            if (prelude.startsWith("@")) {
                // Only @media blocks may hold rules we care about (most target all/screen); @font-face, @page are ignored.
                if (prelude.startsWith("@media") && !prelude.contains("print") && !prelude.contains("amzn")) rules += parse(body, order + 1).also { order += it.size + 1 }
            } else {
                val declarations = declarations(body)
                if (declarations.isNotEmpty()) prelude.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { selector ->
                    rules += Rule(selector, declarations, specificity(selector), order++)
                }
            }
            i = close + 1
        }
        return rules
    }

    fun declarations(body: String): Map<String, String> = body.split(';').mapNotNull { part ->
        val colon = part.indexOf(':')
        if (colon <= 0) return@mapNotNull null
        val name = part.substring(0, colon).trim().lowercase()
        val value = part.substring(colon + 1).replace("!important", "").trim().lowercase()
        if (name.isEmpty() || value.isEmpty()) null else name to value
    }.toMap()

    /** Computed declarations per element (not inherited; the walker carries inheritance). */
    fun compute(doc: Document, rules: List<Rule>): IdentityHashMap<Element, MutableMap<String, String>> {
        val result = IdentityHashMap<Element, MutableMap<String, String>>()
        val elements = doc.allElements
        val byClass = HashMap<String, MutableList<Element>>()
        val byTag = HashMap<String, MutableList<Element>>()
        for (el in elements) {
            byTag.getOrPut(el.normalName()) { ArrayList() }.add(el)
            if (el.hasAttr("class")) el.classNames().forEach { byClass.getOrPut(it.lowercase()) { ArrayList() }.add(el) }
        }
        for (rule in rules.sortedWith(compareBy(Rule::specificity, Rule::order))) {
            val selector = selectors.getOrPut(rule.selector) {
                if (pseudoElement.containsMatchIn(rule.selector)) Unsupported
                else runCatching { compile(rule.selector) }.getOrNull() ?: Unsupported
            } as? Selector ?: continue
            // Only elements with the class or tag the selector ends in can match it.
            val candidates = if (selector.className != null) byClass[selector.className] else if (selector.tag != null) byTag[selector.tag] else elements
            val matched = runCatching { candidates.orEmpty().filter { selector.evaluator.matches(doc, it) } }.getOrNull() ?: continue
            for (el in matched) result.getOrPut(el) { mutableMapOf() }.putAll(rule.declarations)
        }
        doc.select(inlineStyle).forEach { el -> result.getOrPut(el) { mutableMapOf() }.putAll(declarations(el.attr("style"))) }
        return result
    }

    private fun compile(selector: String): Selector {
        val (tag, rest) = plainSubject.find(selector)?.destructured ?: return Selector(QueryParser.parse(selector), null, null)
        val className = rest.substringAfter('.', "").takeWhile { it != '.' && it != '#' }
        return Selector(QueryParser.parse(selector), className.lowercase().ifEmpty { null }, tag.lowercase().ifEmpty { null })
    }

    /** Length in ems relative to the element's font size; px and pt assume a 16 px / 12 pt em. */
    fun lengthEm(value: String?): Float? {
        val v = value?.trim() ?: return null
        if (v == "0" || v == "auto") return if (v == "0") 0f else null
        // Split at the last digit: this runs for every margin and indent of every block.
        val digits = v.indexOfLast { it in '0'..'9' } + 1
        val number = v.substring(0, digits)
        if (number.any { it !in '0'..'9' && it != '.' && it != '-' }) return null
        val n = number.toFloatOrNull() ?: return null
        return when (v.substring(digits)) {
            "em", "rem" -> n
            "ex" -> n / 2
            "%" -> n / 100f
            "px" -> n / 16f
            "pt" -> n / 12f
            "" -> if (n == 0f) 0f else null
            else -> null
        }
    }

    fun fontScale(value: String?): Float? = when (val v = value?.trim()) {
        null -> null
        "xx-small" -> .6f
        "x-small" -> .75f
        "small", "smaller" -> .85f
        "medium" -> 1f
        "large", "larger" -> 1.15f
        "x-large" -> 1.4f
        "xx-large" -> 1.7f
        else -> lengthEm(v)?.takeIf { it > 0f }
    }?.coerceIn(.6f, 2.5f)

    /** First value of a margin shorthand side: top = 0, right = 1, bottom = 2, left = 3. */
    fun marginSide(props: Map<String, String>, side: Int, name: String = "margin"): Float? {
        val sideName = listOf("top", "right", "bottom", "left")[side]
        props["$name-$sideName"]?.let { return lengthEm(it) }
        val shorthand = props[name] ?: return null
        if (shorthand.none { it.isWhitespace() }) return lengthEm(shorthand)
        val parts = shorthand.split(whitespace)
        val index = when (parts.size) {
            1 -> 0
            2 -> side % 2
            3 -> if (side == 3) 1 else side
            else -> side
        }
        return lengthEm(parts.getOrNull(index))
    }

    private fun matchingBrace(text: String, open: Int): Int {
        var depth = 0
        for (j in open until text.length) {
            when (text[j]) {
                '{' -> depth++
                '}' -> if (--depth == 0) return j
            }
        }
        return text.length - 1
    }

    private fun specificity(selector: String): Int {
        val ids = selector.count { it == '#' }
        val classes = classLike.findAll(selector).count()
        val tags = selector.split(combinator).count { it.isNotEmpty() && it[0].isLetter() }
        return ids * 10000 + classes * 100 + tags
    }
}
