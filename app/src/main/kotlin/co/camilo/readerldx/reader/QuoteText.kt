package co.camilo.readerldx.reader

import android.text.SpannableString
import android.text.Spanned
import android.text.style.LeadingMarginSpan
import co.camilo.readerldx.render.Chapter
import co.camilo.readerldx.render.MarkerBlock
import co.camilo.readerldx.render.PageText
import co.camilo.readerldx.render.TextBlock
import co.camilo.readerldx.render.TextSpan
import co.camilo.readerldx.render.firstLineIndentEm
import co.camilo.readerldx.render.spacingEm
import co.camilo.readerldx.render.typeScale

/** How a line of a quote is told from the one above it when there is no gap between them. */
internal enum class LineIndent {
    None,
    /** A prose paragraph: its first line moves in. */
    First,
    /** A verse: if it wraps, the rest of it moves in, so what starts at the edge is always a new verse. */
    Rest,
}

/** One line of a quote as written: a paragraph or a verse, which may wrap on the card. */
internal data class QuoteLine(val text: String, val gapBefore: Boolean = false, val indent: LineIndent = LineIndent.None)

/** The widest space between two blocks (in ems of the body text) that still reads as the next line, not as a gap. */
private const val TightGapEm = .5f

/**
 * [span] as the book sets it. Blocks with little or no space between them on the page follow each other line by
 * line; a real gap (a stanza, spaced paragraphs, a heading, a picture, a new chapter) keeps a blank line.
 * Note calls are left out, as what they point to isn't there, unless nothing else is selected.
 */
internal fun quoteLines(chapters: List<Chapter>, span: TextSpan): List<QuoteLine> {
    val parts = PageText.parts(chapters, span).filter { it.text.isNotBlank() }
    return quoteLines(parts.map { it.takingNoteCalls() }).withoutNoteCalls().takeIf { lines -> lines.any { it.text.any(Char::isLetterOrDigit) } } ?: quoteLines(parts)
}

private fun quoteLines(parts: List<PageText.Part>): List<QuoteLine> {
    val runs = mutableListOf<MutableList<PageText.Part>>()
    for (part in parts) if (runs.isNotEmpty() && follows(runs.last().last(), part)) runs.last() += part else runs += mutableListOf(part)
    fun prose(run: List<PageText.Part>) = run.drop(1).any { it.block.firstLineIndentEm > 0f }
    // Lines the book breaks inside one block are verse, an address, a letterhead: never a prose paragraph.
    fun verse(run: List<PageText.Part>) = if (run.size > 1) !prose(run) else quoteLines(run.single().text).size > 1
    return runs.flatMapIndexed { r, run ->
        // A stanza of one line is known by the verses beside it.
        val verse = verse(run) || run.size == 1 && listOfNotNull(runs.getOrNull(r - 1), runs.getOrNull(r + 1)).any { verse(it) && alike(it.first(), run.single()) }
        run.flatMapIndexed { i, part ->
            val lines = quoteLines(part.text)
            lines.mapIndexed { l, (line, blankAbove) ->
                val indent = when {
                    verse || lines.size > 1 -> LineIndent.Rest
                    // The first one may start in the middle of its paragraph, and has nothing above to be told from.
                    i > 0 -> LineIndent.First
                    else -> LineIndent.None
                }
                QuoteLine(line, gapBefore = blankAbove || r > 0 && i == 0 && l == 0, indent)
            }
        }
    }
}

/** Whether two blocks of a chapter are set the same way, but for the space around them. */
private fun alike(a: PageText.Part, b: PageText.Part) = a.chapter === b.chapter && a.block.kind == b.block.kind && a.block.typeScale == b.block.typeScale &&
    a.block.firstLineIndentEm == b.block.firstLineIndentEm && a.block.startIndentEm == b.block.startIndentEm

/** Whether [next] is set right under [part], as its next line. */
private fun follows(part: PageText.Part, next: PageText.Part): Boolean {
    if (part.chapter !== next.chapter || part.block.kind.isHeading || next.block.kind.isHeading) return false
    if ((part.index + 1 until next.index).any { part.chapter.blocks[it] != MarkerBlock }) return false
    // A block of several lines is a stanza. The page may tell two apart by an indent alone, which the card's verses use for wrapping.
    if ('\n' in part.block.text.text || '\n' in next.block.text.text) return false
    return part.block.spacingEm.second + next.block.spacingEm.first <= TightGapEm
}

/**
 * Plain text with its breaks as they are, never more than one blank line: a block's own text, or a whole quote
 * when its place in the book can't be read.
 */
internal fun quoteLines(text: String): List<QuoteLine> {
    var gap = false
    return buildList {
        for (line in text.trim().lines()) {
            if (line.isBlank()) { gap = true; continue }
            add(QuoteLine(line.trimEnd(), gapBefore = gap && isNotEmpty()))
            gap = false
        }
    }
}

internal fun List<QuoteLine>.asText(): String = buildString {
    this@asText.forEachIndexed { i, line ->
        if (i > 0) append(if (line.gapBefore) "\n\n" else "\n")
        append(line.text)
    }
}

/** [text], which is [asText] or as much of its start as fits, with each line's indent, [px] deep. */
internal fun List<QuoteLine>.indented(text: String, px: Int): CharSequence {
    if (all { it.indent == LineIndent.None }) return text
    val out = SpannableString(text)
    var at = 0
    forEachIndexed { i, line ->
        if (i > 0) at += if (line.gapBefore) 2 else 1
        if (at >= text.length) return out
        // A paragraph span has to end where the paragraph does, its line break included.
        val end = text.indexOf('\n', at).let { if (it < 0) text.length else it + 1 }
        when (line.indent) {
            LineIndent.None -> null
            LineIndent.First -> LeadingMarginSpan.Standard(px, 0)
            LineIndent.Rest -> LeadingMarginSpan.Standard(0, px)
        }?.let { out.setSpan(it, at, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        at += line.text.length
    }
    return out
}
