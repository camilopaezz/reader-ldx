package co.camilo.readerldx

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.BackEventCompat
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.core.view.WindowCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import co.camilo.readerldx.book.AppTheme
import co.camilo.readerldx.book.ReaderThemeChoice
import co.camilo.readerldx.book.ReadingPosition
import co.camilo.readerldx.render.Anchor
import co.camilo.readerldx.render.BookLayout
import co.camilo.readerldx.render.MarkerBlock
import co.camilo.readerldx.render.PageGeometry
import co.camilo.readerldx.render.PageText
import co.camilo.readerldx.render.ReaderStyle
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread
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
    /** v2 keeps effects on the main thread, as the app does. v1 can resume one on the worker it waited for, beside the main thread. */
    @get:Rule val compose = createEmptyComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
    private val session = app.getSharedPreferences("session", 0)
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before fun noBookOpen() { session.edit().clear().commit() }

    @After fun removeBooks() {
        scenario?.close()
        session.edit().clear().commit()
        app.store.recent().filter { it.title.startsWith(Prefix) }.forEach(app.store::remove)
        // The run may end here, before the removal reaches the disk, and its book would be missing its file in the next one.
        app.getSharedPreferences("books", 0).edit().commit()
    }

    /** The chapter is long enough that its end is still being laid out when the link to it is followed. */
    @Test fun aJumpAheadOfTheLayoutLandsAndCanBeUndone() = jumpAheadOfTheLayout {}

    /** Turning the device recreates the activity, here while the jump still waits for its page. */
    @Test fun aJumpAheadOfTheLayoutSurvivesRecreation() = jumpAheadOfTheLayout { id ->
        compose.waitUntil("the jump", Patience) { position(id)!! > Anchor(1, 2000, 0) }
        scenario!!.recreate()
    }

    private fun jumpAheadOfTheLayout(meanwhile: (id: String) -> Unit) {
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

        meanwhile(id)
        waitForPage("The far place")
        compose.waitUntil(Patience) { layout.exists() }
        compose.waitForIdle()
        assertTrue("still there once the whole book is laid out", showing("The far place"))
        assertTrue("the page jumped to is the reading position", position(id)!! > Anchor(1, 2000, 0))

        // The way back shows with the controls, which a tap in the middle of the page brings.
        val back = app.getString(R.string.reader_back_to_page, 0).removeSuffix("0")
        assertFalse("no chip over the page alone", showing(back))
        tapTheMiddle()
        compose.waitUntil("the way back", Patience) { showing(back) }
        compose.onNode(hasText(back, substring = true)).performClick()
        waitForPage("Reading here")
    }

    /** Frame by frame: the book and the shelf cross, and the shelf is in its place from the start. */
    @Test fun aBookSlidesInAndOutOverTheShelf() {
        val title = "$Prefix slides"
        val id = runBlocking { app.store.import(Uri.fromFile(epub(title, "<p>The only page.</p>"))).also { app.store.open(it).getOrThrow().let(app.store::close) } }.nameWithoutExtension
        // A black page over a light shelf, so the bars' icons differ.
        val (appTheme, readerTheme) = app.settings.run { appTheme to readerTheme }
        compose.runOnUiThread { app.settings.updateAppTheme(AppTheme.Light); app.settings.updateReaderTheme(ReaderThemeChoice.Black) }
        try {
            scenario = ActivityScenario.launch(MainActivity::class.java)
            waitForPage(title)
            val shelf = app.getString(R.string.shelf_title)
            fun shelfTop() = compose.onNode(hasText(shelf)).fetchSemanticsNode().positionInRoot.y
            val settled = shelfTop()
            compose.mainClock.autoAdvance = false
            compose.onNode(hasText(title)).performClick()
            var crossed = false
            compose.waitUntil("the book", Patience) {
                compose.mainClock.advanceTimeByFrame()
                val page = showing("The only page")
                if (page && showing(shelf)) crossed = true
                page && !showing(shelf)
            }
            assertTrue("the shelf shows while the book comes in", crossed)
            compose.mainClock.advanceTimeBy(1_000)
            assertFalse("the page has its own", darkBarIcons())

            scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.waitUntil("the shelf", Patience) { compose.mainClock.advanceTimeByFrame(); showing(shelf) }
            assertTrue("the page shows while it leaves", showing("The only page"))
            assertTrue("its book is open as long", isOpen(id))
            assertTrue("the bars' icons are the shelf's at once", darkBarIcons())
            assertEquals("the shelf doesn't move down as the bars return", settled, shelfTop())
            compose.mainClock.autoAdvance = true
            compose.waitUntil("the page to go", Patience) { !showing("The only page") }
            compose.waitUntil("the book to be closed", Patience) { !isOpen(id) }
            assertEquals(settled, shelfTop())
        } finally { compose.runOnUiThread { app.settings.updateAppTheme(appTheme); app.settings.updateReaderTheme(readerTheme) } }
    }

    /** The shelf takes taps as soon as it shows, also on the book that is still leaving. */
    @Test fun aBookOpenedAgainWhileItClosesComesBack() {
        val title = "$Prefix again"
        view(epub(title, "<p>The only page.</p>"))
        waitForPage("The only page")
        waitForNoPreparing()
        compose.mainClock.autoAdvance = false
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil("the shelf", Patience) { compose.mainClock.advanceTimeByFrame(); showing(title) }
        compose.mainClock.advanceTimeByFrame()
        assertTrue("still leaving", showing("The only page"))
        compose.onNode(hasText(title)).performClick()
        compose.mainClock.autoAdvance = true
        compose.waitUntil("the shelf to go", Patience) { !showing(app.getString(R.string.shelf_title)) }
        waitForPage("The only page")
        waitForNoPreparing()
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil("the shelf alone", Patience) { showing(title) && !showing("The only page") }
    }

    /** Frame by frame: the page and Contents cross both ways, and a place picked there is the page that comes in. */
    @Test fun contentsSlidesOverThePageAndBack() {
        val epub = epub("$Prefix panes", "<p>The first place.</p>", "<p>The second place.</p>")
        val id = runBlocking { app.store.import(Uri.fromFile(epub)) }.nameWithoutExtension
        app.store.savePosition(id, ReadingPosition(Anchor(1, 0, 0), .5))
        view(epub)
        waitForPage("The second place")
        waitForNoPreparing()
        // A bar of the page's controls is called Contents as well; only the pane lists the chapter.
        val entry = hasText("One") and hasClickAction()
        fun listed() = compose.onAllNodes(entry).fetchSemanticsNodes().isNotEmpty()
        fun openContents() {
            compose.mainClock.autoAdvance = true
            tapTheMiddle()
            compose.waitUntil("the controls", Patience) { showing(app.getString(R.string.reader_contents)) }
            compose.waitForIdle()
            compose.mainClock.autoAdvance = false
            compose.onNode(hasText(app.getString(R.string.reader_contents))).performClick()
            compose.waitUntil("the list", Patience) { compose.mainClock.advanceTimeByFrame(); listed() }
        }

        openContents()
        fun left() = compose.onNode(entry).fetchSemanticsNode().positionInRoot.x
        val entering = left()
        assertTrue("the page shows while Contents comes in", showing("The second place"))
        compose.waitUntil("the page to go", Patience) { compose.mainClock.advanceTimeByFrame(); !showing("The second place") }
        compose.mainClock.advanceTimeBy(1_000)
        assertTrue("Contents slides in", entering > left())
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil("the page", Patience) { compose.mainClock.advanceTimeByFrame(); showing("The second place") }
        assertTrue("Contents shows while it leaves", listed())
        compose.waitUntil("Contents to go", Patience) { compose.mainClock.advanceTimeByFrame(); !listed() }

        // Turning the device: Contents is there without the page, and knows the pages all the same.
        openContents()
        compose.mainClock.autoAdvance = true
        val numbered = hasText("One") and hasText("1")
        compose.waitUntil("the page number", Patience) { compose.onAllNodes(numbered).fetchSemanticsNodes().isNotEmpty() }
        scenario!!.recreate()
        compose.waitUntil("the page number again", Patience) { compose.onAllNodes(numbered).fetchSemanticsNodes().isNotEmpty() }
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil("Contents to go", Patience) { !listed() && showing("The second place") }

        // Picked while the page it was opened from is still leaving.
        openContents()
        compose.mainClock.advanceTimeByFrame()
        assertTrue("still leaving", showing("The second place"))
        compose.onNode(entry).performClick()
        compose.mainClock.autoAdvance = true
        waitForPage("The first place")
        compose.waitUntil("Contents to go", Patience) { !listed() }
        assertFalse(showing("The second place"))
        assertEquals("the place picked is where reading goes on", 0, position(id)!!.chapter)
    }

    /** Back dragged from the edge moves the page and the shelf with it; only letting go there closes the book. */
    @Test fun aBookFollowsTheBackGesture() {
        val title = "$Prefix dragged"
        view(epub(title, "<p>The only page.</p>"))
        waitForPage("The only page")
        waitForNoPreparing()
        val id = app.store.recent().first().id
        val shelf = app.getString(R.string.shelf_title)
        fun left() = compose.onNode(hasText("The only page", substring = true)).fetchSemanticsNode().positionInRoot.x
        val settled = left()

        drag(.5f)
        compose.waitUntil("the shelf under the page", Patience) { showing(shelf) && left() > settled }
        val near = left()
        drag(.9f, starts = false)
        compose.waitUntil("the page to follow", Patience) { left() > near }
        assertTrue("its book is on the shelf under it", showing(title))
        scenario!!.onActivity { it.onBackPressedDispatcher.dispatchOnBackCancelled() }
        compose.waitUntil("the page to return", Patience) { !showing(shelf) && left() == settled }
        assertTrue("still open", isOpen(id))

        drag(.5f)
        compose.waitUntil("the shelf again", Patience) { showing(shelf) }
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil("the shelf alone", Patience) { showing(title) && !showing("The only page") }
        compose.waitUntil("the book to be closed", Patience) { !isOpen(id) }
    }

    /** Back over Contents and over Settings uncovers what is behind them, and giving it up leaves them in place. */
    @Test fun panesAndScreensFollowTheBackGesture() {
        val epub = epub("$Prefix uncovered", "<p>The first place.</p>", "<p>The second place.</p>")
        val id = runBlocking { app.store.import(Uri.fromFile(epub)) }.nameWithoutExtension
        app.store.savePosition(id, ReadingPosition(Anchor(1, 0, 0), .5))
        view(epub)
        waitForPage("The second place")
        waitForNoPreparing()
        tapTheMiddle()
        compose.waitUntil("the controls", Patience) { showing(app.getString(R.string.reader_contents)) }
        compose.onNode(hasText(app.getString(R.string.reader_contents))).performClick()
        compose.waitUntil("Contents", Patience) { !showing("The second place") }
        drag(.1f)
        waitForPage("The second place")
        scenario!!.onActivity { it.onBackPressedDispatcher.dispatchOnBackCancelled() }
        compose.waitUntil("the page to go again", Patience) { !showing("The second place") }
        // The page that was uncovered is not the one a place picked now leads to.
        compose.onNode(hasText("One") and hasClickAction()).performClick()
        waitForPage("The first place")
        compose.waitForIdle()
        assertFalse(showing("The second place"))

        // Back from the jump first, then out of the book.
        repeat(2) { scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }; compose.waitForIdle() }
        // Settings has a section called like the shelf.
        val shelf = "$Prefix uncovered"
        waitForPage(shelf)
        compose.onNode(hasContentDescription(app.getString(R.string.settings))).performClick()
        val theme = app.getString(R.string.app_theme)
        compose.waitUntil("the settings", Patience) { showing(theme) && !showing(shelf) }
        drag(.1f)
        waitForPage(shelf)
        assertTrue("both show", showing(theme))
        scenario!!.onActivity { it.onBackPressedDispatcher.dispatchOnBackCancelled() }
        compose.waitUntil("the settings alone", Patience) { !showing(shelf) }
        drag(.1f)
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil("the shelf alone", Patience) { showing(shelf) && !showing(theme) }
    }

    /** Also without a gesture, and with one behind it: what a cancelled drag leaves must not decide where this starts. */
    @Test fun aScreenLeftWhileItComesInGoesBackFromThere() {
        val title = "$Prefix turned back"
        runBlocking { app.store.import(Uri.fromFile(epub(title, "<p>Never shown.</p>"))).also { app.store.open(it).getOrThrow().let(app.store::close) } }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitForPage(title)
        val theme = app.getString(R.string.app_theme)
        val settings = compose.onNode(hasContentDescription(app.getString(R.string.settings)))
        settings.performClick()
        compose.waitUntil("the settings", Patience) { showing(theme) && !showing(title) }
        drag(.5f)
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil("the shelf", Patience) { showing(title) && !showing(theme) }

        compose.mainClock.autoAdvance = false
        settings.performClick()
        compose.waitUntil("the settings", Patience) { compose.mainClock.advanceTimeByFrame(); showing(theme) }
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        fun left() = compose.onNode(hasText(theme)).fetchSemanticsNode().positionInRoot.x
        val reached = left()
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        // It slows down and turns, as any change under way does.
        var last = reached
        repeat(4) {
            compose.mainClock.advanceTimeByFrame()
            assertTrue("still leaving", showing(theme))
            assertEquals("no jump", last, left(), 60f)
            last = left()
        }
        compose.mainClock.autoAdvance = true
        compose.waitUntil("the shelf alone", Patience) { showing(title) && !showing(theme) }
    }

    /** The server editor has a Back of its own, but not once a book comes in over it. */
    @Test fun backIsForTheBookThatComesInOverTheServerEditor() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitForPage(app.getString(R.string.shelf_title))
        compose.onNode(hasContentDescription(app.getString(R.string.libraries))).performClick()
        val add = app.getString(R.string.add_library)
        waitForPage(add)
        compose.onNode(hasText(add) and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        scenario!!.onActivity { it.startActivity(viewIntent(epub("$Prefix over it", "<p>The only page.</p>")).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
        compose.waitUntil("the book", Patience) { compose.mainClock.advanceTimeByFrame(); session.getBoolean("inReader", false) }
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.autoAdvance = true
        compose.waitUntil("the book to close", Patience) { !session.getBoolean("inReader", true) }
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
        val pipe = pipe()
        val slow = epub("$Prefix slow", "<p>This is the slow book.</p>").readBytes()
        view(pipe)
        scenario!!.onActivity { it.startActivity(viewIntent(epub("$Prefix quick", "<p>This is the quick book.</p>")).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
        pause(2000)
        write(pipe, slow)
        waitForPage("the quick book")
        pause(3000)
        assertTrue(showing("the quick book"))
        assertFalse(showing("the slow book"))
        waitForNoPreparing()
    }

    /** Adding, opening and the first layout read as one wait: said once, never dropped, and over with the first page. */
    @Test fun aSlowBookSaysItIsBeingPreparedUntilItsPageShows() {
        val pipe = pipe()
        // Opens far into a long chapter, so its first layout is a wait of its own.
        val epub = epub("$Prefix long", "<p>$Sentence</p>".repeat(4000) + "<p>The far place.</p>")
        val id = runBlocking { app.store.import(Uri.fromFile(epub)) }.nameWithoutExtension
        app.store.savePosition(id, ReadingPosition(Anchor(0, 4000, 0), 1.0))
        view(pipe)
        waitForPreparing()
        assertEquals("announced as it appears", LiveRegionMode.Polite, compose.onNode(hasText(preparing)).fetchSemanticsNode().config[SemanticsProperties.LiveRegion])
        assertTrue("still on the shelf", showing(app.getString(R.string.shelf_title)))
        // Written on another thread: the pipe holds less than the book.
        val writing = thread { write(pipe, epub.readBytes()) }
        var reader = false
        // One look at each frame: left to itself, the app can go from the wait to the page between two looks.
        compose.mainClock.autoAdvance = false
        compose.waitUntil("the far place", Patience) {
            compose.mainClock.advanceTimeByFrame()
            val screen = compose.onAllNodes(hasText("The far place", substring = true) or hasText(preparing) or isWaiting).fetchSemanticsNodes().filterNot { it.boundsInRoot.isEmpty }
            fun shows(matcher: SemanticsMatcher) = screen.any(matcher::matches)
            val page = shows(hasText("The far place", substring = true))
            if (!page) {
                assertTrue("no gap before the page", shows(hasText(preparing)))
                assertFalse("no second indicator", shows(isWaiting))
                reader = reader || session.getBoolean("inReader", false)
            }
            page
        }
        compose.mainClock.autoAdvance = true
        writing.join()
        assertTrue("waited in the reader too", reader)
        waitForNoPreparing()
    }

    /** A cover is the whole of its page, so the wait goes on until it is there to see. */
    @Test fun aBookThatStartsWithAPictureWaitsForIt() {
        val pipe = pipe()
        val epub = epub("$Prefix cover", """<img src="cover.png" alt=""/>""", picture = largeRedPicture())
        view(pipe)
        waitForPreparing()
        val writing = thread { write(pipe, epub.readBytes()) }
        compose.mainClock.autoAdvance = false
        compose.waitUntil("the wait to end", Patience) {
            compose.mainClock.advanceTimeByFrame()
            compose.onAllNodes(hasText(preparing)).fetchSemanticsNodes().isEmpty()
        }
        val screen = compose.onRoot().captureToImage().toPixelMap()
        assertTrue("the picture is on its page", (0 until screen.height).any { screen[screen.width / 2, it] == Color.Red })
        compose.mainClock.autoAdvance = true
        writing.join()
    }

    @Test fun aBookBeingAddedOverAnotherSaysSoAndItsFailureToo() {
        view(epub("$Prefix open", "<p>This is the open book.</p>"))
        waitForPage("the open book")
        waitForNoPreparing()
        val pipe = pipe()
        scenario!!.onActivity { it.startActivity(viewIntent(pipe).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
        waitForPreparing()
        assertTrue(showing("the open book"))
        write(pipe, "not a book".toByteArray())
        waitForPage(failure)
        waitForNoPreparing()
        assertTrue("the open book stays", showing("the open book"))
    }

    @Test fun aFailedOpeningFromTheShelfClears() {
        val title = "$Prefix broken"
        val file = heldOnTheShelf(title)
        compose.onNode(hasText(title, substring = true)).performClick()
        waitForPreparing()
        write(file, "not a book".toByteArray())
        waitForPage(failure)
        waitForNoPreparing()
        assertTrue("back on the shelf", showing(title))
    }

    @Test fun leavingABookThatIsStillBeingLaidOutClears() {
        val epub = epub("$Prefix left", "<p>$Sentence</p>".repeat(6000))
        val id = runBlocking { app.store.import(Uri.fromFile(epub)) }.nameWithoutExtension
        app.store.savePosition(id, ReadingPosition(Anchor(0, 5999, 0), 1.0))
        view(epub)
        compose.waitUntil("the reader, waiting", Patience) { showing(preparing) && !showing(app.getString(R.string.shelf_title)) }
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForPage(app.getString(R.string.shelf_title))
        waitForNoPreparing()
    }

    @Test fun onlyAWaitThatLastsSaysSo() {
        val title = "$Prefix held"
        val file = heldOnTheShelf(title)
        compose.mainClock.autoAdvance = false
        compose.onNode(hasText(title, substring = true)).performClick()
        compose.mainClock.advanceTimeBy(200)
        assertFalse("a quick book would have flashed it", showing(preparing))
        compose.mainClock.advanceTimeBy(150)
        assertTrue(showing(preparing))
        compose.mainClock.autoAdvance = true
        write(file, "not a book".toByteArray())
        waitForNoPreparing()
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

    private fun darkBarIcons(): Boolean {
        var dark = false
        scenario!!.onActivity { dark = WindowCompat.getInsetsController(it.window, it.window.decorView).isAppearanceLightStatusBars }
        return dark
    }

    private fun showing(text: String) = compose.onAllNodes(hasText(text, substring = true)).let { nodes -> nodes.fetchSemanticsNodes().indices.any { nodes[it].isDisplayed() } }

    /** A back gesture from the left edge, [progress] of the way. */
    private fun drag(progress: Float, starts: Boolean = true) = scenario!!.onActivity {
        val at = BackEventCompat(0f, 0f, progress, BackEventCompat.EDGE_LEFT)
        it.onBackPressedDispatcher.run { if (starts) dispatchOnBackStarted(at); dispatchOnBackProgressed(at) }
    }

    /** What brings and hides the page's controls. */
    private fun tapTheMiddle() {
        scenario!!.onActivity { page ->
            val down = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, page.window.decorView.width * .5f, page.window.decorView.height * .5f, 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                page.dispatchTouchEvent(event)
                event.recycle()
            }
        }
    }

    /** Lets the app run on; the screen only advances while the rule waits. */
    private fun pause(millis: Long) { val until = SystemClock.uptimeMillis() + millis; compose.waitUntil(Patience) { SystemClock.uptimeMillis() > until } }

    /** A wait with no known end; how far a book on the shelf has been read is a bar too. */
    private val isWaiting = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)
    private val preparing = app.getString(R.string.preparing_book)
    private val failure = app.getString(R.string.open_failed, "").trim()

    private fun waitForPreparing() = compose.waitUntil("the preparing indicator", Patience) { showing(preparing) }

    private fun waitForNoPreparing() = compose.waitUntil("the preparing indicator to go", 5_000) { !showing(preparing) }

    /** A file that keeps its reader waiting until [write] fills it. */
    private fun pipe() = File(app.cacheDir, "slow.epub").apply { delete(); Os.mkfifo(path, OsConstants.S_IRUSR or OsConstants.S_IWUSR) }

    /** Shows the shelf with a book whose opening waits until [write] ends it. */
    private fun heldOnTheShelf(title: String): File {
        val file = runBlocking { app.store.import(Uri.fromFile(epub(title, "<p>Never shown.</p>"))).also { app.store.open(it).getOrThrow().let(app.store::close) } }
        file.delete()
        Os.mkfifo(file.path, OsConstants.S_IRUSR or OsConstants.S_IWUSR)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitForPage(title)
        return file
    }

    /** Opened both ways, so this never waits for the app to be reading. */
    private fun write(pipe: File, bytes: ByteArray) = RandomAccessFile(pipe, "rw").use { it.write(bytes) }

    private fun waitForPage(text: String) = compose.waitUntil("a page with \"$text\"", Patience) { showing(text) }

    private fun position(id: String) = app.getSharedPreferences("books", 0).getString("position.$id", null)?.let(ReadingPosition::fromJson)?.anchor

    /** Whether this process holds the book's file open. */
    private fun isOpen(id: String) = File("/proc/self/fd").listFiles().orEmpty().any { fd -> runCatching { fd.canonicalPath }.getOrDefault("").endsWith("$id.epub") }

    /** A PNG that takes a while to decode but little room: one color, written a row at a time. */
    private fun largeRedPicture(): ByteArray {
        val side = 20_000
        val data = ByteArrayOutputStream().also { out ->
            val row = ByteArray(1 + side * 3) { if (it % 3 == 1) -1 else 0 }
            DeflaterOutputStream(out, Deflater(Deflater.BEST_SPEED)).use { zip -> repeat(side) { zip.write(row) } }
        }.toByteArray()
        return ByteArrayOutputStream().also { out -> DataOutputStream(out).run {
            fun chunk(type: String, body: ByteArray) {
                val typed = type.toByteArray() + body
                writeInt(body.size); write(typed); writeInt(CRC32().apply { update(typed) }.value.toInt())
            }
            write(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10))
            chunk("IHDR", ByteBuffer.allocate(13).putInt(side).putInt(side).put(8).put(2).array())
            chunk("IDAT", data)
            chunk("IEND", ByteArray(0))
        } }.toByteArray()
    }

    /** An EPUB with a chapter for each of [bodies], which can show [picture] as cover.png. */
    private fun epub(title: String, vararg bodies: String, picture: ByteArray? = null): File {
        val file = File.createTempFile("open", ".epub", app.cacheDir).apply { deleteOnExit() }
        ZipOutputStream(file.outputStream()).use { zip ->
            fun entry(name: String, text: String) { zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
            entry("mimetype", "application/epub+zip")
            entry("META-INF/container.xml", """<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            entry(
                "content.opf",
                """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">$title</dc:identifier><dc:title>$title</dc:title><dc:language>en</dc:language></metadata><manifest>""" +
                    """<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>""" +
                    (if (picture != null) """<item id="cover" href="cover.png" media-type="image/png"/>""" else "") +
                    bodies.indices.joinToString("") { """<item id="c$it" href="c$it.xhtml" media-type="application/xhtml+xml"/>""" } +
                    "</manifest><spine>" + bodies.indices.joinToString("") { """<itemref idref="c$it"/>""" } + "</spine></package>",
            )
            entry("nav.xhtml", """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body><nav epub:type="toc"><ol><li><a href="c0.xhtml">One</a></li></ol></nav></body></html>""")
            picture?.let { zip.putNextEntry(ZipEntry("cover.png")); zip.write(it); zip.closeEntry() }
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
