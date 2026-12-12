package co.camilo.readerldx.book

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Size
import co.camilo.readerldx.render.Anchor
import co.camilo.readerldx.render.BookContent
import co.camilo.readerldx.render.ReaderStyle
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.readium.r2.shared.publication.services.coverFitting
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.toUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser

/** A book on disk plus what we remember about it. */
data class StoredBook(val id: String, val file: File, val title: String, val author: String?, val progression: Double?, val lastOpened: Long, val cover: File?)

/** Where the reader is: the first block and character on screen, plus overall progress for the shelf. */
data class ReadingPosition(val anchor: Anchor, val progression: Double) {
    fun toJson(): String = JSONObject()
        .put("chapter", anchor.chapter).put("block", anchor.block).put("char", anchor.char)
        .put("progression", progression).toString()

    companion object {
        fun fromJson(json: String): ReadingPosition? = runCatching {
            val o = JSONObject(json)
            ReadingPosition(Anchor(o.getInt("chapter"), o.getInt("block"), o.getInt("char")), o.getDouble("progression"))
        }.getOrNull()
    }
}

class OpenBook(val book: StoredBook, val content: BookContent, val position: ReadingPosition?, val annotations: AnnotationStore, val layoutCache: File)

/**
 * Copies books into app storage, opens them with Readium, and remembers positions.
 * M0 keeps metadata in SharedPreferences; M1 moves it to Room.
 */
class BookStore(private val context: Context) {
    private val httpClient = DefaultHttpClient()
    private val assetRetriever = AssetRetriever(context.contentResolver, httpClient)
    private val opener = PublicationOpener(DefaultPublicationParser(context, httpClient, assetRetriever, pdfFactory = null))
    private val prefs = context.getSharedPreferences("books", Context.MODE_PRIVATE)
    private val dir = File(context.filesDir, "books").apply { mkdirs() }

    /** Copies [uri] into app storage, keyed by content hash so the same book imported twice is one book. */
    suspend fun import(uri: Uri): File = withContext(Dispatchers.IO) {
        val tmp = File.createTempFile("import", ".epub", context.cacheDir)
        val digest = MessageDigest.getInstance("SHA-256")
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Cannot read $uri" }
            tmp.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                    out.write(buffer, 0, n)
                }
            }
        }
        keep(tmp, digest, displayName(uri))
    }

    /** Moves a downloaded [tmp] file into the library, under the same content-hash id an import would give it. */
    suspend fun adopt(tmp: File, name: String?): File = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        tmp.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        keep(tmp, digest, name)
    }

    private fun keep(tmp: File, digest: MessageDigest, name: String?): File {
        val id = digest.digest().joinToString("") { "%02x".format(it) }.take(32)
        val target = File(dir, "$id.epub")
        if (target.exists()) tmp.delete() else check(tmp.renameTo(target) || (tmp.copyTo(target).exists() && tmp.delete())) { "Cannot store book" }
        prefs.edit().putString("name.$id", name).apply()
        return target
    }

    fun file(id: String): File? = File(dir, "$id.epub").takeIf { it.exists() }

    suspend fun open(file: File): Result<OpenBook> = withContext(Dispatchers.IO) {
        runCatching {
            val asset = assetRetriever.retrieve(file.toUrl(isDirectory = false)).getOrElse { error("Unsupported file: ${it.message}") }
            val publication = opener.open(asset, allowUserInteraction = false).getOrElse { error("Cannot open book: ${it.message}") }
            val id = file.nameWithoutExtension
            val title = publication.metadata.title ?: prefs.getString("name.$id", null) ?: file.name
            val author = publication.metadata.authors.firstOrNull()?.name
            val now = System.currentTimeMillis()
            prefs.edit().putString("title.$id", title).putString("author.$id", author).putLong("opened.$id", now).apply()
            val position = prefs.getString("position.$id", null)?.let(ReadingPosition::fromJson)
            val cover = File(context.filesDir, "covers/$id.png")
            if (!cover.exists()) runCatching {
                publication.coverFitting(Size(360, 540))?.let { bitmap ->
                    cover.parentFile?.mkdirs()
                    cover.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
            OpenBook(
                StoredBook(id, file, title, author, position?.progression, now, cover.takeIf { it.exists() }),
                BookContent(publication), position,
                AnnotationStore(File(context.filesDir, "annotations/$id.json")),
                File(context.cacheDir, "layouts/$id.json"),
            )
        }
    }

    fun savePosition(id: String, position: ReadingPosition) {
        prefs.edit().putString("position.$id", position.toJson()).apply()
    }

    fun recent(): List<StoredBook> = dir.listFiles().orEmpty().filter { it.extension == "epub" }.mapNotNull { file ->
        val id = file.nameWithoutExtension
        val opened = prefs.getLong("opened.$id", 0L).takeIf { it > 0 } ?: return@mapNotNull null
        val progression = prefs.getString("position.$id", null)?.let(ReadingPosition::fromJson)?.progression
        StoredBook(id, file, prefs.getString("title.$id", null) ?: file.name, prefs.getString("author.$id", null), progression, opened, File(context.filesDir, "covers/$id.png").takeIf { it.exists() })
    }.sortedByDescending { it.lastOpened }

    /** A style that applies to this book only, or null to follow the global one. */
    fun bookStyle(id: String): ReaderStyle? = prefs.getString("style.$id", null)?.let { runCatching { ReaderStyle.fromJson(JSONObject(it)) }.getOrNull() }

    fun setBookStyle(id: String, style: ReaderStyle?) {
        prefs.edit().apply { if (style == null) remove("style.$id") else putString("style.$id", style.toJson().toString()) }.apply()
    }

    fun remove(book: StoredBook) {
        book.file.delete()
        File(context.filesDir, "covers/${book.id}.png").delete()
        File(context.filesDir, "annotations/${book.id}.json").delete()
        File(context.cacheDir, "layouts/${book.id}.json").delete()
        prefs.edit().apply { listOf("name", "title", "author", "opened", "position", "style").forEach { remove("$it.${book.id}") } }.apply()
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
