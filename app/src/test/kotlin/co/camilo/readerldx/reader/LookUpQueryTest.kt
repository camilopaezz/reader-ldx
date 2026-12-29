package co.camilo.readerldx.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LookUpQueryTest {
    @Test fun dropsPunctuationAroundAWord() {
        assertEquals("campo", lookUpQuery("«campo»,"))
        assertEquals("inconsciente", lookUpQuery("—inconsciente—"))
    }

    @Test fun keepsInnerPunctuationAndJoinsLines() {
        assertEquals("I Ching, el libro", lookUpQuery(" ¿I Ching,\n  el libro? "))
    }

    @Test fun aWordIsLookedUpByItself() {
        for (word in listOf("estudios", "«campo»,", "don’t", "well-known", "año")) assertTrue(word, isSingleWord(word))
        for (other in listOf("", "—", "[141]", "1953", "dos palabras", "uno—dos", "uno\ndos")) assertFalse(other, isSingleWord(other))
    }
}
