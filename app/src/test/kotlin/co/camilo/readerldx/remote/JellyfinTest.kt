package co.camilo.readerldx.remote

import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinTest {
    private val fake = Fake()
    private val http = RemoteHttp("Lumbre/test")
    private val client = JellyfinClient(http, "device", "My phone", "1")
    private val catalog = JellyfinCatalog(http, client, JellyfinCatalog.Labels("Continue", "Recent", "Browse", "All books", "Authors"))
    private val server = Server("s", "Home", fake.url, "reader", "secret", ServerKind.Jellyfin)

    @After fun close() = fake.close()

    private fun feed(address: String = server.url) = runBlocking { catalog.feed(server, address) }
    private inline fun <reified T : Throwable> fails(noinline work: suspend () -> Unit) {
        val error = runCatching { runBlocking { work() } }.exceptionOrNull()
        assertTrue("$error", error is T)
    }

    @Test fun jellyfinIsToldFromACatalog() = runBlocking {
        assertEquals(JellyfinClient.Found(fake.url, "Shelfhouse"), client.find("${fake.url}/web/#/home"))
        assertNull(client.find("${fake.url}/opds"))
        assertNull("another server", client.find("${fake.url}/elsewhere"))
        assertTrue("no sign-in was sent", fake.requests.none { "authorization" in it.headers })
    }

    @Test fun addresses() {
        assertEquals("https://a.example/jellyfin", JellyfinClient.homeOf("https://me:pw@a.example/jellyfin/web/index.html?x=1#/home"))
        assertEquals("http://10.0.0.2:8096", JellyfinClient.homeOf("http://10.0.0.2:8096/"))
        assertNull(JellyfinClient.homeOf("https://www.gutenberg.org/ebooks.opds/"))
        fun base(url: String, kind: ServerKind = ServerKind.Opds) = JellyfinClient.baseOf(Server("", "", url, "", "", kind))
        assertEquals("http://10.0.0.2:8096", base("http://10.0.0.2:8096/opds"))
        assertEquals("https://opds.example.com/jellyfin", base("https://opds.example.com/jellyfin/opds/optimized?x=1"))
        assertEquals("https://example.com", base("https://me:secret@example.com/OPDS/"))
        assertNull(base("https://www.gutenberg.org/ebooks.opds/"))
        assertEquals("http://10.0.0.2:8096", base("http://10.0.0.2:8096", ServerKind.Jellyfin))
        assertEquals("56c231d1-4f8e-ed6b-8615-6d323ada3a5a", JellyfinClient.itemOf("urn:uuid:56c231d1-4f8e-ed6b-8615-6d323ada3a5a"))
        assertNull(JellyfinClient.itemOf("https://standardebooks.org/ebooks/1"))
    }

    @Test fun theFrontPage() {
        fake.started = 1
        val feed = feed()
        assertEquals(listOf("Continue", "Browse", "Recent"), feed.sections.map { it.title })
        assertEquals("one library is the same as all books", listOf("All books", "Authors"), feed.sections[1].navigation.map { it.title })
        assertEquals(120, feed.sections[1].navigation[0].count)
        assertNull("nothing more to see", feed.sections[0].more)
        assertNotNull(feed.sections[2].more)
        fake.libraries = listOf("Fiction", "Science")
        fake.started = 0
        assertEquals(listOf("All books", "Fiction", "Science", "Authors"), feed().sections.first().navigation.map { it.title })
    }

    @Test fun aServerWithoutBooksIsEmpty() {
        fake.books = 0
        assertTrue(feed().isEmpty)
    }

    @Test fun longListsArePaged() {
        var page = feed(feed().sections.first().navigation.first().href)
        assertEquals("All books", page.title)
        val seen = page.sections.single().publications.toMutableList()
        while (page.next != null) { page = feed(page.next!!); seen += page.sections.single().publications }
        assertEquals((0 until 120).map { "Book $it" }, seen.map { it.title })
    }

    @Test fun aBook() {
        val book = feed().sections.last().publications.first()
        assertEquals("00000000-0000-0000-0000-000000000000", book.id)
        assertEquals("only authors", listOf("Ana Marlow"), book.authors)
        assertEquals("${fake.url}/Items/${"0".repeat(32)}/Download", book.epub!!.href)
        assertEquals("a name that says more than the title", "Book 0 (2nd ed.)", book.epub!!.title)
        assertTrue(book.cover!!.startsWith("${fake.url}/Items/${"0".repeat(32)}/Images/Primary?tag=t"))
        val pdf = feed().sections.last().publications[1]
        assertNull(pdf.epub)
        assertEquals("PDF", pdf.acquisitions.single().format)
        assertNull("no picture", pdf.cover)
    }

    @Test fun searchFindsTitlesAndAuthors() {
        val query = "mar/low & \"50%\"+{x} ñ"
        val found = feed(feed().search!!.urlFor(query)!!)
        assertEquals(listOf("Ana Marlow"), found.sections.single().navigation.map { it.title })
        val asked = fake.requests.filter { "searchTerm=" in it.path }.map { java.net.URLDecoder.decode(it.path.substringAfter("searchTerm="), "UTF-8") }
        assertEquals(listOf(query, query), asked)
        feed(found.sections.single().navigation.single().href)
        assertTrue(fake.requests.last().path.contains("personIds=${"a".repeat(32)}"))
    }

    /** Signing in again would end the first session. */
    @Test fun oneSignInServesManyRequests() = runBlocking {
        List(6) { async { catalog.feed(server, server.url) } }.awaitAll()
        assertEquals(1, fake.signIns)
    }

    @Test fun anEndedSessionIsRenewed() {
        feed()
        fake.token = "another"
        feed()
        assertEquals(2, fake.signIns)
    }

    @Test fun aWrongPasswordIsSentOnce() {
        val wrong = server.copy(password = "nope")
        repeat(3) { fails<RemoteError.Unauthorized> { catalog.feed(wrong, wrong.url) } }
        assertEquals(1, fake.signIns)
        client.allowRetry(wrong)
        fails<RemoteError.Unauthorized> { catalog.feed(wrong, wrong.url) }
        assertEquals("asked again when the reader does", 2, fake.signIns)
        fails<RemoteError.Unauthorized> { catalog.feed(server.copy(username = "", password = ""), server.url) }
        assertEquals(2, fake.signIns)
    }

    @Test fun downloadsNeedTheAccountsPermission() {
        val target = Files.createTempFile("book", ".epub").toFile()
        val href = feed().sections.last().publications.first().epub!!.href
        runBlocking { client.signedIn(server) { _, c -> http.download(href, c, target) {} } }
        assertEquals("epub bytes", target.readText())
        fake.mayDownload = false
        fails<RemoteError.Forbidden> { client.signedIn(server) { _, c -> http.download(href, c, target) {} } }
        assertEquals("not a reason to sign in again", 1, fake.signIns)
        target.delete()
    }

    private class Request(val path: String, val headers: Map<String, String>)

    /** The parts of Jellyfin 12.4's API the catalog uses, answering in its shapes. */
    private class Fake : AutoCloseable {
        private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${socket.localPort}"
        val requests = CopyOnWriteArrayList<Request>()
        @Volatile var token = "t0ken"
        @Volatile var signIns = 0
        @Volatile var books = 120
        @Volatile var started = 0
        @Volatile var libraries = listOf("Books")
        @Volatile var mayDownload = true

        init {
            thread(isDaemon = true) { while (true) { val client = runCatching { socket.accept() }.getOrNull() ?: break; thread(isDaemon = true) { client.use { runCatching { answer(it) } } } } }
        }

        private fun id(n: Int) = n.toString(16).padStart(32, '0')

        private fun book(n: Int) = JSONObject().put("Id", id(n)).put("Name", "Book $n").put("Type", "Book").put("Overview", "<p>About</p>")
            .put("Path", if (n == 0) "/media/Book 0 (2nd ed.).epub" else if (n == 1) "D:\\media\\Book 1.PDF" else "/media/Book $n.epub")
            .put("ImageTags", JSONObject().apply { if (n != 1) put("Primary", "t$n") })
            .put("People", JSONArray().put(JSONObject().put("Name", "Ana Marlow").put("Type", "Author")).put(JSONObject().put("Name", "Ed Itor").put("Type", "Editor")))

        private fun list(items: List<JSONObject>, total: Int) = 200 to JSONObject().put("Items", JSONArray(items)).put("TotalRecordCount", total).toString()

        private fun answer(client: Socket) {
            val input = client.getInputStream()
            fun line() = buildString { while (true) { val c = input.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) append(c.toChar()) } }
            val (_, path) = line().split(' ')
            val headers = generateSequence { line().ifEmpty { null } }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
            val body = ByteArray(headers["content-length"]?.toInt() ?: 0).also { DataInputStream(input).readFully(it) }.decodeToString()
            requests += Request(path, headers)
            val query = path.substringAfter('?', "").split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
            fun window(total: Int, of: (Int) -> JSONObject): Pair<Int, String> {
                val from = query.getValue("startIndex").toInt()
                return list((from until minOf(total, from + query.getValue("limit").toInt())).map(of), total)
            }
            val (code, reply) = when {
                path == "/System/Info/Public" -> 200 to """{"ServerName":"Shelfhouse","Version":"12.4.0","ProductName":"Jellyfin Server"}"""
                path == "/Users/AuthenticateByName" -> { synchronized(this) { signIns++ }; if (JSONObject(body).getString("Pw") == "secret") 200 to """{"AccessToken":"$token"}""" else 401 to "" }
                headers["authorization"]?.contains("Token=\"$token\"") != true -> 401 to ""
                path == "/UserViews" -> list(libraries.map { JSONObject().put("Name", it).put("Id", "b".repeat(32)).put("CollectionType", "books") } + JSONObject().put("Name", "Films").put("Id", id(9)).put("CollectionType", "movies"), 2)
                path.startsWith("/Persons?") -> list(listOf(JSONObject().put("Name", "Ana Marlow").put("Id", "a".repeat(32))), 1)
                path.endsWith("/Download") -> if (mayDownload) 200 to "epub bytes" else 403 to ""
                path.startsWith("/Items?") -> window(if ("filters" in query) started else books, ::book)
                else -> 404 to ""
            }
            val bytes = reply.toByteArray()
            client.getOutputStream().apply { write("HTTP/1.1 $code X\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(bytes); flush() }
        }

        override fun close() = socket.close()
    }
}
