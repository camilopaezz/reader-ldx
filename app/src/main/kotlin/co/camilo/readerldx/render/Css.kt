package co.camilo.readerldx.render

import java.util.IdentityHashMap
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * The publisher-CSS subset the renderer honours. Rules are matched with Jsoup's selector engine and
 * applied in specificity order, then the element's inline style. Unsupported selectors are skipped.
 */
object Css {
    data class Rule(val selector: String, val declarations: Map<String, String>, val specificity: Int, val order: Int)

    fun parse(css: String, startOrder: Int = 0): List<Rule> {
        val text = css.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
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
        for (rule in rules.sortedWith(compareBy(Rule::specificity, Rule::order))) {
            val selector = rule.selector.replace(Regex("::?(before|after|first-letter|first-line|selection)"), "\u0000")
            if ('\u0000' in selector) continue
            val matched = runCatching { doc.select(selector) }.getOrNull() ?: continue
            for (el in matched) result.getOrPut(el) { mutableMapOf() }.putAll(rule.declarations)
        }
        doc.select("[style]").forEach { el -> result.getOrPut(el) { mutableMapOf() }.putAll(declarations(el.attr("style"))) }
        return result
    }

    /** Length in ems relative to the element's font size; px and pt assume a 16 px / 12 pt em. */
    fun lengthEm(value: String?): Float? {
        val v = value?.trim() ?: return null
        if (v == "0" || v == "auto") return if (v == "0") 0f else null
        val m = Regex("^(-?[0-9]*\\.?[0-9]+)(em|rem|%|px|pt|ex)?$").find(v) ?: return null
        val n = m.groupValues[1].toFloatOrNull() ?: return null
        return when (m.groupValues[2]) {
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
        val parts = props[name]?.split(Regex("\\s+")) ?: return null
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
        val classes = Regex("[.:\\[]").findAll(selector).count()
        val tags = selector.split(Regex("[\\s>+~]+")).count { it.isNotEmpty() && it[0].isLetter() }
        return ids * 10000 + classes * 100 + tags
    }
}
