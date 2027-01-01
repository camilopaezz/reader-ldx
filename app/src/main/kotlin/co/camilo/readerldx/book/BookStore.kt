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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.coverFitting
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.toUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser

/** A book on disk plus what we remember about it. */
data class StoredBook(val id: String, val file: File, val title: String, val author: String?, val progression: Double?, val lastOpened: Long, val cover: File?)

/**
 * Where the reader is: the first block and character on screen, plus overall progress for the shelf. [href] is the
 * chapter's file and [text] the first words there, so another device can find the place in its own copy.
 */
data class ReadingPosition(val anchor: Anchor, val progression: Double, val href: String? = null, val text: String? = null) {
    fun toJson(): String = JSONObject()
        .put("chapter", anchor.chapter).put("block", anchor.block).put("char", anchor.char)
        .put("progression", progression).putOpt("href", href).putOpt("text", text).toString()

    companion object {
        fun fromJson(json: String): ReadingPosition? = runCatching {
            val o = JSONObject(json)
            ReadingPosition(Anchor(o.getInt("chapter"), o.getInt("block"), o.getInt("char")), o.getDouble("progression"), o.optString("href").ifEmpty { null }, o.optString("text").ifEmpty { null })
        }.getOrNull()
    }
}

class OpenBook(val book: StoredBook, val content: BookContent, val position: ReadingPosition?, val annotations: AnnotationStore, val layoutCache: File, val savingCover: Job?, val parsingAhead: Job?)

/**
 * Copies books into app storage, opens them with Readium, and remembers positions.
 * M0 keeps metadata in SharedPreferences; M1 moves it to Room.
 */
class BookStore(private val context: Context) {
    private val httpClient = DefaultHttpClient()
    private val assetRetriever = AssetRetriever(context.contentResolver, httpClient)
    private val opener = PublicationOpener(DefaultPublicationParser(context, httpClient, assetRetriever, pdfFactory = null))
    /** Work that outlives the screen that started it. */
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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

    suspend fun open(file: File): Result<OpenBook> {
        var opened: OpenBook? = null
        return try {
            withContext(Dispatchers.IO) { runCatching { read(file) }.onSuccess { opened = it } }
        } catch (e: CancellationException) {
            // The caller left before it got the book.
            opened?.let { close(it) }
            throw e
        }
    }

    private suspend fun read(file: File): OpenBook {
        val asset = assetRetriever.retrieve(file.toUrl(isDirectory = false)).getOrElse { error("Unsupported file: ${it.message}") }
        val publication = opener.open(asset, allowUserInteraction = false).getOrElse { error("Cannot open book: ${it.message}") }
        val id = file.nameWithoutExtension
        val title = publication.metadata.title ?: prefs.getString("name.$id", null) ?: file.name
        val author = publication.metadata.authors.firstOrNull()?.name
        val now = System.currentTimeMillis()
        val position = position(id)
        // Positions weren't dated before there was sync: the last opening is the closest there is.
        if (!prefs.contains("moved.$id") && position != null && position.anchor != Start) prefs.edit().putLong("moved.$id", prefs.getLong("opened.$id", 0L)).apply()
        prefs.edit().putString("title.$id", title).putString("author.$id", author).putLong("opened.$id", now).apply()
        val cover = File(context.filesDir, "covers/$id.png")
        val savingCover = if (cover.exists()) null else background.launch { runCatching { saveCover(publication, cover) } }
        // Layouts were JSON up to 1.0.0-beta.1.
        File(context.cacheDir, "layouts/$id.json").delete()
        val content = BookContent(publication)
        // The first page needs its chapter parsed whatever its layout, so that starts before there is a screen to lay out for.
        val chapter = position?.anchor?.chapter ?: 0
        val parsingAhead = if (chapter in 0 until content.chapterCount) background.launch { runCatching { content.chapter(chapter) } } else null
        return OpenBook(
            StoredBook(id, file, title, author, position?.progression, now, cover.takeIf { it.exists() }),
            content, position,
            AnnotationStore(File(context.filesDir, "annotations/$id.json")),
            File(context.cacheDir, "layouts/$id.pages"), savingCover, parsingAhead,
        )
    }

    /** Only the shelf shows covers, so a first open doesn't wait for one. */
    private suspend fun saveCover(publication: Publication, cover: File) {
        val bitmap = publication.coverFitting(Size(360, 540)) ?: return
        cover.parentFile?.mkdirs()
        val tmp = File(cover.path + ".tmp")
        tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        tmp.renameTo(cover)
    }

    /** Lets go of the EPUB once nothing reads it; if its cover was still being saved, [onCover] then runs on the main thread. */
    fun close(book: OpenBook, onCover: () -> Unit = {}) {
        book.parsingAhead?.cancel()
        val saving = book.savingCover?.takeIf { it.isActive }
        val reading = listOfNotNull(saving, book.parsingAhead?.takeIf { !it.isCompleted })
        if (reading.isEmpty()) return book.content.publication.close()
        background.launch {
            reading.joinAll()
            book.content.publication.close()
            if (saving != null) withContext(Dispatchers.Main) { onCover() }
        }
    }

    fun position(id: String): ReadingPosition? = prefs.getString("position.$id", null)?.let(ReadingPosition::fromJson)

    /** Saves where the reader is. Only a change of place dates it: opening a book must not make its old place the newest. */
    fun savePosition(id: String, position: ReadingPosition) {
        val moved = position.anchor != (position(id)?.anchor ?: Start)
        prefs.edit().putString("position.$id", position.toJson()).apply { if (moved) putLong("moved.$id", System.currentTimeMillis()) }.apply()
    }

    /** Takes over a position another device reached at [moved]. */
    fun adoptPosition(id: String, position: ReadingPosition, moved: Long) {
        prefs.edit().putString("position.$id", position.toJson()).putLong("moved.$id", moved).putLong("synced.$id", moved).apply()
    }

    /** When the reader last changed place in the book; 0 if never. */
    fun moved(id: String): Long = prefs.getLong("moved.$id", 0L)

    /** The position reached at [moved] is on the server. */
    fun setSynced(id: String, moved: Long) = prefs.edit().putLong("synced.$id", moved).apply()

    /** Books whose position the server doesn't have yet. */
    fun unsynced(): List<String> = prefs.all.keys.filter { it.startsWith("moved.") }.map { it.removePrefix("moved.") }
        .filter { moved(it) > 0 && moved(it) != prefs.getLong("synced.$it", 0L) }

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
        File(context.cacheDir, "layouts/${book.id}.pages").delete()
        prefs.edit().apply { listOf("name", "title", "author", "opened", "position", "moved", "synced", "style").forEach { remove("$it.${book.id}") } }.apply()
    }

    private companion object {
        /** Where a book opens the first time. */
        val Start = Anchor(0, 0, 0)
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
