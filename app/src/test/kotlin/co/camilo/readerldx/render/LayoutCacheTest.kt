package co.camilo.readerldx.render

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LayoutCacheTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var file: File

    private val book = listOf(
        listOf(
            Page(0, listOf(ImageItem(0, "OEBPS/imágenes/📖 cover.jpg", 1.5f, 2f, 300f, 400.25f)), Anchor(0, 0, 0), Anchor(0, 0, 0), 0),
            Page(0, listOf(TextItem(1, 0, 3, 0, 180, 12f, 0f), RuleItem(90.5f), TextItem(2, 0, 0, 0, 40, 0f, 120f)), Anchor(0, 1, 0), Anchor(0, 2, 40), 220),
        ),
        emptyList(),
        listOf(Page(2, emptyList(), Anchor(2, 0, 0), Anchor(2, 0, 0), 0)),
    )

    private fun List<List<Page>>.described() = map { pages -> pages.map { listOf(it.chapter, it.items, it.anchor, it.end, it.chars) } }

    @Before fun write() {
        file = File(folder.root, "layouts/book.pages")
        LayoutCache.write(file, "key", book)
    }

    @Test fun readsBackEveryPage() {
        assertEquals(book.described(), LayoutCache.read(file, "key", 3)!!.described())
    }

    @Test fun anotherStyleOrBookIsNoCache() {
        assertNull(LayoutCache.read(file, "other key", 3))
        assertNull(LayoutCache.read(file, "key", 4))
        assertNull(LayoutCache.read(File(folder.root, "missing"), "key", 3))
    }

    @Test fun damageAnywhereIsNoCache() {
        val good = file.readBytes()
        for (i in good.indices) {
            file.writeBytes(good.copyOf().also { it[i] = (it[i] + 1).toByte() })
            assertNull("byte $i", LayoutCache.read(file, "key", 3))
        }
        for (length in good.indices) {
            file.writeBytes(good.copyOf(length))
            assertNull("cut to $length", LayoutCache.read(file, "key", 3))
        }
        file.writeText("""{"key":"key","chapters":[]}""")
        assertNull(LayoutCache.read(file, "key", 3))
        LayoutCache.write(file, "key", book)
        assertNotNull(LayoutCache.read(file, "key", 3))
    }
}
