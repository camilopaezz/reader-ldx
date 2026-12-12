package co.camilo.readerldx.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PassageAroundTest {
    @Test fun shortParagraphIsSentWhole() {
        assertEquals("A short one.", passageAround("  A short one. ", 2, 7))
    }

    @Test fun longParagraphKeepsWholeSentencesAroundTheSelection() {
        val filler = "Filler sentence here. ".repeat(40)
        val text = filler + "The oracle spoke of the hexagram. " + filler
        val at = text.indexOf("hexagram")
        val out = passageAround(text, at, at + 8, max = 200)
        assertTrue(out, out.contains("The oracle spoke of the hexagram."))
        assertTrue(out, out.startsWith("… Filler") && out.endsWith("here. …".trimEnd('.', ' ', '…') + ". …"))
        assertTrue(out, out.length <= 210)
    }
}
