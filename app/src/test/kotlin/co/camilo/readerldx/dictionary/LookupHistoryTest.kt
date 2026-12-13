package co.camilo.readerldx.dictionary

import org.junit.Assert.assertEquals
import org.junit.Test

class LookupHistoryTest {
    @Test fun repeatedWordMovesToTopWithLatestSource() {
        val recent = emptyList<RecentLookup>().withLookup("one", "café")
            .withLookup("one", "tea").withLookup("two", " CAFE\u0301 ")
        assertEquals(listOf(RecentLookup("two", "café"), RecentLookup("one", "tea")), recent)
        assertEquals(recent, recent.withLookup("one", "  "))
    }

    @Test fun keepsOnlyTwentyNewestDistinctWords() {
        val recent = (1..25).fold(emptyList<RecentLookup>()) { list, i -> list.withLookup("one", "word$i") }
        assertEquals((25 downTo 6).map { "word$it" }, recent.map { it.word })
    }
}
