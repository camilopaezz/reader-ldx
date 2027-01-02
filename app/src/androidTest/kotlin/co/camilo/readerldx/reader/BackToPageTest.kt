package co.camilo.readerldx.reader

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.SystemClock
import android.view.Choreographer
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.core.view.children
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import co.camilo.readerldx.App
import co.camilo.readerldx.MainActivity
import co.camilo.readerldx.R
import co.camilo.readerldx.book.Orientation
import co.camilo.readerldx.book.ReadingPosition
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** "Back to page N" leads to either end of a jump, through the real activity and its semantics. */
@RunWith(AndroidJUnit4::class)
class BackToPageTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as App
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var activity: MainActivity
    private var volumeKeys = false
    private var orientation = Orientation.Auto
    private val style = app.settings.style

    @Before fun openBook() {
        volumeKeys = app.settings.volumeKeys
        orientation = app.settings.orientation
        instrumentation.runOnMainSync { app.settings.updateVolumeKeys(true) }
        // Otherwise the book that was open last would come back over the test's.
        app.getSharedPreferences("session", 0).edit().putBoolean("inReader", false).commit()
        val epub = File(app.cacheDir, "back-to-page.epub").also(::writeEpub)
        scenario = ActivityScenario.launch(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromFile(epub)))
        scenario.onActivity { activity = it }
        waitFor("the whole book to be paginated") { book()?.let { app.cacheDir.resolve("layouts/${it.id}.pages").exists() } == true }
        SystemClock.sleep(900)
        // Start on page 2: the first page is where a lost position would land too.
        press(KeyEvent.KEYCODE_VOLUME_DOWN)
        SystemClock.sleep(900)
        // The menu brings the slider, which the tests jump with.
        tapMiddle()
        waitFor("the menu") { find { it.config.getOrNull(SemanticsActions.SetProgress) != null } != null }
        waitFor("page 2") { onPage(2) }
    }

    @After fun removeBook() {
        scenario.close()
        book()?.let(app.store::remove)
        instrumentation.runOnMainSync {
            app.settings.updateVolumeKeys(volumeKeys)
            app.settings.updateOrientation(orientation)
            app.settings.updateStyle(style)
        }
    }

    @Test fun theChipGoesBackAndForth() {
        val far = jumpToEnd()
        repeat(2) {
            back(to = 2, leaves = far)
            back(to = far, leaves = 2)
        }
    }

    @Test fun theChipShowsOnlyWithTheControls() {
        val far = jumpToEnd()
        tapMiddle()
        waitFor("the chip to leave with the controls") { chip(2) == null && pageLabel() == null }
        tapMiddle()
        waitFor("the chip to return with the controls") { onPage(far) && chip(2) != null }
        back(to = 2, leaves = far)
    }

    /** Leaving, the chip still says where it led; it must not empty first. */
    @Test fun theDismissedChipKeepsItsLabelWhileItLeaves() {
        jumpToEnd()
        SystemClock.sleep(500)
        val back = app.getString(R.string.reader_back_to_page, 2)
        val dismiss = app.getString(R.string.dismiss)
        // Every frame from the tap until the chip is gone: whether its close button and its label are there.
        val frames = mutableListOf<Pair<Boolean, Boolean>>()
        val gone = CountDownLatch(1)
        val everyFrame = object : Choreographer.FrameCallback {
            override fun doFrame(time: Long) {
                val close = findNow { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(dismiss) == true } != null
                frames += close to (findNow { n -> n.texts().any { it == back } } != null)
                if (close) Choreographer.getInstance().postFrameCallback(this) else gone.countDown()
            }
        }
        val close = checkNotNull(described(R.string.dismiss))
        instrumentation.runOnMainSync {
            close.config[SemanticsActions.OnClick].action!!()
            Choreographer.getInstance().postFrameCallback(everyFrame)
        }
        assertTrue("the chip leaves", gone.await(10, TimeUnit.SECONDS))
        val leaving = frames.dropLast(1)
        assertTrue("the chip takes a few frames to leave: $frames", leaving.size > 2)
        assertTrue("the label stays until the chip is gone: $frames", leaving.all { it.second })
    }

    /** After a jump from the contents, the chip slides in with the controls and must not shrink once it is there. */
    @Test fun theChipArrivesWithTheControlsAtItsFullSize() {
        val contents = app.getString(R.string.reader_contents)
        click(find { n -> n.config.getOrNull(SemanticsActions.OnClick) != null && n.texts().any { it == contents } })
        val chapter = { find { n -> n.config.getOrNull(SemanticsActions.OnClick) != null && n.texts().any { it == "One" } } }
        waitFor("the contents") { chapter() != null }
        click(chapter())
        waitFor("the page") { chapter() == null }
        SystemClock.sleep(500)
        // The chip's height in every frame while the controls arrive and settle, once it has been laid out.
        val heights = mutableListOf<Float>()
        val label = app.getString(R.string.reader_back_to_page, 2)
        val settled = CountDownLatch(1)
        val end = SystemClock.uptimeMillis() + 3_000
        val everyFrame = object : Choreographer.FrameCallback {
            override fun doFrame(time: Long) {
                findNow { n -> n.config.getOrNull(SemanticsActions.OnClick) != null && n.texts().any { it == label } }
                    ?.layoutInfo?.coordinates?.takeIf { it.size.height > 0 }?.let { heights += (it.localToWindow(Offset(0f, it.size.height.toFloat())) - it.localToWindow(Offset.Zero)).y }
                if (SystemClock.uptimeMillis() < end) Choreographer.getInstance().postFrameCallback(this) else settled.countDown()
            }
        }
        tapMiddle()
        instrumentation.runOnMainSync { Choreographer.getInstance().postFrameCallback(everyFrame) }
        assertTrue(settled.await(10, TimeUnit.SECONDS))
        assertTrue("the chip shows", heights.isNotEmpty())
        assertTrue("the chip keeps its size: ${heights.distinct()}", heights.all { it > heights.last() - 1 })
    }

    /** Without the controls, a search jump keeps its previous and next, but not the way back. */
    @Test fun aSearchJumpKeepsItsStepperWithoutTheControls() {
        click(described(R.string.reader_search))
        waitFor("the search field") { find { it.config.getOrNull(SemanticsActions.SetText) != null } != null }
        val field = find { it.config.getOrNull(SemanticsActions.SetText) != null }!!
        instrumentation.runOnMainSync { field.config[SemanticsActions.SetText].action!!(AnnotatedString("lighthouse")) }
        val result = { find { n -> n.config.getOrNull(SemanticsActions.OnClick) != null && n.texts().any { "Lighthouse" in it } } }
        waitFor("a result") { result() != null }
        click(result())
        waitFor("the stepper") { labelled("1 of 2") }
        assertTrue("no way back without the controls", described(R.string.reader_back_to_page, 2) == null)
        click(described(R.string.next_result))
        waitFor("the second result") { labelled("2 of 2") }
        tapMiddle()
        waitFor("the way back") { described(R.string.reader_back_to_page, 2) != null && pageLabel() != null }
        val far = pageLabel()!!.first
        click(described(R.string.reader_back_to_page, 2))
        waitFor("page 2, with a chip to page $far") { onPage(2) && chip(far) != null }
    }

    /** Reading on a little from where the jump landed moves that end of it. */
    @Test fun theWayForwardIsThePageThatWasLeft() {
        val far = jumpToEnd()
        press(KeyEvent.KEYCODE_VOLUME_UP)
        waitFor("page ${far - 1}") { onPage(far - 1) }
        back(to = 2, leaves = far - 1)
        back(to = far - 1, leaves = 2)
    }

    @Test fun aNewJumpAfterGoingBackStartsFromThere() {
        val far = jumpToEnd()
        back(to = 2, leaves = far)
        press(KeyEvent.KEYCODE_VOLUME_DOWN)
        waitFor("page 3") { onPage(3) }
        slide(1f)
        waitFor("page $far") { onPage(far) && chip(3) != null }
    }

    /** System Back undoes the jump once; it must not bounce between the two ends. */
    @Test fun systemBackLeavesTheBookOnceTheJumpIsUndone() {
        val far = jumpToEnd()
        systemBack()
        waitFor("page 2 again") { onPage(2) && chip(far) != null }
        SystemClock.sleep(500)
        systemBack()
        waitFor("the book to close") { find { it.config.getOrNull(SemanticsActions.SetProgress) != null } == null && !onPage(2) && !onPage(far) }
    }

    /** A jump is a new reading position, without reading on from it. */
    @Test fun theBookReopensWhereAJumpLed() {
        val far = jumpToEnd()
        click(described(R.string.close_book))
        val row = { find { n -> n.config.getOrNull(SemanticsActions.OnClick) != null && n.texts().any { it == Title } } }
        waitFor("the shelf") { row() != null }
        click(row())
        waitFor("the page") { row() == null }
        SystemClock.sleep(900)
        tapMiddle()
        waitFor("page $far") { onPage(far) }
    }

    /** Turned on its side the book has other pages, but both ends of the jump stay where they were in the text. */
    @Test fun aJumpAndItsWayBackSurviveRotation() {
        val origin = position()
        val far = jumpToEnd()
        waitFor("the jump to be saved") { position() != origin }
        val landing = position()
        rotate(Orientation.Landscape)
        assertEquals("still where the jump led", landing, position())
        val chip = { find { n -> n.config.getOrNull(SemanticsActions.OnClick) != null && n.texts().any { it.startsWith(app.getString(R.string.reader_back_to_page, 0).removeSuffix("0")) } } }
        waitFor("the way back") { chip() != null }
        click(chip())
        waitFor("the place the jump started from") { position() == origin }
        rotate(Orientation.Portrait)
        waitFor("page 2, with a chip to page $far") { onPage(2) && chip(far) != null }
    }

    /** Larger text takes more pages; the few read on since the jump don't become too many. */
    @Test fun largerTextAfterReadingOnKeepsTheWayBack() {
        val far = jumpToEnd()
        for (page in far - 1 downTo far - 4) {
            press(KeyEvent.KEYCODE_VOLUME_UP)
            waitFor("page $page") { onPage(page) }
        }
        SystemClock.sleep(500)
        assertTrue("still the way back", chip(2) != null)
        instrumentation.runOnMainSync { app.settings.updateStyle(style.copy(fontSize = style.fontSize * 1.6f)) }
        waitFor("more pages") { pageLabel()?.let { it.second > far * 3 / 2 } == true }
        SystemClock.sleep(900)
        val back = app.getString(R.string.reader_back_to_page, 0).removeSuffix("0")
        assertTrue("the way back from larger text", find { n -> n.texts().any { it.startsWith(back) } } != null)
    }

    private fun rotate(to: Orientation) {
        instrumentation.runOnMainSync { app.settings.updateOrientation(to) }
        val turned = if (to == Orientation.Landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        waitFor("the turned activity") { scenario.onActivity { activity = it }; activity.resources.configuration.orientation == turned }
        waitFor("its pages") { pageLabel() != null }
        SystemClock.sleep(900)
    }

    private fun position() = app.getSharedPreferences("books", 0).getString("position.${book()!!.id}", null)?.let(ReadingPosition::fromJson)?.anchor

    private fun jumpToEnd(): Int {
        slide(1f)
        waitFor("the chip back to page 2") { chip(2) != null }
        val far = pageCount()
        assertTrue("the book has $far pages", far > 8)
        waitFor("page $far") { onPage(far) }
        return far
    }

    /** Taps the chip, which leads to page [to], and expects one that leads to page [leaves]. */
    private fun back(to: Int, leaves: Int) {
        val chip = checkNotNull(chip(to)) { "No chip back to page $to" }
        instrumentation.runOnMainSync { chip.config[SemanticsActions.OnClick].action!!() }
        waitFor("page $to, with a chip to page $leaves") { onPage(to) && chip(leaves) != null }
        // Settling on the page must not take the chip away.
        SystemClock.sleep(500)
        assertTrue("the chip to page $leaves stays", onPage(to) && chip(leaves) != null)
    }

    private fun slide(to: Float) {
        val slider = checkNotNull(find { it.config.getOrNull(SemanticsActions.SetProgress) != null })
        instrumentation.runOnMainSync { slider.config[SemanticsActions.SetProgress].action!!(to) }
    }

    private fun chip(page: Int) = app.getString(R.string.reader_back_to_page, page).let { label ->
        find { n -> n.config.getOrNull(SemanticsActions.OnClick) != null && n.texts().any { it == label } }
    }

    private fun click(node: SemanticsNode?) = checkNotNull(node).let { instrumentation.runOnMainSync { it.config[SemanticsActions.OnClick].action!!() } }

    private fun described(label: Int, vararg args: Any) = app.getString(label, *args).let { text ->
        find { n -> n.config.getOrNull(SemanticsActions.OnClick) != null && n.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(text) == true }
    }

    private fun labelled(text: String) = find { n -> n.texts().any { it == text } } != null

    private fun onPage(page: Int) = pageLabel()?.first == page

    private fun pageCount() = pageLabel()!!.second

    /** "Page 2 of 14", from the panel. */
    private fun pageLabel(): Pair<Int, Int>? {
        var found: Pair<Int, Int>? = null
        find { n -> n.texts().any { text -> PageOf.matchEntire(text)?.also { found = it.groupValues[1].toInt() to it.groupValues[2].toInt() } != null } }
        return found
    }

    private fun SemanticsNode.texts() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    private fun find(match: (SemanticsNode) -> Boolean): SemanticsNode? {
        var found: SemanticsNode? = null
        instrumentation.runOnMainSync { found = findNow(match) }
        return found
    }

    /** On the main thread. */
    private fun findNow(match: (SemanticsNode) -> Boolean): SemanticsNode? {
        fun SemanticsNode.search(): SemanticsNode? = if (match(this)) this else children.firstNotNullOfOrNull { it.search() }
        fun View.search(): SemanticsNode? =
            (this as? RootForTest)?.semanticsOwner?.rootSemanticsNode?.search() ?: (this as? ViewGroup)?.children?.firstNotNullOfOrNull { it.search() }
        return activity.window.decorView.search()
    }

    private fun press(keyCode: Int) {
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) instrumentation.runOnMainSync { activity.dispatchKeyEvent(KeyEvent(action, keyCode)) }
    }

    private fun systemBack() = instrumentation.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }

    private fun tapMiddle() {
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) instrumentation.runOnMainSync {
            val page = activity.window.decorView
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, page.width * .5f, page.height * .5f, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            activity.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    private fun book() = app.store.recent().firstOrNull { it.title == Title }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15_000
        while (!condition()) {
            check(SystemClock.uptimeMillis() < deadline) { "Timed out waiting for $what" }
            SystemClock.sleep(50)
        }
    }

    private fun writeEpub(file: File) = ZipOutputStream(file.outputStream()).use { zip ->
        fun entry(name: String, text: String) { zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
        entry("mimetype", "application/epub+zip")
        entry("META-INF/container.xml", """<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
        entry(
            "content.opf",
            """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">back-to-page</dc:identifier><dc:title>$Title</dc:title><dc:language>en</dc:language></metadata><manifest>""" +
                """<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>""" +
                (1..6).joinToString("") { """<item id="c$it" href="c$it.xhtml" media-type="application/xhtml+xml"/>""" } +
                "</manifest><spine>" + (1..6).joinToString("") { """<itemref idref="c$it"/>""" } + "</spine></package>",
        )
        entry("nav.xhtml", """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body><nav epub:type="toc"><ol><li><a href="c1.xhtml">One</a></li></ol></nav></body></html>""")
        val paragraph = "<p>" + "The harbour was quiet that morning and the boats lay still against the wall. ".repeat(12) + "</p>"
        (1..6).forEach { entry("c$it.xhtml", """<html xmlns="http://www.w3.org/1999/xhtml"><body><h2>$it</h2>${if (it == 4 || it == 6) "<p>Lighthouse.</p>" else ""}${paragraph.repeat(6)}</body></html>""") }
    }

    private companion object {
        const val Title = "Back to page"
        val PageOf = Regex("""Page (\d+) of (\d+)""")
    }
}
