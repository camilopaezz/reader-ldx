package co.camilo.readerldx.book

import org.junit.Assert.assertEquals
import org.junit.Test

class WikipediaTest {
    @Test fun picksTheBookLanguageWikiOrEnglish() {
        assertEquals("es", Wikipedia.wiki("es"))
        assertEquals("en", Wikipedia.wiki(null))
        assertEquals("en", Wikipedia.wiki("es-419"))
        assertEquals("ast", Wikipedia.wiki("ast"))
    }

    @Test fun searchUrlEncodesSpaces() {
        assertEquals("https://es.wikipedia.org/w/index.php?search=I%20Ching", Wikipedia.searchUrl("es", "I Ching"))
    }
}
