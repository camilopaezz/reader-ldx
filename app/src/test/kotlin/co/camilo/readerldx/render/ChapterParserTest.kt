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

    @Test fun imageInsideStyledInlineSplitsTheParagraph() {
        val blocks = parse("<p><em>before<img src='x.png'/>after</em></p>").blocks
        assertEquals(listOf("before", "x.png", "after"), blocks.map { (it as? TextBlock)?.text?.text ?: (it as ImageBlock).src })
        assertTrue((blocks[2] as TextBlock).text.spanStyles.isNotEmpty())
    }
}
