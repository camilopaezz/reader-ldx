package co.camilo.readerldx.remote

import java.net.URL
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

/**
 * A catalog page, flattened from OPDS 1.x (Atom) or OPDS 2.0 (JSON) into what the catalog screen shows:
 * sections of folders to open and books to download, plus the links to the next page and to search.
 */
data class Feed(
    val title: String,
    val url: String,
    val sections: List<FeedSection>,
    val next: String? = null,
    val search: SearchLink? = null,
) {
    val isEmpty get() = sections.all { it.navigation.isEmpty() && it.publications.isEmpty() }
}

/** One group of a feed. The feed's own entries form a section without a title; OPDS 2 groups add titled ones. */
data class FeedSection(
    val title: String?,
    val navigation: List<NavigationEntry>,
    val publications: List<Publication>,
    /** Where the whole group lives when the feed shows only a sample of it ("See all"). */
    val more: String? = null,
)

data class NavigationEntry(val title: String, val href: String, val summary: String? = null, val count: Int? = null)

data class Publication(
    val id: String,
    val title: String,
    val authors: List<String>,
    val summary: String?,
    val cover: String?,
    val thumbnail: String?,
    val acquisitions: List<Acquisition>,
) {
    /** The file we can read, if the server offers one. */
    val epub: Acquisition? get() = acquisitions.firstOrNull { it.isEpub }
}

/** One file a catalog offers for a book; [title] names the edition ("EPUB3 (E-readers…)", "EPUB, no images"). */
data class Acquisition(val href: String, val type: String?, val title: String? = null) {
    val isEpub get() = type?.substringBefore(';')?.trim()?.equals(EpubType, ignoreCase = true) == true
    /** A short format name for "not available as EPUB" messages: "PDF", "CBZ", "MOBI". */
    val format: String? get() = type?.substringBefore(';')?.trim()?.lowercase()?.let { KnownFormats[it] ?: it.substringAfterLast('/').substringAfterLast('+').substringAfterLast('.').uppercase() }

    companion object {
        const val EpubType = "application/epub+zip"
        private val KnownFormats = mapOf(
            "application/pdf" to "PDF", "application/x-mobipocket-ebook" to "MOBI", "application/vnd.amazon.ebook" to "AZW",
            "application/x-mobi8-ebook" to "AZW3", "application/vnd.comicbook+zip" to "CBZ", "application/x-cbz" to "CBZ",
            "application/vnd.comicbook-rar" to "CBR", "application/x-cbr" to "CBR", "application/zip" to "ZIP",
            "text/plain" to "TXT", "application/x-fictionbook+xml" to "FB2", "application/kepub+zip" to "KEPUB",
        )
    }
}

/**
 * Where a feed says search lives. [template] is ready to fill with [SearchLink.urlFor]; an OPDS 1 feed that
 * only points at an OpenSearch description has [description] instead, which [Opds.parseOpenSearch] turns into
 * a template.
 */
data class SearchLink(val template: String?, val description: String?) {
    fun urlFor(query: String): String? = template?.let { Opds.fillTemplate(it, query) }
}

object Opds {
    private const val AcquisitionRel = "http://opds-spec.org/acquisition"
    private val ImageRels = setOf("http://opds-spec.org/image", "http://opds-spec.org/cover", "x-stanza-cover-image")
    private val ThumbnailRels = setOf("http://opds-spec.org/image/thumbnail", "http://opds-spec.org/thumbnail", "x-stanza-cover-image-thumbnail")

    /** Parses a response body by its shape: JSON for OPDS 2, XML for OPDS 1. */
    fun parse(body: String, url: String, contentType: String? = null): Feed {
        val json = contentType?.contains("json", ignoreCase = true) == true || body.trimStart().startsWith("{")
        return if (json) parseJson(body, url) else parseAtom(body, url)
    }

    // OPDS 1.x

    fun parseAtom(xml: String, url: String): Feed {
        val doc = Jsoup.parse(xml, url, Parser.xmlParser())
        val feed = doc.children().firstOrNull { it.localName() == "feed" } ?: throw OpdsException("Not an OPDS feed")
        val navigation = mutableListOf<NavigationEntry>()
        val publications = mutableListOf<Publication>()
        for (entry in feed.children().filter { it.localName() == "entry" }) {
            val links = entry.children().filter { it.localName() == "link" }
            val title = entry.childText("title") ?: continue
            val acquisitions = links.filter { it.attr("rel").startsWith(AcquisitionRel) }
            if (acquisitions.isNotEmpty()) {
                publications += Publication(
                    id = entry.childText("identifier") ?: entry.childText("id") ?: acquisitions.first().absHref(url),
                    title = title,
                    authors = entry.children().filter { it.localName() == "author" }.mapNotNull { it.childText("name") },
                    summary = entry.childMarkup("content") ?: entry.childMarkup("summary"),
                    cover = links.firstOrNull { it.attr("rel") in ImageRels }?.absHref(url),
                    thumbnail = links.firstOrNull { it.attr("rel") in ThumbnailRels }?.absHref(url),
                    acquisitions = acquisitions.map { Acquisition(it.absHref(url), it.attr("type").ifBlank { null }, it.attr("title").ifBlank { null }) },
                )
            } else {
                // A folder: its link to another catalog feed, not its picture.
                val target = links.firstOrNull { it.attr("type").contains("opds-catalog") || it.attr("type").contains("atom+xml") }
                    ?: links.firstOrNull { it.attr("rel") == "subsection" || it.attr("rel") == "alternate" }
                    ?: links.firstOrNull { it.attr("rel") !in ImageRels && it.attr("rel") !in ThumbnailRels }
                    ?: continue
                navigation += NavigationEntry(
                    title, target.absHref(url),
                    summary = (entry.childText("content") ?: entry.childText("summary"))?.let(::plainText)?.takeIf { it.isNotBlank() && it != title },
                    count = target.attr("thr:count").toIntOrNull(),
                )
            }
        }
        val feedLinks = feed.children().filter { it.localName() == "link" }
        val next = feedLinks.firstOrNull { it.attr("rel") == "next" }?.absHref(url)
        val search = feedLinks.filter { it.attr("rel") == "search" }.let { searches ->
            // A link that is already a template (Atom type, "{searchTerms}") beats an OpenSearch description.
            searches.firstOrNull { it.attr("href").contains("{searchTerms}") }?.let { SearchLink(it.absHref(url, template = true), null) }
                ?: searches.firstOrNull()?.let { SearchLink(null, it.absHref(url)) }
        }
        return Feed(feed.childText("title") ?: "", url, listOf(FeedSection(null, navigation, uniqueIds(publications))), next, search)
    }

    /** Picks the Atom search template out of an OpenSearch description document. */
    fun parseOpenSearch(xml: String, url: String): String? {
        val doc = Jsoup.parse(xml, url, Parser.xmlParser())
        val urls = doc.getElementsByTag("Url").filter { it.attr("template").isNotBlank() }
        val pick = urls.firstOrNull { it.attr("type").contains("atom") } ?: urls.firstOrNull() ?: return null
        return resolve(url, pick.attr("template"), template = true)
    }

    // OPDS 2.0

    fun parseJson(text: String, url: String): Feed {
        val root = runCatching { JSONObject(text) }.getOrElse { throw OpdsException("Not an OPDS feed") }
        val links = root.optJSONArray("links").objects()
        val sections = mutableListOf<FeedSection>()
        val navigation = root.optJSONArray("navigation").objects().mapNotNull { it.navigationEntry(url) }
        val publications = root.optJSONArray("publications").objects().mapNotNull { it.publication(url) }
        if (navigation.isNotEmpty() || publications.isNotEmpty()) sections += FeedSection(null, navigation, uniqueIds(publications))
        for (group in root.optJSONArray("groups").objects()) {
            val groupNav = group.optJSONArray("navigation").objects().mapNotNull { it.navigationEntry(url) }
            val groupPubs = group.optJSONArray("publications").objects().mapNotNull { it.publication(url) }
            if (groupNav.isEmpty() && groupPubs.isEmpty()) continue
            val more = group.optJSONArray("links").objects().firstOrNull { "self" in it.rels() }?.optString("href")?.takeIf { it.isNotBlank() }
            sections += FeedSection(group.optJSONObject("metadata")?.optString("title")?.takeIf { it.isNotBlank() }, groupNav, uniqueIds(groupPubs), more?.let { resolve(url, it) })
        }
        val next = links.firstOrNull { "next" in it.rels() }?.optString("href")?.let { resolve(url, it) }
        val search = links.firstOrNull { "search" in it.rels() }?.let { link ->
            val href = link.optString("href")
            if (link.optBoolean("templated") || href.contains('{')) SearchLink(resolve(url, href, template = true), null)
            else SearchLink(null, resolve(url, href))
        }
        return Feed(root.optJSONObject("metadata")?.optString("title").orEmpty(), url, sections, next, search)
    }

    private fun JSONObject.navigationEntry(base: String): NavigationEntry? {
        val href = optString("href").takeIf { it.isNotBlank() } ?: return null
        val count = optJSONObject("properties")?.optInt("numberOfItems", -1)?.takeIf { it >= 0 }
        return NavigationEntry(optString("title").ifBlank { href }, resolve(base, href), count = count)
    }

    private fun JSONObject.publication(base: String): Publication? {
        val metadata = optJSONObject("metadata") ?: return null
        val title = metadata.localized("title") ?: return null
        val links = optJSONArray("links").objects()
        val acquisitions = links.filter { link -> link.rels().any { it.startsWith(AcquisitionRel) } }
            .map { Acquisition(resolve(base, it.optString("href")), it.optString("type").ifBlank { null }, it.optString("title").ifBlank { null }) }
        val images = optJSONArray("images").objects()
        // Largest image as the cover, the smallest that's still useful as the thumbnail.
        val bySize = images.sortedBy { it.optInt("height", it.optInt("width", 0)) }
        return Publication(
            id = metadata.optString("identifier").ifBlank { null } ?: acquisitions.firstOrNull()?.href ?: links.firstOrNull { "self" in it.rels() }?.optString("href") ?: title,
            title = title,
            // Komga lists writers as plain contributors.
            authors = metadata.contributors("author").ifEmpty { metadata.contributors("writer") }.ifEmpty { metadata.contributors("contributor") },
            summary = metadata.optString("description").ifBlank { null },
            cover = bySize.lastOrNull()?.optString("href")?.let { resolve(base, it) },
            thumbnail = bySize.firstOrNull { it.optInt("height", 0) >= 120 }?.optString("href")?.let { resolve(base, it) },
            acquisitions = acquisitions,
        )
    }

    /** A title or name may be a string or a map of language to string. */
    private fun JSONObject.localized(key: String): String? = when (val v = opt(key)) {
        is String -> v.ifBlank { null }
        is JSONObject -> v.keys().asSequence().firstOrNull()?.let { v.optString(it) }?.ifBlank { null }
        else -> null
    }

    private fun JSONObject.contributors(key: String): List<String> = when (val v = opt(key)) {
        is String -> listOf(v)
        is JSONObject -> listOfNotNull(v.localized("name"))
        is JSONArray -> (0 until v.length()).mapNotNull { i ->
            when (val c = v.opt(i)) { is String -> c; is JSONObject -> c.localized("name"); else -> null }
        }
        else -> emptyList()
    }.filter { it.isNotBlank() }

    private fun JSONObject.rels(): List<String> = when (val r = opt("rel")) {
        is String -> listOf(r)
        is JSONArray -> (0 until r.length()).map { r.optString(it) }
        else -> emptyList()
    }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    // Shared

    /** Editions of one book can share an identifier (Gutenberg's with and without images); the file tells them apart. */
    private fun uniqueIds(publications: List<Publication>): List<Publication> {
        val seen = HashSet<String>()
        return publications.map { p ->
            if (seen.add(p.id)) p else p.copy(id = "${p.id}#${p.epub?.href ?: p.acquisitions.firstOrNull()?.href ?: seen.size}").also { seen.add(it.id) }
        }
    }

    /**
     * Fills a search template with [query]: OpenSearch `{searchTerms}`, URI-template `{?query}` style
     * expansions, and drops the optional parameters we don't send (`{startPage?}`, `{count?}`).
     */
    fun fillTemplate(template: String, query: String): String {
        val q = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        var result = template.replace("{searchTerms}", q)
        // {?query} or {?query,page}: the first name is the search term, the rest are left out.
        result = Regex("\\{([?&])([^}]+)\\}").replace(result) { m ->
            val name = m.groupValues[2].split(',').first().trim()
            val joiner = if (m.groupValues[1] == "?" && !result.substring(0, m.range.first).contains('?')) "?" else "&"
            "$joiner$name=$q"
        }
        result = Regex("\\{(query|search|q|term)\\}").replace(result, q)
        return Regex("\\{[^}]*\\}").replace(result, "")
    }

    /**
     * Resolves [href] against [base]. Template braces survive (java.net.URL leaves them alone); `data:` URIs
     * (inline thumbnails) and anything unparseable pass through as they are.
     */
    @Suppress("UNUSED_PARAMETER")
    fun resolve(base: String, href: String, template: Boolean = false): String {
        val h = href.trim()
        if (h.startsWith("data:", ignoreCase = true)) return h
        return runCatching { URL(URL(base), h).toString() }.getOrDefault(h)
    }

    private fun Element.absHref(base: String, template: Boolean = false) = resolve(base, attr("href"), template)

    /** Atom text constructs: `xhtml` content is markup inside the element, `html` is escaped markup, `text` is text. */
    private fun Element.childMarkup(name: String): String? {
        val child = children().firstOrNull { it.localName() == name } ?: return null
        return (if (child.attr("type") == "xhtml") child.html() else child.wholeText()).trim().ifBlank { null }
    }

    private fun Element.childText(name: String): String? = children().firstOrNull { it.localName() == name }?.text()?.trim()?.ifBlank { null }

    private fun Element.localName(): String = tagName().substringAfter(':')

    /**
     * Summaries often carry HTML; the catalog shows them as plain text with their paragraph breaks.
     * Plain text keeps its own line breaks.
     */
    fun plainText(html: String): String {
        if ('<' !in html) return html.lines().joinToString("\n") { it.trim() }.replace(Regex("\n{3,}"), "\n\n").trim()
        val doc = Jsoup.parse(html)
        // A paragraph separator survives text()'s whitespace folding; it becomes a blank line at the end.
        doc.select("br").forEach { it.after(org.jsoup.nodes.TextNode(LineMark)) }
        doc.select("p, div, li, h1, h2, h3, h4, h5, h6, blockquote").forEach { it.appendChild(org.jsoup.nodes.TextNode(ParagraphMark)) }
        return doc.text()
            .replace(Regex("\\s*$ParagraphMark[\\s$ParagraphMark$LineMark]*"), "\n\n")
            .replace(Regex("\\s*$LineMark\\s*"), "\n")
            .trim()
    }

    private const val ParagraphMark = "\u2029"
    private const val LineMark = "\u2028"
}

class OpdsException(message: String) : Exception(message)
