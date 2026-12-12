package co.camilo.readerldx.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class LookUpQueryTest {
    @Test fun dropsPunctuationAroundAWord() {
        assertEquals("campo", lookUpQuery("«campo»,"))
        assertEquals("inconsciente", lookUpQuery("—inconsciente—"))
    }

    @Test fun keepsInnerPunctuationAndJoinsLines() {
        assertEquals("I Ching, el libro", lookUpQuery(" ¿I Ching,\n  el libro? "))
    }
}
