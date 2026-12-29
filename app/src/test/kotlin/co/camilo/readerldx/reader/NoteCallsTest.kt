package co.camilo.readerldx.reader

import co.camilo.readerldx.render.Anchor
import co.camilo.readerldx.render.ChapterParser
import co.camilo.readerldx.render.PageText
import co.camilo.readerldx.render.TextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a quote card leaves out of the passage: the calls of notes that aren't on it. */
class NoteCallsTest {
    private fun parse(body: String, css: String = "") = ChapterParser.parse(0, "c.xhtml", "<html><head><style>$css</style></head><body>$body</body></html>")
    private fun lines(body: String, css: String = "") = quoteLines(listOf(parse(body, css)), All)
    private fun card(paragraph: String) = lines("<p>$paragraph</p>").asText()
    private fun call(n: Any) = "<a href='notes.xhtml#n$n'><sup>$n</sup></a>"

    @Test fun callsAreLeftOut() {
        assertEquals("The harbour was quiet.", card("The harbour${call(12)} was quiet.${call(13)}"))
        assertEquals("The harbour was quiet.", card("The harbour<sup><a href='#n1'>*</a></sup> was quiet."))
        // Marked by the book, whatever they look like.
        assertEquals("The harbour was quiet.", card("The harbour<a href='#n1' epub:type='noteref'>1</a> was quiet<a href='#n2' role='doc-noteref'> (note)</a>."))
    }

    @Test fun otherLinksAndSuperscriptsStay() {
        assertEquals("It was in 1984, on page 12.", card("It was in <a href='#y'>1984</a>, on page <a href='#p12'>12</a>."))
        assertEquals("The 12th, see chapter two.", card("The <a href='#d'>12<sup>th</sup></a>, see <a href='#c2'>chapter two</a>."))
        assertEquals("x2 on the 1st of May3.", card("x<sup>2</sup> on the 1<sup>st</sup> of May<sup>3</sup>."))
    }

    private fun plain(n: Any, target: String = "Footnote_${n}_$n") = "<a href='c.xhtml#$target'>[$n]</a>"

    @Test fun bracketedLinksAreLeftOut() {
        // As Project Gutenberg has them: neither marked nor raised.
        assertEquals("The harbour was quiet.", card("The harbour${plain(7)} was quiet.${plain(128)}"))
        assertEquals("brackets around the link", "The harbour, was quiet.", card("The harbour,[<a href='#chap01fn1'>1</a>] was quiet.[ <a href='#chap01fn2'>2</a> ]"))
        assertEquals("symbols", "The harbour was quiet.", card("The harbour${plain("*", "x")} was quiet.[<a href='#y'>†</a>]"))
        assertEquals("letters whose link names a note", "The harbour was quiet.", card("The harbour${plain("A")} was[<a href='#fn-b'>b</a>] quiet.${plain("iv")}"))
        assertEquals("neighbours", "One, two three four.", card("One${plain(1)}${plain(2)}, two${plain(3)}, ${plain(4)} three[<a href='#n5'>5</a>, <a href='#n6'>6</a>] four${plain(7)}${call(8)}."))
        assertEquals("a space in the link", "One two\u00a0three", card("One<a href='#n1'> [1]</a> two<a href='#n2'>\u00a0[2]\u00a0</a>three"))
        assertEquals("as Word names them", "One two", card("One<a href='#_edn1'>[i]</a> two<a href='#_ftn1000'>[1000]</a>"))
        assertEquals("a note called again", "One\n\n[1] Note.\n\nTwo", lines("<p>One${plain(1)}</p><p id='Footnote_1_1'><a href='#FNanchor_1_1'>[1]</a> Note.</p><p>Two${plain(1)}</p>", "p { margin: 1em 0; text-indent: 0 }").asText())
        assertEquals("after a year", "in 1857.", card("in 1857${plain(3)}."))
        assertEquals("after a stage direction", "[Exit Faust.]", card("[Exit Faust.]${plain(3)}"))
        assertEquals("verse", "One\nTwo", card("One${plain(1)}<br/>Two ${plain(2)}"))
        assertEquals("calls alone stay", "[7]", card(plain(7)))
        assertEquals("One[7] two", PageText.text(listOf(parse("<p>One${plain(7)} two</p>")), All))
    }

    @Test fun otherBracketsStay() {
        for (text in listOf(
            "One [7] two", "One [T]he two [sic]", "One <a href='#Footnote_1'>[T]he</a> two", "One <a href='#Footnote_1'>[T]</a>he two", "One <a href='#Footnote_1'>[sic]</a> two",
            "One <a href='#i1'>[Illustration]</a> two", "One <a href='#p7'>[Pg 7]</a> two", "One [see <a href='#n7'>7</a>] two", "One <a href='#c7'>see [7]</a> two",
            "Is <a href='#x'>[I]</a> or <a href='#x'>[a]</a> or <a href='#x'>[mild]</a> two", "In <a href='#y'>1984</a> and (<a href='#y'>7</a>) two",
        )) assertEquals(text.replace(Regex("<[^>]*>"), ""), card(text))
    }

    @Test fun aBracketedYearStaysUnlessItsLinkNamesANote() {
        assertEquals("Orwell [1984] and [1949].", card("Orwell <a href='#orwell1984'>[1984]</a> and [<a href='notes.xhtml#y'>1949</a>]."))
        assertEquals("from common use; it is", card("from common use${plain(1000)}; it is"))
    }

    @Test fun aNotesOwnNumberStays() {
        fun note(n: Int, text: String) = "<p id='Footnote_${n}_$n'><a href='c.xhtml#FNanchor_${n}_$n'>[$n]</a> $text</p>"
        val body = "<p id='r1'>One<a id='FNanchor_1_1'></a>${plain(1)} two.</p>" + note(1, "The note.") + note(2, "See${plain(3)} another.") +
            "<p>[<a href='other.xhtml#fn3text'>3</a>] Around.</p><p><a href='other.xhtml#r4'>[4]</a><br/>On its own.</p><p>End<br/><a href='other.xhtml#r5'>[5]</a> below.</p>" +
            "<p><a href='other.xhtml#r6'>[6]</a>, <a href='other.xhtml#r7'>[7]</a> Shared.</p><ol><li><a href='other.xhtml#r8'>[8]</a> Listed.</li></ol><p>Back. <a href='#r1'>[1]</a></p>" +
            listOf("fnref-9", "footnote-ref-9", "_ftnref9", "FNanchor_9_9", "chap01fn9text").joinToString("") { "<p>To $it. <a href='other.xhtml#$it'>[9]</a></p>" }
        val chapter = parse(body, "p { margin: 0; text-indent: 0 }")
        val card = quoteLines(listOf(chapter), All).asText()
        for (kept in listOf("One two.", "[1] The note.", "[2] See another.", "[3] Around.", "[4]\nOn its own.", "End\n[5] below.", "[6], [7] Shared.", "1. [8] Listed.", "Back. [1]", "To fnref-9. [9]", "To footnote-ref-9. [9]", "To _ftnref9. [9]", "To FNanchor_9_9. [9]", "To chap01fn9text. [9]")) assertTrue("$kept in $card", kept in card)
        assertEquals("the note alone", "[1] The note.", quoteLines(listOf(chapter), TextSpan(Anchor(0, 1, 0), Anchor(0, 1, 13))).asText())
        // The selection may start at a call: it isn't the paragraph's start.
        assertEquals("two.", quoteLines(listOf(chapter), TextSpan(Anchor(0, 0, 3), Anchor(0, 0, 11))).asText())
    }

    @Test fun aNoteInsideThePassageStays() {
        val css = "p, aside { margin: 1em 0; text-indent: 0 }"
        assertEquals("One\n\nThe note.\n\nTwo", lines("<p>One${call(1)}</p><aside id='n1' epub:type='footnote'><p>The note.</p></aside><p>Two</p>", css).asText())
    }

    @Test fun neighboursGoTogether() {
        for (between in listOf("", ",", ", ", " ", "; ", "–", "<sup>,</sup>")) assertEquals("between '$between'", "One, two.", card("One${call(1)}$between${call(2)}$between${call(3)}, two."))
        assertEquals("One two.", card("One<sup>[<a href='#n1'>1</a>]</sup> two."))
        assertEquals("One two.", card("One<sup>(<a href='#n1'>1</a>, <a href='#n2'>2</a>)</sup> two."))
        assertEquals("a word between them keeps its commas", "One, two, three", card("One${call(1)}, two${call(2)}, three"))
    }

    @Test fun spacesCloseOverACall() {
        assertEquals("word next", card("word${call(1)} next"))
        assertEquals("word next", card("word ${call(1)} next"))
        assertEquals("word next", card("word ${call(1)}next"))
        for (after in listOf(".", ",", ";", ":", "!", "?", "…", ")", "”", "\"", "—so")) assertEquals("word$after", card("word ${call(1)}$after"))
        assertEquals("word.", card("word ${call(1)} ."))
        assertEquals("word", card("word ${call(1)}"))
        assertEquals("one\ntwo", card("one ${call(1)}<br/>${call(2)} two"))
        assertEquals("word \"next\"", card("word ${call(1)} \"next\""))
        assertEquals("“In the beginning", card("“${call(1)} In the beginning"))
        assertEquals("„Wort“ weiter", card("„Wort“${call(1)} weiter"))
        assertEquals("he said, “Let there", card("he said, ${call(2)}“Let there"))
        assertEquals("he said, “‘Let there", card("he said, ${call(2)}“‘Let there"))
        assertEquals("sagte: »Los«", card("sagte: ${call(1)}»Los«"))
        assertEquals("sagte: »Los«", card("sagte: ${call(1)} »Los«"))
        assertEquals("dijo: “¿Dónde?”", card("dijo: ${call(1)}“¿Dónde?”"))
        assertEquals("he said, “Let there", card("he said, ${call(1)}“${call(2)}Let there"))
        assertEquals("كلمة، ثم", card("كلمة ${call(1)}، ثم"))
        // French has spaces inside its quotes, and before its marks.
        for (space in listOf(" ", "\u00a0")) assertEquals("«${space}mot${space}» suite", card("«${space}mot${space}»${call(1)} suite"))
        assertEquals("«\u00a0mot\u00a0»", card("«\u00a0${call(1)}mot ${call(2)}\u00a0»"))
        assertEquals("mot ! « mot » suite", card("mot ${call(1)} ! « mot ${call(2)} » suite"))
        assertEquals("word … next", card("word${call(1)} … next"))
        assertEquals("«\u00a0mot", card("«${call(1)}\u00a0mot"))
        assertEquals("mot\u00a0!", card("mot${call(1)}\u00a0!"))
        assertEquals("mot\u00a0!", card("mot ${call(1)}\u00a0!"))
    }

    @Test fun spacesStayBeforeAnOpeningQuoteOrASpacedEllipsis() {
        assertEquals("wrote, “[T]he", card("wrote, ${call(1)}“[T]he"))
        assertEquals("wrote, “…and", card("wrote, ${call(1)}“…and"))
        assertEquals("the end”[sic]", card("the end ${call(1)}”[sic]"))
        assertEquals("replied . . . and", card("replied${call(1)} . . . and"))
        assertEquals("replied . . . and", card("replied ${call(1)}. . . and"))
        assertEquals("replied. . . and", card("replied${call(1)}. . . and"))
    }

    @Test fun theOnlySpaceMayBeBetweenTwoCalls() {
        assertEquals("word. Next", card("word.${call(1)} ${call(2)}Next"))
        assertEquals("word next", card("word${call(1)}, ${call(2)}next"))
        assertEquals("One, two", card("One${call(1)} ${call(2)}, two"))
    }

    @Test fun callsAloneStay() {
        assertEquals("1", card(call(1)))
        assertEquals("1, 2", card("${call(1)}, ${call(2)}"))
    }

    @Test fun aPassageMayStartOrEndInsideACall() {
        val chapter = parse("<p>One${call("[12]")} two${call(34)}, three</p>")
        val text = "One[12] two34, three"
        assertEquals(text, PageText.text(listOf(chapter), All))
        fun card(from: Int, to: Int) = quoteLines(listOf(chapter), TextSpan(Anchor(0, 0, from), Anchor(0, 0, to))).asText()
        assertEquals("One", card(0, 5))
        assertEquals("two", card(5, 12))
        assertEquals(", three", card(12, text.length))
        assertEquals("nothing else is selected", "12", card(4, 6))
        // Between two calls, the comma belongs to them.
        val run = parse("<p>One${call(1)},${call(2)} two</p>")
        assertEquals("two", quoteLines(listOf(run), TextSpan(Anchor(0, 0, 4), Anchor(0, 0, 10))).asText())
        assertEquals("One", quoteLines(listOf(run), TextSpan(Anchor(0, 0, 0), Anchor(0, 0, 5))).asText())
    }

    @Test fun linesGapsAndIndentsStay() {
        fun shape(lines: List<QuoteLine>) = lines.map { it.gapBefore to it.indent }
        for ((css, body) in listOf(
            "p { margin: 0 0 0 4em; text-indent: -2em }" to "<p>One#</p><p>Two#</p><p>Three</p>",
            "" to "<p>One#<br/>Two<br/><br/>#Three<br/>Four</p>",
            "" to "<p>One#</p><p>#Two</p><p>Three</p>",
            "p { margin: 1em 0; text-indent: 0 }" to "<h2>One#</h2><p>Two</p><p>Three#</p>",
            "" to "<ol><li>One#</li><li>#Two</li></ol>",
        )) {
            val plain = lines(body.replace("#", ""), css)
            val called = lines(body.replace("#", call(1)), css)
            assertEquals(plain.asText(), called.asText())
            assertEquals(shape(plain), shape(called))
        }
        // A line with nothing but a call goes, without a gap in its place.
        val verses = "p { margin: 0; text-indent: 0 }"
        assertEquals("One\nTwo", lines("<p>One</p><p>${call(1)}</p><p>Two</p>", verses).asText())
        assertEquals("One\nTwo", lines("<p>One<br/>${call(1)}<br/>Two</p>").asText())
        assertEquals("One\n\nTwo", lines("<p>One</p><p style='margin-top: 1em'>${call(1)}</p><p>Two</p>", verses).asText())
        // The line that comes first then starts at the edge, as a first line does.
        val first = lines("<p>${call(1)}</p><p>One</p><p>Two</p>")
        assertEquals("One\nTwo", first.asText())
        assertEquals(listOf(LineIndent.None, LineIndent.First), first.map { it.indent })
    }

    @Test fun copiedAndSharedTextKeepsItsCalls() {
        assertEquals("One1 two.\n\nThree2", PageText.text(listOf(parse("<p>One${call(1)} two.</p><p>Three${call(2)}</p>")), All))
    }

    private companion object {
        val All = TextSpan(Anchor(0, 0, 0), Anchor(9, 0, 0))
    }
}
