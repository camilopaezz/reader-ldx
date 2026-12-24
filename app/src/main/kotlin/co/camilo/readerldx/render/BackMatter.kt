package co.camilo.readerldx.render

import org.jsoup.Jsoup
import org.jsoup.parser.Parser

/**
 * Notes, indexes and the like that follow the body text, as the book itself declares them: EPUB 3 landmarks
 * and `epub:type`, EPUB 2 `<guide>`. Nothing is inferred from titles or position.
 */
internal object BackMatter {
    /** A declared place in the book: its href as written, and what it is said to be. */
    data class Reference(val href: String, val types: Set<String>)

    /** A [Reference] found in the book. */
    data class Declared(val start: Anchor, val types: Set<String>)

    /**
     * What is looked up rather than read through (EPUB 3 vocabulary and EPUB 2 guide), plus the colophon, which is
     * about the making of the book. Not "backmatter": books put a conclusion or an afterword under it. Nor
     * "appendix": appendices are often read, and some books file their conclusion there too.
     */
    private val backTypes = setOf("endnotes", "rearnotes", "footnotes", "notes", "index", "bibliography", "glossary", "colophon")
    private val bodyTag = Regex("<body\\b([^>]*)>", RegexOption.IGNORE_CASE)
    private val firstWrapper = Regex("""\s*(?:<!--.*?-->\s*)*<(?:section|div|article|main)\b([^>]*)>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val typeAttribute = Regex("""epub:type\s*=\s*["']([^"']*)["']""")

    private fun types(value: String) = value.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.toSet()

    /** The landmarks of an EPUB 3 navigation document. */
    fun landmarks(nav: String): List<Reference> = Jsoup.parse(nav).getElementsByTag("nav")
        .filter { "landmarks" in types(it.attr("epub:type")) }
        .flatMap { it.select("a[href]") }
        .map { Reference(it.attr("href"), types(it.attr("epub:type"))) }

    /** The guide of an EPUB 2 package document; "other.index" is its spelling for a type outside its own list. */
    fun guide(opf: String): List<Reference> = Jsoup.parse(opf, "", Parser.xmlParser()).getElementsByTag("reference")
        .map { Reference(it.attr("href"), types(it.attr("type")).map { t -> t.removePrefix("other.") }.toSet()) }

    /**
     * What a chapter file says it is, from its opening ([head]): the type on its body, or on the element that wraps
     * it. "backmatter" alone doesn't say what it is, so the wrapper inside may still.
     */
    fun chapterTypes(head: String): Set<String> {
        val body = bodyTag.find(head) ?: return emptySet()
        var tag: MatchResult = body
        while (true) {
            typeAttribute.find(tag.groupValues[1])?.let { types(it.groupValues[1]) - "backmatter" }?.takeIf { it.isNotEmpty() }?.let { return it }
            tag = firstWrapper.matchAt(head, tag.range.last + 1) ?: return emptySet()
        }
    }

    /** The parts of the book that are back matter. Each covers its own file, from where it starts there. */
    fun spans(chapterTypes: List<Set<String>>, declared: List<Declared>): List<TextSpan> {
        val files = chapterTypes.mapIndexed { chapter, types -> Declared(Anchor(chapter, 0, 0), types) }
        return (files + declared).filter { it.types.any(backTypes::contains) }.map { TextSpan(it.start, Anchor(it.start.chapter + 1, 0, 0)) }
    }

    /**
     * Characters from the middle of page [index] to the end of the body text, or to the end of the book once the
     * reader is in the back matter itself.
     */
    fun charsLeft(pages: List<Page>, index: Int, backMatter: List<TextSpan>): Int {
        fun isBack(page: Page) = backMatter.any { page.anchor in it }
        val toTheEnd = isBack(pages[index])
        var total = pages[index].chars / 2
        for (i in index + 1 until pages.size) if (toTheEnd || !isBack(pages[i])) total += pages[i].chars
        return total
    }
}
