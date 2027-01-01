package co.camilo.readerldx.dictionary

import co.camilo.readerldx.reader.lookUpQuery
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream

class StarDictTest {
    private fun List<DefinitionLine>.plain() = joinToString("\n") { it.text.text }

    @get:Rule val temp = TemporaryFolder()

    @Test fun readsFreeDictStyleArchive() {
        val dir = temp.newFolder()
        val data = "<ol><li>one</li><li>a</li></ol>".toByteArray()
        val index = bytes { writeBytes("'n\u0000"); writeInt(0); writeInt(data.size) }
        val archive = ByteArrayOutputStream()
        TarArchiveOutputStream(XZOutputStream(archive, LZMA2Options(1))).use { tar ->
            fun part(extension: String, value: ByteArray) {
                tar.putArchiveEntry(TarArchiveEntry("sample/sample.$extension").apply { size = value.size.toLong() })
                tar.write(value)
                tar.closeArchiveEntry()
            }
            part("ifo", """StarDict's dict ifo file
                |version=3.0.0
                |bookname=Example
                |wordcount=1
                |idxfilesize=${index.size}
                |sametypesequence=h
            """.trimMargin().toByteArray())
            part("dict.dz", gzip(data))
            part("idx.gz", gzip(index))
        }
        unpackDictionary(archive.toByteArray().inputStream(), dir)
        StarDict(dir).buildIndex()
        assertEquals("one\na", StarDict(dir).lookup("’n").plain())
    }

    private fun bytes(write: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also {
        DataOutputStream(it).use(write)
    }.toByteArray()

    private fun gzip(data: ByteArray) = bytes { GZIPOutputStream(this).use { it.write(data) } }

    private fun fixture(name: String = "Test", offset: Long = 0, types: String = "th", definition: String = "kafe\u0000<b>coffee</b><br>drink", word: String = "café", alias: String = "cafe"): File {
        val dir = temp.newFolder()
        val data = definition.toByteArray()
        val index = bytes {
            write("$word\u0000".toByteArray())
            writeLong(offset)
            writeInt(data.size)
        }
        val metadata = """StarDict's dict ifo file
            |version=3.0.0
            |bookname=$name
            |wordcount=1
            |synwordcount=1
            |idxoffsetbits=64
            |idxfilesize=${index.size}
            |sametypesequence=$types
        """.trimMargin()
        val archive = ByteArrayOutputStream()
        ZipOutputStream(archive).use { zip ->
            fun part(path: String, value: ByteArray) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(value)
                zip.closeEntry()
            }
            part("__MACOSX/nested/._test.ifo", byteArrayOf(0, 1))
            part("nested/test.ifo", metadata.toByteArray())
            part("nested/test.idx.gz", gzip(index))
            part("nested/test.syn", bytes { write("$alias\u0000".toByteArray()); writeInt(0) })
            part("nested/test.dict.dz", gzip(data))
        }
        unpackDictionary(archive.toByteArray().inputStream(), dir)
        return dir
    }

    @Test fun persistsNormalizedWordsAndSynonyms() = runBlocking {
        val dir = fixture()
        StarDict(dir).buildIndex()
        val dict = StarDict(dir)
        assertEquals("kafe\ncoffee\ndrink", dict.lookup("CAFE\u0301").plain())
        assertEquals(dict.lookup("café"), dict.lookup("cafe"))
        assertEquals(listOf(DictionaryResult("Test", dict.lookup("café"), "Café")), definitions(listOf(InstalledDictionary(dict)), "«Café!»", lookUpQuery("«Café!»")))
        assertEquals(emptyList<DefinitionLine>(), dict.lookup("tea"))
    }

    @Test fun exactEntriesAndAliasesWinBeforeMorphologyPerDictionary() = runBlocking {
        fun sample(name: String, word: String, alias: String) =
            InstalledDictionary(StarDict(fixture(name, word = word, alias = alias)).also { it.buildIndex() })
        val dictionaries = listOf(
            sample("Base", "run", "sprint"),
            sample("Exact", "running", "run"),
            sample("Alias", "run", "running"),
            sample("Disabled", "run", "race").copy(enabled = false),
        )
        val selection = "«RUNNING!»"
        val results = definitions(dictionaries, selection, lookUpQuery(selection), "en")
        assertEquals(listOf("Base", "Exact", "Alias"), results.map { it.name })
        assertEquals(listOf("run", "RUNNING", "RUNNING"), results.map { it.word })
        assertEquals(listOf("run", null, null), results.map { it.baseForm })
        assertEquals("kafe\ncoffee\ndrink", results.first().lines!!.plain())
        assertEquals(emptyList<DictionaryResult>(), definitions(dictionaries, "keep running", "keep running", "en"))
        assertEquals(emptyList<DictionaryResult>(), definitions(dictionaries.take(1), "running", "running", "es"))
        assertEquals(emptyList<DictionaryResult>(), definitions(dictionaries.take(1), "running", "running"))
    }

    @Test fun keepsDistinctMeaningsForAmbiguousForms() = runBlocking {
        val dir = temp.newFolder()
        val index = bytes {
            writeBytes("ir\u0000"); writeInt(0); writeInt(2)
            writeBytes("ser\u0000"); writeInt(2); writeInt(2)
        }
        dir.resolve("ifo").writeText("""StarDict's dict ifo file
            |bookname=Spanish
            |wordcount=2
            |idxfilesize=${index.size}
            |sametypesequence=m
        """.trimMargin())
        dir.resolve("idx").writeBytes(index)
        dir.resolve("dict").writeText("gobe")
        val dict = StarDict(dir).also { it.buildIndex() }
        val results = definitions(listOf(InstalledDictionary(dict)), "fueron", "fueron", "es")
        assertEquals(mapOf("ir" to "go", "ser" to "be"), results.associate { it.baseForm to it.lines!!.plain() })
    }

    @Test fun triesAlternativeInfinitivesAgainstTheIndex() = runBlocking {
        val dict = StarDict(fixture(word = "vivir")).also { it.buildIndex() }
        val results = definitions(listOf(InstalledDictionary(dict)), "Vivieron", "Vivieron", "es")
        assertEquals("vivir", results.single().baseForm)
    }

    @Test fun inflectionsAreLanguageSpecificAndBounded() {
        assertEquals("hope", baseForms("hoping", "en").first())
        assertEquals("hop", baseForms("hopping", "en").first())
        assertEquals(setOf("ser", "ir"), baseForms("fueron", "es").toSet())
        for ((word, base) in mapOf(
            "books" to "book", "boxes" to "box", "stories" to "story", "children’s" to "child",
            "went" to "go", "studied" to "study", "making" to "make", "happiest" to "happy",
        )) assertEquals(word, true, base in baseForms(word, "en"))
        for ((word, base) in mapOf(
            "luces" to "luz", "libros" to "libro", "rojas" to "rojo", "hablábamos" to "hablar",
            "comiendo" to "comer", "dijo" to "decir",
        )) assertEquals(word, true, base in baseForms(word, "es"))
        for (word in listOf("two words", "123s", "re-running", "a".repeat(65) + "s")) {
            assertEquals(emptyList<String>(), baseForms(word, "en"))
        }
        assertEquals(emptyList<String>(), baseForms("books", "fr"))
        assertEquals(emptyList<String>(), baseForms("nonsensewordings", "en"))
        assertEquals(listOf("hablar"), baseForms("HABLA\u0301BAMOS", "spa"))
    }

    @Test fun browsesExistingImportsIncludingAliasesAndBoundaries() {
        val dir = fixture()
        StarDict(dir).buildIndex()
        val words = StarDict(dir).headwords
        assertEquals(Neighborhood(null, emptyList(), listOf("cafe", "café")), words.nearby(""))
        assertEquals(Neighborhood("café", listOf("cafe"), emptyList()), words.nearby(" CAFE\u0301 "))
        assertEquals(Neighborhood("cafe", emptyList(), listOf("café")), words.nearby("CAFE"))
        assertEquals(Neighborhood(null, listOf("cafe"), listOf("café")), words.nearby("cafeteria"))
        assertEquals(Neighborhood(null, listOf("café"), emptyList()), StarDict(dir).headwords.nearby("z", 1))
    }

    @Test fun mergesUnsortedRunsAndShowsHomographsOnlyOnce() {
        val dir = temp.newFolder()
        DataOutputStream(dir.resolve("records").outputStream().buffered()).use { out ->
            fun record(word: String) {
                out.writeUTF(word)
                out.writeLong(0)
            }
            record("banana")
            repeat(50000) { record("z$it") }
            record("apple")
            record("banana")
            record("cherry")
        }
        assertEquals(Neighborhood("banana", listOf("apple"), listOf("cherry")), Headwords(dir).nearby("banana", 1))
    }

    @Test fun readsIndividuallyTaggedEntries() {
        val dict = StarDict(fixture(types = "", definition = "mfirst\u0000rimg:photo.png\u0000msecond\u0000"))
        dict.buildIndex()
        assertEquals("first\nsecond", dict.lookup("cafe").plain())
    }

    @Test fun overlappingDictionariesRespectSavedPriorityAndDisabledEntries() = runBlocking {
        fun sample(name: String) = StarDict(fixture(name)).also { it.buildIndex() }
        val a = sample("A")
        val b = sample("B")
        val c = sample("C")
        val files = listOf(c, a, b)
        val order = listOf(b.dir.name, "removed", a.dir.name)
        val items = restoreDictionaries(files, order, setOf(a.dir.name))
        assertEquals(listOf("B", "A", "C"), items.map { it.dictionary.name })
        assertEquals(listOf("B", "C"), definitions(items, "cafe", "cafe").map { it.name })
        assertEquals(emptyList<DictionaryResult>(), definitions(items.map { it.copy(enabled = false) }, "cafe", "cafe"))
    }

    @Test fun saysWhyAnImportFailed() {
        fun failure(action: () -> Unit) = importFailure(assertThrows(Throwable::class.java) { action() })
        val dir = fixture()
        val ifo = dir.resolve("ifo")
        ifo.writeText(ifo.readText().replace("synwordcount=1", "synwordcount=5000000"))
        assertEquals(DictionaryFailure.TooLarge, failure { StarDict(dir).buildIndex() })
        assertEquals(DictionaryFailure.TooLarge, importFailure(OutOfMemoryError()))
        assertEquals(DictionaryFailure.Unreadable, failure { unpackDictionary("not an archive".byteInputStream(), temp.newFolder()) })
    }

    @Test fun rejectsInvalidOffsets() {
        assertThrows(IllegalArgumentException::class.java) { StarDict(fixture(offset = Long.MAX_VALUE)).buildIndex() }
    }

    @Test fun preservesGrammarAndRestartsNumberingForEachPartOfSpeech() {
        val lines = definitionLines("""[ipa]
            <p><b>Adjetivo</b></p><ol><li>First</li><li>Second</li></ol>
            <p><b>Sustantivo</b> <i>m.</i></p><ol><li>Third</li></ol>
            <p>From <i>Latin</i>.</p>""", 'h')
        assertEquals(3, lines.previewSize())
        assertEquals(LineKind.Pronunciation, lines.first().kind)
        assertEquals(listOf("1.", "2.", "1."), lines.mapNotNull { it.marker })
        assertEquals("Sustantivo m.", lines[4].text.text)
        assertEquals(LineKind.Heading, lines[4].kind)
        assertEquals(2, lines[4].text.spanStyles.size)
        assertEquals(1, lines.last().text.spanStyles.size)
    }

    @Test fun nestedExamplesDoNotRenumberMeaningsOrLeakMarkup() {
        val lines = definitionLines("<ol><li>One<ol><li><b>Example:</b> x</li></ol></li><li>Two</li></ol><script>hidden</script>", 'h')
        assertEquals("One\nExample: x\nTwo", lines.plain())
        assertEquals(LineKind.Detail, lines[1].kind)
        assertEquals("2.", lines.last().marker)
    }
}
