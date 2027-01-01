package co.camilo.readerldx.reader

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import co.camilo.readerldx.App
import co.camilo.readerldx.MainActivity
import co.camilo.readerldx.book.ReadingPosition
import co.camilo.readerldx.remote.Server
import co.camilo.readerldx.render.Anchor
import co.camilo.readerldx.sync.RemotePosition
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Opening a book goes to where another device left it, and leaving it sends its own place. */
@RunWith(AndroidJUnit4::class)
class CatchUpTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as App
    private val jellyfin = FakeJellyfin()
    private val item = "56c231d1-4f8e-ed6b-8615-6d323ada3a5a"
    private lateinit var library: Server
    private lateinit var id: String
    private var volumeKeys = false
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before fun downloadBook() {
        volumeKeys = app.settings.volumeKeys
        library = Server(app.servers.newId(), "Test", "http://127.0.0.1:${jellyfin.port}/opds", "reader", "secret")
        instrumentation.runOnMainSync {
            app.settings.updateVolumeKeys(true)
            app.servers.save(library)
        }
        app.getSharedPreferences("session", 0).edit().putBoolean("inReader", false).commit()
        val epub = File(app.cacheDir, "catch-up.epub").also(::writeEpub)
        id = runBlocking { app.store.import(Uri.fromFile(epub)) }.nameWithoutExtension
        app.getSharedPreferences("remote", 0).edit().putString("${library.id}|$item", id).commit()
    }

    @After fun removeBook() {
        scenario?.close()
        app.store.recent().firstOrNull { it.id == id }?.let(app.store::remove)
        app.getSharedPreferences("remote", 0).edit().remove("${library.id}|$item").commit()
        instrumentation.runOnMainSync {
            app.servers.remove(library.id)
            app.settings.updateVolumeKeys(volumeKeys)
        }
        jellyfin.close()
    }

    @Test fun aNewDeviceOpensWhereTheOtherLeftOff() {
        jellyfin.position = position(Anchor(3, 4, 0))
        open()
        waitFor("chapter 4") { app.store.position(id)?.anchor == Anchor(3, 4, 0) }
        SystemClock.sleep(1_500)
        assertEquals("landing there is not moving", Anchor(3, 4, 0), app.store.position(id)?.anchor)
        assertTrue("nothing to send back", sent() && jellyfin.received.isEmpty())
    }

    @Test fun readingOnFromThereIsSentWhenTheAppIsLeft() {
        jellyfin.position = position(Anchor(3, 4, 0))
        open()
        waitFor("chapter 4") { app.store.position(id)?.anchor == Anchor(3, 4, 0) }
        SystemClock.sleep(1_500)
        press(KeyEvent.KEYCODE_VOLUME_DOWN)
        waitFor("the next page") { app.store.position(id)!!.anchor > Anchor(3, 4, 0) }
        scenario!!.moveToState(Lifecycle.State.CREATED)
        waitFor("the position to arrive") { jellyfin.received.isNotEmpty() }
        val sent = RemotePosition.fromJson(jellyfin.received.last())!!
        assertEquals(app.store.position(id)!!.anchor, sent.anchor)
        assertEquals("c4.xhtml", sent.href)
        assertTrue("some of the way: ${sent.progression}", sent.progression in .5.. .7)
        waitFor("nothing left to send") { sent() }
    }

    /** The parser of another version may count blocks differently; the text still tells. */
    @Test fun aMovedParagraphIsFoundByItsText() {
        jellyfin.position = position(Anchor(3, 4, 0)).copy(anchor = Anchor(3, 1, 0))
        open()
        waitFor("chapter 4") { app.store.position(id)?.anchor == Anchor(3, 4, 0) }
    }

    /** Jellyfin's web reader leaves only a percentage. */
    @Test fun aPercentageLeadsToItsPage() {
        jellyfin.position = RemotePosition(System.currentTimeMillis(), .55)
        open()
        waitFor("chapter 4") { app.store.position(id)?.anchor?.chapter == 3 }
    }

    @Test fun anOlderPlaceIsLeftAlone() {
        app.store.savePosition(id, ReadingPosition(Anchor(1, 2, 0), .2))
        jellyfin.position = position(Anchor(3, 4, 0)).copy(modified = 1_000)
        open()
        waitFor("our place to be sent") { jellyfin.received.isNotEmpty() }
        assertEquals(1, app.store.position(id)!!.anchor.chapter)
    }

    /** Coming back to a book left open jumps too, and the way back is one tap away. */
    @Test fun returningToAnOpenBookCatchesUp() {
        open()
        press(KeyEvent.KEYCODE_VOLUME_DOWN)
        waitFor("page 2") { app.store.moved(id) > 0 }
        scenario!!.moveToState(Lifecycle.State.CREATED)
        waitFor("our place to be sent") { sent() }
        val sent = jellyfin.received.size
        jellyfin.position = position(Anchor(4, 3, 0))
        scenario!!.moveToState(Lifecycle.State.RESUMED)
        waitFor("chapter 5") { app.store.position(id)?.anchor == Anchor(4, 3, 0) }
        SystemClock.sleep(1_500)
        assertEquals("landing there is not moving", sent, jellyfin.received.size)
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("the way back") { app.store.position(id)?.anchor?.chapter == 0 }
    }

    private fun sent() = id !in app.store.unsynced()

    private fun position(anchor: Anchor) = RemotePosition(
        System.currentTimeMillis(), .55, "c${anchor.chapter + 1}.xhtml", "Chapter ${anchor.chapter + 1}, paragraph ${anchor.block}.", anchor,
    )

    private fun open() {
        scenario = ActivityScenario.launch(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromFile(app.store.file(id)!!)))
        waitFor("the whole book to be paginated") { app.cacheDir.resolve("layouts/$id.pages").exists() }
        SystemClock.sleep(900)
    }

    private fun press(keyCode: Int) = scenario!!.onActivity { activity ->
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) activity.dispatchKeyEvent(KeyEvent(action, keyCode))
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15_000
        while (!condition()) {
            check(SystemClock.uptimeMillis() < deadline) { "Timed out waiting for $what; at ${app.store.position(id)}" }
            SystemClock.sleep(50)
        }
    }

    private fun writeEpub(file: File) = ZipOutputStream(file.outputStream()).use { zip ->
        fun entry(name: String, text: String) { zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
        entry("mimetype", "application/epub+zip")
        entry("META-INF/container.xml", """<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
        entry(
            "content.opf",
            """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">catch-up</dc:identifier><dc:title>Catch up</dc:title><dc:language>en</dc:language></metadata><manifest>""" +
                (1..6).joinToString("") { """<item id="c$it" href="c$it.xhtml" media-type="application/xhtml+xml"/>""" } +
                "</manifest><spine>" + (1..6).joinToString("") { """<itemref idref="c$it"/>""" } + "</spine></package>",
        )
        // Block 0 is the heading, so paragraph n is block n.
        (1..6).forEach { c -> entry("c$c.xhtml", """<html xmlns="http://www.w3.org/1999/xhtml"><body><h2>$c</h2>${(1..6).joinToString("") { p -> "<p>Chapter $c, paragraph $p. ${"The boats lay still against the wall. ".repeat(24)}</p>" }}</body></html>""") }
    }

    /** As much of Jellyfin and the plugin as the app talks to. */
    private class FakeJellyfin : AutoCloseable {
        private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val port = socket.localPort
        @Volatile var position: RemotePosition? = null
        val received = CopyOnWriteArrayList<String>()

        init {
            thread(isDaemon = true) { while (true) { val client = runCatching { socket.accept() }.getOrNull() ?: break; client.use { runCatching { answer(it) } } } }
        }

        private fun answer(client: java.net.Socket) {
            val input = client.getInputStream()
            fun line() = buildString { while (true) { val c = input.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) append(c.toChar()) } }
            val (method, path) = line().split(' ')
            val headers = generateSequence { line().ifEmpty { null } }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
            val body = ByteArray(headers["content-length"]?.toInt() ?: 0).also { java.io.DataInputStream(input).readFully(it) }.decodeToString()
            val signedIn = headers["authorization"]?.contains("Token=\"t0ken\"") == true
            val (code, reply) = when {
                path == "/Lumbre/Info" -> 200 to """{"name":"lumbre-sync","progress":1}"""
                path == "/System/Info/Public" -> 200 to """{"ProductName":"Jellyfin Server","ServerName":"Test"}"""
                path == "/Users/AuthenticateByName" -> if (JSONObject(body).getString("Pw") == "secret") 200 to """{"AccessToken":"t0ken"}""" else 401 to ""
                !signedIn -> 401 to ""
                method == "PUT" -> { received += body; position = RemotePosition.fromJson(body); 200 to body }
                else -> 200 to (position?.toJson("other", "Tablet")?.toString() ?: "")
            }
            val bytes = reply.toByteArray()
            client.getOutputStream().apply { write("HTTP/1.1 $code X\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(bytes); flush() }
        }

        override fun close() = socket.close()
    }
}
