package co.camilo.readerldx.reader

import java.text.Normalizer

/**
 * Text folded for search: case, accents and the shape of quotes don't count, so "don't" finds "don’t" and
 * "cafe" finds "café" however the book encodes it. Folding can change the length, so [starts] maps every
 * folded character back to where it came from, and matches are ranges of the original text.
 */
internal class FoldedText(private val original: String) {
    private val folded: String
    private val starts: IntArray

    init {
        val out = StringBuilder(original.length)
        val from = IntArray(original.length)
        original.forEachIndexed { i, ch ->
            if (isAccent(ch)) return@forEachIndexed
            from[out.length] = i
            out.append(fold(ch))
        }
        folded = out.toString()
        starts = from
    }

    /** Every place [query] occurs, in order and without overlaps; a match takes in the accents on its last letter. */
    fun matches(query: String): Sequence<IntRange> {
        val needle = FoldedText(query).folded
        if (needle.isEmpty()) return emptySequence()
        return generateSequence(folded.indexOf(needle)) { folded.indexOf(needle, it + needle.length) }
            .takeWhile { it >= 0 }
            .map { at ->
                val end = at + needle.length
                starts[at] until if (end < folded.length) starts[end] else original.length
            }
    }

    private companion object {
        /** Combining accents, as decomposed text writes them after their letter. */
        fun isAccent(ch: Char) = ch in '\u0300'..'\u036F'

        /** Latin, Greek and Cyrillic, where letters carry accents: worked out once, as a book is a lot of letters. */
        val letters by lazy { CharArray(0x2000) { compute(it.toChar()) } }

        fun fold(ch: Char): Char = if (ch.code < letters.size) letters[ch.code] else compute(ch)

        fun compute(ch: Char): Char = when (ch) {
            '‘', '’', '‚', '‛', 'ʼ' -> '\''
            '“', '”', '„', '‟' -> '"'
            else -> {
                // Only a letter plus accents is reduced; anything else that decomposes (Hangul, say) stays whole.
                val parts = if (ch.code < 0x80 || ch.isSurrogate()) "" else Normalizer.normalize(ch.toString(), Normalizer.Form.NFD)
                val base = if (parts.length > 1 && parts.drop(1).all(::isAccent)) parts[0] else ch
                // Both ways, as String.equals(ignoreCase) does: some letters only meet in upper case.
                base.uppercaseChar().lowercaseChar()
            }
        }
    }
}
