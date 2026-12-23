package co.camilo.readerldx.render

import org.junit.Assert.assertEquals
import org.junit.Test

class BackMatterTest {
    private fun span(from: Int, to: Int, block: Int = 0) = TextSpan(Anchor(from, block, 0), Anchor(to, 0, 0))
    private fun declared(chapter: Int, type: String, block: Int = 0) = BackMatter.Declared(Anchor(chapter, block, 0), setOf(type))
    private fun plain(count: Int) = List(count) { emptySet<String>() }

    @Test fun readsLandmarksButNotTheContents() {
        val nav = """<html xmlns:epub="http://www.idpf.org/2007/ops"><body>
            <nav epub:type="toc"><ol><li><a href="index.xhtml">Index</a></li></ol></nav>
            <nav epub:type="landmarks" hidden=""><ol><li><a epub:type="bodymatter" href="c1.xhtml">Start</a></li><li><a epub:type="backmatter endnotes" href="n.xhtml#a">Notes</a></li></ol></nav></body></html>"""
        assertEquals(
            listOf(BackMatter.Reference("c1.xhtml", setOf("bodymatter")), BackMatter.Reference("n.xhtml#a", setOf("backmatter", "endnotes"))),
            BackMatter.landmarks(nav),
        )
    }

    @Test fun readsTheGuide() {
        val opf = """<package xmlns="http://www.idpf.org/2007/opf"><guide><reference type="text" href="c1.html"/><reference type="notes" href="n.html"/><reference type="other.index" href="i.html"/></guide></package>"""
        assertEquals(listOf("text", "notes", "index"), BackMatter.guide(opf).map { it.types.single() })
    }

    @Test fun readsTheTypeOfAChapterFile() {
        assertEquals(setOf("endnotes"), BackMatter.chapterTypes("""<html><body class="x" epub:type="endnotes"><section epub:type="chapter">"""))
        assertEquals(setOf("index"), BackMatter.chapterTypes("""<body>\n<!-- made by a tool -->\n<div class="page"><section id="i" epub:type="index"><h2>Index</h2>""".replace("\\n", "\n")))
        // Notes at the foot of a chapter don't make the chapter back matter.
        assertEquals(setOf("chapter"), BackMatter.chapterTypes("""<body><section epub:type="chapter"><p>a</p><section epub:type="endnotes">"""))
        assertEquals(emptySet<String>(), BackMatter.chapterTypes("""<body><h2>Endnotes</h2><section epub:type="endnotes">"""))
    }

    @Test fun nothingDeclaredIsNoBackMatter() = assertEquals(emptyList<TextSpan>(), BackMatter.spans(plain(5), listOf(declared(0, "text"), declared(1, "bodymatter"))))

    @Test fun aPartCoversItsFile() {
        assertEquals(listOf(span(3, 4)), BackMatter.spans(plain(6), listOf(declared(3, "notes"))))
        assertEquals(listOf(span(2, 3, block = 40)), BackMatter.spans(plain(3), listOf(declared(2, "endnotes", block = 40))))
        assertEquals(listOf(span(1, 2), span(2, 3)), BackMatter.spans(listOf(setOf("bodymatter"), setOf("glossary"), setOf("index")), emptyList()))
    }

    /** Books file a conclusion or an afterword under these; that is still the book to its reader. */
    @Test fun generalLabelsAreNotBackMatter() {
        val conclusion = BackMatter.chapterTypes("""<body epub:type="backmatter"><section epub:type="backmatter"><h2>Conclusion</h2>""")
        val index = BackMatter.chapterTypes("""<body epub:type="backmatter"><section epub:type="index"><h2>Index</h2>""")
        assertEquals(setOf("index"), index)
        assertEquals(setOf("index"), BackMatter.chapterTypes("""<body epub:type="backmatter index"><h2>Index</h2>"""))
        val places = listOf(declared(1, "backmatter"), declared(1, "appendix"))
        assertEquals(listOf(span(2, 3)), BackMatter.spans(listOf(setOf("chapter"), conclusion, index), places))
    }

    @Test fun charsLeftStopAtTheEndOfTheBody() {
        val pages = listOf(0, 0, 1, 2, 2, 3).mapIndexed { i, chapter -> Page(chapter, emptyList(), Anchor(chapter, i, 0), Anchor(chapter, i + 1, 0), 100) }
        assertEquals(550, BackMatter.charsLeft(pages, 0, emptyList()))
        assertEquals(250, BackMatter.charsLeft(pages, 0, listOf(span(2, 4))))
        assertEquals(50, BackMatter.charsLeft(pages, 2, listOf(span(2, 4))))
        // Reading the notes themselves, what is left is the rest of the book.
        assertEquals(250, BackMatter.charsLeft(pages, 3, listOf(span(2, 4))))
    }
}
