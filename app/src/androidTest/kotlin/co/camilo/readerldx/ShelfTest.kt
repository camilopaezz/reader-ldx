package co.camilo.readerldx

import android.net.Uri
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The shelf shows the books on the device, and a removed one leaves it for good unless undone. None of these files is a real book. */
@RunWith(AndroidJUnit4::class)
class ShelfTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
    private val session = app.getSharedPreferences("session", 0)
    private var scenario: ActivityScenario<MainActivity>? = null
    private val added = mutableListOf<File>()

    @Before fun noBookOpen() { session.edit().clear().commit() }

    @After fun removeBooks() {
        scenario?.close()
        app.store.recent().filter { it.file in added }.forEach(app.store::remove)
    }

    @Test fun aDownloadAppearsWithoutBeingOpened() {
        launch()
        val file = download("$Prefix download")
        waitFor("the downloaded book") { showing("$Prefix download") }
        assertTrue("its author too", showing("An Author"))
        assertEquals("on the shelf, not where reading was left", null, app.store.lastRead()?.takeIf { it.id == file.nameWithoutExtension })
    }

    @Test fun aFileThatCannotBeOpenedCanBeRemoved() {
        val source = File(app.cacheDir, "$Prefix broken.epub").apply { writeText("not a book") }
        val file = runBlocking { app.store.import(Uri.fromFile(source)) }.also(added::add)
        assertTrue(runBlocking { app.store.open(file) }.isFailure)
        launch()
        val title = app.store.recent().first { it.file == file }.title
        remove(title)
        waitFor("the row to go") { !listed(title) }
        scenario!!.close()
        scenario = null
        waitFor("the file to go") { !file.exists() }
    }

    /** What a restored backup leaves: everything remembered about the book, but not its file. */
    @Test fun aBookWithoutItsFileSaysWhatToDo() {
        val file = download("$Prefix restored")
        app.getSharedPreferences("books", 0).edit().putLong("opened.${file.nameWithoutExtension}", System.currentTimeMillis()).commit()
        file.delete()
        launch()
        val missing = app.getString(R.string.shelf_missing)
        waitFor("the book without its file") { showing("$Prefix restored") && showing(missing) }
        download("$Prefix restored")
        waitFor("the book with its file") { showing("$Prefix restored") && !showing(missing) }
    }

    /** Turning the device recreates the activity while Undo is still on offer. */
    @Test fun aRemovedBookStaysRemovedOnceTheActivityIsRecreated() {
        val file = download("$Prefix turned")
        launch()
        remove("$Prefix turned")
        waitFor("undo") { showing(undo) }
        scenario!!.recreate()
        waitFor("the shelf") { showing(app.getString(R.string.shelf_title)) }
        assertFalse("back on the shelf", showing("$Prefix turned"))
        waitFor("the file to go") { !file.exists() }
    }

    @Test fun undoBringsBackTheBookRemovedLast() {
        val first = download("$Prefix first")
        val second = download("$Prefix second")
        launch()
        remove("$Prefix first")
        waitFor("undo") { showing(undo) }
        remove("$Prefix second")
        waitFor("the second removal") { showing(app.getString(R.string.book_removed, "$Prefix second")) }
        assertFalse("the first one came back", listed("$Prefix first"))
        assertFalse("the second one came back with the first one's removal", listed("$Prefix second"))
        compose.onNode(hasText(undo)).performClick()
        waitFor("the second book") { listed("$Prefix second") }
        assertFalse("the first one came back", listed("$Prefix first"))
        assertTrue(second.exists())
        assertFalse(first.exists())
    }

    /** Frame by frame: the row below slides into the place a removed book leaves, and back down on Undo. */
    @Test fun rowsSlideAsABookGoesAndComesBack() {
        download("$Prefix below")
        // Listed newest first, by whole seconds on some devices.
        Thread.sleep(1_100)
        download("$Prefix above")
        launch()
        waitFor("both rows") { listed("$Prefix above") && listed("$Prefix below") }
        compose.waitForIdle()
        fun top() = compose.onNode(hasText("$Prefix below")).fetchSemanticsNode().positionInRoot.y
        val low = top()
        fun move(act: () -> Unit): List<Float> {
            compose.mainClock.autoAdvance = false
            act()
            val tops = List(60) { compose.mainClock.advanceTimeByFrame(); top() }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            return tops + top()
        }
        compose.onNode(hasContentDescription(menu("$Prefix above"))).performClick()
        waitFor("the menu") { showing(app.getString(R.string.remove)) }
        val up = move { compose.onNode(hasText(app.getString(R.string.remove))).performClick() }
        val high = up.last()
        assertTrue("the row moved up", high < low)
        assertTrue("through places between: $up", up.count { it > high + 1 && it < low - 1 } > 2)
        waitFor("undo") { showing(undo) }
        val down = move { compose.onNode(hasText(undo)).performClick() }
        assertEquals(low, down.last())
        assertTrue("and back through them: $down", down.count { it > high + 1 && it < low - 1 } > 2)
    }

    private fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("the shelf") { showing(app.getString(R.string.shelf_title)) }
    }

    private fun download(title: String) = runBlocking {
        app.store.adopt(File.createTempFile("download", ".epub", app.cacheDir).apply { writeText(title) }, "file.epub", title, "An Author")
    }.also(added::add)

    private fun remove(title: String) {
        waitFor(title) { listed(title) }
        compose.onNode(hasContentDescription(menu(title))).performClick()
        val remove = app.getString(R.string.remove)
        waitFor("the menu") { showing(remove) }
        compose.onNode(hasText(remove)).performClick()
    }

    private val undo = app.getString(R.string.undo)
    private fun menu(title: String) = app.getString(R.string.more_for, title)

    private fun listed(title: String) = compose.onAllNodes(hasContentDescription(menu(title))).fetchSemanticsNodes().isNotEmpty()

    private fun showing(text: String) = compose.onAllNodes(hasText(text)).let { nodes -> nodes.fetchSemanticsNodes().indices.any { nodes[it].isDisplayed() } }

    private fun waitFor(what: String, condition: () -> Boolean) = compose.waitUntil(what, 15_000) { condition() }

    private companion object { const val Prefix = "Shelf test" }
}
