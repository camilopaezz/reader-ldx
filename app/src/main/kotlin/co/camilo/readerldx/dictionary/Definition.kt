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
    val withGloss = if (getOrNull(first + 1)?.let { it.kind == LineKind.Detail && it.marker != RelatedMarker } == true) first + 2 else first + 1
    return withGloss.coerceAtMost(5)
}

private val TranscriptionLabel = Regex("""^[^/\[\]:]{1,60}:\s*""")
private val VariantSeparator = Regex("""[\s\p{Z}]*[,;·][\s\p{Z}]*""")
private const val MaxVariants = 3

private fun transcriptions(text: String): List<String> =
    text.replace(TranscriptionLabel, "").split(VariantSeparator).filter { it.isNotBlank() }

/**
 * "/kweɪnt/", "[ˈkæfeɪ]", "/ɹʊn/, /['ɹʌn]/", optionally after a short label such as "US:". Digits mark a
 * bracketed source tag instead ("[1913 Webster]", "[WordNet 1.5]").
 */
private fun isTranscription(text: String): Boolean = transcriptions(text).let { variants ->
    variants.isNotEmpty() && variants.all { it.length >= 3 && it.first() in "/[" && it.last() in "/]" && it.none(Char::isDigit) }
}
private val IpaLabel = Regex("""\s*\((?:AFI|IPA)\)""")
private val PronunciationLabel = Regex("""^(?:pronunciaci[oó]n|pronunciation|pron\.)\s*:?\s*""", RegexOption.IGNORE_CASE)
private val Forms = Regex("""¦|^(?:plural|pl\.|comparative|superlative|comparativo|superlativo|femenino|masculino)\s*:""", RegexOption.IGNORE_CASE)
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
    "intj.", "interj.", "pron.", "det.", "num.", "abbr.", "art.", "part.", "prop.", "phr.",
)

/** Grammar tags that ride along with a part of speech, as in FreeDict's Ding labels ("male, noun, sg", "verb, intr"). */
private val GrammarTags = setOf(
    "m", "f", "n", "c", "male", "female", "neutral", "neuter", "masculine", "feminine", "common", "sg", "pl", "plural",
    "singular", "tr", "intr", "trans", "intrans", "refl", "reflexive", "aux", "impers", "irr", "irregular", "adj",
    "adv", "past", "present", "participle", "pp", "pres", "inf", "comp", "superl", "proper", "uncountable", "countable",
)

private fun isPartOfSpeech(text: String): Boolean {
    val label = text.trim().trimEnd('.', ':').lowercase()
    if (label in PartsOfSpeech || "$label." in PartsOfSpeech) return true
    // A short run of tags with at least one part of speech: "male, noun, sg", "verb, intr", "adj, pl".
    val tags = label.split(',', ';', '/').map { it.trim().trimEnd('.') }.filter { it.isNotEmpty() }
    return tags.size in 2..5 && tags.all { it in GrammarTags || it in PartsOfSpeech || "$it." in PartsOfSpeech } &&
        tags.any { it !in GrammarTags || it == "adj" || it == "adv" }
}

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
        // Without a gloss, a top-level list of short items is a list of distinct senses (older FreeDict
        // dictionaries give each sense one translation; monolingual ones have terse senses), so it stays numbered.
        if (gloss == null) return@forEach
        val item = Element("li").appendChild(terms)
        gloss?.let { item.appendChild(it) }
        list.replaceWith(Element("ol").appendChild(item))
    }
}

private const val SenseRole = "rdx-sense"
private const val RelatedRole = "rdx-related"
/** Marks a line of related words, which the collapsed card leaves out. */
internal const val RelatedMarker = "→"
private val HeadwordClass = Regex("""\bheadword""")
private val BlockTags = setOf("div", "p", "ol", "ul", "dl", "section", "table", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote")

/** A list item about how to say the word: an IPA item, or a sibling of one (syllables, rhymes, audio). */
private fun Element.isVoiced(): Boolean {
    if (normalName() != "li" || selectFirst("ol, ul, dl") != null) return false
    if (selectFirst(".IPA, .ipa") != null) return true
    val list = parent() ?: return false
    return list.normalName() == "ul" && list.selectFirst(".IPA, .ipa") != null
}

/**
 * Roles the markup only implies. A block in a language of its own outside any list is a translation, which
 * FreeDict's Ding dictionaries give no number ("<div lang="en">whirlpool</div>"). A block holding nothing but
 * links is a list of related words, whose links would otherwise run together without separators.
 */
private fun markRoles(body: Element) {
    body.select("div[lang], p[lang]").filter { block ->
        block.children().none { it.normalName() in BlockTags } && block.parents().none { it.normalName() in setOf("li", "dd", "dt") }
    }.forEach { it.addClass(SenseRole) }
    body.select("div, p").filter { block ->
        val nodes = block.childNodes().filterNot { it is TextNode && it.isBlank }
        nodes.isNotEmpty() && nodes.all { it is Element && it.normalName() == "a" }
    }.forEach { block -> block.text(block.children().joinToString(", ") { it.text().trim() }).addClass(RelatedRole) }
}

internal fun definitionLines(raw: String, type: Char): List<DefinitionLine> {
    if (type !in "hgxk") return plainLines(raw, type)
    // Read structure only. Dictionary CSS, scripts and linked resources never reach the UI.
    val body = Jsoup.parseBodyFragment(raw).body()
    body.select("script, style, template").remove()
    body.select(".IPA, .ipa").filter { it.text().isBlank() }.forEach { it.remove() }
    joinTermLists(body)
    markRoles(body)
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
    var headword = 0
    var sense = 0
    var related = 0
    var heading = false
    var formsLine = false
    // Only italic text so far on this line: Wiktionary builds print the part of speech as a bare "<i>noun</i>".
    var italicOnly = true
    var senses = false

    fun flush() {
        if (text.length == 0) return
        val full = text.toAnnotatedString()
        val start = full.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        val content = full.subSequence(start, full.indexOfLast { !it.isWhitespace() } + 1)
        text = AnnotatedString.Builder()
        val wasItalic = italicOnly
        italicOnly = true
        if (content.isEmpty()) return
        val plain = content.text
        val kind = when {
            voiced > 0 -> LineKind.Pronunciation
            !senses && marker == null && isTranscription(plain) -> LineKind.Pronunciation
            formsLine || (Forms.containsMatchIn(plain) && marker == null) -> LineKind.Forms
            related > 0 -> LineKind.Detail
            lists.size > 1 -> LineKind.Detail
            marker != null -> LineKind.Meaning
            sense > 0 -> LineKind.Meaning
            items > 0 -> LineKind.Detail
            heading || isPartOfSpeech(plain) -> LineKind.Heading
            wasItalic && plain.split(' ').size <= 3 && lists.isEmpty() -> LineKind.Heading
            else -> LineKind.Paragraph
        }
        if (kind == LineKind.Meaning) senses = true
        val tidied = tidy(content, kind)
        val shown = if (related > 0) RelatedMarker else marker.takeIf { kind == LineKind.Meaning || kind == LineKind.Detail }
        if (tidied.isNotEmpty()) lines += DefinitionLine(tidied, kind, shown)
        marker = null
        heading = false
        formsLine = false
    }

    fun roles(node: Element, step: Int) {
        val classes = node.className()
        if (GrammarClass.containsMatchIn(classes)) grammar += step
        if (HeadwordClass.containsMatchIn(classes)) headword += step
        if (node.hasClass(SenseRole)) sense += step
        if (node.hasClass(RelatedRole)) related += step
    }

    body.traverse(object : NodeVisitor {
        override fun head(node: Node, depth: Int) {
            if (node is TextNode) {
                val value = node.text()
                term?.let { it.append(value); return }
                if (text.length == 0 && value.isBlank()) return
                if (text.length == 0 && (bold > 0 || grammar > 0)) heading = true
                if (text.length == 0 && headword > 0) formsLine = true
                if (italic == 0 && value.isNotBlank()) italicOnly = false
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
            roles(node, 1)
            when (tag) {
                "ol", "ul" -> lists.add(node.attr("start").toIntOrNull() ?: 1)
                "li" -> if (node.isVoiced()) voiced++ else {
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
            roles(node, -1)
            when (tag) {
                "ol", "ul" -> lists.removeAt(lists.lastIndex)
                "li" -> if (node.isVoiced()) voiced-- else { items--; marker = null }
                "dd" -> { items--; marker = null }
                "b", "strong", "h1", "h2", "h3", "h4", "h5", "h6" -> bold--
                "i", "em" -> italic--
            }
        }
    })
    flush()
    return lines.mergePronunciations()
}

// Sense starts in plain-text dictionaries: "1. ", "2) ", "(a) ", and WordNet's "n 1: " and "2: ".
private val PlainSense = Regex("""^(?:(n|v|adj|adv|a|s)\s+)?(\d{1,2})[.:)]\s+|^\(([a-z])\)\s+|^([a-z])[.)]\s+""")
private val WordNetPartOfSpeech = mapOf("n" to "noun", "v" to "verb", "adj" to "adjective", "adv" to "adverb", "a" to "adjective", "s" to "adjective")
// "[1913 Webster]", "[WordNet 1.5]", "[PJC]": which edition a paragraph came from.
private val SourceTag = Regex("""^\[[^\]]*(?:\d|Webster|WordNet|PJC)[^\]]*]$""")
private val CrossReference = Regex("""\{([^{}]+)\}""")
// GCIDE's headword line: the word, its pronunciation between backslashes, part of speech and etymology.
private val WebsterHeadword = Regex("""^[^\\\s][^\\]*\\[^\\]+\\""")
// dict.org conversions wrap at about 65 columns; a shorter line ended its paragraph.
private const val WrappedLine = 45

private fun isBareWord(text: String) = text.split(' ').size <= 3 && text.none { it in ".,;:()[]" }

/**
 * Plain-text entries (types m, y and the like), most of them dict.org conversions such as GCIDE and WordNet:
 * hard-wrapped lines are joined back into paragraphs, numbered senses and part-of-speech labels recognized,
 * edition tags dropped and {cross-reference} braces removed.
 */
private fun plainLines(raw: String, type: Char): List<DefinitionLine> {
    if (raw.isBlank()) return emptyList()
    if (type == 't') return listOf(DefinitionLine(AnnotatedString(raw.trim()), LineKind.Pronunciation))

    class Segment(val sense: MatchResult?, val text: StringBuilder)
    val segments = mutableListOf<Segment>()
    var previous: String? = null
    var previousIndent = 0
    for (physical in raw.lines()) {
        val line = physical.trim()
        val indent = physical.length - physical.trimStart().length
        if (line.isEmpty() || SourceTag.matches(line)) { previous = null; continue }
        val sense = PlainSense.find(line)
        val continues = previous != null && sense == null && previous.length >= WrappedLine && indent >= previousIndent
        if (continues) segments.last().text.append(' ').append(line)
        else segments += Segment(sense, StringBuilder(if (sense != null) line.substring(sense.range.last + 1) else line))
        previous = line
        previousIndent = indent
    }

    val lines = mutableListOf<DefinitionLine>()
    var inSense = false
    for (segment in segments) {
        val text = segment.text.toString().replace(CrossReference, "$1").trim()
        val sense = segment.sense
        if (sense != null) {
            WordNetPartOfSpeech[sense.groupValues[1]]?.let { pos ->
                // WordNet repeats the headword above each part of speech; the label replaces it.
                if (lines.lastOrNull()?.let { it.kind != LineKind.Meaning && isBareWord(it.text.text) } == true) lines.removeAt(lines.lastIndex)
                lines += DefinitionLine(AnnotatedString(pos), LineKind.Heading)
            }
            val number = sense.groupValues.drop(2).first { it.isNotEmpty() }
            lines += DefinitionLine(tidy(AnnotatedString(text), LineKind.Meaning), LineKind.Meaning, "$number.")
            inSense = true
            continue
        }
        val kind = when {
            lines.none { it.kind == LineKind.Meaning } && isTranscription(text) -> LineKind.Pronunciation
            isPartOfSpeech(text) -> LineKind.Heading
            Forms.containsMatchIn(text) -> LineKind.Forms
            // Alone, the headword line is forms; when the definition runs on in the same paragraph it is the text.
            WebsterHeadword.containsMatchIn(text) && text.length <= 90 -> LineKind.Forms
            inSense -> LineKind.Detail
            else -> LineKind.Paragraph
        }
        if (kind == LineKind.Heading) inSense = false
        lines += DefinitionLine(tidy(AnnotatedString(text), kind), kind)
    }
    return lines.mergePronunciations()
}
