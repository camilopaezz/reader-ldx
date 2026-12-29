package co.camilo.readerldx.reader

import androidx.compose.ui.text.AnnotatedString
import co.camilo.readerldx.render.BlockKind
import co.camilo.readerldx.render.Chapter
import co.camilo.readerldx.render.LinkTags
import co.camilo.readerldx.render.PageText
import co.camilo.readerldx.render.TextBlock

/**
 * Stands in for each character of a note call while a quote's lines are worked out, so they come out as they
 * would with the calls. It is not a character, so no book holds it.
 */
private const val Taken = '\uFFFF'

/** What the parser leaves of the book's spaces; tabs only in preformatted text. */
private const val Spaces = " \u00a0\t"
private val TakenWithSpaces = Regex("([$Spaces]*)($Taken(?:[$Spaces$Taken]*$Taken)?)([$Spaces]*)")

/** [this] with its note calls marked as taken out; [withoutNoteCalls] then closes the lines over them. */
internal fun PageText.Part.takingNoteCalls(): PageText.Part {
    val calls = noteCalls(chapter, index)
    if (calls.isEmpty()) return this
    // A selection may start or end inside a call: what it holds of it goes too. Spaces and line breaks wait for [closed].
    return withText(String(CharArray(text.length) { i -> if (text[i] != '\n' && text[i] !in Spaces && calls.any { start + i in it }) Taken else text[i] }))
}

/** Where the note calls are, the brackets around them included. Neighbours ("¹,²") are one, with what is between them. */
private fun noteCalls(chapter: Chapter, index: Int): List<IntRange> {
    val text = (chapter.blocks[index] as TextBlock).text
    val s = text.text
    fun bracketed(call: IntRange) = when (s.getOrNull(call.first - 1) to s.getOrNull(call.last + 1)) {
        '[' to ']', '(' to ')' -> call.first - 1..call.last + 1
        else -> call
    }
    val sure = text.getStringAnnotations(LinkTags.NoteCall, 0, s.length).map { bracketed(it.start until it.end) }
    val runs = mutableListOf<IntRange>()
    for (call in (sure + bracketedLinks(chapter, index)).sortedBy { it.first }) {
        val last = runs.lastOrNull()
        if (last != null && (last.last + 1 until call.first).all { s[it] in Spaces || s[it] in ",;-–" }) runs[runs.lastIndex] = last.first..maxOf(last.last, call.last)
        else runs += call
    }
    return runs.map(::bracketed)
}

/**
 * The linked markers in square brackets, "[7]" or "[7, 8]", that nothing else says are calls: Project Gutenberg
 * neither marks nor raises them. The brackets may be in the link or around it. Left out are the ones that may be
 * something else: a note's own number, and a letter or a year whose link doesn't name a note.
 */
private fun bracketedLinks(chapter: Chapter, index: Int): List<IntRange> {
    val block = chapter.blocks[index] as TextBlock
    val s = block.text.text
    // A link may hold the space before or after its brackets.
    val links = block.text.getStringAnnotations(LinkTags.Link, 0, s.length).mapNotNull { link ->
        val marked = (link.start until link.end).filter { s[it] !in Spaces }
        if (marked.isEmpty()) null else link.copy(start = marked.first(), end = marked.last() + 1)
    }
    if (links.isEmpty()) return emptyList()
    return Bracketed.findAll(s).map { it.range }.filter { group ->
        val inside = links.filter { it.start <= group.last && it.end > group.first }
        inside.isNotEmpty() &&
            inside.all { it.start >= group.first && it.end <= group.last + 1 && isCall(s, it, group) && !pointsBack(chapter, index, it.item) } &&
            group.all { i -> s[i] in "[],;-–" || s[i] in Spaces || inside.any { i in it.start until it.end } } &&
            !opensLine(block, group.first)
    }.toList()
}

private const val Marker = "\\d{1,4}|[*†‡§¶#]{1,3}|[A-Za-z]|[ivxlcdm]{2,6}|[IVXLCDM]{2,6}"
private val Bracketed = Regex("\\[[^\\[\\]\n]+]")
private val WholeMarker = Regex(Marker)
private val BracketedMarkers = Regex("\\[[$Spaces]*(?:$Marker)(?:[$Spaces,;–-]+(?:$Marker))*[$Spaces]*]")
/** What a link's target is called, if it names a note ("Footnote_A_1", "_ftn1") or the way back to a call ("FNanchor_A_1", "fnref-1", "fn1text"). */
private val NoteTarget = Regex("note|fn|ftn|edn", RegexOption.IGNORE_CASE)
private val CallTarget = Regex("(note|fn|ftn|edn)[-_]?(ref|anchor)|fn\\d+text$", RegexOption.IGNORE_CASE)

private fun fragment(href: String) = href.substringAfter('#', "")
private fun namesCall(href: String) = CallTarget.containsMatchIn(fragment(href))
private fun namesNote(href: String) = NoteTarget.containsMatchIn(fragment(href)) && !namesCall(href)

private fun isCall(s: String, link: AnnotatedString.Range<String>, group: IntRange): Boolean {
    val marker = s.substring(link.start, link.end).trim { it in "[]" || it in Spaces }
    if (!WholeMarker.matches(marker)) return false
    val number = marker.toIntOrNull()
    val letters = marker.first().isLetter()
    // "[T]he" is an edited word.
    if (letters && s.getOrNull(group.last + 1)?.isLetterOrDigit() == true) return false
    // "[I]", "[a]" and "[1984]" may be words and years, but a long book does have a note 1000.
    return !letters && (number == null || number < 1000) || namesNote(link.item)
}

/** Whether [href] is a note's link back to its call: it names one, or names nothing and leads to an earlier block of [chapter]. */
private fun pointsBack(chapter: Chapter, index: Int, href: String): Boolean {
    if (namesCall(href)) return true
    if (namesNote(href)) return false
    val file = href.substringBefore('#')
    if (file.isNotEmpty() && file.substringAfterLast('/') != chapter.href.substringAfterLast('/')) return false
    return (chapter.ids[fragment(href)] ?: return false) < index
}

/** Whether only markers stand before [at] on its line: that is where a note has its own number, and a call has no word to follow. */
private fun opensLine(block: TextBlock, at: Int): Boolean {
    var before = block.text.text.substring(0, at)
    before = if ('\n' in before) before.substringAfterLast('\n') else if (block.kind == BlockKind.ListItem) before.replace(ListMarker, "") else before
    return before.replace(BracketedMarkers, "").none(Char::isLetterOrDigit)
}

/** What the parser puts before an item's text when they share a block. */
private val ListMarker = Regex("^\\d+\\. ")

/** The lines without what [takingNoteCalls] marked. One that held nothing else goes, and leaves its gap to the next. */
internal fun List<QuoteLine>.withoutNoteCalls(): List<QuoteLine> {
    var gap = false
    return buildList {
        for (line in this@withoutNoteCalls) {
            gap = gap || line.gapBefore
            val text = closed(line.text)
            if (text.isBlank()) continue
            // The first line has nothing above to be told from.
            val indent = if (isEmpty() && line.indent == LineIndent.First) LineIndent.None else line.indent
            add(QuoteLine(text, gapBefore = gap && isNotEmpty(), indent))
            gap = false
        }
    }
}

/** [line] with the calls gone and the spaces around them as if they had never been there. */
private fun closed(line: String): String = TakenWithSpaces.replace(line) { match ->
    val (left, taken, right) = match.destructured
    val first = match.range.first
    val next = match.range.last + 1
    val before = line.getOrNull(first - 1)
    val after = line.getOrNull(next)
    when {
        // The line's own indent.
        before == null -> left
        after == null -> ""
        // Just inside a bracket or quote. "»" isn't one here: French closes with it, after a space.
        before in "([{" || before in "\"'“‘«" && line.getOrNull(first - 2).let { it == null || it.isWhitespace() } -> left.ifEmpty { right.filter { it != ' ' } }
        // ". . ." is an ellipsis, spaced from the word before it.
        after == '.' && line.getOrNull(next + 1).let { it != null && it in Spaces } && line.getOrNull(next + 2) == '.' -> right.ifEmpty { left }
        after in ".,)]}،؛؟" -> ""
        // French sets a space before these, after the call; one before the call was the call's.
        after in ";:!?…" || after == '»' && closes(line, next) -> right
        right.isEmpty() && (after in "—–" || after in "\"'“”‘’" && closes(line, next)) -> ""
        // The space may also be between two calls: "word.¹ ²Next".
        else -> right.ifEmpty { left }.ifEmpty { taken.filter { it in Spaces }.take(1) }
    }
}

/** Whether the quote mark at [at] ends a quote: no word follows it. A quote may also open with "[T]he" or "…and". */
private fun closes(line: String, at: Int) = line.drop(at).firstOrNull { it != Taken && it !in "\"'“”‘’«»" }
    ?.let { it.isLetterOrDigit() || it in "¿¡" || line[at] in "“‘" && it in "[…" } != true
