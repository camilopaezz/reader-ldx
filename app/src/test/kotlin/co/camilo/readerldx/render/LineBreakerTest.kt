package co.camilo.readerldx.render

import org.junit.Assert.assertTrue
import org.junit.Test

class LineBreakerTest {
    @Test fun wordWiderThanTheMeasureDoesNotCollapseTheParagraph() {
        val text = "aa bb cc abcdefghijklmnop dd ee ff gg"
        val pos = FloatArray(text.length + 1) { it.toFloat() } // one px per character
        val lines = LineBreaker.breakSegment(text, 0, text.length, pos, 10f, 0f, 0f, emptySet(), 1f, true)
        assertTrue("got ${lines.size} line(s)", lines.size > 3)
        for (l in lines) assertTrue("line ${text.substring(l.start, l.end)} overruns", l.end - l.start <= 10)
    }
}
