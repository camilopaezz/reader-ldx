package co.camilo.readerldx.remote

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import co.camilo.readerldx.book.BookStore
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** A download in flight: a fraction when the server sends a length, null while it's unknown. */
data class DownloadState(val progress: Float?)

/**
 * Talks to library servers: fetches and caches catalog pages, resolves search, downloads EPUBs into the
 * [BookStore] and remembers which catalog entries are already on the device.
 */
class RemoteLibrary(private val context: Context, private val store: BookStore, userAgent: String) {
    val http = RemoteHttp(userAgent)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val feeds = LruCache<String, Feed>(48)
    private val searchTemplates = HashMap<String, String?>()
    private val prefs = context.getSharedPreferences("remote", Context.MODE_PRIVATE)

    /** Downloads in flight by [key]; observable so rows and sheets show progress wherever they are. */
    val downloads = mutableStateMapOf<String, DownloadState>()
    private val jobs = HashMap<String, Job>()

    /** A catalog page, from memory when it was seen this session unless [refresh]. */
    suspend fun feed(server: Server, url: String, refresh: Boolean = false): Feed {
        val cacheKey = "${server.id}|$url"
        if (!refresh) feeds.get(cacheKey)?.let { return it }
        val response = http.get(url, server.credentials)
        val feed = withContext(Dispatchers.Default) {
            runCatching { Opds.parse(response.text, response.url, response.contentType) }.getOrElse { throw RemoteError.NotACatalog(it) }
        }
        feeds.put(cacheKey, feed)
        return feed
    }

    /** The URL of the results page for [query], fetching the feed's OpenSearch description the first time. */
    suspend fun searchUrl(server: Server, search: SearchLink, query: String): String? {
        search.urlFor(query)?.let { return it }
        val description = search.description ?: return null
        val template = searchTemplates.getOrPut("${server.id}|$description") {
            runCatching {
                val response = http.get(description, server.credentials, accept = "application/opensearchdescription+xml, application/xml, */*")
                // Some servers link straight to an Atom search feed instead of a description.
                if (response.contentType?.contains("opensearch", ignoreCase = true) == true || response.text.contains("OpenSearchDescription"))
                    Opds.parseOpenSearch(response.text, response.url)
                else "$description${if ('?' in description) '&' else '?'}q={searchTerms}"
            }.getOrElse { e ->
                // A broken description link on a catalog whose search we know still searches.
                KnownSearch[runCatching { java.net.URL(server.url).host }.getOrNull()] ?: throw e
            }
        } ?: return null
        return Opds.fillTemplate(template, query)
    }

    private companion object {
        /** Search templates for public catalogs whose OpenSearch description is missing (Gutenberg's answers 404). */
        val KnownSearch = mapOf(
            "www.gutenberg.org" to "https://www.gutenberg.org/ebooks/search.opds/?query={searchTerms}",
            "gutenberg.org" to "https://www.gutenberg.org/ebooks/search.opds/?query={searchTerms}",
            "m.gutenberg.org" to "https://m.gutenberg.org/ebooks/search.opds/?query={searchTerms}",
        )
    }

    fun key(server: Server, publication: Publication) = "${server.id}|${publication.id}"

    /** The book already downloaded for this entry, if its file is still on the device. */
    fun downloaded(server: Server, publication: Publication): File? =
        prefs.getString(key(server, publication), null)?.let(store::file)

    /** Starts (or joins) a download; [onDone] gets the stored file or the failure. */
    fun download(server: Server, publication: Publication, onDone: (Result<File>) -> Unit) {
        val acquisition = publication.epub ?: return onDone(Result.failure(RemoteError.NotACatalog()))
        val key = key(server, publication)
        if (jobs[key]?.isActive == true) return
        downloads[key] = DownloadState(null)
        jobs[key] = scope.launch {
            val me = coroutineContext[Job]
            val tmp = File.createTempFile("download", ".epub", context.cacheDir)
            val result = runCatching {
                var last = -1f
                val name = http.download(acquisition.href, server.credentials, tmp) { p ->
                    // Throttle state updates to whole percents.
                    val rounded = p?.let { (it * 100).toInt() / 100f }
                    if (rounded != last) { last = rounded ?: -1f; scope.launch { if (jobs[key] === me) downloads[key] = DownloadState(rounded) } }
                }
                val file = store.adopt(tmp, name ?: "${publication.title}.epub", publication.title, publication.authors.firstOrNull())
                prefs.edit().putString(key, file.nameWithoutExtension).apply()
                file
            }
            tmp.delete()
            // A cancelled download may finish after a new one for the same book started; leave that one be.
            if (jobs[key] === me) { jobs.remove(key); downloads.remove(key) }
            if (result.exceptionOrNull() !is kotlinx.coroutines.CancellationException) onDone(result)
        }
    }

    fun cancel(server: Server, publication: Publication) {
        val key = key(server, publication)
        jobs.remove(key)?.cancel()
        downloads.remove(key)
    }

    /** Forgets everything cached for a server whose address or credentials changed, or that was removed. */
    fun forget(serverId: String) {
        feeds.snapshot().keys.filter { it.startsWith("$serverId|") }.forEach(feeds::remove)
        searchTemplates.keys.removeAll { it.startsWith("$serverId|") }
    }

    // Covers

    private val covers = LruCache<String, ImageBitmap>(120)
    private val coverDir = File(context.cacheDir, "remote-covers").apply { mkdirs() }
    private val coverLoads = Semaphore(4)

    fun cachedCover(url: String): ImageBitmap? = covers.get(url)

    /** A catalog cover, from memory, the disk cache or the server, decoded small enough for a list row. */
    suspend fun cover(server: Server, url: String, heightPx: Int): ImageBitmap? {
        covers.get(url)?.let { return it }
        return coverLoads.withPermit {
            withContext(Dispatchers.IO) {
                val file = File(coverDir, sha1(url))
                val bytes = if (url.startsWith("data:", ignoreCase = true)) inlineImage(url) ?: return@withContext null
                else if (file.exists()) file.readBytes() else runCatching {
                    http.get(url, server.credentials, accept = "image/*", maxBytes = 8 shl 20).body.also { file.writeBytes(it) }
                }.getOrNull() ?: return@withContext null
                decode(bytes, heightPx)?.also { covers.put(url, it) }
            }
        }
    }

    private fun decode(bytes: ByteArray, heightPx: Int): ImageBitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outHeight / (sample * 2) >= heightPx) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }.getOrNull()

    /** `data:image/png;base64,…` → bytes. */
    private fun inlineImage(uri: String): ByteArray? = runCatching {
        val comma = uri.indexOf(',')
        val meta = uri.substring(5, comma)
        val payload = uri.substring(comma + 1)
        if (meta.endsWith(";base64")) android.util.Base64.decode(payload, android.util.Base64.DEFAULT)
        else java.net.URLDecoder.decode(payload, "UTF-8").toByteArray()
    }.getOrNull()

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
