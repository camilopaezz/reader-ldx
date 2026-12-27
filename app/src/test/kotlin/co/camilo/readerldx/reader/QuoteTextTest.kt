package co.camilo.readerldx.reader

import co.camilo.readerldx.render.Anchor
import co.camilo.readerldx.render.ChapterParser
import co.camilo.readerldx.render.PageText
import co.camilo.readerldx.render.TextSpan
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which gaps and indents a quote card takes over from the book. */
class QuoteTextTest {
    private fun parse(body: String, css: String = "", index: Int = 0) = ChapterParser.parse(index, "c.xhtml", "<html><head><style>$css</style></head><body>$body</body></html>")
    private fun lines(body: String, css: String = "") = quoteLines(listOf(parse(body, css)), All)
    private fun indents(lines: List<QuoteLine>) = lines.map { it.indent }

    @Test fun versesInTheirOwnParagraphsAreSetLineByLine() {
        // As in the Tao Te Ching: no space between verses, and a hanging indent for the ones that wrap.
        val lines = lines("<p>One</p><p>Two</p><p>Three</p>", "p { margin: 0 0 0 4em; text-indent: -2em }")
        assertEquals("One\nTwo\nThree", lines.asText())
        assertEquals(List(3) { LineIndent.Rest }, indents(lines))
    }

    @Test fun aLittleSpaceBetweenVersesIsNotAGap() {
        assertEquals("One\nTwo", lines("<p>One</p><p>Two</p>", "p { margin: .2em 0; text-indent: 0 }").asText())
    }

    @Test fun stanzasKeepTheirGap() {
        val css = "p { margin: 0; text-indent: 0 } .last { margin-bottom: 1em }"
        assertEquals("One\nTwo\n\nThree\nFour", lines("<p>One</p><p class='last'>Two</p><p>Three</p><p>Four</p>", css).asText())
        // The same with line breaks: a paragraph for each stanza, or one for the whole poem.
        for (body in listOf("<p>One<br/>Two</p><p>Three<br/>Four</p>", "<p>One<br/>Two<br/><br/>Three<br/>Four</p>")) {
            val lines = lines(body)
            assertEquals("One\nTwo\n\nThree\nFour", lines.asText())
            assertEquals(List(4) { LineIndent.Rest }, indents(lines))
        }
    }

    @Test fun aStanzaOfOneLineIsVerseToo() {
        val css = "p { margin: 0; text-indent: 0 } .g { margin-top: 1em } .note { margin-top: 1em; margin-left: 2em }"
        val lines = lines("<h2>1</h2><p>One</p><p>Two</p><p class='g'>Three</p><p class='g'>Four</p><p>Five</p><p class='note'>A note</p>", css)
        assertEquals("1\n\nOne\nTwo\n\nThree\n\nFour\nFive\n\nA note", lines.asText())
        assertEquals(listOf(LineIndent.None) + List(5) { LineIndent.Rest } + LineIndent.None, indents(lines))
    }

    @Test fun proseIsToldApartByItsFirstLineOrItsGap() {
        val indented = lines("<p>One</p><p>Two</p><p>Three</p>")
        assertEquals("One\nTwo\nThree", indented.asText())
        assertEquals(listOf(LineIndent.None, LineIndent.First, LineIndent.First), indents(indented))
        val spaced = lines("<p>One</p><p>Two</p>", "p { margin: 1em 0; text-indent: 0 }")
        assertEquals("One\n\nTwo", spaced.asText())
        assertEquals(List(2) { LineIndent.None }, indents(spaced))
    }

    @Test fun headingsPicturesAndChaptersKeepAGap() {
        assertEquals("One\n\nTwo", lines("<h2>One</h2><p>Two</p>").asText())
        val flush = lines("<h2>One</h2><p>Two</p><p>Three</p>", "h2, p { margin: 0 } p { text-indent: 1.5em }")
        assertEquals("One\n\nTwo\nThree", flush.asText())
        assertEquals(listOf(LineIndent.None, LineIndent.None, LineIndent.First), indents(flush))
        assertEquals("One\n\nTwo", lines("<p>One</p><img src='a.png'/><p>Two</p>").asText())
        assertEquals("One\n\nTwo", lines("<p>One</p><hr/><p>Two</p>").asText())
        assertEquals("One\n\nTwo", quoteLines(listOf(parse("<p>One</p>"), parse("<p>Two</p>", index = 1)), All).asText())
    }

    @Test fun listItemsKeepTheirMarkers() {
        assertEquals("• One\n• Two", lines("<ul><li>One</li><li>Two</li></ul>").asText())
    }

    @Test fun onlyTheSelectedPartIsQuoted() {
        val chapter = parse("<p>One two</p><p>Three four</p>")
        val span = TextSpan(Anchor(0, 0, 4), Anchor(0, 1, 5))
        assertEquals("two\nThree", quoteLines(listOf(chapter), span).asText())
        // Copied and shared text keeps its blank line.
        assertEquals("two\n\nThree", PageText.text(listOf(chapter), span))
    }

    private companion object {
        val All = TextSpan(Anchor(0, 0, 0), Anchor(9, 0, 0))
    }
}
