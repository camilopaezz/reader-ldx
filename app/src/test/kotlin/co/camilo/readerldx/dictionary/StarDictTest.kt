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

    private fun fixture(name: String = "Test", offset: Long = 0, types: String = "th", definition: String = "kafe\u0000<b>coffee</b><br>drink"): File {
        val dir = temp.newFolder()
        val data = definition.toByteArray()
        val index = bytes {
            write("café\u0000".toByteArray())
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
            part("nested/test.syn", bytes { writeBytes("cafe\u0000"); writeInt(0) })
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
        assertEquals(listOf(DictionaryResult("Test", dict.lookup("café"))), definitions(listOf(InstalledDictionary(dict)), "«Café!»", lookUpQuery("«Café!»")))
        assertEquals(emptyList<DefinitionLine>(), dict.lookup("tea"))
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
