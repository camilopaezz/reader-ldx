package co.camilo.readerldx.reader

import androidx.compose.ui.text.AnnotatedString
import co.camilo.readerldx.render.LinkTags
import co.camilo.readerldx.render.PageText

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
    val calls = noteCalls(block.text)
    if (calls.isEmpty()) return this
    // A selection may start or end inside a call: what it holds of it goes too. Spaces and line breaks wait for [closed].
    return withText(String(CharArray(text.length) { i -> if (text[i] != '\n' && text[i] !in Spaces && calls.any { start + i in it }) Taken else text[i] }))
}

/** Where the note calls are, the brackets around them included. Neighbours ("¹,²") are one, with what is between them. */
private fun noteCalls(text: AnnotatedString): List<IntRange> {
    val s = text.text
    fun bracketed(call: IntRange) = when (s.getOrNull(call.first - 1) to s.getOrNull(call.last + 1)) {
        '[' to ']', '(' to ')' -> call.first - 1..call.last + 1
        else -> call
    }
    val runs = mutableListOf<IntRange>()
    for (call in text.getStringAnnotations(LinkTags.NoteCall, 0, s.length).sortedBy { it.start }.map { bracketed(it.start until it.end) }) {
        val last = runs.lastOrNull()
        if (last != null && (last.last + 1 until call.first).all { s[it] in Spaces || s[it] in ",;-–" }) runs[runs.lastIndex] = last.first..call.last
        else runs += call
    }
    return runs.map(::bracketed)
}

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
        after in ".,…)]}،؛؟" -> ""
        // French sets a space before these, and the call may have come before it.
        after in ";:!?" || after == '»' && closes(line, next) -> if (left.isEmpty() || right.any { it != ' ' }) right else ""
        right.isEmpty() && (after in "—–" || after in "\"'“”‘’" && closes(line, next)) -> ""
        // The space may also be between two calls: "word.¹ ²Next".
        else -> right.ifEmpty { left }.ifEmpty { taken.filter { it in Spaces }.take(1) }
    }
}

/** Whether the quote mark at [at] ends a quote: no word follows it. */
private fun closes(line: String, at: Int) = line.drop(at).firstOrNull { it !in "\"'“”‘’«»" }?.isLetterOrDigit() != true
