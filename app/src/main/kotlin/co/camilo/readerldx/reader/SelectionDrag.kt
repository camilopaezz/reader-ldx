package co.camilo.readerldx.reader

import co.camilo.readerldx.render.Anchor
import co.camilo.readerldx.render.Chapter
import co.camilo.readerldx.render.PageText
import co.camilo.readerldx.render.TextSpan

/**
 * One finger moving one end of a selection, over as many pages as it takes. [pivot] is what stays selected wherever
 * the finger goes: the word a long press began on, or, for a handle, the empty span at the other end. Heights are
 * within the page's text area, [height] tall; past either side of it is the edge, where holding turns the page.
 *
 * A hold turns one page. To turn another, the finger first comes back [rearm] over the text, so a finger left at
 * the edge can't run through the book. A drag that begins past the edge has to do the same before its first turn.
 */
internal class SelectionDrag(private val pivot: TextSpan, y: Float, private val height: Float, private val rearm: Float) {
    enum class Move {
        /** Over the text: the selection follows. */
        Extend,
        /** Past the edge: the selection follows, and the page turns if the finger stays. */
        Hold,
        /** Still past the edge after a turn: the selection waits at the new page's first word. */
        Rest,
    }

    /** 1 past the last line, -1 above the first, 0 over the text. */
    var edge = edgeAt(y)
        private set
    private var armed = edge == 0
    private var justTurned = false

    private fun edgeAt(y: Float) = if (y < 0f) -1 else if (y > height) 1 else 0

    fun move(y: Float): Move {
        val before = edge
        edge = edgeAt(y)
        if (edge == 0) {
            justTurned = false
            if (y >= rearm && y <= height - rearm) armed = true
            return Move.Extend
        }
        // Straight from one edge to the other: a new hold, though the text in between was never reported.
        if (before == -edge) { armed = true; justTurned = false; return Move.Extend }
        return if (armed) Move.Hold else if (justTurned) Move.Rest else Move.Extend
    }

    fun turned() { armed = false; justTurned = true }

    /** There was no page to turn to: the selection goes on following the finger. */
    fun stayed() { justTurned = false }

    /** The selection once the finger is at [hit], in or beside [word]. Null when it would hold nothing. */
    fun reach(hit: Anchor, word: TextSpan): TextSpan? = when {
        hit < pivot.start -> TextSpan(word.start, pivot.end)
        word.end > pivot.end -> TextSpan(pivot.start, word.end)
        !pivot.isEmpty -> pivot
        // A handle brought up against the other end keeps the last word.
        else -> TextSpan(minOf(word.start, pivot.start), pivot.end)
    }.takeUnless { it.isEmpty }

    companion object {
        /** [span] with one end moved a word on or back within [chapter]; null when there is no word that way or the other end is reached. */
        fun step(chapter: Chapter, span: TextSpan, moveEnd: Boolean, forward: Boolean): TextSpan? {
            val next = if (moveEnd) {
                val end = if (forward) PageText.nextWord(chapter, span.end)?.end
                else PageText.previousWord(chapter, span.end)?.let { PageText.previousWord(chapter, it.start) }?.end
                TextSpan(span.start, end ?: return null)
            } else {
                val start = if (forward) PageText.nextWord(chapter, span.start)?.let { PageText.nextWord(chapter, it.end) }?.start
                else PageText.previousWord(chapter, span.start)?.start
                TextSpan(start ?: return null, span.end)
            }
            return next.takeUnless { it.isEmpty }
        }
    }
}
