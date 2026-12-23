package co.camilo.readerldx

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import co.camilo.readerldx.ui.common.GlassEffectKey
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The glass effect test (docs/performance): walks every screen through the real app, at the top and scrolled, and
 * checks the blur budget from the [GlassEffectKey] marks that each live `hazeEffect` carries. It proves structure, not
 * cost: how many effects draw, how big they are, and that none draw with blur switched off or for a hidden control.
 * The summed effect area per screen goes to logcat under [Tag], to compare with the previous build.
 */
@RunWith(AndroidJUnit4::class)
class GlassBudgetTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val app get() = context.applicationContext as App
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before fun setUp() {
        assumeTrue("Glass blurs only on API 31+", Build.VERSION.SDK_INT >= 31)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync { app.settings.updateGlassBlur(true) }
        context.getSharedPreferences("session", Context.MODE_PRIVATE).edit().clear().commit()
        // Enough books that the shelf scrolls, each a different file so each is its own book.
        if (app.store.recent().none { it.title.startsWith(BookPrefix) }) runBlocking {
            // A book reaches the shelf once it has been opened.
            repeat(12) { i ->
                val file = app.store.adopt(epub("$BookPrefix ${i + 1}", chapters = if (i == 0) 3 else 1), "budget-$i.epub")
                app.store.open(file).getOrThrow().content.publication.close()
            }
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After fun tearDown() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { app.settings.updateGlassBlur(true) }
        scenario?.close()
    }

    @Test fun everyScreenStaysWithinTheBlurBudget() {
        // Shelf: the icon capsule and the dock.
        checkScreen("shelf", expected = 2, scroll = true)

        open(R.string.settings)
        checkScreen("settings", expected = 1, scroll = true)
        checkBlurOff("settings")
        back()

        open(R.string.dictionary)
        // The search field takes focus; with the keyboard up the header drops inline and solid (no effect).
        checkScreen("dictionary", expected = if (keyboardOpen()) 0 else 1, scroll = false)
        back()

        open(R.string.libraries)
        checkScreen("libraries", expected = 2, scroll = false)
        back()

        // Reader: the page alone draws no glass (hidden chrome leaves composition).
        compose.onAllNodesWithText(BookPrefix, substring = true).onFirst().performClick()
        // The shelf has gone once its settings button has.
        compose.waitUntil(20_000) { compose.onAllNodesWithContentDescription(string(R.string.settings)).fetchSemanticsNodes().isEmpty() }
        checkScreen("reader page", expected = 0, scroll = false)
        // Chrome: the title capsule, its action capsule and the progress panel.
        compose.waitUntil(20_000) {
            if (glass().isEmpty()) tapCenter()
            compose.waitForIdle()
            glass().size == 3
        }
        checkScreen("reader chrome", expected = 3, scroll = false)
        checkBlurOff("reader chrome")
        // Aa sheet: one large effect; the chrome hides as it opens.
        compose.onAllNodesWithContentDescription(string(R.string.reader_typography)).onFirst().performClick()
        checkScreen("reader Aa sheet", expected = 1, scroll = false, wide = true)
    }

    private fun tapCenter() = compose.onRoot().performTouchInput { click(center) }

    private fun open(label: Int) {
        compose.onAllNodesWithContentDescription(string(label)).onFirst().performClick()
        compose.waitForIdle()
    }

    private fun back() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { scenarioActivity()?.onBackPressedDispatcher?.onBackPressed() }
        compose.waitForIdle()
    }

    private fun keyboardOpen(): Boolean {
        compose.waitForIdle()
        var open = false
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = scenarioActivity()?.window?.decorView
            open = view?.let { ViewCompat.getRootWindowInsets(it)?.isVisible(WindowInsetsCompat.Type.ime()) } == true
        }
        return open
    }

    private fun scenarioActivity(): MainActivity? {
        var activity: MainActivity? = null
        scenario?.onActivity { activity = it }
        return activity
    }

    private fun glass(): List<SemanticsNode> =
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(GlassEffectKey), useUnmergedTree = true).fetchSemanticsNodes()

    /**
     * The screen draws exactly [expected] effects at the top and, with [scroll], scrolled; none spans the window's
     * width (a sheet, [wide], may take all but its insets) and none is larger than its control could be.
     */
    private fun checkScreen(name: String, expected: Int, scroll: Boolean, wide: Boolean = false) {
        compose.waitForIdle()
        check(name, "top", expected, wide)
        if (scroll) {
            compose.onRoot().performTouchInput { swipeUp() }
            compose.waitForIdle()
            check(name, "scrolled", expected, wide)
        }
    }

    private fun check(name: String, position: String, expected: Int, wide: Boolean) {
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val nodes = glass()
        assertEquals("$name ($position): glass effects", expected, nodes.size)
        assertTrue("$name ($position): over the budget of 3 effects", nodes.size <= 3)
        nodes.forEach { node ->
            val b = node.boundsInRoot
            assertTrue("$name ($position): an effect spans the window width ($b)", b.width < root.width)
            // A control, not a positioning container: shorter than the window, and only a sheet takes most of it.
            assertTrue("$name ($position): an effect is as tall as the window ($b)", b.height < root.height * (if (wide) .9f else .5f))
        }
        val area = nodes.sumOf { (it.boundsInRoot.width * it.boundsInRoot.height).toDouble() } / (root.width * root.height)
        Log.i(Tag, "%s (%s): %d effects, %.1f %% of the window".format(name, position, nodes.size, area * 100))
    }

    /** With blur switched off, the same screen draws no effect at all. */
    private fun checkBlurOff(name: String) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { app.settings.updateGlassBlur(false) }
        compose.waitForIdle()
        assertEquals("$name with blur off: glass effects", 0, glass().size)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { app.settings.updateGlassBlur(true) }
        compose.waitForIdle()
    }

    private fun string(id: Int) = context.getString(id)

    /** A small valid EPUB 3 with [chapters] chapters of plain paragraphs. */
    private fun epub(title: String, chapters: Int): File {
        val file = File.createTempFile("budget", ".epub", context.cacheDir)
        ZipOutputStream(file.outputStream()).use { zip ->
            // The mimetype entry comes first, stored, as the spec asks.
            val mimetype = "application/epub+zip".toByteArray()
            zip.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED; size = mimetype.size.toLong(); compressedSize = size
                crc = CRC32().apply { update(mimetype) }.value
            })
            zip.write(mimetype)
            fun put(name: String, text: String) { zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
            put("META-INF/container.xml", """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            val ids = (1..chapters).map { "c$it" }
            put("OEBPS/content.opf", """<?xml version="1.0" encoding="UTF-8"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">urn:budget:${title.hashCode()}</dc:identifier><dc:title>$title</dc:title><dc:language>en</dc:language><meta property="dcterms:modified">2026-01-01T00:00:00Z</meta></metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>${ids.joinToString("") { """<item id="$it" href="$it.xhtml" media-type="application/xhtml+xml"/>""" }}</manifest><spine>${ids.joinToString("") { """<itemref idref="$it"/>""" }}</spine></package>""")
            put("OEBPS/nav.xhtml", """<?xml version="1.0" encoding="UTF-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>$title</title></head><body><nav epub:type="toc"><ol>${ids.joinToString("") { """<li><a href="$it.xhtml">Chapter ${it.drop(1)}</a></li>""" }}</ol></nav></body></html>""")
            val paragraph = "The lamp burned low while the river kept its own slow time beyond the window, and every page turned with the sound of rain on the roof. "
            ids.forEach { id ->
                put("OEBPS/$id.xhtml", """<?xml version="1.0" encoding="UTF-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>$id</title></head><body><h1>Chapter ${id.drop(1)}</h1>${(1..40).joinToString("") { "<p>${paragraph.repeat(3)}</p>" }}</body></html>""")
            }
        }
        return file
    }

    private companion object {
        const val Tag = "GlassBudget"
        const val BookPrefix = "Glass budget"
    }
}
