package co.camilo.readerldx.reader

import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.core.view.children
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import co.camilo.readerldx.App
import co.camilo.readerldx.MainActivity
import co.camilo.readerldx.book.ReadingPosition
import co.camilo.readerldx.render.Anchor
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * N quick turns move N pages, even when each lands inside the slide of the one before. Drives the real
 * activity, so the tap zones, the pager and the volume keys all take part. Events go straight to the activity:
 * Instrumentation's own injection waits for animations to end, which is exactly what must not happen here.
 *
 * On a fresh device, dismiss the system's "Viewing full screen" card once first: it takes the first taps.
 */
@RunWith(AndroidJUnit4::class)
class FastPageTurnTest {
    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as App
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var activity: MainActivity
    private var volumeKeys = false
    private var animated = true

    @Before fun openBook() {
        volumeKeys = app.settings.volumeKeys
        animated = app.settings.animatePageTurns
        instrumentation.runOnMainSync { app.settings.updateVolumeKeys(true); app.settings.updateAnimatePageTurns(true) }
        // Otherwise the book that was open last would come back over the test's.
        app.getSharedPreferences("session", 0).edit().putBoolean("inReader", false).commit()
        val epub = File(app.cacheDir, "fast-turns.epub").also(::writeEpub)
        scenario = ActivityScenario.launch(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromFile(epub)))
        scenario.onActivity { activity = it }
        waitFor("the whole book to be paginated") { position() != null && app.cacheDir.resolve("layouts/${book()!!.id}.pages").exists() }
        settle()
    }

    @After fun removeBook() {
        scenario.close()
        book()?.let(app.store::remove)
        instrumentation.runOnMainSync { app.settings.updateVolumeKeys(volumeKeys); app.settings.updateAnimatePageTurns(animated) }
    }

    @Test fun quickTapsEachTurnAPage() = quickTurns(forward = { tap(.93f) }, back = { tap(.07f) })

    @Test fun quickVolumeKeysEachTurnAPage() =
        quickTurns(forward = { press(KeyEvent.KEYCODE_VOLUME_DOWN) }, back = { press(KeyEvent.KEYCODE_VOLUME_UP) })

    @Test fun quickTurnsWithoutTheAnimationEachTurnAPage() {
        instrumentation.runOnMainSync { app.settings.updateAnimatePageTurns(false) }
        quickTapsEachTurnAPage()
        repeat(Turns) { tap(.07f); settle() }
        quickVolumeKeysEachTurnAPage()
    }

    /** A swipe that starts while a tap's turn is still sliding turns a page of its own. */
    @Test fun aSwipeDuringATurnTurnsAPage() {
        val stops = mutableListOf(position()!!)
        repeat(Turns) { tap(.93f); settle(); stops += position()!! }
        repeat(Turns) { tap(.07f); settle() }
        for (gap in listOf(40L, 90L, 150L)) {
            tap(.93f); SystemClock.sleep(gap); swipe(.8f, .2f); settle()
            assertEquals("a tap and a swipe forward, $gap ms apart", stops[2], position())
            tap(.07f); SystemClock.sleep(gap); swipe(.2f, .8f); settle()
            assertEquals("a tap and a swipe back, $gap ms apart", stops[0], position())
        }
    }

    /** A swiped page settles on its own, and a tap meanwhile is another turn, not a finger stopping the slide. */
    @Test fun aTapWhileASwipedPageSettlesTurnsAPage() {
        val stops = mutableListOf(position()!!)
        repeat(Turns) { tap(.93f); settle(); stops += position()!! }
        repeat(Turns) { tap(.07f); settle() }
        for (gap in listOf(20L, 60L, 120L, 200L, 300L, 400L)) {
            swipe(.8f, .2f); SystemClock.sleep(gap); tap(.93f); settle()
            assertEquals("a swipe and a tap forward, $gap ms apart", stops[2], position())
            swipe(.2f, .8f); SystemClock.sleep(gap); tap(.07f); settle()
            assertEquals("a swipe and a tap back, $gap ms apart", stops[0], position())
        }
        swipe(.8f, .2f); repeat(3) { SystemClock.sleep(60); tap(.93f) }; settle()
        assertEquals("a swipe and three taps", stops[4], position())
        repeat(4) { tap(.07f); settle() }
        swipe(.8f, .2f); SystemClock.sleep(60); tap(.07f); settle()
        assertEquals("a tap back undoes the swipe", stops[0], position())
    }

    /** The slide is still the finger's to catch, and the middle of the page turns nothing. */
    @Test fun aSlidingPageCanStillBeCaught() {
        val stops = mutableListOf(position()!!)
        repeat(3) { tap(.93f); settle(); stops += position()!! }
        repeat(2) { tap(.07f); settle() }
        for (gap in listOf(40L, 120L)) {
            swipe(.8f, .2f); SystemClock.sleep(gap); swipe(.2f, .8f); settle()
            assertEquals("dragged back, $gap ms later", stops[1], position())
            swipe(.8f, .2f); SystemClock.sleep(gap); tap(.5f); settle()
            assertEquals("a tap in the middle, $gap ms later", stops[2], position())
            tap(.07f); settle()
            tap(.93f); SystemClock.sleep(gap); tap(.5f); settle()
            assertEquals("a tap in the middle of a turn, $gap ms later", stops[2], position())
            tap(.07f); settle()
            // Caught and put back where it came from before the finger lifts.
            tap(.93f); SystemClock.sleep(gap); drag(.3f, .2f, .8f); settle()
            assertEquals("a turn dragged back, $gap ms later", stops[1], position())
            // Pushed along slowly, or fast but at rest before the lift: no turn of its own, whichever way the slide settles.
            for (push in listOf({ swipe(.5f, .4f, millis = 300) }, { drag(.75f, .3f) })) {
                tap(.93f); SystemClock.sleep(gap); push(); settle()
                assertTrue("a turn pushed on, $gap ms later", position() in stops.subList(1, 3))
                if (position() == stops[2]) { tap(.07f); settle() }
            }
        }
    }

    /** The glass header and panel are above the page; turning under them is no different. */
    @Test fun quickVolumeKeysWithTheMenuOpenEachTurnAPage() {
        tap(.5f); settle()
        quickVolumeKeysEachTurnAPage()
    }

    /** The first pages show before the rest is laid out: more arrive under the turns, then the whole book replaces its first chapter. */
    @Test fun quickTurnsWhileTheBookIsLaidOutEachTurnAPage() {
        scenario.close()
        book()?.let(app.store::remove)
        val epub = File(app.cacheDir, "fast-turns-long.epub").also { writeEpub(it, paragraphs = 6000) }
        val id = runBlocking { app.store.import(Uri.fromFile(epub)) }.nameWithoutExtension
        val start = Anchor(1, 0, 0)
        app.store.savePosition(id, ReadingPosition(start, .0))
        scenario = ActivityScenario.launch(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromFile(epub)))
        scenario.onActivity { activity = it }
        waitFor("the first page") { showing("harbour") }
        val laidOut = { app.cacheDir.resolve("layouts/$id.pages").exists() }
        var turns = 0
        val deadline = SystemClock.uptimeMillis() + 60_000
        while (!laidOut()) {
            check(SystemClock.uptimeMillis() < deadline) { "The book was never laid out" }
            press(KeyEvent.KEYCODE_VOLUME_DOWN); turns++; SystemClock.sleep(70)
        }
        assertTrue("only $turns turns before the book was laid out", turns > 10)
        repeat(3) { press(KeyEvent.KEYCODE_VOLUME_DOWN); turns++; SystemClock.sleep(70) }
        settle()
        val reached = position()
        repeat(turns) { press(KeyEvent.KEYCODE_VOLUME_UP); settle(350) }
        settle()
        assertEquals("$turns turns forward, to $reached, and as many back", start, position())
    }

    /** Its one chapter is the whole book, and too short to show before it is finished: the full list of pages is equal to the first one shown. */
    @Test fun aBookOfOneChapterKeepsItsPlace() {
        scenario.close()
        book()?.let(app.store::remove)
        val epub = File(app.cacheDir, "fast-turns-one.epub").also { writeEpub(it, chapters = 2..2) }
        scenario = ActivityScenario.launch(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromFile(epub)))
        scenario.onActivity { activity = it }
        waitFor("the whole book to be paginated") { position() != null && app.cacheDir.resolve("layouts/${book()!!.id}.pages").exists() }
        settle()
        val start = position()!!
        tap(.93f); settle()
        assertTrue("a turn on from $start, still at ${position()}", position()!! > start)
    }

    /** Unhurried turns say where each page starts; the same number of quick ones has to land there too. */
    private fun quickTurns(forward: () -> Unit, back: () -> Unit) {
        val stops = mutableListOf(position()!!)
        repeat(Turns) { forward(); settle(); stops += position()!! }
        assertEquals("each unhurried turn shows a new page", Turns + 1, stops.distinct().size)
        assertTrue("the turns cross chapters", stops.last().chapter > stops.first().chapter)

        for (gap in listOf(40L, 90L, 150L)) {
            repeat(Turns) { back(); SystemClock.sleep(gap) }
            settle()
            assertEquals("$Turns turns back, $gap ms apart", stops.first(), position())
            repeat(Turns) { forward(); SystemClock.sleep(gap) }
            settle()
            assertEquals("$Turns turns forward, $gap ms apart", stops.last(), position())
        }
        // Forward and back in one burst cancel out.
        for (turn in listOf(forward, back, back, forward, back)) { turn(); SystemClock.sleep(40) }
        settle()
        assertEquals("a mixed burst", stops[Turns - 1], position())
    }

    private fun press(keyCode: Int) {
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) instrumentation.runOnMainSync { activity.dispatchKeyEvent(KeyEvent(action, keyCode)) }
    }

    private fun tap(x: Float) {
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) touch(down, action, x)
    }

    /** One straight movement, by default a flick. */
    private fun swipe(from: Float, to: Float, millis: Long = 80) {
        val down = SystemClock.uptimeMillis()
        touch(down, MotionEvent.ACTION_DOWN, from)
        for (step in 1..5) { SystemClock.sleep(millis / 5); touch(down, MotionEvent.ACTION_MOVE, from + (to - from) * step / 5) }
        touch(down, MotionEvent.ACTION_UP, to)
    }

    /** One finger that visits each of [stops] and rests before it lifts, so nothing is flung. */
    private fun drag(vararg stops: Float) {
        val down = SystemClock.uptimeMillis()
        touch(down, MotionEvent.ACTION_DOWN, stops.first())
        stops.toList().zipWithNext { from, to ->
            for (step in 1..5) { SystemClock.sleep(8); touch(down, MotionEvent.ACTION_MOVE, from + (to - from) * step / 5) }
        }
        SystemClock.sleep(100)
        touch(down, MotionEvent.ACTION_MOVE, stops.last())
        touch(down, MotionEvent.ACTION_UP, stops.last())
    }

    private fun touch(down: Long, action: Int, x: Float) = instrumentation.runOnMainSync {
        val page = activity.window.decorView
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, page.width * x, page.height * .5f, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        activity.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun showing(words: String): Boolean {
        fun SemanticsNode.has(): Boolean = config.getOrNull(SemanticsProperties.Text)?.any { words in it } == true || children.any { it.has() }
        fun View.has(): Boolean = (this as? RootForTest)?.semanticsOwner?.rootSemanticsNode?.has() == true || (this as? ViewGroup)?.children?.any { it.has() } == true
        var found = false
        instrumentation.runOnMainSync { found = activity.window.decorView.has() }
        return found
    }

    private fun book() = app.store.recent().firstOrNull { it.title == Title }

    private fun position(): Anchor? = book()?.let { b ->
        app.getSharedPreferences("books", 0).getString("position.${b.id}", null)?.let(ReadingPosition::fromJson)?.anchor
    }

    private fun settle(millis: Long = 900) = SystemClock.sleep(millis)

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15_000
        while (!condition()) {
            check(SystemClock.uptimeMillis() < deadline) { "Timed out waiting for $what" }
            SystemClock.sleep(100)
        }
    }

    private fun writeEpub(file: File, paragraphs: Int = 4, chapters: IntRange = 1..6) = ZipOutputStream(file.outputStream()).use { zip ->
        fun entry(name: String, text: String) { zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
        entry("mimetype", "application/epub+zip")
        entry("META-INF/container.xml", """<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
        entry(
            "content.opf",
            """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">fast-turns</dc:identifier><dc:title>$Title</dc:title><dc:language>en</dc:language></metadata><manifest>""" +
                """<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>""" +
                chapters.joinToString("") { """<item id="c$it" href="c$it.xhtml" media-type="application/xhtml+xml"/>""" } +
                "</manifest><spine>" + chapters.joinToString("") { """<itemref idref="c$it"/>""" } + "</spine></package>",
        )
        entry("nav.xhtml", """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body><nav epub:type="toc"><ol><li><a href="c${chapters.first}.xhtml">One</a></li></ol></nav></body></html>""")
        // Two or three pages a chapter, so a handful of turns crosses several.
        val paragraph = "<p>" + "The harbour was quiet that morning and the boats lay still against the wall. ".repeat(12) + "</p>"
        chapters.forEach { entry("c$it.xhtml", """<html xmlns="http://www.w3.org/1999/xhtml"><body><h2>$it</h2>${paragraph.repeat(if (it == 2) paragraphs else 4)}</body></html>""") }
    }

    private companion object {
        const val Title = "Fast page turns"
        const val Turns = 5
    }
}
