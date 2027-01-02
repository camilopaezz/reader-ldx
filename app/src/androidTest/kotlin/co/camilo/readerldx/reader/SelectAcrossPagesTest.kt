package co.camilo.readerldx.reader

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.geometry.Offset
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import co.camilo.readerldx.App
import co.camilo.readerldx.MainActivity
import co.camilo.readerldx.R
import co.camilo.readerldx.book.AnnotationStore
import co.camilo.readerldx.book.Highlight
import co.camilo.readerldx.book.ReadingPosition
import co.camilo.readerldx.dictionary.RecentLookup
import co.camilo.readerldx.render.Anchor
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * One selection over several pages, with real touches on the real reader. The highlight it makes says what was
 * selected; the saved reading position says which page is showing. The handles and the menu are read the way
 * TalkBack reads them. No Compose rule: it would run the app on a clock of its own, and these holds take real time.
 */
@RunWith(AndroidJUnit4::class)
class SelectAcrossPagesTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as App
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var activity: MainActivity
    private val end get() = app.getString(R.string.selection_end)
    private val start get() = app.getString(R.string.selection_start)

    @Before fun openBook() {
        launch("select-pages.epub") { 5 }
        waitFor("the whole book to be paginated") { position() != null && laidOut() }
        settle()
    }

    private fun launch(name: String, cover: Boolean = false, paragraphs: (Int) -> Int) {
        app.getSharedPreferences("session", 0).edit().putBoolean("inReader", false).commit()
        val epub = File(app.cacheDir, name).also { writeEpub(it, cover, paragraphs) }
        scenario = ActivityScenario.launch(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromFile(epub)))
        scenario.onActivity { activity = it }
    }

    private fun laidOut() = File(app.cacheDir, "layouts/${book()!!.id}.pages").exists()

    @After fun removeBook() {
        scenario.close()
        while (true) app.store.remove(book() ?: break)
        // On disk before the process is killed after the last test, or the next run opens where this one left off.
        app.getSharedPreferences("books", 0).edit().commit()
    }

    @Test fun aLongPressDragGoesOnOverSeveralPages() {
        val pages = stops(2)
        finger(Offset(.5f, .5f)) {
            pause(LongPress)
            to(Bottom); pause(Hold)
            to(Middle); to(Bottom); pause(Hold)
        }
        assertEquals("two holds turn two pages", pages[2], position())
        node(end)
        assertFalse("its start is not", shown(start))
        val h = highlight()
        assertTrue("it starts where the finger went down", h.span.start > pages[0] && h.span.start < pages[1])
        assertTrue("it takes in the third page's first word", h.span.end > pages[2] && h.span.end.char < pages[2].char + 40)
        assertTrue("and all of the second page", h.text.length > 600)
    }

    @Test fun aFingerLeftAtTheEdgeTurnsOnePage() {
        val pages = stops(1)
        finger(Offset(.5f, .5f)) { pause(LongPress); to(Bottom); pause(4 * Hold); to(Offset(.4f, .985f)); pause(Hold) }
        assertEquals(pages[1], position())
    }

    @Test fun passingTheEdgeTurnsNothing() {
        val pages = stops(1)
        finger(Offset(.5f, .5f)) { pause(LongPress); to(Bottom); pause(250); to(Middle); pause(Hold) }
        assertEquals(pages[0], position())
        node(end); node(start)
    }

    @Test fun aDragUpwardsGoesBackAPage() {
        val pages = stops(1)
        tap(.93f); settle()
        finger(Offset(.5f, .5f)) { pause(LongPress); to(Top); pause(Hold) }
        assertEquals(pages[0], position())
        node(start)
        assertFalse(shown(end))
        val h = highlight()
        assertTrue(h.span.start >= pages[0] && h.span.start < pages[1])
        assertTrue(h.span.end > pages[1])
    }

    /** The end handle carries the selection into the next chapter, then the start is found and moved on its own page. */
    @Test fun handlesWorkOnBothSidesOfAChapterBreak() {
        val stops = stops(6)
        val last = stops.indexOfFirst { it.chapter == 1 } - 1
        repeat(last) { tap(.93f); settle() }
        finger(Offset(.5f, .3f)) { pause(LongPress) }
        settle()
        val from = highlight().span.start
        finger(handle(end)) { to(Offset(.5f, .8f)); to(Bottom); pause(Hold) }
        settle()
        assertEquals(stops[last + 1], position())
        waitFor("the highlight to grow") { saved().span.end.chapter == 1 }
        val across = saved()
        assertEquals("the start stays put", from, across.span.start)
        assertTrue("it takes in the next chapter's first word", across.text.endsWith("wall.\n\nPart"))

        // The selection goes on elsewhere, so the page can be swiped to follow it.
        finger(Offset(.3f, .6f)) { to(Offset(.8f, .6f)); }
        settle()
        assertEquals(stops[last], position())
        node(start)
        assertFalse(shown(end))
        finger(handle(start)) { to(Offset(.5f, .12f)) }
        settle()
        waitFor("the highlight to start sooner") { saved().span.start < from }
        assertEquals("the end stays put on the other page", across.span.end, saved().span.end)
    }

    @Test fun talkBackCanCarryAnEndToTheNextPage() {
        val pages = stops(1)
        finger(Offset(.5f, .5f)) { pause(LongPress) }
        settle()
        act(end, R.string.selection_next_page)
        assertEquals(pages[1], position())
        act(end, R.string.selection_word_forward)
        act(end, R.string.selection_word_forward)
        act(end, R.string.selection_word_back)
        val h = highlight()
        assertTrue(h.span.start < pages[1] && h.span.end > pages[1])
    }

    /**
     * A book opens with only the chapter being read laid out. A hold at its start waits for the chapter before, which
     * comes with the rest of the book: the pager is replaced under the finger, and the new page isn't measured yet.
     */
    @Test fun aHoldWaitsForAPageThatIsNotLaidOutYet() {
        removeBook()
        val big = { chapter: Int -> if (chapter == 1) 2400 else 3 }
        launch("select-big.epub", paragraphs = big)
        waitFor("the big book to be paginated") { position() != null && laidOut() }
        // Again from the second chapter, as if for the first time.
        val id = book()!!.id
        scenario.close()
        app.store.savePosition(id, ReadingPosition(Anchor(1, 0, 0), .9))
        File(app.cacheDir, "layouts/$id.pages").delete()
        launch("select-big.epub", paragraphs = big)
        waitFor("the second chapter") { onScreen("Part 2") }
        finger(Offset(.5f, .4f)) {
            pause(LongPress)
            assertFalse("the first chapter isn't laid out yet", laidOut())
            to(Top)
            waitFor("the first chapter") { laidOut() }
            pause(Hold)
            // The drag outlives the pager it began on, and follows the finger on the page it waited for.
            to(Offset(.5f, .3f)); pause(200); to(Offset(.4f, .25f))
        }
        node(start)
        assertFalse(shown(end))
        val h = highlight()
        assertEquals("one page back, in the first chapter", 0, h.span.start.chapter)
        assertEquals(2400, h.span.start.block)
        assertEquals(1, h.span.end.chapter)
        assertTrue(h.text.contains("wall.\n\nPart 2"))
    }

    @Test fun aLongPressOnAPictureIsNoTap() {
        removeBook()
        launch("select-cover.epub", cover = true) { 5 }
        waitFor("the book with a cover to be paginated") { position() != null && laidOut() }
        settle()
        val cover = position()!!
        assertEquals("it opens on the picture", 0, cover.chapter)
        finger(Offset(.93f, .5f)) { pause(LongPress) }
        assertEquals(cover, position())
        assertFalse(shown(end))
        tap(.93f); settle()
        assertEquals("a tap still turns it", 1, position()!!.chapter)
    }

    /** A word brings the Look up sheet up by itself, with the menu still there; a passage doesn't. One tap closes both. */
    @Test fun aWordIsLookedUpAndAPassageIsNot() {
        val sheet = app.getString(R.string.search_in_book)
        val highlight = app.getString(R.string.highlight)
        val lookUp = app.getString(R.string.look_up)
        // Low on the page, where the sheet would cover it.
        finger(Offset(.5f, .85f)) { pause(LongPress) }
        waitFor("the sheet") { shown(sheet) }
        assertTrue("the menu is up with it", shown(highlight))
        assertFalse("looking up is already done", shown(lookUp))
        assertTrue("the word is lifted clear of the sheet", handle(end).y < .62f)
        // Dragged on over more words, it is a passage: the sheet leaves.
        finger(handle(end)) { to(Offset(.5f, .3f)) }
        settle()
        assertFalse(shown(sheet))
        node(lookUp)
        tap(.5f); settle()
        assertFalse(shown(end))

        finger(Offset(.5f, .5f)) { pause(LongPress) }
        waitFor("the sheet again") { shown(sheet) }
        touchAt(Offset(.5f, .2f)); settle()
        assertFalse("one tap closes the sheet", shown(sheet))
        assertFalse("and lets go of the word", shown(end))
    }

    /** Back leaves the note editor like a tap outside it: what was typed is saved. */
    @Test fun backKeepsTheNoteBeingWritten() {
        finger(Offset(.5f, .3f)) { pause(LongPress) }
        press(app.getString(R.string.note))
        val field = { instrumentation.uiAutomation.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable } }
        waitFor("the note editor") { field() != null }
        assertTrue(field()!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "A long thought") }))
        settle()
        instrumentation.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("the note to be saved") { highlights().singleOrNull()?.note == "A long thought" }
    }

    /** Page keys work as before beside the sheet that came up by itself. */
    @Test fun aPageKeyTurnsThePageWithAWordSelected() {
        val pages = stops(1)
        finger(Offset(.5f, .85f)) { pause(LongPress) }
        waitFor("the sheet") { shown(app.getString(R.string.search_in_book)) }
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) instrumentation.runOnMainSync { activity.dispatchKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_PAGE_DOWN)) }
        settle()
        assertEquals(pages[1], position())
    }

    /** The second word is looked up while its finger is still down: the sheet is already open. */
    @Test fun everyWordLookedUpIsARecentLookup() = withDictionary { recent ->
        finger(Offset(.5f, .3f)) { pause(LongPress) }
        waitFor("the first word") { recent().size == 1 }
        finger(Offset(.2f, .4f)) { pause(3 * LongPress) }
        assertEquals(2, recent().size)
    }

    /** Back belongs to the dictionary, also over a menu that has a Back of its own. */
    @Test fun backLeavesTheDictionaryOverTheHighlightColors() = withDictionary { recent ->
        finger(Offset(.5f, .3f)) { pause(LongPress) }
        waitFor("the word") { recent().size == 1 }
        highlight()
        val open = app.getString(R.string.open_dictionary)
        press(open)
        waitFor("the dictionary over the page") { !shown(open) }
        settle()
        instrumentation.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("the sheet it came from") { shown(open) }
    }

    private fun withDictionary(test: (recent: () -> List<RecentLookup>) -> Unit) {
        val store = app.settings.dictionaries
        waitFor("the dictionaries") { !store.busy.value }
        store.add(Uri.fromFile(File(app.cacheDir, "select-words.zip").also(::writeDictionary)))
        waitFor("the test dictionary") { store.installed.value.any { it.dictionary.name == Title } }
        val installed = store.installed.value.single { it.dictionary.name == Title }
        fun recent() = store.history.recent.value.filter { it.dictionaryId == installed.id }
        try { test(::recent) } finally {
            instrumentation.runOnMainSync { recent().forEach(store.history::remove) }
            store.remove(installed.dictionary)
            waitFor("the test dictionary to go") { !store.busy.value }
        }
    }

    private fun act(handle: String, label: Int) {
        val node = node(handle)
        assertTrue(node.performAction(node.actionList.single { it.label == app.getString(label) }.id))
        settle()
    }

    /** Where each of the first pages starts, back at the first one afterwards. */
    private fun stops(turns: Int): List<Anchor> {
        val stops = mutableListOf(position()!!)
        repeat(turns) { tap(.93f); settle(); stops += position()!! }
        repeat(turns) { tap(.07f); settle() }
        assertEquals(stops.first(), position())
        return stops
    }

    private fun find(description: String): AccessibilityNodeInfo? {
        fun search(node: AccessibilityNodeInfo): AccessibilityNodeInfo? =
            if (node.contentDescription?.toString() == description || node.text?.toString() == description) node
            else (0 until node.childCount).firstNotNullOfOrNull { i -> node.getChild(i)?.let(::search) }
        return instrumentation.uiAutomation.rootInActiveWindow?.let(::search)?.takeIf { it.refresh() && it.isVisibleToUser }
    }

    /** Whether a page showing [text] is up. */
    private fun onScreen(text: String): Boolean {
        fun search(node: AccessibilityNodeInfo): Boolean = node.text?.contains(text) == true || (0 until node.childCount).any { i -> node.getChild(i)?.let(::search) == true }
        return instrumentation.uiAutomation.rootInActiveWindow?.let(::search) == true
    }

    private fun shown(handle: String): Boolean = find(handle) != null

    private fun node(description: String): AccessibilityNodeInfo {
        waitFor(description) { shown(description) }
        return find(description)!!
    }

    private fun handle(name: String): Offset {
        val box = Rect().also(node(name)::getBoundsInScreen)
        val page = activity.window.decorView
        return Offset(box.exactCenterX() / page.width, box.exactCenterY() / page.height)
    }

    private fun highlight(): Highlight {
        press(app.getString(R.string.highlight))
        waitFor("the highlight to be saved") { highlights().isNotEmpty() }
        return saved()
    }

    private fun press(label: String) {
        // Compose reports a button's label as a child of the button.
        waitFor(label) { shown(label) }
        assertTrue(generateSequence(find(label)!!) { it.parent }.first { it.isClickable }.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun highlights() = AnnotationStore(File(app.filesDir, "annotations/${book()!!.id}.json")).highlights.value

    private fun saved() = highlights().single()

    private inner class Finger(var at: Offset) {
        val down = SystemClock.uptimeMillis()
        fun pause(millis: Long) = SystemClock.sleep(millis)
        fun to(target: Offset) {
            val from = at
            for (step in 1..10) { SystemClock.sleep(16); at = from + (target - from) * (step / 10f); touch(down, MotionEvent.ACTION_MOVE, at) }
        }
    }

    private fun finger(at: Offset, moves: Finger.() -> Unit) {
        val finger = Finger(at)
        touch(finger.down, MotionEvent.ACTION_DOWN, at)
        finger.moves()
        touch(finger.down, MotionEvent.ACTION_UP, finger.at)
        settle()
    }

    private fun tap(x: Float) = touchAt(Offset(x, .5f))

    private fun touchAt(at: Offset) {
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) touch(down, action, at)
    }

    private fun touch(down: Long, action: Int, at: Offset) = instrumentation.runOnMainSync {
        val page = activity.window.decorView
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, page.width * at.x, page.height * at.y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        activity.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun book() = app.store.recent().firstOrNull { it.title == Title }

    private fun position(): Anchor? = book()?.let { b ->
        app.getSharedPreferences("books", 0).getString("position.${b.id}", null)?.let(ReadingPosition::fromJson)?.anchor
    }

    private fun waitFor(what: String, done: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 40_000
        while (!done()) { assertTrue("timed out waiting for $what", SystemClock.uptimeMillis() < until); SystemClock.sleep(50) }
    }

    private fun settle() = SystemClock.sleep(900)

    /** A StarDict dictionary of the book's words. */
    private fun writeDictionary(file: File) = ZipOutputStream(file.outputStream()).use { zip ->
        fun entry(name: String, bytes: ByteArray) { zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
        val words = Sentence.lowercase().split(Regex("\\W+")).filter(String::isNotEmpty).toSet()
        val index = ByteArrayOutputStream().also { out -> DataOutputStream(out).run { words.forEach { write("$it\u0000".toByteArray()); writeInt(0); writeInt(4) } } }.toByteArray()
        entry("words.ifo", "StarDict's dict ifo file\nversion=3.0.0\nbookname=$Title\nwordcount=${words.size}\nidxfilesize=${index.size}\nsametypesequence=m\n".toByteArray())
        entry("words.idx", index)
        entry("words.dict", "word".toByteArray())
    }

    private fun writeEpub(file: File, cover: Boolean, paragraphs: (Int) -> Int) = ZipOutputStream(file.outputStream()).use { zip ->
        // A fixed time, so writing the same book again keeps its id.
        fun entry(name: String, bytes: ByteArray) { zip.putNextEntry(ZipEntry(name).apply { time = 1_000_000_000_000 }); zip.write(bytes); zip.closeEntry() }
        fun entry(name: String, text: String) = entry(name, text.toByteArray())
        val chapters = 1..3
        entry("mimetype", "application/epub+zip")
        entry("META-INF/container.xml", """<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
        entry(
            "content.opf",
            """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">select-pages</dc:identifier><dc:title>$Title</dc:title><dc:language>en</dc:language></metadata><manifest>""" +
                """<item id="picture" href="picture.png" media-type="image/png"/>""" + chapters.joinToString("") { """<item id="c$it" href="c$it.xhtml" media-type="application/xhtml+xml"/>""" } +
                "</manifest><spine>" + chapters.joinToString("") { """<itemref idref="c$it"/>""" } + "</spine></package>",
        )
        val paragraph = "<p>" + Sentence.repeat(12) + "</p>"
        val picture = ByteArrayOutputStream().also { Bitmap.createBitmap(300, 450, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }.compress(Bitmap.CompressFormat.PNG, 100, it) }
        entry("picture.png", picture.toByteArray())
        chapters.forEach {
            val body = if (cover && it == 1) """<img src="picture.png" alt=""/>""" else "<p>Part $it</p>" + paragraph.repeat(paragraphs(it))
            entry("c$it.xhtml", """<html xmlns="http://www.w3.org/1999/xhtml"><body>$body</body></html>""")
        }
    }

    private companion object {
        const val Title = "Select across pages"
        const val Sentence = "The harbour was quiet that morning and the boats lay still against the wall. "
        const val LongPress = 700L
        const val Hold = 1100L
        val Middle = Offset(.5f, .5f)
        /** In the margins, below the last line and above the first. */
        val Bottom = Offset(.5f, .985f)
        val Top = Offset(.5f, .015f)
    }
}
