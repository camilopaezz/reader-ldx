package co.camilo.readerldx

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import co.camilo.readerldx.book.ReadingPosition
import co.camilo.readerldx.render.Anchor
import co.camilo.readerldx.render.BookLayout
import co.camilo.readerldx.render.MarkerBlock
import co.camilo.readerldx.render.PageGeometry
import co.camilo.readerldx.render.PageText
import co.camilo.readerldx.render.ReaderStyle
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opening a book through the real app: which book shows, where in it, and what is let go of afterwards. */
@RunWith(AndroidJUnit4::class)
class OpenBookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
    private val session = app.getSharedPreferences("session", 0)
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before fun noBookOpen() { session.edit().clear().commit() }

    @After fun removeBooks() {
        scenario?.close()
        session.edit().clear().commit()
        app.store.recent().filter { it.title.startsWith(Prefix) }.forEach(app.store::remove)
    }

    /** The chapter is long enough that its end is still being laid out when the link to it is followed. */
    @Test fun aJumpAheadOfTheLayoutLandsAndCanBeUndone() {
        val foreword = "<p>$Sentence</p>".repeat(60)
        val long = """<p>Reading here, <a href="#far">go far ahead</a>.</p>""" + "<p>$Sentence</p>".repeat(2500) + """<p id="far">The far place.</p>""" + "<p>$Sentence</p>".repeat(30)
        val epub = epub("$Prefix jump", foreword, long)
        val id = runBlocking { app.store.import(Uri.fromFile(epub)) }.nameWithoutExtension
        app.store.savePosition(id, ReadingPosition(Anchor(1, 0, 0), .0))
        val layout = File(app.cacheDir, "layouts/$id.pages")

        view(epub)
        waitForPage("Reading here")
        val links = compose.onNode(hasText("Reading here", substring = true)).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)!!
        compose.runOnUiThread { links.single().action() }
        assertFalse("the chapter was laid out before the jump, so nothing waited", layout.exists())

        waitForPage("The far place")
        compose.waitUntil(Patience) { layout.exists() }
        compose.waitForIdle()
        assertTrue("still there once the whole book is laid out", showing("The far place"))
        assertEquals("a page only jumped to isn't the reading position", Anchor(1, 0, 0), position(id))

        compose.onNode(hasText(app.getString(R.string.reader_back_to_page, 0).removeSuffix("0"), substring = true)).performClick()
        waitForPage("Reading here")
    }

    @Test fun aBookOpenedOverAnotherReplacesItAndClosesIt() {
        val first = epub("$Prefix first", "<p>This is the first book.</p>")
        view(first)
        waitForPage("the first book")
        val firstId = app.store.recent().first().id
        assertTrue("the check below sees open books", isOpen(firstId))

        scenario!!.onActivity { it.startActivity(viewIntent(epub("$Prefix second", "<p>This is the second book.</p>")).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
        waitForPage("the second book")
        assertFalse(showing("the first book"))
        compose.waitUntil("the first book to be closed", Patience) { !isOpen(firstId) }
    }

    /** The first opening's work must end with it: it would go on laying out a book whose file is closed. */
    @Test fun aBookOpenedOverItselfIsStillWhole() {
        val epub = epub("$Prefix itself", "<p>Reading here.</p>" + "<p>$Sentence</p>".repeat(3000), *Array(20) { "<p>Part $it. $Sentence</p>".repeat(20) })
        val id = runBlocking { app.store.import(Uri.fromFile(epub)) }.nameWithoutExtension
        val layout = File(app.cacheDir, "layouts/$id.pages")
        view(epub)
        waitForPage("Reading here")
        assertFalse("the book was laid out before it was opened again", layout.exists())
        scenario!!.onActivity { it.startActivity(viewIntent(epub).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
        compose.waitUntil(Patience) { layout.exists() }
        // The first opening is ahead, so a layout of its own would be the first one written.
        val written = layout.readBytes()
        scenario!!.close()
        layout.delete()
        session.edit().clear().commit()
        view(epub)
        compose.waitUntil(Patience) { layout.exists() }
        assertArrayEquals("the same layout as opened once", layout.readBytes(), written)
    }

    @Test fun twoBooksOpenedAtOnceLeaveTheLastOne() {
        // The first book comes through a pipe, so it is still being read when the second is asked for.
        val pipe = File(app.cacheDir, "slow.epub").apply { delete() }
        Os.mkfifo(pipe.path, OsConstants.S_IRUSR or OsConstants.S_IWUSR)
        val slow = epub("$Prefix slow", "<p>This is the slow book.</p>").readBytes()
        view(pipe)
        scenario!!.onActivity { it.startActivity(viewIntent(epub("$Prefix quick", "<p>This is the quick book.</p>")).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
        pause(2000)
        // Opened both ways, so this never waits for the app to be reading.
        RandomAccessFile(pipe, "rw").use { it.write(slow) }
        waitForPage("the quick book")
        pause(3000)
        assertTrue(showing("the quick book"))
        assertFalse(showing("the slow book"))
        pipe.delete()
    }

    @Test fun aRelaunchReturnsToTheBook() {
        leaveOpen("$Prefix last", "<p>This is the last book.</p>")
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitForPage("the last book")
    }

    @Test fun aBookOpenedFromAnotherAppWinsOverTheLastOne() {
        leaveOpen("$Prefix last", "<p>This is the last book.</p>")
        view(epub("$Prefix incoming", "<p>This is the incoming book.</p>"))
        waitForPage("the incoming book")
        pause(1500)
        assertTrue(showing("the incoming book"))
        assertFalse(showing("the last book"))
    }

    /** Whoever asked is gone by the time the book is open, and nobody else will close it then. */
    @Test fun anOpeningGivenUpLeavesNothingOpen() = runBlocking {
        val file = app.store.import(Uri.fromFile(epub("$Prefix given up", "<p>$Sentence</p>")))
        withContext(Dispatchers.Main) {
            val opening = launch(start = CoroutineStart.UNDISPATCHED) { app.store.open(file).getOrThrow().let(app.store::close) }
            // The book opens on another thread, but its caller can't take it while this one is held.
            Thread.sleep(3000)
            assertTrue("the book is open", isOpen(file.nameWithoutExtension))
            opening.cancelAndJoin()
        }
        compose.waitUntil("the book to be closed", 1_000) { !isOpen(file.nameWithoutExtension) }
    }

    /** A page that starts with a list item starts at its marker, from the cache as from the paginator. */
    @Test fun listsComeBackFromTheCacheAsTheyWere() = runBlocking {
        val items = (0 until 40).joinToString("") { "<li><p>Item $it. $Sentence</p></li>" }
        val file = app.store.import(Uri.fromFile(epub("$Prefix list", """<ol start="5">$items</ol>""")))
        val book = app.store.open(file).getOrThrow()
        try {
            val cache = File(app.cacheDir, "layouts/open-book-test.pages").apply { delete() }
            suspend fun layout() = BookLayout(app, book.content, PageGeometry(IntSize(900, 1400), Density(2.5f, 1f)), ReaderStyle(), cache).apply { build(Anchor(0, 0, 0)) }
            suspend fun BookLayout.described() = flat!!.map { listOf(it.anchor, it.end, it.items, it.chars, PageText.of(it, measure(it))) }
            val paginated = layout()
            assertTrue(cache.exists())
            val chapter = book.content.chapter(0)
            assertTrue("a page starts with an item", paginated.flat!!.drop(1).any { chapter.blocks[it.anchor.block] == MarkerBlock })
            assertTrue("numbered from its start", PageText.of(paginated.flat!!.first(), paginated.measure(paginated.flat!!.first())).startsWith("5. Item 0."))
            assertEquals(paginated.described(), layout().described())
            cache.delete()
            Unit
        } finally {
            app.store.close(book)
        }
    }

    private fun leaveOpen(title: String, body: String) {
        runBlocking { app.store.open(app.store.import(Uri.fromFile(epub(title, body)))).getOrThrow().let(app.store::close) }
        session.edit().putBoolean("inReader", true).commit()
    }

    private fun viewIntent(epub: File) = Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromFile(epub))

    private fun view(epub: File) { scenario = ActivityScenario.launch(viewIntent(epub)) }

    private fun showing(text: String) = compose.onAllNodes(hasText(text, substring = true)).let { nodes -> nodes.fetchSemanticsNodes().indices.any { nodes[it].isDisplayed() } }

    /** Lets the app run on; the screen only advances while the rule waits. */
    private fun pause(millis: Long) { val until = SystemClock.uptimeMillis() + millis; compose.waitUntil(Patience) { SystemClock.uptimeMillis() > until } }

    private fun waitForPage(text: String) = compose.waitUntil("a page with \"$text\"", Patience) { showing(text) }

    private fun position(id: String) = app.getSharedPreferences("books", 0).getString("position.$id", null)?.let(ReadingPosition::fromJson)?.anchor

    /** Whether this process holds the book's file open. */
    private fun isOpen(id: String) = File("/proc/self/fd").listFiles().orEmpty().any { fd -> runCatching { fd.canonicalPath }.getOrDefault("").endsWith("$id.epub") }

    /** An EPUB with a chapter for each of [bodies]. */
    private fun epub(title: String, vararg bodies: String): File {
        val file = File.createTempFile("open", ".epub", app.cacheDir).apply { deleteOnExit() }
        ZipOutputStream(file.outputStream()).use { zip ->
            fun entry(name: String, text: String) { zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
            entry("mimetype", "application/epub+zip")
            entry("META-INF/container.xml", """<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            entry(
                "content.opf",
                """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">$title</dc:identifier><dc:title>$title</dc:title><dc:language>en</dc:language></metadata><manifest>""" +
                    """<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>""" +
                    bodies.indices.joinToString("") { """<item id="c$it" href="c$it.xhtml" media-type="application/xhtml+xml"/>""" } +
                    "</manifest><spine>" + bodies.indices.joinToString("") { """<itemref idref="c$it"/>""" } + "</spine></package>",
            )
            entry("nav.xhtml", """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body><nav epub:type="toc"><ol><li><a href="c0.xhtml">One</a></li></ol></nav></body></html>""")
            bodies.forEachIndexed { i, body -> entry("c$i.xhtml", """<html xmlns="http://www.w3.org/1999/xhtml"><body>$body</body></html>""") }
        }
        return file
    }

    private companion object {
        const val Prefix = "Open book test"
        const val Patience = 60_000L
        val Sentence = "The harbour was quiet that morning and the boats lay still against the wall. ".repeat(5).trim()
    }
}
