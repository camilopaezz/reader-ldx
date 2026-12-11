package co.camilo.readerldx.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpdsTest {
    private val atom = """
        <?xml version="1.0" encoding="utf-8"?>
        <feed xmlns="http://www.w3.org/2005/Atom" xmlns:opds="http://opds-spec.org/2010/catalog" xmlns:thr="http://purl.org/syndication/thread/1.0">
          <id>root</id><title>My Library</title>
          <link rel="search" type="application/opensearchdescription+xml" href="/opds/search.xml"/>
          <link rel="next" type="application/atom+xml;profile=opds-catalog" href="?page=2"/>
          <entry>
            <title>Popular</title><id>popular</id>
            <content type="text">Most downloaded</content>
            <link type="image/png" rel="http://opds-spec.org/image/thumbnail" href="data:image/png;base64,AAAA"/>
            <link type="application/atom+xml;profile=opds-catalog;kind=acquisition" rel="subsection" href="/opds/popular" thr:count="12"/>
          </entry>
          <entry>
            <title>Dune</title><id>urn:uuid:1</id>
            <author><name>Frank Herbert</name></author>
            <summary type="html">&lt;p&gt;Spice &amp;amp; sand&lt;/p&gt;</summary>
            <link rel="http://opds-spec.org/image" href="/covers/1.jpg" type="image/jpeg"/>
            <link rel="http://opds-spec.org/image/thumbnail" href="/covers/1-t.jpg" type="image/jpeg"/>
            <link rel="http://opds-spec.org/acquisition" href="/books/1.pdf" type="application/pdf"/>
            <link rel="http://opds-spec.org/acquisition/open-access" href="/books/1.epub" type="application/epub+zip"/>
          </entry>
        </feed>
    """.trimIndent()

    @Test fun atomFeedSplitsFoldersFromBooks() {
        val feed = Opds.parse(atom, "https://lib.example/opds/")
        assertEquals("My Library", feed.title)
        val section = feed.sections.single()
        val folder = section.navigation.single()
        assertEquals("Popular", folder.title)
        assertEquals("https://lib.example/opds/popular", folder.href)
        assertEquals(12, folder.count)
        assertEquals("Most downloaded", folder.summary)
        val book = section.publications.single()
        assertEquals("Dune", book.title)
        assertEquals(listOf("Frank Herbert"), book.authors)
        assertEquals("https://lib.example/covers/1.jpg", book.cover)
        assertEquals("https://lib.example/covers/1-t.jpg", book.thumbnail)
        assertEquals("https://lib.example/books/1.epub", book.epub?.href)
        assertEquals("Spice & sand", Opds.plainText(book.summary!!))
        assertEquals("https://lib.example/opds/?page=2", feed.next)
        assertEquals("https://lib.example/opds/search.xml", feed.search?.description)
        assertNull(feed.search?.template)
    }

    @Test fun prefixedAtomElementsParse() {
        val xml = """<atom:feed xmlns:atom="http://www.w3.org/2005/Atom"><atom:title>T</atom:title>
            <atom:entry><atom:title>A</atom:title><atom:link rel="subsection" type="application/atom+xml" href="a"/></atom:entry></atom:feed>"""
        val feed = Opds.parse(xml, "http://h/x/")
        assertEquals("T", feed.title)
        assertEquals("http://h/x/a", feed.sections.single().navigation.single().href)
    }

    @Test fun openSearchDescriptionPrefersAtomTemplate() {
        val osd = """<OpenSearchDescription xmlns="http://a9.com/-/spec/opensearch/1.1/">
            <Url type="text/html" template="/search?q={searchTerms}"/>
            <Url type="application/atom+xml;profile=opds-catalog" template="/opds/search/{searchTerms}"/></OpenSearchDescription>"""
        assertEquals("https://lib.example/opds/search/{searchTerms}", Opds.parseOpenSearch(osd, "https://lib.example/osd.xml"))
    }

    @Test fun templatesFillAndDropOptionalParameters() {
        assertEquals("https://h/s?q=war%20%26%20peace", Opds.fillTemplate("https://h/s?q={searchTerms}&start={startPage?}", "war & peace").removeSuffix("&start="))
        assertEquals("https://h/opds/v2/search?query=dune", Opds.fillTemplate("https://h/opds/v2/search{?query}", "dune"))
        assertEquals("https://h/s?a=1&query=dune", Opds.fillTemplate("https://h/s?a=1{&query}", "dune"))
        assertEquals("https://h/s?query=dune", Opds.fillTemplate("https://h/s{?query,page}", "dune"))
    }

    @Test fun opds2FeedWithGroups() {
        val json = """
        {
          "metadata": {"title": "Komga"},
          "links": [
            {"rel": "self", "href": "/opds/v2/catalog", "type": "application/opds+json"},
            {"rel": "search", "href": "/opds/v2/series{?query}", "type": "application/opds+json", "templated": true},
            {"rel": "next", "href": "/opds/v2/catalog?page=1"}
          ],
          "navigation": [{"href": "/opds/v2/libraries", "title": "Libraries", "type": "application/opds+json"}],
          "groups": [
            {
              "metadata": {"title": "Keep reading"},
              "links": [{"rel": "self", "href": "/opds/v2/books/ondeck"}],
              "publications": [{
                "metadata": {"title": {"en": "Emma"}, "identifier": "urn:isbn:1", "contributor": ["Jane Austen"], "description": "A novel"},
                "links": [{"rel": "http://opds-spec.org/acquisition", "href": "/api/v1/books/1/file", "type": "application/epub+zip"}],
                "images": [{"href": "/t.jpg", "height": 300}, {"href": "/c.jpg", "height": 1200}]
              }]
            },
            {"metadata": {"title": "Empty"}, "publications": []}
          ]
        }
        """.trimIndent()
        val feed = Opds.parse(json, "https://k.example/opds/v2/catalog", "application/opds+json")
        assertEquals("Komga", feed.title)
        assertEquals(2, feed.sections.size)
        assertEquals("https://k.example/opds/v2/libraries", feed.sections[0].navigation.single().href)
        val group = feed.sections[1]
        assertEquals("Keep reading", group.title)
        assertEquals("https://k.example/opds/v2/books/ondeck", group.more)
        val book = group.publications.single()
        assertEquals("Emma", book.title)
        assertEquals(listOf("Jane Austen"), book.authors)
        assertEquals("https://k.example/c.jpg", book.cover)
        assertEquals("https://k.example/t.jpg", book.thumbnail)
        assertEquals("https://k.example/api/v1/books/1/file", book.epub?.href)
        assertEquals("https://k.example/opds/v2/series?query=dune", feed.search?.urlFor("dune"))
        assertEquals("https://k.example/opds/v2/catalog?page=1", feed.next)
    }

    @Test fun formatsNameNonEpubFiles() {
        assertEquals("PDF", Acquisition("x", "application/pdf").format)
        assertEquals("CBZ", Acquisition("x", "application/vnd.comicbook+zip").format)
        assertTrue(Acquisition("x", "application/epub+zip; charset=binary").isEpub)
    }

    @Test fun contentDispositionFileNames() {
        assertEquals("Dune.epub", RemoteHttp.fileName("attachment; filename=\"Dune.epub\""))
        assertEquals("Ñandú.epub", RemoteHttp.fileName("attachment; filename=x.epub; filename*=UTF-8''%C3%91and%C3%BA.epub"))
        assertNull(RemoteHttp.fileName(null))
    }

    @Test fun digestAnswerMatchesRfcExample() {
        // RFC 2617 §3.5, with the client nonce fixed by checking only the parts that don't depend on it.
        val challenge = DigestChallenge.parse("""Digest realm="testrealm@host.com", qop="auth,auth-int", nonce="dcd98b7102dd2f0e8b11d0f600bfb0c093", opaque="5ccc069c403ebaf9f0171e9517f40e41"""")!!
        assertEquals("testrealm@host.com", challenge.realm)
        val answer = challenge.answer(Credentials("Mufasa", "Circle Of Life", "example.com"), "GET", "/dir/index.html")
        assertTrue(answer.startsWith("Digest username=\"Mufasa\", realm=\"testrealm@host.com\""))
        assertTrue(answer.contains("qop=auth, nc=00000001"))
        assertTrue(answer.contains("opaque=\"5ccc069c403ebaf9f0171e9517f40e41\""))
        assertNull(DigestChallenge.parse("Basic realm=\"x\""))
    }
}

class OpdsEditionsTest {
    @Test fun editionsSharingAnIdGetDistinctIds() {
        val xml = """<feed xmlns="http://www.w3.org/2005/Atom"><title>Emma</title>
            <entry><id>urn:158</id><title>Emma</title><link rel="http://opds-spec.org/acquisition" type="application/epub+zip" title="EPUB, no images" href="/158.epub.noimages"/></entry>
            <entry><id>urn:158</id><title>Emma</title><link rel="http://opds-spec.org/acquisition" type="application/epub+zip" title="EPUB3" href="/158.epub3.images"/></entry></feed>"""
        val pubs = Opds.parse(xml, "https://g.example/ebooks/158.opds").sections.single().publications
        assertEquals(2, pubs.map { it.id }.toSet().size)
        assertEquals("EPUB3", pubs[1].epub?.title)
    }
}

class SummaryTextTest {
    @Test fun keepsParagraphsAndLineBreaks() {
        assertEquals("First para.\n\nSecond line one\nline two", Opds.plainText("<div><p>First\n  para.</p>\n<p>Second line one<br/>line two</p></div>"))
        assertEquals("Plain\n\ntext", Opds.plainText("  Plain\n\n\n\n  text "))
    }

    @Test fun xhtmlContentKeepsItsMarkup() {
        val xml = """<feed xmlns="http://www.w3.org/2005/Atom"><title>F</title><entry><id>1</id><title>B</title>
            <content type="xhtml"><div xmlns="http://www.w3.org/1999/xhtml"><p>One.</p><p>Two.</p></div></content>
            <link rel="http://opds-spec.org/acquisition" type="application/epub+zip" href="/b.epub"/></entry></feed>"""
        val summary = Opds.parse(xml, "https://h/").sections.single().publications.single().summary!!
        assertEquals("One.\n\nTwo.", Opds.plainText(summary))
    }
}
