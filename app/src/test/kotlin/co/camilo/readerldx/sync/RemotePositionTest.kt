package co.camilo.readerldx.sync

import co.camilo.readerldx.render.Anchor
import co.camilo.readerldx.render.Page
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemotePositionTest {
    @Test fun aPositionSurvivesTheTrip() {
        val position = RemotePosition(1_767_355_200_123, .4242, "OEBPS/c%201.xhtml", "Well-read, “quoted” & 50% + más", Anchor(3, 14, 15))
        assertEquals(position, RemotePosition.fromJson(position.toJson("id", "Phone").toString()))
        // An image has no text, and a position before this version no chapter file.
        for (p in listOf(position.copy(text = null), position.copy(text = null, href = null, anchor = null))) assertEquals(p, RemotePosition.fromJson(p.toJson("id", "Phone").toString()))
    }

    @Test fun textIsEncodedForATextFragment() {
        val json = RemotePosition(0, .1, "a.xhtml", "one-two, three").toJson("id", "Phone")
        assertEquals("a.xhtml#:~:text=one%2Dtwo%2C%20three", json.getJSONArray("references").getString(0))
        assertEquals("1970-01-01T00:00:00Z", json.getString("modified"))
    }

    @Test fun otherReadersDocumentsAreUnderstood() {
        fun read(reference: String) = RemotePosition.fromJson("""{"modified":"2026-01-02T12:00:00+00:00","device":{"id":"x","name":"y"},"progression":0.5,"references":["#t=4","$reference"]}""")!!
        assertEquals("start here", read("a.xhtml#:~:text=before-,start%20here,the%20end,-after").text)
        assertEquals("a.xhtml", read("a.xhtml#par36").href)
        assertNull(read("a.xhtml#par36").text)
        assertEquals(1_767_355_200_000, read("a.xhtml").modified)
    }

    @Test fun anythingElseIsNoPosition() {
        assertNull(RemotePosition.fromJson("<html>"))
        assertNull(RemotePosition.fromJson(JSONObject().put("progression", .5).toString()))
        assertNull(RemotePosition.fromJson("""{"modified":"2026-01-02T12:00:00Z","progression":7}"""))
    }

    private fun pages(vararg chars: Int) = chars.mapIndexed { i, n -> Page(0, emptyList(), Anchor(0, i, 0), Anchor(0, i + 1, 0), n) }

    @Test fun progressionLeadsBackToItsPage() {
        for (book in listOf(pages(100, 3, 900, 0, 450, 80), pages(0, 0, 0, 0), pages(5))) for (i in book.indices) {
            // An empty page starts where the next one does.
            val expected = if (book.sumOf { it.chars } > 0 && i < book.lastIndex && book[i].chars == 0) i + 1 else i
            assertEquals("$i of ${book.map { it.chars }}", expected, book.pageAt(book.progressionAt(i)))
        }
    }

    @Test fun progressionIsTheSameInSmallerPages() {
        assertEquals(pages(400, 400, 400).progressionAt(1), pages(200, 200, 200, 200, 200, 200).progressionAt(2), 1e-9)
        // Jellyfin keeps seven digits.
        val book = pages(*IntArray(3000) { 700 })
        for (i in 0 until 2999) assertEquals(i, book.pageAt(Math.round(book.progressionAt(i) * 1e7) / 1e7))
    }
}
