package co.camilo.readerldx.dictionary

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeVisitor

/**
 * What a line is, whatever markup the dictionary used for it: [Heading] is a part of speech or a section,
 * [Meaning] a numbered or bulleted sense, [Detail] a gloss or example under a sense, [Forms] inflections.
 */
internal enum class LineKind { Pronunciation, Heading, Forms, Meaning, Detail, Paragraph }

internal data class DefinitionLine(
    val text: AnnotatedString,
    val kind: LineKind,
    val marker: String? = null,
)

/**
 * The collapsed card shows everything up to the first sense (part of speech, pronunciation, forms) plus that
 * sense and its first gloss, so it always ends on a meaning and never on a pronunciation alone.
 */
internal fun List<DefinitionLine>.previewSize(): Int {
    var first = indexOfFirst { it.kind == LineKind.Meaning }
    if (first < 0) first = indexOfFirst { it.kind == LineKind.Paragraph || it.kind == LineKind.Detail }
    if (first < 0) return size.coerceAtMost(1)
    val withGloss = if (getOrNull(first + 1)?.kind == LineKind.Detail) first + 2 else first + 1
    return withGloss.coerceAtMost(5)
}

private val TranscriptionLabel = Regex("""^[^/\[\]:]{1,60}:\s*""")
private val VariantSeparator = Regex("""[\s\p{Z}]*[,;·][\s\p{Z}]*""")
private const val MaxVariants = 3

private fun transcriptions(text: String): List<String> =
    text.replace(TranscriptionLabel, "").split(VariantSeparator).filter { it.isNotBlank() }

/** "/kweɪnt/", "[ˈkæfeɪ]", "/ɹʊn/, /['ɹʌn]/", optionally after a short label such as "US:". */
private fun isTranscription(text: String): Boolean = transcriptions(text).let { variants ->
    variants.isNotEmpty() && variants.all { it.length >= 3 && it.first() in "/[" && it.last() in "/]" }
}
private val IpaLabel = Regex("""\s*\((?:AFI|IPA)\)""")
private val PronunciationLabel = Regex("""^(?:pronunciaci[oó]n|pronunciation|pron\.)\s*:?\s*""", RegexOption.IGNORE_CASE)
private val Forms = Regex("""¦|^(?:plural|pl\.|comparative|superlative|comparativo|superlativo|femenino|masculino)\s*:""", RegexOption.IGNORE_CASE)
private val SenseNumber = Regex("""^\s*(\d{1,2}[.)]|[a-z][.)])\s+""")
private val GrammarClass = Regex("""\b(?:grammar|gram|pos|part-of-speech)\b""")

/** Parts of speech that dictionaries print as a bare label, in the languages Look up stems. */
private val PartsOfSpeech = setOf(
    "noun", "verb", "adjective", "adverb", "pronoun", "preposition", "conjunction", "interjection", "determiner",
    "article", "numeral", "particle", "prefix", "suffix", "phrase", "idiom", "proper noun", "abbreviation",
    "transitive verb", "intransitive verb", "phrasal verb", "auxiliary verb",
    "sustantivo", "nombre", "verbo", "adjetivo", "adverbio", "pronombre", "preposición", "conjunción", "interjección",
    "artículo", "determinante", "sufijo", "prefijo", "locución", "sustantivo propio", "sustantivo masculino",
    "sustantivo femenino", "verbo transitivo", "verbo intransitivo", "verbo pronominal", "locución verbal",
    "locución adverbial", "locución sustantiva", "abreviatura", "n.", "v.", "adj.", "adv.", "prep.", "conj.",
)

private fun isPartOfSpeech(text: String) = text.trim().trimEnd('.', ':').lowercase().let { it in PartsOfSpeech || "$it." in PartsOfSpeech }

/** One small grey line of pronunciations, labels kept short: "/ɹʌn/ · Northern England: /ɹʊn/". */
private fun List<DefinitionLine>.mergePronunciations(): List<DefinitionLine> {
    val out = mutableListOf<DefinitionLine>()
    for (line in this) {
        val last = out.lastOrNull()
        if (line.kind == LineKind.Pronunciation && last?.kind == LineKind.Pronunciation) {
            out[out.lastIndex] = last.copy(text = buildAnnotatedString { append(last.text); append("  ·  "); append(line.text) })
        } else out += line
    }
    return out
}

private fun tidy(text: AnnotatedString, kind: LineKind): AnnotatedString {
    var plain = text.text
    if (kind == LineKind.Pronunciation) plain = plain.replace(IpaLabel, "").replace(PronunciationLabel, "")
    // Empty slots in a list of variants ("/x/, , ") and a stray separator at either end.
    plain = plain.replace(Regex("""[\s\p{Z}]+([,;:.])"""), "$1").replace(Regex("""(?:,[\s\p{Z}]*)+(?=,)"""), "")
        .replace(Regex("""^[\s\p{Z},;·]+|[\s\p{Z},;·]+$"""), "").replace(Regex("""[\s\p{Z}]{2,}"""), " ")
    if (kind == LineKind.Forms) plain = plain.replace(Regex("""[\s\p{Z}]*¦[\s\p{Z}]*"""), " · ")
    // Some dictionaries list every regional and narrow transcription; the first few say how to say it.
    if (kind == LineKind.Pronunciation && isTranscription(plain)) {
        val label = TranscriptionLabel.find(plain)?.value.orEmpty()
        val variants = transcriptions(plain)
        if (variants.size > MaxVariants) plain = label + variants.take(MaxVariants).joinToString(", ") + ", …"
    }
    if (plain == text.text) return text
    // Restyling after a rewrite would need an offset map; these lines carry their meaning in plain text.
    return AnnotatedString(plain)
}

/**
 * Records of one headword shown together. Each record may repeat the pronunciation or a shared section such as
 * the etymology; those are said once.
 */
internal fun List<List<DefinitionLine>>.joinEntries(): List<DefinitionLine> {
    val said = mutableSetOf<String>()
    val sections = mutableSetOf<List<String>>()
    return flatMap { entry ->
        val lines = entry.filter { it.kind != LineKind.Pronunciation || said.add(it.text.text) }
        // A section runs from a heading to the next; one already shown in full is skipped.
        val starts = lines.indices.filter { lines[it].kind == LineKind.Heading } + lines.size
        val kept = lines.take(starts.first()).toMutableList()
        starts.zipWithNext { from, to ->
            val section = lines.subList(from, to)
            if (sections.add(section.map { "${it.kind}|${it.marker}|${it.text.text}" })) kept += section
        }
        kept
    }
}

private val TermNumber = Regex("""^(\d{1,3}|[a-z])[.)]?(?:[\s\p{Z}]+(.*))?$""")
private val SentenceEnd = Regex("""[.!?;:]$""")

/** An item holding just a word or short phrase: a translation or synonym, not a definition. */
private fun Element.isTerm(): Boolean {
    if (normalName() != "li" || selectFirst("ol, ul, dl, table") != null) return false
    if (children().count { it.normalName() in setOf("div", "p") } > 1) return false
    val text = text().trim()
    return text.isNotEmpty() && text.length <= 40 && text.split(' ').size <= 4 && ',' !in text && !SentenceEnd.containsMatchIn(text)
}

/**
 * Bilingual dictionaries (FreeDict's WikDict among them) print each synonym of one sense as its own list item,
 * with the gloss that explains them after the list. Read such a list as one sense, "lío, apuro, embrollo",
 * and keep the gloss under it, instead of numbering every synonym as a meaning of its own.
 */
private fun joinTermLists(body: Element) {
    body.select("ol, ul").filter { list -> list.children().size >= 2 && list.children().all { it.isTerm() } }.forEach { list ->
        val terms = Element("div").text(list.children().joinToString(", ") { it.text().trim() })
        if (list.parent()?.normalName() == "li") { list.replaceWith(terms); return@forEach }
        val gloss = list.nextElementSibling()?.takeIf {
            it.normalName() in setOf("div", "p") && it.selectFirst("ol, ul, dl, font, b, strong") == null && !isPartOfSpeech(it.text())
        }
        // A bare top-level list of short items may be terse senses of a monolingual dictionary; join only
        // with a sign of synonyms: a gloss after it, or WikDict's one block per item.
        val wrapped = list.children().all { item -> item.childNodes().none { it is TextNode && !it.isBlank } && item.children().size == 1 }
        if (gloss == null && !wrapped) return@forEach
        val item = Element("li").appendChild(terms)
        gloss?.let { item.appendChild(it) }
        list.replaceWith(Element("ol").appendChild(item))
    }
}

internal fun definitionLines(raw: String, type: Char): List<DefinitionLine> {
    if (type !in "hgxk") return plainLines(raw, type)
    // Read structure only. Dictionary CSS, scripts and linked resources never reach the UI.
    val body = Jsoup.parseBodyFragment(raw).body()
    body.select("script, style, template").remove()
    body.select(".IPA, .ipa").filter { it.text().isBlank() }.forEach { it.remove() }
    joinTermLists(body)
    val lines = mutableListOf<DefinitionLine>()
    val lists = mutableListOf<Int>()
    val blocks = setOf("p", "div", "li", "ol", "ul", "def", "tr", "dt", "dd", "br", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "section")
    var text = AnnotatedString.Builder()
    var marker: String? = null
    var pendingMarker: String? = null
    var pendingField: String? = null
    var term: StringBuilder? = null
    var bold = 0
    var italic = 0
    var grammar = 0
    var items = 0
    var voiced = 0
    var heading = false
    var senses = false

    fun flush() {
        if (text.length == 0) return
        val full = text.toAnnotatedString()
        val start = full.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        val content = full.subSequence(start, full.indexOfLast { !it.isWhitespace() } + 1)
        text = AnnotatedString.Builder()
        if (content.isEmpty()) return
        val plain = content.text
        val kind = when {
            voiced > 0 -> LineKind.Pronunciation
            !senses && marker == null && isTranscription(plain) -> LineKind.Pronunciation
            Forms.containsMatchIn(plain) && marker == null -> LineKind.Forms
            lists.size > 1 -> LineKind.Detail
            marker != null -> LineKind.Meaning
            items > 0 -> LineKind.Detail
            heading || isPartOfSpeech(plain) -> LineKind.Heading
            else -> LineKind.Paragraph
        }
        if (kind == LineKind.Meaning) senses = true
        val tidied = tidy(content, kind)
        if (tidied.isNotEmpty()) lines += DefinitionLine(tidied, kind, marker.takeIf { kind == LineKind.Meaning || kind == LineKind.Detail })
        marker = null
        heading = false
    }

    body.traverse(object : NodeVisitor {
        override fun head(node: Node, depth: Int) {
            if (node is TextNode) {
                val value = node.text()
                term?.let { it.append(value); return }
                if (text.length == 0 && value.isBlank()) return
                if (text.length == 0 && (bold > 0 || grammar > 0)) heading = true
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
            if (GrammarClass.containsMatchIn(node.className())) grammar++
            when (tag) {
                "ol", "ul" -> lists.add(node.attr("start").toIntOrNull() ?: 1)
                "li" -> if (node.selectFirst(".IPA, .ipa") != null && node.selectFirst("ol, ul, dl") == null) voiced++ else {
                    items++
                    marker = if (node.parent()?.normalName() == "ol" && lists.size == 1) {
                        val number = node.attr("value").toIntOrNull() ?: lists[0]
                        lists[0] = number + 1
                        "$number."
                    } else "•"
                }
                // A numbered term ("1", "2 Matemáticas") numbers the definition that follows, its field label
                // leading the sense in italics; any other term is a heading.
                "dt" -> term = StringBuilder()
                "dd" -> {
                    items++
                    marker = pendingMarker
                    pendingField?.let { field ->
                        text.withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(field.trimEnd('.', ':')) }
                        text.append(". ")
                    }
                    pendingMarker = null
                    pendingField = null
                }
                "b", "strong", "h1", "h2", "h3", "h4", "h5", "h6" -> bold++
                "i", "em" -> italic++
            }
            if (tag == "td" || tag == "th") if (text.length > 0) text.append(" ")
        }

        override fun tail(node: Node, depth: Int) {
            if (node !is Element) return
            val tag = node.normalName()
            if (tag == "dt") {
                val label = term.toString().trim()
                term = null
                val numbered = TermNumber.find(label)
                when {
                    label.isEmpty() -> {}
                    numbered != null -> {
                        pendingMarker = numbered.groupValues[1] + "."
                        pendingField = numbered.groupValues[2].trim().takeIf { it.isNotEmpty() }
                    }
                    else -> lines += DefinitionLine(AnnotatedString(label), LineKind.Heading)
                }
                return
            }
            if (tag in blocks) flush()
            if (GrammarClass.containsMatchIn(node.className())) grammar--
            when (tag) {
                "ol", "ul" -> lists.removeAt(lists.lastIndex)
                "li" -> if (node.selectFirst(".IPA, .ipa") != null && node.selectFirst("ol, ul, dl") == null) voiced-- else { items--; marker = null }
                "dd" -> { items--; marker = null }
                "b", "strong", "h1", "h2", "h3", "h4", "h5", "h6" -> bold--
                "i", "em" -> italic--
            }
        }
    })
    flush()
    return lines.mergePronunciations()
}

/** Plain-text entries (types m, t, y and the like): one line per line, with numbered senses and bare labels recognized. */
private fun plainLines(raw: String, type: Char): List<DefinitionLine> {
    if (raw.isBlank()) return emptyList()
    if (type == 't') return listOf(DefinitionLine(AnnotatedString(raw.trim()), LineKind.Pronunciation))
    var senses = false
    var inSense = false
    return raw.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
        val number = SenseNumber.find(line)
        val kind = when {
            number != null -> LineKind.Meaning
            !senses && isTranscription(line) -> LineKind.Pronunciation
            isPartOfSpeech(line) -> LineKind.Heading
            Forms.containsMatchIn(line) -> LineKind.Forms
            inSense -> LineKind.Detail
            else -> LineKind.Paragraph
        }
        if (kind == LineKind.Meaning) { senses = true; inSense = true }
        if (kind == LineKind.Heading) inSense = false
        if (number != null) DefinitionLine(AnnotatedString(line.substring(number.range.last + 1)), kind, number.groupValues[1].replace(')', '.'))
        else DefinitionLine(tidy(AnnotatedString(line), kind), kind)
    }.mergePronunciations()
}
