package co.camilo.readerldx.render

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.getOrElse
import kotlin.system.measureTimeMillis

/** Reads chapters and images out of a parsed publication. Readium does the container work; we do the rest. */
class BookContent(val publication: Publication) {
    val chapterCount get() = publication.readingOrder.size
    private val images = mutableMapOf<String, ImageBitmap?>()
    private val imageLock = Mutex()

    /** Title of the TOC entry that covers each chapter, falling back to the previous one. */
    val chapterTitles: List<String?> by lazy {
        val byHref = mutableMapOf<String, String>()
        fun visit(links: List<Link>): Unit = links.forEach { link ->
            val href = link.url().removeFragment().toString()
            link.title?.let { byHref.putIfAbsent(href, it) }
            visit(link.children)
        }
        visit(publication.tableOfContents)
        var last: String? = null
        publication.readingOrder.map { link -> byHref[link.url().removeFragment().toString()]?.also { last = it } ?: last }
    }

    suspend fun chapter(index: Int): Chapter {
        val link = publication.readingOrder[index]
        val base = link.url()
        val bytes = read(base) ?: return Chapter(index, base.toString(), emptyList())
        val parsed = ChapterParser.parse(index, base.toString(), bytes.decodeToString())
        // Resolve image sources against the chapter so the renderer only sees publication-absolute hrefs.
        return Chapter(index, parsed.href, parsed.blocks.map { block ->
            if (block is ImageBlock) block.copy(src = Url(block.src)?.let { base.resolve(it).toString() } ?: block.src) else block
        })
    }

    suspend fun imageSize(href: String): IntSize? {
        val bytes = read(Url(href) ?: return null) ?: return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        return if (options.outWidth > 0 && options.outHeight > 0) IntSize(options.outWidth, options.outHeight) else null
    }

    suspend fun image(href: String): ImageBitmap? = imageLock.withLock {
        images.getOrPut(href) {
            withContext(Dispatchers.IO) {
                read(Url(href) ?: return@withContext null)?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
            }
        }
    }

    private suspend fun read(url: Url): ByteArray? = withContext(Dispatchers.IO) {
        val resource = publication.get(url) ?: return@withContext null
        try {
            resource.read().getOrElse { null }
        } finally {
            resource.close()
        }
    }
}

/** Every page of the book for one geometry and style. Chapters always start on a new page. */
class BookLayout(val pages: List<Page>, val chapterStarts: IntArray) {
    fun pageOf(anchor: Anchor): Int {
        val start = chapterStarts.getOrElse(anchor.chapter) { return 0 }
        val end = chapterStarts.getOrElse(anchor.chapter + 1) { pages.size }
        var result = start
        for (i in start until end) if (pages[i].anchor <= anchor) result = i else break
        return result
    }

    fun chapterOf(page: Int): Int {
        val i = chapterStarts.indexOfLast { it <= page }
        return i.coerceAtLeast(0)
    }

    companion object {
        /** Chapters are independent, so they are measured in parallel, each worker with its own measurer. */
        suspend fun build(context: Context, content: BookContent, geometry: PageGeometry, style: ReaderStyle): BookLayout = withContext(Dispatchers.Default) {
            val locale = content.publication.metadata.languages.firstOrNull()?.let { LocaleList(it) }
            lateinit var layout: BookLayout
            val ms = measureTimeMillis {
                val chapters = coroutineScope {
                    (0 until content.chapterCount).map { index ->
                        async {
                            val chapter = content.chapter(index)
                            val sizes = chapter.blocks.filterIsInstance<ImageBlock>().associate { it.src to content.imageSize(it.src) }
                            val measurer = TextMeasurer(createFontFamilyResolver(context), geometry.density, LayoutDirection.Ltr, cacheSize = 0)
                            Paginator(measurer, geometry, style, locale) { sizes[it] }.paginate(chapter)
                        }
                    }.awaitAll()
                }
                val starts = IntArray(chapters.size)
                var total = 0
                chapters.forEachIndexed { i, pages -> starts[i] = total; total += pages.size }
                layout = BookLayout(chapters.flatten(), starts)
            }
            Log.i("BookLayout", "Paginated ${content.chapterCount} chapters into ${layout.pages.size} pages in $ms ms")
            layout
        }
    }
}
