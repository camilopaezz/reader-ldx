package co.camilo.readerldx.sync

import co.camilo.readerldx.book.ReadingPosition
import co.camilo.readerldx.render.Anchor
import co.camilo.readerldx.render.BookContent
import co.camilo.readerldx.render.Page
import co.camilo.readerldx.render.TextBlock
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

/** A reading position as servers exchange it: an OPDS Progression document, plus our own exact [anchor]. */
data class RemotePosition(
    val modified: Long,
    val progression: Double,
    /** The chapter's file in the book, and the text the position starts with. */
    val href: String? = null,
    val text: String? = null,
    val anchor: Anchor? = null,
) {
    fun toJson(deviceId: String, deviceName: String): JSONObject = JSONObject()
        .put("modified", Instant.ofEpochMilli(modified).toString())
        .put("device", JSONObject().put("id", "urn:uuid:$deviceId").put("name", deviceName))
        .put("progression", progression)
        .apply {
            href?.let { put("references", JSONArray().put(it + (text?.let { t -> TextFragment + encode(t) } ?: ""))) }
            anchor?.let { put("lumbre", JSONObject().put("chapter", it.chapter).put("block", it.block).put("char", it.char)) }
        }

    /**
     * This position in [content], or null if only [progression] can tell. Our anchor counts blocks as the parser made
     * them, which another version of the app may do differently, so it holds only if the text there is the same;
     * otherwise that text is looked for in its chapter.
     */
    suspend fun locate(content: BookContent): Anchor? {
        val chapter = href?.let(content::chapterIndex)
        if (anchor != null && anchor.chapter in 0 until content.chapterCount && (chapter == null || chapter == anchor.chapter)) {
            val block = content.chapter(anchor.chapter).blocks.getOrNull(anchor.block)
            val there = (block as? TextBlock)?.text?.text
            val same = if (there == null) block != null && text == null else anchor.char in 0..there.length && there.startsWith(text.orEmpty(), anchor.char)
            if (same) return anchor
        }
        if (chapter == null || text == null) return null
        return content.chapter(chapter).blocks.mapIndexedNotNull { i, block ->
            (block as? TextBlock)?.text?.text?.indexOf(text)?.takeIf { it >= 0 }?.let { Anchor(chapter, i, it) }
        }.minByOrNull { abs(it.block - (anchor?.block ?: 0)) }
    }

    companion object {
        private const val TextFragment = "#:~:text="

        fun of(position: ReadingPosition, modified: Long) = RemotePosition(modified, position.progression, position.href, position.text, position.anchor)

        /** Null when [json] isn't a position. */
        fun fromJson(json: String): RemotePosition? = runCatching {
            val o = JSONObject(json)
            val reference = o.optJSONArray("references")?.let { all -> (0 until all.length()).map(all::getString) }?.firstOrNull { !it.startsWith("#") }
            RemotePosition(
                OffsetDateTime.parse(o.getString("modified")).toInstant().toEpochMilli(),
                o.getDouble("progression").also { require(it in 0.0..1.0) },
                reference?.substringBefore('#'),
                reference?.substringAfter(TextFragment, "")?.let(::decode),
                o.optJSONObject("lumbre")?.let { Anchor(it.getInt("chapter"), it.getInt("block"), it.getInt("char")) },
            )
        }.getOrNull()

        // A bare "-" or "," is syntax in a text fragment.
        private fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20").replace("-", "%2D")

        /** The text a fragment starts at, out of `prefix-,start,end,-suffix`. */
        private fun decode(fragment: String): String? = fragment.substringBefore('&').split(',').firstOrNull { !it.endsWith("-") && !it.startsWith("-") }
            ?.let { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }?.ifEmpty { null }
    }
}

/**
 * How far into the book page [index] starts, by its text: the same on every screen and at every type size, unlike
 * page numbers. The last page is the end.
 */
fun List<Page>.progressionAt(index: Int): Double {
    if (index >= lastIndex) return 1.0
    val total = sumOf { it.chars.toLong() }
    // A book of pictures has only its pages to go by.
    if (total == 0L) return index.toDouble() / lastIndex
    return (subList(0, index).sumOf { it.chars.toLong() }.toDouble() / total).coerceAtMost(.9999)
}

/** The page [progression] falls on; the inverse of [progressionAt]. */
fun List<Page>.pageAt(progression: Double): Int {
    if (progression >= 1 || isEmpty()) return lastIndex.coerceAtLeast(0)
    val total = sumOf { it.chars.toLong() }
    if (total == 0L) return Math.round(progression * lastIndex).toInt()
    // Half a character of slack for what rounding took on the way.
    val target = progression * total + .5
    var before = 0L
    forEachIndexed { i, page ->
        before += page.chars
        if (before > target) return i
    }
    return lastIndex
}
