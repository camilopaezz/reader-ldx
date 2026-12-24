package co.camilo.readerldx.render

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.IntSize
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.getOrElse

/** Where a link in the book goes. */
sealed interface LinkTarget {
    /** A place in the book; [id] is the fragment, if the link had one. */
    data class Internal(val chapter: Int, val id: String?) : LinkTarget
    data class External(val uri: String) : LinkTarget
}

/** A table-of-contents entry resolved to a reading position. */
data class TocEntry(val title: String, val depth: Int, val anchor: Anchor)

/** Reads chapters, stylesheets and images out of a parsed publication. Readium does the container work. */
private const val ParsedCharsBudget = 4_000_000
/** Enough of a chapter file to reach its body tag and the element that wraps the text. */
private const val ChapterHeadBytes = 16_384L
private const val ImageBytesBudget = 48 * 1024 * 1024

private val linkTag = Regex("<link[^>]+>", RegexOption.IGNORE_CASE)
private val hrefAttribute = Regex("href\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)

class BookContent(val publication: Publication) {
    val chapterCount get() = publication.readingOrder.size
    val locale: LocaleList? = publication.metadata.languages.firstOrNull()?.let { runCatching { LocaleList(it) }.getOrNull() }
    /** Parsed chapters, bounded by text length: a whole novel stays parsed, so a size change only re-sets type. */
    private val chapters = object : LruCache<Int, Chapter>(ParsedCharsBudget) {
        override fun sizeOf(key: Int, value: Chapter) = 1 + value.blocks.sumOf { (it as? TextBlock)?.text?.length ?: 0 }
    }
    private val chapterLock = Mutex()
    /** One per chapter: whoever asks while it is being parsed waits for that parse instead of starting another. */
    private val parsing = Array(chapterCount) { Mutex() }
    private val stylesheets = ConcurrentHashMap<String, String>()
    private val imageSizes = ConcurrentHashMap<String, IntSize>()
    /** Decoded images, bounded by memory. */
    private val images = object : LruCache<String, ImageBitmap>(ImageBytesBudget) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val imageLock = Mutex()

    private fun hrefOf(link: Link) = link.url().removeFragment().toString()

    /** Title of the TOC entry that covers each chapter, falling back to the previous one. */
    val chapterTitles: List<String?> by lazy {
        val byHref = mutableMapOf<String, String>()
        fun visit(links: List<Link>): Unit = links.forEach { link ->
            link.title?.let { byHref.putIfAbsent(hrefOf(link), it.trim()) }
            visit(link.children)
        }
        visit(publication.tableOfContents)
        var last: String? = null
        publication.readingOrder.map { link -> byHref[hrefOf(link)]?.also { last = it } ?: last }
    }

    fun chapterIndex(href: String): Int? = publication.readingOrder.indexOfFirst { hrefOf(it) == href }.takeIf { it >= 0 }

    /** Resolves a link's raw [href] as written in [fromChapter]; null when it points nowhere this app can go. */
    fun resolveLink(fromChapter: Int, href: String): LinkTarget? {
        val url = Url(href) ?: return null
        if (url is AbsoluteUrl) {
            if (url.isHttp || url.toString().startsWith("mailto:", ignoreCase = true)) return LinkTarget.External(url.toString())
        }
        val base = publication.readingOrder.getOrNull(fromChapter)?.url() ?: return null
        val resolved = base.resolve(url)
        val chapter = chapterIndex(resolved.removeFragment().toString()) ?: return null
        return LinkTarget.Internal(chapter, resolved.fragment?.takeIf { it.isNotEmpty() })
    }

    /** The TOC flattened with depth; fragment targets resolve to the block that carries the id. */
    suspend fun toc(): List<TocEntry> {
        val out = mutableListOf<TocEntry>()
        suspend fun visit(links: List<Link>, depth: Int) {
            for (link in links) {
                val url = link.url()
                val chapter = chapterIndex(url.removeFragment().toString())
                if (chapter != null) {
                    val block = url.fragment?.let { chapter(chapter).ids[it] } ?: 0
                    out += TocEntry(link.title?.trim().orEmpty().ifEmpty { "—" }, depth, Anchor(chapter, block, 0))
                }
                visit(link.children, depth + 1)
            }
        }
        visit(publication.tableOfContents, 0)
        if (out.isEmpty()) chapterTitles.forEachIndexed { i, t -> if (t != null && (i == 0 || chapterTitles[i - 1] != t)) out += TocEntry(t, 0, Anchor(i, 0, 0)) }
        return out
    }

    suspend fun chapter(index: Int): Chapter = chapterLock.withLock { chapters[index] } ?: parsing[index].withLock {
        chapterLock.withLock { chapters[index] } ?: parse(index)
    }

    private suspend fun parse(index: Int): Chapter = withContext(Dispatchers.Default) {
        val link = publication.readingOrder[index]
        val base = link.url()
        val bytes = read(base)
        val parsed = if (bytes == null) Chapter(index, base.toString(), emptyList()) else {
            val xhtml = bytes.decodeToString()
            val css = mutableMapOf<String, String?>()
            // Stylesheets are prefetched here because the parser runs synchronously.
            // They sit in the head; the rest of a long chapter is only searched if it has one too.
            val head = xhtml.indexOf("<body").let { if (it < 0 || xhtml.indexOf("<link", it) >= 0) xhtml else xhtml.substring(0, it) }
            linkTag.findAll(head).forEach { m ->
                val href = hrefAttribute.find(m.value)?.groupValues?.get(1) ?: return@forEach
                if (!m.value.contains("stylesheet", ignoreCase = true)) return@forEach
                val url = Url(href)?.let { base.resolve(it) } ?: return@forEach
                css[href] = stylesheets[url.toString()] ?: read(url)?.decodeToString()?.also { stylesheets[url.toString()] = it }
            }
            val raw = ChapterParser.parse(index, base.toString(), xhtml) { css[it] }
            // Resolve image sources against the chapter so the renderer only sees publication-absolute hrefs.
            Chapter(index, raw.href, raw.blocks.map { block ->
                if (block is ImageBlock) block.copy(src = Url(block.src)?.let { base.resolve(it).toString() } ?: block.src) else block
            }, raw.ids, raw.idEnds, raw.noteIds)
        }
        chapterLock.withLock { chapters.put(index, parsed) }
        parsed
    }

    suspend fun imageSize(href: String): IntSize? = imageSizes[href] ?: run {
        val bytes = read(Url(href) ?: return null) ?: return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth > 0 && options.outHeight > 0) IntSize(options.outWidth, options.outHeight).also { imageSizes[href] = it } else null
    }

    /** The image if it is already decoded. */
    fun peekImage(href: String): ImageBitmap? = images[href]

    /** The image decoded at no less than [width] px wide, halving the source as far as that allows. */
    suspend fun image(href: String, width: Int): ImageBitmap? = imageLock.withLock { images[href] } ?: withContext(Dispatchers.IO) {
        read(Url(href) ?: return@withContext null)?.let { bytes ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= width) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
        }
    }?.also { bitmap -> imageLock.withLock { images.put(href, bitmap) } }

    /**
     * Where the book declares notes, an index or other back matter (see [BackMatter]); empty when it declares none.
     * Readium keeps neither the types of landmarks nor the guide, so the package and navigation documents are read here.
     */
    suspend fun backMatter(): List<TextSpan> = withContext(Dispatchers.Default) {
        val chapterTypes = publication.readingOrder.map { link -> read(link.url(), ChapterHeadBytes)?.decodeToString()?.let(BackMatter::chapterTypes).orEmpty() }
        val container = Url("META-INF/container.xml")?.let { read(it) }?.decodeToString()
        val opfUrl = container?.let { Jsoup.parse(it, "", Parser.xmlParser()).selectFirst("rootfile[full-path]") }?.let { Url.fromDecodedPath(it.attr("full-path")) }
        val opf = opfUrl?.let { read(it) }?.decodeToString()
        val declared = if (opf == null) emptyList() else {
            val nav = Jsoup.parse(opf, "", Parser.xmlParser()).selectFirst("item[properties~=(^|\\s)nav(\\s|$)]")
                ?.let { Url(it.attr("href")) }?.let(opfUrl::resolve)
            val landmarks = nav?.let { read(it) }?.decodeToString()?.let(BackMatter::landmarks).orEmpty()
            landmarks.map { nav!! to it } + BackMatter.guide(opf).map { opfUrl to it }
        }
        BackMatter.spans(chapterTypes, declared.mapNotNull { (base, reference) ->
            val url = Url(reference.href)?.let(base::resolve) ?: return@mapNotNull null
            val chapter = chapterIndex(url.removeFragment().toString()) ?: return@mapNotNull null
            // A fragment the chapter doesn't have says nothing about where the part starts.
            val block = url.fragment?.takeIf { it.isNotEmpty() }?.let { chapter(chapter).ids[it] ?: return@mapNotNull null } ?: 0
            BackMatter.Declared(Anchor(chapter, block, 0), reference.types)
        })
    }

    /** The resource at [url], or just its first [limit] bytes. */
    private suspend fun read(url: Url, limit: Long? = null): ByteArray? = withContext(Dispatchers.IO) {
        val resource = publication.get(url) ?: return@withContext null
        try {
            resource.read(limit?.let { 0L until it }).getOrElse { null }
        } finally {
            resource.close()
        }
    }
}

/**
 * A chapter and the text blocks measured so far, used to draw and hit-test its pages. Blocks are measured as
 * pages need them: measuring for drawing is slow, and a long chapter has thousands of blocks.
 */
class MeasuredChapter(val chapter: Chapter) {
    // Written by the drawing thread, read by the main one.
    private val boxes = AtomicReferenceArray<TextBox?>(chapter.blocks.size)

    /** The measured block, or null if it isn't text or no page has needed it yet. */
    operator fun get(block: Int): TextBox? = if (block in 0 until boxes.length()) boxes.get(block) else null

    internal operator fun set(block: Int, box: TextBox) = boxes.set(block, box)

    /** Whether every text block on [page] is measured, so it can be drawn. */
    fun covers(page: Page) = page.items.all { it !is TextItem || it.block >= chapter.blocks.size || boxes.get(it.block) != null }
}

/**
 * Every page of the book for one geometry and style. Pages are computed per chapter: the chapter being
 * read first, then the rest in parallel, then cached on disk so the next open is instant.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BookLayout(
    private val context: Context,
    val content: BookContent,
    val geometry: PageGeometry,
    val style: ReaderStyle,
    private val cacheFile: File,
) {
    private val chapters = arrayOfNulls<List<Page>>(content.chapterCount)

    /** Null until every chapter is paginated. */
    var flat by mutableStateOf<List<Page>?>(null)
        private set
    var chapterStarts: IntArray = IntArray(0)
        private set

    /** Pages from the start of the chapter being read, available before [flat]: up to a little past the reader, then all of them. */
    var partial by mutableStateOf<List<Page>?>(null)
        private set
    /** Whether [partial] reaches the end of its chapter. */
    var partialComplete by mutableStateOf(false)
        private set

    // Beside the default pool, not in it: paginating the book keeps that one full, and the page on screen can't wait for it.
    private val drawDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val drawTypesetter by lazy { Typesetter(context, geometry, style, content.locale, forDrawing = true) }

    /** Justification is on but this size and margin leave too few words a line for it; text is ragged. */
    val justifyFallsBack get() = style.justify && drawTypesetter.bodyTooNarrowToJustify
    private val measured = LruCache<Int, MeasuredChapter>(MeasuredChapters)

    /** Lays the book out, the chapter at [start] first; the page showing [start] is measured before any other work. */
    suspend fun build(start: Anchor) = withContext(Dispatchers.Default) {
        val started = System.currentTimeMillis()
        if (loadCache()) {
            finish()
            Log.i(Tag, "Loaded ${flat?.size} pages from cache in ${System.currentTimeMillis() - started} ms")
            flat?.getOrNull(pageOf(start))?.let { measure(it) }
            return@withContext
        }
        val first = start.chapter.coerceIn(0, (content.chapterCount - 1).coerceAtLeast(0))
        if (content.chapterCount > 0) {
            val pages = paginateAround(first, start)
            chapters[first] = pages
            Snapshot.withMutableSnapshot { partial = pages; partialComplete = true }
            Log.i(Tag, "Chapter $first ready in ${System.currentTimeMillis() - started} ms")
            measure(pages.pageAt(start))
        }
        // Four workers taking the next chapter each, so at most four are read and parsed at once too.
        val rest = ConcurrentLinkedQueue((0 until content.chapterCount).filter { chapters[it] == null })
        coroutineScope {
            repeat(4) { launch { while (true) { val index = rest.poll() ?: break; chapters[index] = paginate(index) } } }
        }
        typesetters.clear()
        finish()
        Log.i(Tag, "Paginated ${content.chapterCount} chapters into ${flat?.size} pages in ${System.currentTimeMillis() - started} ms")
        withContext(Dispatchers.IO) { runCatching { saveCache() }.onFailure { Log.w(Tag, "Cannot cache layout", it) } }
    }

    /** Typesetters not in use: each loads its own fonts, so chapters share them. */
    private val typesetters = ConcurrentLinkedQueue<Typesetter>()

    private inline fun <T> typesetting(work: (Typesetter) -> T): T {
        val typesetter = typesetters.poll() ?: Typesetter(context, geometry, style, content.locale)
        return try { work(typesetter) } finally { typesetters.offer(typesetter) }
    }

    private suspend fun paginate(index: Int): List<Page> {
        val chapter = content.chapter(index)
        val sizes = imageSizes(chapter)
        return typesetting { Paginator(it, { src -> sizes[src] }, geometry.density.density).paginate(chapter) }
    }

    private suspend fun imageSizes(chapter: Chapter) = chapter.blocks.filterIsInstance<ImageBlock>().associate { it.src to content.imageSize(it.src) }

    /**
     * Paginates the chapter being read, publishing [partial] as soon as it reaches just past [start] and as it grows: page
     * breaks depend only on the text before them, so those pages are final. Blocks are measured in parallel, ahead of the pages.
     */
    private suspend fun paginateAround(index: Int, start: Anchor): List<Page> = coroutineScope {
        val chapter = content.chapter(index)
        val sizes = imageSizes(chapter)
        val workers = Dispatchers.Default.limitedParallelism(4)
        val blocks = chapter.blocks.chunked(BatchBlocks)
        val batches = arrayOfNulls<Deferred<List<TextBox?>>>(blocks.size)
        var started = 0
        val measured: suspend (Int, TextBlock) -> TextBox = { i, _ ->
            val batch = i / BatchBlocks
            // A few batches ahead, no more: the pages wait for the nearest ones, and measured text is large.
            while (started < blocks.size && started <= batch + BatchesAhead) {
                val next = blocks[started]
                batches[started++] = async(workers) { typesetting { t -> next.map { block -> ensureActive(); (block as? TextBlock)?.let(t::measure) } } }
            }
            if (batch > 0) batches[batch - 1] = null
            batches[batch]!!.await()[i % BatchBlocks]!!
        }
        var past = PagesPastReader
        typesetting { typesetter ->
            Paginator(typesetter, { src -> sizes[src] }, geometry.density.density).paginate(chapter, measured) { pages ->
                if (pages.size > past && pages[pages.size - past].anchor > start) {
                    val first = partial == null
                    val ready = pages.toList()
                    partial = ready
                    // Then twice as many each time, so quick turns don't run out of pages.
                    past *= 2
                    if (first) measure(ready.pageAt(start))
                }
            }
        }
    }

    private fun List<Page>.pageAt(anchor: Anchor) = lastOrNull { it.anchor <= anchor } ?: first()

    private fun finish() {
        val starts = IntArray(chapters.size)
        var total = 0
        chapters.forEachIndexed { i, pages -> starts[i] = total; total += pages?.size ?: 0 }
        chapterStarts = starts
        flat = chapters.flatMap { it.orEmpty() }
    }

    fun pageOf(anchor: Anchor): Int {
        val pages = flat ?: return 0
        val start = chapterStarts.getOrElse(anchor.chapter) { return 0 }
        val end = chapterStarts.getOrElse(anchor.chapter + 1) { pages.size }
        var result = start
        for (i in start until end) if (pages[i].anchor <= anchor) result = i else break
        return result.coerceAtMost((pages.size - 1).coerceAtLeast(0))
    }

    /** The chapter as measured so far, if it is cached (it is for any page on screen). */
    fun peek(chapter: Int): MeasuredChapter? = measured[chapter]

    /** The measured chapter if [page] can be drawn from it right now. */
    fun peek(page: Page): MeasuredChapter? = measured[page.chapter]?.takeIf { it.covers(page) }

    /** The chapter's text, with whatever blocks its pages have measured. */
    suspend fun chapter(index: Int): MeasuredChapter {
        measured[index]?.let { return it }
        val parsed = content.chapter(index)
        // Only the drawing thread adds chapters, so two callers never hold different copies.
        return withContext(drawDispatcher) { measured[index] ?: MeasuredChapter(parsed).also { measured.put(index, it) } }
    }

    /** Measures what [page] shows. Nothing suspends while measuring, so pages are ready in the order they were asked for. */
    suspend fun measure(page: Page): MeasuredChapter {
        peek(page)?.let { return it }
        val chapter = chapter(page.chapter)
        withContext(drawDispatcher) {
            for (item in page.items) {
                ensureActive()
                if (item !is TextItem || chapter[item.block] != null) continue
                (chapter.chapter.blocks.getOrNull(item.block) as? TextBlock)?.let { chapter[item.block] = drawTypesetter.measure(it) }
            }
        }
        return chapter
    }

    // The version changes whenever parsing or layout would place pages differently, so a cache written by an
    // older build (one that, say, dropped a chapter's text) is never reused.
    private val cacheKey get() = "$LayoutVersion|${geometry.key}|${style.key}"

    private fun loadCache(): Boolean = runCatching {
        val cached = LayoutCache.read(cacheFile, cacheKey, chapters.size) ?: return false
        cached.forEachIndexed { i, pages -> chapters[i] = pages }
        true
    }.getOrElse { Log.w(Tag, "Ignoring layout cache", it); false }

    private fun saveCache() = LayoutCache.write(cacheFile, cacheKey, chapters.map { it.orEmpty() })

    private companion object {
        const val Tag = "BookLayout"
        /** Text blocks measured at a time while paginating the chapter being read. */
        const val BatchBlocks = 16
        const val BatchesAhead = 7
        /** Pages ready beyond the reader's before the first one shows, so there is somewhere to turn to. */
        const val PagesPastReader = 3
        /** Chapters kept measured: those of the pages on screen and prepared around them, even when each is one page. */
        const val MeasuredChapters = 8
    }
}

/** Bump when a change to parsing or layout moves page breaks: it invalidates every cached layout. */
private const val LayoutVersion = 3
