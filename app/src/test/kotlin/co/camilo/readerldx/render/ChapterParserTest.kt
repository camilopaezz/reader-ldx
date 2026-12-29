package co.camilo.readerldx.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterParserTest {
    private fun parse(body: String, css: String = "") = ChapterParser.parse(0, "c.xhtml", "<html><head><style>$css</style></head><body>$body</body></html>")

    @Test fun collapsesWhitespaceLikeHtml() {
        val block = parse("<p>  Hello\n   <em>dear</em>   world  </p>").blocks.single() as TextBlock
        assertEquals("Hello dear world", block.text.text)
    }

    @Test fun headingCentredByCssDespiteJustifiedBody() {
        val chapter = parse(
            "<section><h2>V</h2><p>Within a short walk.</p></section>",
            "@charset \"utf-8\"; body{ text-align: justify } h1, h2{ text-align: center; margin-top: 3em }",
        )
        val heading = chapter.blocks[0] as TextBlock
        assertEquals(BlockKind.Heading2, heading.kind)
        assertEquals(BlockAlign.Center, heading.align)
        assertEquals(3f, heading.marginTopEm!!, 0.001f)
    }

    @Test fun conventionalIndentOnlyBetweenBodyParagraphs() {
        val blocks = parse("<h2>One</h2><p>First.</p><p>Second.</p>").blocks.map { it as TextBlock }
        assertFalse(blocks[1].conventionalIndent)
        assertTrue(blocks[2].conventionalIndent)
    }

    @Test fun publisherIndentAndDisplayNone() {
        val blocks = parse("<p class='a'>Shown.</p><p class='hidden'>Hidden.</p>", "p.a{ text-indent: 0 } .hidden{ display: none }").blocks
        assertEquals(1, blocks.size)
        assertEquals(0f, (blocks[0] as TextBlock).textIndentEm!!, 0.001f)
    }

    @Test fun selfClosedPageBreakDoesNotSwallowTheChapter() {
        // XHTML closes a span with "/>"; read as HTML, that span would stay open around everything after it.
        val blocks = parse("<section><span epub:type='pagebreak' id='pg_203' aria-label='203'/><h2>Bags</h2><p>In this chapter.</p><a id='x'/><p>More.</p></section>").blocks
        assertEquals(listOf("Bags", "In this chapter.", "More."), blocks.map { (it as TextBlock).text.text })
    }

    @Test fun pageBreakBeforeAndIds() {
        val chapter = parse("<p>a</p><div id='x' style='page-break-before: always'><p>b</p></div>")
        assertTrue((chapter.blocks[1] as TextBlock).pageBreakBefore)
        assertEquals(1, chapter.ids["x"])
    }

    @Test fun svgCoverBecomesImage() {
        val chapter = parse("<svg><image xlink:href='../images/cover.jpg'/></svg>")
        assertEquals("../images/cover.jpg", (chapter.blocks.single() as ImageBlock).src)
    }

    @Test fun listItemsGetMarkers() {
        val blocks = parse("<ol><li>One</li><li>Two</li></ol><ul><li>Dot</li></ul>").blocks.map { (it as TextBlock).text.text }
        assertEquals(listOf("1. One", "2. Two", "• Dot"), blocks)
    }

    /** Each block as its text, a paragraph's own marker in brackets before it. */
    private fun outline(body: String) = parse(body).blocks.map { b ->
        when (b) { is TextBlock -> b.marker?.let { "[$it]" }.orEmpty() + b.text.text; is ImageBlock -> b.src; MarkerBlock -> "marker"; RuleBlock -> "rule" }
    }

    @Test fun markerSharesTheLineOfAnItemsFirstParagraph() {
        // The marker keeps the block it had, so positions saved in later blocks still point at the same text.
        assertEquals(listOf("marker", "[• ]One", "marker", "[• ]Two"), outline("<ul><li><p>One</p></li>\n<li>\n<p>Two</p></li></ul>"))
        assertEquals(listOf("marker", "[1. ]One", "More", "marker", "[2. ]Two", "After"), outline("<ol><li><div><p>One</p></div><p>More</p></li><li><p>Two</p></li></ol><p>After</p>"))
    }

    @Test fun markerWithNoTextToJoinStandsAlone() {
        assertEquals(listOf("•", "x.png", "Caption"), outline("<ul><li><img src='x.png'/><p>Caption</p></li></ul>"))
        assertEquals(listOf("1.", "2. Two", "Three"), outline("<ol><li></li><li>Two</li></ol><p>Three</p>"))
        assertEquals(listOf("•", "• Inner"), outline("<ul><li><ul><li>Inner</li></ul></li></ul>"))
    }

    @Test fun looseItemKeepsItsPageBreakAndMargin() {
        val block = parse("<p>a</p><ul><li style='page-break-before: always; margin-top: 2em'><p>One</p></li></ul>").blocks.last() as TextBlock
        assertTrue(block.pageBreakBefore)
        assertEquals(2f, block.marginTopEm!!, 0.001f)
    }

    @Test fun orderedListsCountFromTheirStart() {
        assertEquals(listOf("5. Five", "6. Six"), outline("<ol start='5'><li>Five</li><li>Six</li></ol>"))
        assertEquals(listOf("marker", "[0. ]Zero"), outline("<ol start='0'><li><p>Zero</p></li></ol>"))
        assertEquals(listOf("1. One"), outline("<ol start='x'><li>One</li></ol>"))
    }

    @Test fun imageInsideStyledInlineSplitsTheParagraph() {
        val blocks = parse("<p><em>before<img src='x.png'/>after</em></p>").blocks
        assertEquals(listOf("before", "x.png", "after"), blocks.map { (it as? TextBlock)?.text?.text ?: (it as ImageBlock).src })
        assertTrue((blocks[2] as TextBlock).text.spanStyles.isNotEmpty())
    }

    @Test fun linksAreAnnotatedAndNoteCallsMarked() {
        val block = parse(
            "<p>Text<a id='r1' href='notes.xhtml#n1'><sup>[1]</sup></a> and <a href='ch2.xhtml'>the next chapter</a>, <a href='#x' epub:type='noteref'>see</a>, <a href='#y'>mix</a>.</p>",
        ).blocks.single() as TextBlock
        val links = block.text.getStringAnnotations(LinkTags.Link, 0, block.text.length).map { block.text.text.substring(it.start, it.end) to it.item }
        assertEquals(listOf("[1]" to "notes.xhtml#n1", "the next chapter" to "ch2.xhtml", "see" to "#x", "mix" to "#y"), links)
        val notes = block.text.getStringAnnotations(LinkTags.NoteRef, 0, block.text.length).map { block.text.text.substring(it.start, it.end) }
        assertEquals(listOf("[1]", "see"), notes)
    }

    @Test fun onlyMarkedOrRaisedNoteCallsAreSure() {
        val text = (parse(
            "<p>In <a href='#y'>1984</a> it<sup><a href='#a'>1</a></sup> was<a href='#b'><sup>[b]</sup></a> so<a href='#c' role='doc-noteref'>3</a>, <a href='#d' epub:type='noteref'>see</a>, x<sup>2</sup>, <a href='#e'>10<sup>2</sup></a>, <a href='#f'>[<sup>4</sup>]</a>.</p>",
        ).blocks.single() as TextBlock).text
        assertEquals(listOf("1", "[b]", "3", "see", "[4]"), text.getStringAnnotations(LinkTags.NoteCall, 0, text.length).map { text.text.substring(it.start, it.end) })
    }

    @Test fun noteTargetsCoverTheirBlocks() {
        val chapter = parse(
            "<p>Body.</p><aside id='fn1' epub:type='footnote'><p>First.</p><p>Second.</p></aside><p><a id='n2' href='#r2'>2</a> Inline target.</p>",
        )
        assertEquals(1..2, chapter.blocksOf("fn1"))
        assertTrue("fn1" in chapter.noteIds)
        assertEquals(3..3, chapter.blocksOf("n2"))
        assertFalse("n2" in chapter.noteIds)
    }

    @Test fun closesOnlyWhatXhtmlLeavesOpen() {
        fun closed(xhtml: String) = ChapterParser.closeSelfClosed(xhtml)
        assertEquals("<a id=\"x\"></a>text<br/><img src='a/b.png' />", closed("<a id=\"x\"/>text<br/><img src='a/b.png' />"))
        assertEquals("<a title=\"1/>2\" id=\"x\"></a><i></i>", closed("<a title=\"1/>2\" id=\"x\"/><i/>"))
        assertEquals("a /> b", closed("a /> b"))
        assertEquals("<p>plain</p>", closed("<p>plain</p>"))
    }

    @Test fun spacesCollapseButNonBreakingOnesStay() {
        fun text(body: String) = (ChapterParser.parse(0, "c.xhtml", "<html><body>$body</body></html>").blocks.single() as TextBlock).text.text
        assertEquals("one two three", text("<p>\n  one\n   two  three \n</p>"))
        assertEquals("one\u00A0\u00A0two\u00A0 x", text("<p>one\u00A0\u00A0two\u00A0 x</p>"))
        assertEquals("one two three", text("<p>one <em>two</em>\n<b> three</b></p>"))
        assertEquals("one\ntwo", text("<p>one<br/>\n  two</p>"))
    }
}
