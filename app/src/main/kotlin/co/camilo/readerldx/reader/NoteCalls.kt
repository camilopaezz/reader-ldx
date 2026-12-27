package co.camilo.readerldx.reader

import androidx.compose.ui.text.AnnotatedString
import co.camilo.readerldx.render.LinkTags
import co.camilo.readerldx.render.PageText

/**
 * Stands in for each character of a note call while a quote's lines are worked out, so they come out as they
 * would with the calls. It is not a character, so no book holds it.
 */
private const val Taken = '\uFFFF'

private const val Spaces = " \u00a0\u2009\u202f\t"
private const val Quotes = "\"'“”‘’«»"
private val TakenWithSpaces = Regex("([$Spaces]*)$Taken+([$Spaces]*)")

/** [this] with its note calls marked as taken out; [withoutNoteCalls] then closes the lines over them. */
internal fun PageText.Part.takingNoteCalls(): PageText.Part {
    val calls = noteCalls(block.text)
    if (calls.isEmpty()) return this
    // A selection may start or end inside a call: what it holds of it goes too.
    return withText(String(CharArray(text.length) { i -> if (calls.any { start + i in it }) Taken else text[i] }))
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
            add(line.copy(text = text, gapBefore = gap && isNotEmpty()))
            gap = false
        }
    }
}

/** [line] with the calls gone and the spaces around them as if they had never been there. */
private fun closed(line: String): String = TakenWithSpaces.replace(line) { match ->
    val (left, right) = match.destructured
    val before = line.getOrNull(match.range.first - 1)
    val after = line.getOrNull(match.range.last + 1)
    val opens = before != null && (before in "([{" || before in Quotes && line.getOrNull(match.range.first - 2).let { it == null || it.isWhitespace() })
    when {
        // The line's own indent.
        before == null -> left
        after == null || opens || after in ".,…)]}" -> ""
        // French sets a space before these, and the call may have come before it.
        after in ";:!?»" -> if (left.isEmpty() || right.any { it != ' ' }) right else ""
        right.isEmpty() && (after in Quotes || after in "—–") -> ""
        else -> right.ifEmpty { left }
    }
}
