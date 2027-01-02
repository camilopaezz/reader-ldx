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
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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

/**
 * A book on disk plus what we remember about it. [lastOpened] is when it was added, for one never opened. A [missing]
 * book is only what we remember: a backup brought back its place and notes, and [file] is where its copy will go.
 */
data class StoredBook(val id: String, val file: File, val title: String, val author: String?, val progression: Double?, val lastOpened: Long, val cover: File?, val missing: Boolean = false)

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

    private val _changes = MutableStateFlow(0)
    /** Counts the books added, removed and brought back, by whichever screen or download did it: time to ask for [recent] again. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    init {
        // Removed just before the process died, while Undo was still on offer.
        prefs.all.keys.filter { it.startsWith(Removed) }.forEach { delete(it.removePrefix(Removed)) }
    }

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

    /**
     * Moves a downloaded [tmp] file into the library, under the same content-hash id an import would give it. The
     * catalog's [title] and [author] stand on the shelf until the book is opened and says its own.
     */
    suspend fun adopt(tmp: File, name: String?, title: String? = null, author: String? = null): File = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        tmp.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        keep(tmp, digest, name, title, author)
    }

    @Synchronized private fun keep(tmp: File, digest: MessageDigest, name: String?, title: String? = null, author: String? = null): File {
        val id = digest.digest().joinToString("") { "%02x".format(it) }.take(32)
        val target = File(dir, "$id.epub")
        if (target.exists()) tmp.delete() else check(tmp.renameTo(target) || (tmp.copyTo(target).exists() && tmp.delete())) { "Cannot store book" }
        prefs.edit().putString("name.$id", name).remove("$Removed$id").apply {
            if (title != null && !prefs.contains("title.$id")) putString("title.$id", title).putString("author.$id", author)
        }.apply()
        _changes.update { it + 1 }
        return target
    }

    fun file(id: String): File? = File(dir, "$id.epub").takeIf { it.exists() && !isRemoved(id) }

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
        prefs.edit().putString("title.$id", title).putString("author.$id", author).putLong("opened.$id", now).apply()
        val position = prefs.getString("position.$id", null)?.let(ReadingPosition::fromJson)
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

    fun savePosition(id: String, position: ReadingPosition) {
        prefs.edit().putString("position.$id", position.toJson()).apply()
    }

    /**
     * Every book on the device, the last opened or added first; also one that wouldn't open, so that it can be removed.
     * And every book read before whose file a backup left out: adding the same file again gives it the same id.
     */
    fun recent(): List<StoredBook> = ids().filterNot(::isRemoved).map { id ->
        val file = File(dir, "$id.epub")
        val opened = prefs.getLong("opened.$id", 0L).takeIf { it > 0 } ?: file.lastModified()
        val progression = prefs.getString("position.$id", null)?.let(ReadingPosition::fromJson)?.progression
        StoredBook(id, file, prefs.getString("title.$id", null) ?: prefs.getString("name.$id", null)?.removeSuffix(".epub") ?: file.name, prefs.getString("author.$id", null), progression, opened, File(context.filesDir, "covers/$id.png").takeIf { it.exists() }, missing = !file.exists())
    }.sortedByDescending { it.lastOpened }

    private fun ids(): Set<String> =
        dir.listFiles().orEmpty().filter { it.extension == "epub" }.map { it.nameWithoutExtension }.toSet() +
            prefs.all.keys.filter { it.startsWith("opened.") }.map { it.removePrefix("opened.") }

    /** The book that was read last; one only added since doesn't count. */
    fun lastRead(): StoredBook? = recent().firstOrNull { prefs.contains("opened.${it.id}") }

    /** A style that applies to this book only, or null to follow the global one. */
    fun bookStyle(id: String): ReaderStyle? = prefs.getString("style.$id", null)?.let { runCatching { ReaderStyle.fromJson(JSONObject(it)) }.getOrNull() }

    fun setBookStyle(id: String, style: ReaderStyle?) {
        prefs.edit().apply { if (style == null) remove("style.$id") else putString("style.$id", style.toJson().toString()) }.apply()
    }

    fun remove(book: StoredBook) = delete(book.id)

    /**
     * Takes [book] off the shelf at once and for good, unless [restore] brings it back before [finishRemoval]
     * deletes it. Returns this removal's own mark: the book may be added and removed again before it is finished.
     */
    @Synchronized fun hide(book: StoredBook): String {
        val mark = UUID.randomUUID().toString()
        prefs.edit().putString("$Removed${book.id}", mark).apply()
        _changes.update { it + 1 }
        return mark
    }

    @Synchronized fun restore(book: StoredBook) {
        prefs.edit().remove("$Removed${book.id}").apply()
        _changes.update { it + 1 }
    }

    /** Deletes [book], unless it was restored or added again since [hide] gave [mark]. */
    @Synchronized fun finishRemoval(book: StoredBook, mark: String) { if (prefs.getString("$Removed${book.id}", null) == mark) delete(book.id) }

    private fun isRemoved(id: String) = prefs.contains("$Removed$id")

    private fun delete(id: String) {
        File(dir, "$id.epub").delete()
        File(context.filesDir, "covers/$id.png").delete()
        File(context.filesDir, "annotations/$id.json").delete()
        File(context.cacheDir, "layouts/$id.pages").delete()
        prefs.edit().apply { listOf("name", "title", "author", "opened", "position", "style", "removed").forEach { remove("$it.$id") } }.apply()
        _changes.update { it + 1 }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private companion object {
        /** Marks a book the reader removed while it can still be brought back. */
        const val Removed = "removed."
    }
}
