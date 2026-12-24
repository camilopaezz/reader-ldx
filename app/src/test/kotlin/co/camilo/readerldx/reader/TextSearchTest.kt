package co.camilo.readerldx.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class TextSearchTest {
    private fun find(text: String, query: String) = FoldedText(text).matches(query).map { text.substring(it) }.toList()

    @Test fun quotesMatchWhateverTheirShape() {
        assertEquals(listOf("don’t"), find("They don’t open.", "don't"))
        assertEquals(listOf("don't"), find("They don't open.", "don’t"))
        assertEquals(listOf("“Good morning,”"), find("“Good morning,” he said.", "\"good morning,\""))
    }

    @Test fun accentsMatchHoweverTheyAreEncoded() {
        assertEquals(listOf("café", "cafe\u0301", "CAFÉ", "cafe"), find("A café, a cafe\u0301, a CAFÉ, a cafe.", "cafe"))
        assertEquals(listOf("café", "cafe\u0301"), find("A café, a cafe\u0301.", "cafe\u0301"))
    }

    @Test fun offsetsPointAtTheOriginalText() {
        val text = "re\u0301sume\u0301 in the cafe\u0301 by the harbour"
        assertEquals(listOf(text.indexOf("harbour") until text.length), FoldedText(text).matches("harbour").toList())
        assertEquals(listOf(0 until 8), FoldedText(text).matches("resume").toList())
        assertEquals(listOf("cafe\u0301 by"), find(text, "café by"))
    }

    @Test fun repeatsDoNotOverlapAndOddQueriesFindNothing() {
        assertEquals(listOf("aa", "aa"), find("aaaaa", "aa"))
        assertEquals(emptyList<String>(), find("cafe\u0301", "\u0301\u0301"))
        assertEquals(listOf("한국"), find("대한국민", "한국"))
        assertEquals(emptyList<String>(), find("각", "가"))
    }
}
