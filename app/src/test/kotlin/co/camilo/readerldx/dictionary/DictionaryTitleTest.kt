package co.camilo.readerldx.dictionary

import org.junit.Assert.assertEquals
import org.junit.Test

class DictionaryTitleTest {
    @Test fun booknamesFromPopularSourcesAreShortened() {
        mapOf(
            "English-español FreeDict+WikDict dictionary (en-es)" to "English-español FreeDict+WikDict",
            "English-French FreeDict Dictionary (en-fr)" to "English-French FreeDict",
            "German - English Ding/FreeDict dictionary (de-en)" to "German–English Ding/FreeDict",
            "Spanish-English Wiktionary dictionary (es-en)" to "Spanish-English Wiktionary",
            "dictd_www.dict.org_gcide" to "GCIDE",
            "Wikcionario Inglés-Español" to "Wikcionario Inglés-Español",
            "reader.dict ES" to "reader.dict ES",
            "Dictionary" to "Dictionary",
        ).forEach { (name, title) -> assertEquals(title, dictionaryTitle(name)) }
    }
}
