package co.camilo.readerldx.dictionary

import morfologik.stemming.Dictionary
import morfologik.stemming.DictionaryLookup

private val english by lazy { loadLookup("en") }
private val spanish by lazy { loadLookup("es") }

private fun loadLookup(language: String): DictionaryLookup {
    fun resource(name: String) = checkNotNull(DictionaryLookup::class.java.getResourceAsStream("/morphology/$name"))
    return resource("$language.dict").use { data ->
        resource("lemma.info").use { info -> DictionaryLookup(Dictionary.read(data, info)) }
    }
}

internal fun baseForms(query: String, language: String?): List<String> {
    val word = dictionaryKey(query)
    if (word.length !in 2..64 || word.any { it.isWhitespace() }) return emptyList()
    val englishBook = language == "en" || language == "eng"
    val lookup = when {
        englishBook -> english
        language == "es" || language == "spa" -> spanish
        else -> return emptyList()
    }
    val token = if (englishBook) word.removeSuffix("'s") else word
    // DictionaryLookup reuses its results and character buffers across calls.
    return synchronized(lookup) {
        buildList {
            if (token != word && token.isNotEmpty()) add(token)
            for (entry in lookup.lookup(token)) {
                val lemma = entry.stem.toString()
                if (lemma != word && lemma !in this) add(lemma)
            }
        }
    }
}
