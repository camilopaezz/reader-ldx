package co.camilo.readerldx.book

import co.camilo.readerldx.render.Anchor
import co.camilo.readerldx.render.TextSpan
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class HighlightColor { Yellow, Blue, Pink, Orange }

data class Highlight(
    val id: String,
    val span: TextSpan,
    val color: HighlightColor,
    val text: String,
    val note: String?,
    val chapterTitle: String?,
    val created: Long,
)

data class Bookmark(val id: String, val anchor: Anchor, val snippet: String, val chapterTitle: String?, val created: Long)

/** Highlights, notes and bookmarks for one book, kept as a small JSON file next to the book. */
class AnnotationStore(private val file: File) {
    private val _highlights = MutableStateFlow<List<Highlight>>(emptyList())
    private val _bookmarks = MutableStateFlow<List<Bookmark>>(emptyList())
    val highlights: StateFlow<List<Highlight>> = _highlights.asStateFlow()
    val bookmarks: StateFlow<List<Bookmark>> = _bookmarks.asStateFlow()

    init {
        runCatching {
            if (file.exists()) {
                val root = JSONObject(file.readText())
                _highlights.value = root.optJSONArray("highlights").objects().map { o ->
                    Highlight(
                        o.getString("id"), TextSpan(anchor(o.getJSONArray("start")), anchor(o.getJSONArray("end"))),
                        runCatching { HighlightColor.valueOf(o.getString("color")) }.getOrDefault(HighlightColor.Yellow),
                        o.optString("text"), o.optString("note").ifEmpty { null }, o.optString("chapter").ifEmpty { null }, o.optLong("created"),
                    )
                }.sortedBy { it.span.start }
                _bookmarks.value = root.optJSONArray("bookmarks").objects().map { o ->
                    Bookmark(o.getString("id"), anchor(o.getJSONArray("anchor")), o.optString("snippet"), o.optString("chapter").ifEmpty { null }, o.optLong("created"))
                }.sortedBy { it.anchor }
            }
        }
    }

    /** What a new highlight on [span] would cover, with the ones it would absorb. */
    fun reach(span: TextSpan): TextSpan = _highlights.value.filter { it.span.start < span.end && span.start < it.span.end }
        .fold(span) { all, h -> TextSpan(minOf(all.start, h.span.start), maxOf(all.end, h.span.end)) }

    fun addHighlight(span: TextSpan, color: HighlightColor, chapterTitle: String?, textOf: (TextSpan) -> String): Highlight {
        // A new highlight absorbs any it overlaps, like a marker pen over an existing mark.
        val overlapping = _highlights.value.filter { it.span.start < span.end && span.start < it.span.end }
        val merged = reach(span)
        val note = overlapping.mapNotNull { it.note }.joinToString("\n\n").ifEmpty { null }
        val h = Highlight(UUID.randomUUID().toString(), merged, color, textOf(merged), note, chapterTitle, System.currentTimeMillis())
        _highlights.value = (_highlights.value - overlapping.toSet() + h).sortedBy { it.span.start }
        save()
        return h
    }

    fun updateHighlight(h: Highlight) {
        _highlights.value = _highlights.value.map { if (it.id == h.id) h else it }
        save()
    }

    fun removeHighlight(id: String) {
        _highlights.value = _highlights.value.filterNot { it.id == id }
        save()
    }

    fun restoreHighlight(h: Highlight) {
        _highlights.value = (_highlights.value + h).sortedBy { it.span.start }
        save()
    }

    fun addBookmark(anchor: Anchor, snippet: String, chapterTitle: String?) {
        _bookmarks.value = (_bookmarks.value + Bookmark(UUID.randomUUID().toString(), anchor, snippet, chapterTitle, System.currentTimeMillis())).sortedBy { it.anchor }
        save()
    }

    fun restoreBookmark(b: Bookmark) {
        _bookmarks.value = (_bookmarks.value + b).sortedBy { it.anchor }
        save()
    }

    fun removeBookmark(id: String) {
        _bookmarks.value = _bookmarks.value.filterNot { it.id == id }
        save()
    }

    private fun save() {
        val root = JSONObject()
            .put("highlights", JSONArray(_highlights.value.map { h ->
                JSONObject().put("id", h.id).put("start", json(h.span.start)).put("end", json(h.span.end)).put("color", h.color.name)
                    .put("text", h.text).put("note", h.note ?: "").put("chapter", h.chapterTitle ?: "").put("created", h.created)
            }))
            .put("bookmarks", JSONArray(_bookmarks.value.map { b ->
                JSONObject().put("id", b.id).put("anchor", json(b.anchor)).put("snippet", b.snippet).put("chapter", b.chapterTitle ?: "").put("created", b.created)
            }))
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(root.toString())
        tmp.renameTo(file)
    }

    /** The notebook as Markdown, in reading order; [bookmarkLine] words a bookmark from the text at it. */
    fun toMarkdown(title: String, author: String?, bookmarkLine: (String) -> String): String = buildString {
        append("# ").append(title).append('\n')
        if (author != null) append("\n*").append(author).append("*\n")
        var chapter: String? = null
        val items = (_highlights.value.map { it.span.start to it } + _bookmarks.value.map { it.anchor to it }).sortedBy { it.first }
        for ((_, item) in items) {
            val itemChapter = when (item) { is Highlight -> item.chapterTitle; is Bookmark -> item.chapterTitle; else -> null }
            if (itemChapter != null && itemChapter != chapter) { chapter = itemChapter; append("\n## ").append(itemChapter).append('\n') }
            when (item) {
                is Highlight -> {
                    append('\n').append(item.text.lines().joinToString("\n") { "> $it" }).append('\n')
                    item.note?.let { append("\n").append(it).append('\n') }
                }
                is Bookmark -> append("\n- ").append(bookmarkLine(item.snippet)).append('\n')
            }
        }
    }

    private fun anchor(a: JSONArray) = Anchor(a.getInt(0), a.getInt(1), a.getInt(2))
    private fun json(a: Anchor) = JSONArray().put(a.chapter).put(a.block).put(a.char)
    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
}
