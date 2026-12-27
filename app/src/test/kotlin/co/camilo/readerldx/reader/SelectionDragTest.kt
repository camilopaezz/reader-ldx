package co.camilo.readerldx.reader

import co.camilo.readerldx.reader.SelectionDrag.Move
import co.camilo.readerldx.render.Anchor
import co.camilo.readerldx.render.ChapterParser
import co.camilo.readerldx.render.Page
import co.camilo.readerldx.render.PageText
import co.camilo.readerldx.render.TextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionDragTest {
    private fun chapter(index: Int) = ChapterParser.parse(index, "c$index.xhtml", "<html><body><p>One two three</p><p>Four five six</p><p>* * *</p></body></html>")
    private val chapter = chapter(1)
    private fun at(block: Int, char: Int, chapter: Int = 1) = Anchor(chapter, block, char)
    private fun handle(at: Anchor) = SelectionDrag(TextSpan(at, at), 50f, 100f, 10f)
    private fun SelectionDrag.to(at: Anchor) = reach(at, PageText.wordAt(chapter(at.chapter), at))

    @Test fun theOtherEndStaysPutHoweverFarTheFingerGoes() {
        val end = handle(at(0, 4))
        assertEquals(TextSpan(at(0, 4), at(0, 13)), end.to(at(0, 9)))
        assertEquals(TextSpan(at(0, 4), at(1, 4, 5)), end.to(at(1, 1, 5)))
        // Dragged past the fixed end and back again: it is still the same one.
        assertEquals(TextSpan(at(1, 5, 0), at(0, 4)), end.to(at(1, 6, 0)))
        assertEquals(TextSpan(at(0, 4), at(0, 7)), end.to(at(0, 5)))
        val start = handle(at(1, 9))
        assertEquals(TextSpan(at(0, 0, 0), at(1, 9)), start.to(at(0, 1, 0)))
    }

    @Test fun aHandleAgainstTheOtherKeepsAWord() {
        assertEquals(TextSpan(at(1, 5), at(1, 9)), handle(at(1, 9)).to(at(1, 9)))
        assertEquals(TextSpan(at(0, 4), at(0, 7)), handle(at(0, 4)).to(at(0, 4)))
    }

    @Test fun aLongPressKeepsItsWordInBothDirections() {
        val drag = SelectionDrag(TextSpan(at(0, 4), at(0, 7)), 50f, 100f, 10f)
        assertEquals(TextSpan(at(0, 4), at(0, 7)), drag.to(at(0, 5)))
        assertEquals(TextSpan(at(0, 0), at(0, 7)), drag.to(at(0, 1)))
        assertEquals(TextSpan(at(0, 4), at(0, 13)), drag.to(at(0, 9)))
    }

    @Test fun anEndDroppedAfterTheLastWordTakesThePunctuation() {
        val chapter = ChapterParser.parse(1, "c.xhtml", "<html><body><p>One two.</p><p>Three</p></body></html>")
        val after = at(0, 8)
        val word = PageText.wordAt(chapter, after)
        assertEquals(TextSpan(at(0, 7), after), word)
        // The start stays on the page that shows the paragraph, though the other end is on the next one.
        val span = handle(at(1, 5)).reach(after, word)!!
        assertEquals(TextSpan(at(0, 7), at(1, 5)), span)
        assertTrue(PageText.startsOn(Page(1, emptyList(), at(0, 0), after, 0), span))
        assertEquals(TextSpan(at(0, 0), after), handle(at(0, 0)).reach(after, word))
    }

    @Test fun aHoldTurnsOnePageUntilTheFingerComesBack() {
        val drag = handle(at(0, 0))
        assertEquals(Move.Extend, drag.move(99f))
        assertEquals(Move.Hold, drag.move(101f))
        assertEquals(1, drag.edge)
        drag.turned()
        assertEquals(Move.Rest, drag.move(140f))
        // A finger trembling across the edge turns nothing, though the selection follows it.
        assertEquals(Move.Extend, drag.move(98f))
        assertEquals(Move.Extend, drag.move(101f))
        assertEquals(Move.Extend, drag.move(85f))
        assertEquals(Move.Hold, drag.move(101f))
        assertEquals(Move.Extend, drag.move(50f))
        assertEquals(Move.Hold, drag.move(-1f))
        assertEquals(-1, drag.edge)
    }

    @Test fun withNoPageToTurnToTheSelectionKeepsFollowing() {
        val drag = handle(at(0, 0))
        assertEquals(Move.Hold, drag.move(101f))
        drag.turned()
        drag.stayed()
        assertEquals(Move.Extend, drag.move(102f))
    }

    @Test fun aDragThatBeginsInTheMarginTurnsNothingAtFirst() {
        val drag = SelectionDrag(TextSpan(at(0, 0), at(0, 3)), 120f, 100f, 10f)
        assertEquals(Move.Extend, drag.move(121f))
        assertEquals(Move.Extend, drag.move(80f))
        assertEquals(Move.Hold, drag.move(121f))
    }

    @Test fun talkBackMovesAnEndAWordAtATime() {
        val span = TextSpan(at(0, 4), at(0, 13))
        fun step(moveEnd: Boolean, forward: Boolean, from: TextSpan = span) = SelectionDrag.step(chapter, from, moveEnd, forward)
        assertEquals(at(1, 4), step(moveEnd = true, forward = true)!!.end)
        assertEquals(at(0, 7), step(moveEnd = true, forward = false)!!.end)
        assertEquals(at(0, 8), step(moveEnd = false, forward = true)!!.start)
        assertEquals(at(0, 0), step(moveEnd = false, forward = false)!!.start)
        // Never past the other end, nor out of the chapter.
        assertNull(step(moveEnd = true, forward = false, TextSpan(at(0, 4), at(0, 7))))
        assertNull(step(moveEnd = false, forward = true, TextSpan(at(0, 4), at(0, 7))))
        assertNull(step(moveEnd = true, forward = true, TextSpan(at(0, 4), at(1, 13))))
    }

    @Test fun eachPageKnowsWhichEndsItHolds() {
        fun page(from: Anchor, to: Anchor) = Page(1, emptyList(), from, to, 0)
        val pages = listOf(page(at(0, 0), at(0, 8)), page(at(0, 8), at(1, 5)), page(at(1, 5), at(2, 5)))
        val span = TextSpan(at(0, 4), at(1, 9))
        assertEquals(listOf(true, false, false), pages.map { PageText.startsOn(it, span) })
        assertEquals(listOf(false, false, true), pages.map { PageText.endsOn(it, span) })
        // Ends that fall on a page break belong to the page that shows the text.
        val whole = TextSpan(at(0, 8), at(1, 5))
        assertEquals(listOf(false, true, false), pages.map { PageText.startsOn(it, whole) })
        assertEquals(listOf(false, true, false), pages.map { PageText.endsOn(it, whole) })
    }

    @Test fun aPassageReadsOnIntoTheNextChapter() {
        val span = TextSpan(at(1, 5), at(0, 3, 2))
        assertEquals("five six\n\n* * *\n\nOne", PageText.text(listOf(chapter, chapter(2)), span))
        assertTrue(at(2, 0) in span)
        assertFalse(at(0, 3, 2) in span)
    }
}
