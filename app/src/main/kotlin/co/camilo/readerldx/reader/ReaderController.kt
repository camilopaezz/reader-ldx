package co.camilo.readerldx.reader

import android.content.Context
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import co.camilo.readerldx.R
import co.camilo.readerldx.book.BookStore
import co.camilo.readerldx.book.Bookmark
import co.camilo.readerldx.book.Highlight
import co.camilo.readerldx.book.HighlightColor
import co.camilo.readerldx.book.OpenBook
import co.camilo.readerldx.book.ProgressMode
import co.camilo.readerldx.book.ReadingPosition
import co.camilo.readerldx.book.Settings
import co.camilo.readerldx.render.Anchor
import co.camilo.readerldx.render.BackMatter
import co.camilo.readerldx.render.BookLayout
import co.camilo.readerldx.render.Chapter
import co.camilo.readerldx.render.ImageItem
import co.camilo.readerldx.render.LinkTags
import co.camilo.readerldx.render.LinkTarget
import co.camilo.readerldx.render.Page
import co.camilo.readerldx.render.PageGeometry
import co.camilo.readerldx.render.PageText
import co.camilo.readerldx.render.ReaderStyle
import co.camilo.readerldx.render.TextBlock
import co.camilo.readerldx.render.TextItem
import co.camilo.readerldx.render.TextSpan
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ReaderPane { Page, Contents, Notebook, Search }

enum class ReaderSheet { None, Typography, Note, Footnote, LookUp }

/**
 * A note opened from its call: [label] is the call as printed ("[276]"), [text] the note's own blocks with
 * its link back to the call removed, [target] where the note sits in the book. [from] and [href] are the
 * call, kept so the sheet can be reopened after the activity is recreated.
 */
data class Footnote(val from: Anchor, val href: String, val label: String, val text: AnnotatedString, val target: TextSpan)

data class SearchResult(val span: TextSpan, val chapterTitle: String?, val before: String, val match: String, val after: String)

/** Reader state that outlives recomposition: layout, position, chrome, selection, search. */
class ReaderController(
    private val context: Context,
    val book: OpenBook,
    val settings: Settings,
    private val store: BookStore,
    private val scope: CoroutineScope,
) {
    var bookStyle by mutableStateOf(store.bookStyle(book.book.id))
        private set
    val style: ReaderStyle get() = bookStyle ?: settings.style
    val styleForBookOnly get() = bookStyle != null

    var layout by mutableStateOf<BookLayout?>(null)
        private set
    var anchor by mutableStateOf(book.position?.anchor ?: Anchor(0, 0, 0))
        private set
    /** Something has shown since the book opened: its first page, or a pane. */
    var opened by mutableStateOf(false)
    var chromeVisible by mutableStateOf(false)
    var pane by mutableStateOf(ReaderPane.Page)
    var sheet by mutableStateOf(ReaderSheet.None)
    // Returning from the dictionary re-composes Look up without starting a new lookup.
    var lookupPending = false
    var selection by mutableStateOf<TextSpan?>(null)
    /** The highlight being edited when the selection came from tapping one. */
    var activeHighlight by mutableStateOf<Highlight?>(null)
    /** The other end of the last jump, which "back to page N" leads to. A place in the text, so it outlives any page count. */
    var jumpFrom by mutableStateOf<Anchor?>(null)
        private set
    /** The page showing [jumpFrom]; null without a jump, or until that page is laid out. */
    val jumpOrigin: Int? get() = jumpFrom?.let { pages?.indexShowing(it) }
    /** The reader is back where the jump started, and [jumpFrom] is where it had taken them. */
    var jumpReturned by mutableStateOf(false)
        private set
    /** Where the last jump, or the way back from it, came down; where the reader was when the pages were last laid out anew. */
    private var jumpLanding = Anchor(0, 0, 0)

    /** Takes up a jump made before the activity was recreated. */
    fun restoreJump(from: Anchor, returned: Boolean) {
        jumpFrom = from
        jumpReturned = returned
    }

    fun clearJump() {
        jumpFrom = null
        jumpReturned = false
        searchIndex = null
    }
    var flash by mutableStateOf<TextSpan?>(null)
    var searchQuery by mutableStateOf("")
    var searchResults by mutableStateOf<List<SearchResult>?>(null)
        private set
    var searching by mutableStateOf(false)
        private set

    /** The live pager on screen and the page list it was built for; indices are only meaningful against that list. */
    var pager: PagerState? by mutableStateOf(null)
        private set
    // By identity: a book of one chapter has the same pages in its partial and its full list, and still changes list.
    private var pagerPages: List<Page>? by mutableStateOf(null, referentialEqualityPolicy())

    fun attach(state: PagerState, list: List<Page>) {
        if (state !== pager) turning = null
        val before = pagerPages?.firstOrNull()
        if (before != null && list !== pagerPages && list === layout?.flat) {
            // The whole book replaces one chapter: the same pages, now counted from the first chapter's.
            val shift = layout?.chapterStarts?.getOrNull(before.chapter) ?: 0
            if (lastPage >= 0) lastPage += shift
        }
        pager = state
        pagerPages = list
    }
    private var pendingJump: Anchor? = null
    /** A jump to a page that isn't laid out yet; [finishJump] goes there once it is. */
    private var awaitedJump: Anchor? = null
    private var lastSettle = 0L
    private var lastPage = -1
    private var buildJob: Job? = null
    private var searchJob: Job? = null

    val pages: List<Page>? get() = pagerPages ?: layout?.flat ?: layout?.partial

    fun relayout(geometry: PageGeometry) {
        val current = layout
        if (current != null && current.geometry == geometry && current.style == style) return
        buildJob?.cancel()
        pager = null
        pagerPages = null
        lastPage = -1
        val next = BookLayout(context, book.content, geometry, style, book.layoutCache)
        layout = next
        buildJob = scope.launch { next.build(anchor) }
    }

    fun updateStyle(next: ReaderStyle, bookOnly: Boolean = styleForBookOnly) {
        if (bookOnly) { bookStyle = next; store.setBookStyle(book.book.id, next) }
        else { bookStyle = null; store.setBookStyle(book.book.id, null); settings.updateStyle(next) }
    }

    fun setBookOnly(bookOnly: Boolean) = updateStyle(style, bookOnly)

    /** Index of the page showing [anchor] in the current page list. */
    fun indexOf(anchor: Anchor): Int {
        val l = layout ?: return 0
        if (l.flat != null) return l.pageOf(anchor)
        val partial = l.partial ?: return 0
        return partial.indexOfLast { it.anchor <= anchor }.coerceAtLeast(0)
    }

    /** The page a new pager opens at: the one showing [anchor], or where the pager it replaces was still sliding to. */
    fun startPage(): Int {
        val before = pagerPages
        val sliding = before != null && before !== layout?.flat && pendingJump == null && awaitedJump == null && pager?.isScrollInProgress == true
        return indexOf(heading?.takeIf { sliding }?.let { before?.getOrNull(it) }?.anchor ?: anchor)
    }

    /** Whether the page showing [anchor] is laid out: until the whole book is, only the chapter being read has pages, and maybe not to its end. */
    private fun hasPage(anchor: Anchor): Boolean {
        val l = layout ?: return false
        if (l.flat != null) return true
        val last = l.partial?.lastOrNull() ?: return false
        return anchor.chapter == last.chapter && (l.partialComplete || anchor < last.end)
    }

    /** Goes where a jump was waiting to go, if that page exists now. */
    suspend fun finishJump(pager: PagerState) {
        val target = awaitedJump?.takeIf(::hasPage) ?: return
        awaitedJump = null
        pendingJump = target
        pager.scrollToPage(indexOf(target))
    }

    /** Gives up a jump still waiting for its page, for [place]. */
    private fun dropAwaitedJump(place: Anchor?) {
        if (awaitedJump == null) return
        awaitedJump = null
        place?.let { anchor = it }
        savePlace()
    }

    /** Saves [anchor] as the place to reopen at, on page [index] of the whole book if that is laid out. */
    private fun savePlace(index: Int? = null) {
        val last = layout?.flat?.let { (it.size - 1).coerceAtLeast(1) }
        val progression = if (index != null && last != null) index.toDouble() / last else book.position?.progression ?: 0.0
        store.savePosition(book.book.id, ReadingPosition(anchor, progression))
    }

    /** The page of this list that shows [anchor]; null while it isn't laid out. */
    private fun List<Page>.indexShowing(anchor: Anchor): Int? {
        if (this === layout?.flat) return layout?.pageOf(anchor)
        val last = lastOrNull() ?: return null
        if (anchor.chapter != last.chapter || anchor >= last.end && layout?.partialComplete != true) return null
        return indexOfLast { it.anchor <= anchor }.coerceAtLeast(0)
    }

    /** The reader's place on page [index]: the exact spot if it is on it, else where the page starts. */
    private fun placeOn(index: Int): Anchor {
        val page = pages?.getOrNull(index) ?: return anchor
        return if (anchor >= page.anchor && anchor < page.end) anchor else page.anchor
    }

    fun onSettled(index: Int, list: List<Page>) {
        // A pager that is being replaced may still report; only the attached one counts.
        if (list !== pagerPages) return
        // Not where the reader asked to be yet, so not the reading position either.
        if (awaitedJump != null) { lastPage = -1; return }
        val page = list.getOrNull(index) ?: return
        val now = System.currentTimeMillis()
        if (lastPage >= 0 && index == lastPage + 1) list.getOrNull(lastPage)?.let { settings.recordPage(it.chars, now - lastSettle) }
        // "Back to page N" (and search stepping) survive reading on a little from where a jump landed; they
        // go when the reader turns pages to the other end of the jump, wanders more than a few pages away, or dismisses them.
        pendingJump?.let { if (it >= page.anchor && it < page.end) anchor = it }
        // Pages laid out anew are counted from where they open: turning the device isn't wandering.
        if (pendingJump != null || lastPage < 0) jumpLanding = placeOn(index)
        if (pendingJump == null && (jumpFrom != null || searchIndex != null)) {
            val landing = list.indexShowing(jumpLanding)
            if (index == jumpFrom?.let { list.indexShowing(it) } || landing != null && abs(index - landing) > JumpKeepPages) clearJump()
        }
        // A search or notebook flash lasts until the reader moves on.
        if (pendingJump == null && lastPage >= 0 && index != lastPage) flash = null
        pendingJump = null
        lastPage = index
        lastSettle = now
        // Keep the exact spot while it is still on screen: a reflow opens the page containing it, and
        // re-anchoring to that page's start would drift backwards with every size or margin change.
        val flat = list.takeIf { it === layout?.flat }
        // Before the whole book is paged only one chapter exists: a jump into another waits for the full list.
        if (flat == null && anchor.chapter != page.chapter) return
        if (anchor < page.anchor || anchor >= page.end) anchor = page.anchor
        // A page reached by a jump is the reader's place like any other; the way back from it is [jumpFrom].
        savePlace(index.takeIf { flat != null })
    }

    /** Keeps page [from] as the way back. Several jumps in a row lead back to where the first one started. */
    private fun rememberOrigin(from: Int) {
        if (jumpFrom != null && !jumpReturned) return
        jumpFrom = placeOn(from)
        jumpReturned = false
    }

    /** Moves to [target], remembering where we were so "back to page N" can return. */
    fun jumpTo(target: Anchor, rememberOrigin: Boolean = true) {
        searchIndex = null
        val from = pager?.currentPage ?: indexOf(anchor)
        val ready = hasPage(target)
        if (rememberOrigin && (!ready || indexOf(target) != from)) rememberOrigin(from)
        val waited = awaitedJump != null
        if (!ready || waited) anchor = target
        awaitedJump = target.takeIf { !ready }
        if (!ready) { savePlace(); pane = ReaderPane.Page; return }
        // Already on that page: nothing to scroll, and no pending jump left to misread the next turn.
        if (pane == ReaderPane.Page && indexOf(target) == from) {
            jumpLanding = target
            if (waited) savePlace()
            return
        }
        pendingJump = target
        if (pane != ReaderPane.Page) {
            // The page pager is rebuilt when the pane returns, opening at the reading position.
            anchor = target
            pane = ReaderPane.Page
        } else {
            scope.launch { pager?.scrollToPage(indexOf(target)) }
        }
    }

    /** Index of the search result the reader jumped to; the back chip then offers previous and next. */
    var searchIndex by mutableStateOf<Int?>(null)
        private set

    fun openSearchResult(index: Int) {
        val r = searchResults?.getOrNull(index) ?: return
        flash = r.span
        jumpTo(r.span.start)
        searchIndex = index
    }

    fun stepSearch(delta: Int) {
        val i = searchIndex ?: return
        val count = searchResults?.size ?: return
        openSearchResult((i + delta).coerceIn(0, count - 1))
    }

    fun jumpToPage(index: Int) {
        val pager = pager ?: return
        if (index != pager.currentPage) rememberOrigin(pager.currentPage)
        dropAwaitedJump(pages?.getOrNull(index)?.anchor)
        pendingJump = Anchor(0, 0, 0)
        scope.launch { pager.scrollToPage(index) }
    }

    /** Goes to the other end of the jump, and leaves this end as the way back. */
    fun returnToOrigin() {
        val from = jumpFrom ?: return
        val pager = pager ?: return
        val origin = jumpOrigin
        val here = placeOn(pager.currentPage)
        val returned = !jumpReturned
        clearJump()
        if (origin == null) {
            // The activity was recreated, and the book isn't laid out as far as that page again yet.
            restoreJump(here, returned)
            anchor = from
            awaitedJump = from
            savePlace()
            return
        }
        dropAwaitedJump(from)
        // Still on that page, because the jump was waiting for its own: it is called off.
        if (pager.currentPage != origin) {
            jumpFrom = here
            jumpReturned = returned
        }
        pendingJump = from
        scope.launch { pager.scrollToPage(origin) }
    }

    /** Where the turn under way is heading; null once it lands or a drag or jump takes over from it. */
    private var turning: Turn? by mutableStateOf(null)

    /** The page the pager shows, or the one it is sliding to. */
    val heading: Int? get() = turning?.target ?: pager?.targetPage

    private class Turn(val target: Int)

    /**
     * Turns [delta] pages. A turn made during the previous one's slide counts from where that one is heading:
     * the pager's own current page only changes halfway through the slide. [caught] is where the slide was
     * heading when the finger that asks for this turn stopped it.
     */
    fun turn(delta: Int, caught: Int? = null) {
        val pager = pager ?: return
        val from = caught ?: heading ?: return
        val target = (from + delta).coerceIn(0, (pages?.size ?: 1) - 1)
        if (target == from && caught == null) return
        val turn = Turn(target)
        turning = turn
        scope.launch {
            try {
                if (caught != null) {
                    // The pager answers that finger's lift with a slide of its own; this turn has to come after it.
                    withFrameNanos {}
                    if (turning !== turn) return@launch
                }
                if (settings.animatePageTurns) pager.animateScrollToPage(target, animationSpec = PageTurnSpec) else pager.scrollToPage(target)
            } finally {
                // The next turn cancels this one and is already heading further on.
                if (turning === turn) turning = null
            }
        }
    }

    /** Lets go of the selection, and of the Look up sheet that was about it. */
    fun clearSelection() {
        selection = null
        activeHighlight = null
        if (sheet == ReaderSheet.LookUp) sheet = ReaderSheet.None
        stopDrag()
    }

    fun lookUp() {
        // An open sheet has been looking the word up since the press.
        if (sheet != ReaderSheet.LookUp) lookupPending = true
        sheet = ReaderSheet.LookUp
    }

    /** A freshly selected word is looked up by itself; a passage, or an opened highlight, waits to be asked. */
    private fun lookUpWord() {
        val span = selection ?: return
        if (activeHighlight != null) return
        scope.launch {
            val word = isSingleWord(selectedText())
            if (word && selection == span && activeHighlight == null && !selecting && (sheet == ReaderSheet.None || sheet == ReaderSheet.LookUp)) lookUp()
        }
    }

    /** One end moved: the Look up sheet, open for what was selected before, gets out of the way. */
    private fun reselect(span: TextSpan) {
        if (span != selection && sheet == ReaderSheet.LookUp) sheet = ReaderSheet.None
        selection = span
    }

    /** A finger is moving one end of the selection: the menu waits until it lifts. */
    var selecting by mutableStateOf(false)
        private set

    /** Which handle the finger holds: true the end's, false the start's, null none (or a long-press drag). */
    var heldHandle by mutableStateOf<Boolean?>(null)
        private set

    private var drag: SelectionDrag? = null
    /** Counts down while the finger holds past the page's text, and then turns the page. */
    private var holding: Job? = null

    private fun startDrag(pivot: TextSpan, y: Float, handle: Boolean?) {
        val geometry = layout?.geometry ?: return
        holding?.cancel()
        drag = SelectionDrag(pivot, y, geometry.size.height.toFloat(), RearmDistance * geometry.density.density)
        heldHandle = handle
        selecting = true
    }

    private fun stopDrag() {
        holding?.cancel()
        holding = null
        drag = null
        heldHandle = null
        selecting = false
    }

    /** The finger lifted, or the gesture was taken away. An opened highlight takes the new extent. */
    fun endDrag() {
        if (drag == null) return
        stopDrag()
        finishResize()
        lookUpWord()
    }

    /** A finger took a selection handle at height [y]; the other end stays where it is, on whichever page that is. */
    fun grabHandle(moveEnd: Boolean, y: Float) {
        val span = selection ?: return
        val fixed = if (moveEnd) span.start else span.end
        startDrag(TextSpan(fixed, fixed), y, moveEnd)
    }

    /**
     * Moves the held end to the text under [point]. Held past the page's last or first line, the page turns
     * after a moment, once, and the selection goes on from there; see [SelectionDrag].
     */
    fun dragSelection(point: Offset, onTurn: () -> Unit) {
        val drag = drag ?: return
        when (drag.move(point.y)) {
            SelectionDrag.Move.Extend -> { holding?.cancel(); holding = null; extendTo(drag, point) }
            SelectionDrag.Move.Hold -> {
                extendTo(drag, point)
                if (holding == null) {
                    val delta = drag.edge
                    holding = scope.launch {
                        delay(EdgeHoldMillis)
                        // Disarmed first: a turn that finds no page (the book's end) isn't tried again and again either.
                        drag.turned()
                        if (carrySelection(delta, drag)) onTurn() else drag.stayed()
                    }
                }
            }
            SelectionDrag.Move.Rest -> Unit
        }
    }

    private fun extendTo(drag: SelectionDrag, point: Offset) {
        val page = pages?.getOrNull(heading ?: return) ?: return
        // Just turned to and not measured to its end yet: the nearest text would be the wrong one.
        val m = layout?.peek(page) ?: return
        val hit = PageText.anchorAt(page, m, point) ?: return
        drag.reach(hit, PageText.wordAt(m, hit))?.let(::reselect)
    }

    /**
     * Turns [delta] pages (past any without text) and takes in just the first word met there. While the book is still
     * being laid out it waits for that page. False when there is none to go to, or the selection changed meanwhile.
     */
    private suspend fun carrySelection(delta: Int, drag: SelectionDrag): Boolean {
        val before = selection ?: return false
        while (true) {
            val list = pages ?: return false
            val from = heading ?: return false
            var to = from + delta
            while (list.getOrNull(to)?.items?.none { it is TextItem } == true) to += delta
            val page = list.getOrNull(to)
            if (page == null && list === layout?.flat) return false
            val chapter = page?.let { book.content.chapter(it.chapter) }
            if (chapter == null) snapshotFlow { pages !== list }.first { it }
            // The finger lifted, or something else was selected.
            if (selection != before || selecting && this.drag !== drag) return false
            // More pages came: where they are is counted again.
            if (page == null || chapter == null || pages !== list) continue
            val texts = page.items.filterIsInstance<TextItem>()
            val word = if (delta > 0) Anchor(page.chapter, texts.first().block, texts.first().startChar).let { PageText.nextWord(chapter, it) ?: PageText.wordAt(chapter, it) }
            else Anchor(page.chapter, texts.last().block, texts.last().endChar).let { PageText.previousWord(chapter, it) ?: PageText.wordAt(chapter, it) }
            drag.reach(word.start, word)?.let(::reselect)
            turn(to - from)
            return true
        }
    }

    /** TalkBack's way to the next or previous page: carries one end of the selection there. */
    fun carryEnd(moveEnd: Boolean) {
        val span = selection ?: return
        val fixed = if (moveEnd) span.start else span.end
        scope.launch { if (carrySelection(if (moveEnd) 1 else -1, SelectionDrag(TextSpan(fixed, fixed), 0f, 0f, 0f))) finishResize() }
    }

    /** TalkBack's way to adjust a selection: moves one end a word on or back, never past the other end. */
    fun stepEnd(moveEnd: Boolean, forward: Boolean) {
        scope.launch {
            val span = selection ?: return@launch
            val chapter = book.content.chapter((if (moveEnd) span.end else span.start).chapter)
            val next = SelectionDrag.step(chapter, span, moveEnd, forward) ?: return@launch
            if (selection != span) return@launch
            reselect(next)
            finishResize()
            // The end that moved stays on screen, once its page is laid out.
            val moved = if (moveEnd) next.end.copy(char = next.end.char - 1) else next.start
            snapshotFlow { pages?.let { it === layout?.flat || moved >= it.first().anchor && moved < it.last().end } }.first { it != false }
            if (selection != next) return@launch
            val to = pages?.indexOfLast { it.anchor <= moved } ?: return@launch
            turn(to - (heading ?: return@launch))
        }
    }

    /** The word at one end of the selection, which TalkBack reads with its handle. */
    fun wordAtEnd(page: Page, moveEnd: Boolean): String {
        val span = selection ?: return ""
        val chapter = layout?.peek(page)?.chapter ?: return ""
        val word = (if (moveEnd) PageText.previousWord(chapter, span.end) else PageText.nextWord(chapter, span.start)) ?: return ""
        return PageText.text(listOf(chapter), word)
    }

    fun cycleProgress() {
        // Off is a switch in the Aa sheet; tapping an invisible line to bring it back would be a riddle.
        val modes = ProgressMode.entries - ProgressMode.Off
        settings.updateProgressMode(modes[(modes.indexOf(settings.progressMode) + 1) % modes.size])
    }

    /** Selects the word under [point] and starts a drag that extends it. Returns whether a word was hit. */
    fun selectWordAt(index: Int, point: Offset): Boolean {
        val page = pages?.getOrNull(index) ?: return false
        val m = layout?.peek(page.chapter) ?: return false
        val hit = PageText.anchorAt(page, m, point) ?: return false
        val word = PageText.wordAt(m, hit)
        activeHighlight = null
        chromeVisible = false
        selection = word
        if (sheet == ReaderSheet.LookUp) lookupPending = true
        startDrag(word, point.y, handle = null)
        return true
    }

    /** Opens [h]'s note from the notebook, over its page. */
    fun editNote(h: Highlight) {
        jumpTo(h.span.start)
        selection = h.span
        activeHighlight = h
        sheet = ReaderSheet.Note
    }

    /** After a handle drag on an opened highlight, the highlight takes the new extent. */
    private fun finishResize() {
        val active = activeHighlight ?: return
        val span = selection ?: return
        if (span == active.span || span.isEmpty) return
        scope.launch {
            val updated = active.copy(span = span, text = PageText.text(chapters(span), span), chapterTitle = chapterTitle(span.start.chapter))
            // Moved again, deleted or closed while the text was read.
            if (activeHighlight != active || selection != span) return@launch
            book.annotations.updateHighlight(updated)
            activeHighlight = updated
        }
    }

    /** Opens the highlight under [point], if any. Returns whether one was opened. */
    fun openHighlightAt(index: Int, point: Offset): Boolean {
        val page = pages?.getOrNull(index) ?: return false
        val m = layout?.peek(page.chapter) ?: return false
        val hit = PageText.anchorAt(page, m, point) ?: return false
        val h = book.annotations.highlights.value.firstOrNull { hit in it.span } ?: return false
        // anchorAt snaps to the nearest line; only accept hits actually over text.
        val ends = PageText.ends(page, m, TextSpan(hit, hit.copy(char = hit.char + 1))) ?: return false
        if (point.y < ends.first.top - 8f || point.y > ends.first.bottom + 8f) return false
        selection = h.span
        activeHighlight = h
        return true
    }

    /** The footnote shown in the footnote sheet. */
    var footnote by mutableStateOf<Footnote?>(null)
        private set

    /** Follows the link under [point], if any, within [slop] px. Returns whether there was one to follow. */
    fun openLinkAt(index: Int, point: Offset, slop: Float): Boolean {
        val page = pages?.getOrNull(index) ?: return false
        val m = layout?.peek(page.chapter) ?: return false
        val link = PageText.linkAt(page, m, point, slop) ?: return false
        return followLink(link.span.start, link.href, link.text, link.noteRef)
    }

    /**
     * A link from [from]: a note call opens the note in a sheet over the page, another place in the book
     * is a jump ("back to page N" returns), a web or mail address goes to the app that handles it.
     */
    fun followLink(from: Anchor, href: String, label: String, noteRef: Boolean): Boolean {
        when (val target = book.content.resolveLink(from.chapter, href) ?: return false) {
            is LinkTarget.External -> try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target.uri)))
            } catch (_: ActivityNotFoundException) {
                return false
            }
            is LinkTarget.Internal -> scope.launch {
                val chapter = book.content.chapter(target.chapter)
                val blocks = target.id?.let(chapter::blocksOf)
                val start = Anchor(target.chapter, blocks?.first ?: 0, 0)
                val isNote = noteRef || target.id in chapter.noteIds
                val text = if (isNote && blocks != null && blocks.count() <= MaxNoteBlocks) noteText(chapter, blocks, from) else null
                if (text == null || text.isBlank() || text.length > MaxNoteChars) { jumpTo(start); return@launch }
                val lastText = (chapter.blocks.getOrNull(blocks!!.last) as? TextBlock)?.text?.length ?: 0
                footnote = Footnote(from, href, label, text, TextSpan(start, Anchor(target.chapter, blocks.last, lastText)))
                chromeVisible = false
                sheet = ReaderSheet.Footnote
            }
        }
        return true
    }

    /** The note's text blocks, without links that lead back to the call at [from] (the "↩" or "<<"). */
    private suspend fun noteText(chapter: Chapter, blocks: IntRange, from: Anchor): AnnotatedString = buildAnnotatedString {
        for (b in blocks) {
            val text = (chapter.blocks.getOrNull(b) as? TextBlock)?.text ?: continue
            val back = text.getStringAnnotations(LinkTags.Link, 0, text.length).filter { a ->
                val t = book.content.resolveLink(chapter.index, a.item) as? LinkTarget.Internal ?: return@filter false
                if (t.chapter != from.chapter) return@filter false
                // Without a fragment it points at the chapter, not the call; only exact returns are dropped.
                val id = t.id ?: return@filter false
                book.content.chapter(t.chapter).ids[id] == from.block
            }
            var kept = AnnotatedString("")
            var at = 0
            for (a in back.sortedBy { it.start }) {
                if (a.start > at) kept += text.subSequence(at, a.start)
                at = maxOf(at, a.end)
            }
            if (at < text.length) kept += text.subSequence(at, text.length)
            val trimmed = kept.text.trim()
            if (trimmed.isEmpty()) continue
            val lead = kept.text.indexOf(trimmed)
            if (length > 0) append("\n\n")
            (chapter.blocks[b] as TextBlock).marker?.let(::append)
            append(kept.subSequence(lead, lead + trimmed.length))
        }
    }

    /** The chapters [span] reaches into: a selection may run on into the next ones. */
    private suspend fun chapters(span: TextSpan): List<Chapter> =
        (span.start.chapter..span.end.chapter.coerceAtMost(book.content.chapterCount - 1)).map { book.content.chapter(it) }

    suspend fun selectedText(): String = selection?.let { PageText.text(chapters(it), it) }.orEmpty()

    /** [span] for a quote card, with the line breaks and gaps it has in the book. */
    internal suspend fun quoteLines(span: TextSpan): List<QuoteLine> = quoteLines(chapters(span), span)

    private suspend fun addHighlight(span: TextSpan, color: HighlightColor): Highlight {
        // Read before adding, which has to happen in one go. Another highlight made meanwhile may widen the reach.
        var reach: TextSpan
        var read: List<Chapter>
        do { reach = book.annotations.reach(span); read = chapters(reach) } while (book.annotations.reach(span) != reach)
        return book.annotations.addHighlight(span, color, chapterTitle(reach.start.chapter)) { PageText.text(read, it) }
    }

    /** The whole paragraph (or paragraphs) the selection sits in, and where the selection starts and ends in it. */
    suspend fun selectionParagraph(): Triple<String, Int, Int>? {
        val span = selection ?: return null
        val read = chapters(span)
        val whole = TextSpan(Anchor(span.start.chapter, span.start.block, 0), Anchor(span.end.chapter, span.end.block, Int.MAX_VALUE))
        val text = PageText.text(read, whole)
        val start = span.start.char.coerceIn(0, text.length)
        return Triple(text, start, (start + PageText.text(read, span).length).coerceIn(start, text.length))
    }

    fun chapterTitle(chapter: Int): String? = book.content.chapterTitles.getOrNull(chapter)

    /** A chapter title for display: bare numerals ("XV", "12.") read as "Chapter XV". */
    fun chapterLabel(title: String?): String? {
        val t = title?.trim() ?: return null
        return if (Regex("^([IVXLCDM]+|\\d+)\\.?$", RegexOption.IGNORE_CASE).matches(t)) context.getString(R.string.chapter_numbered, t.trimEnd('.')) else t
    }

    fun highlight(color: HighlightColor) {
        val span = selection ?: return
        val active = activeHighlight
        // The menu stays open on the new highlight, so a note can follow straight away.
        if (active != null) {
            val updated = active.copy(color = color)
            book.annotations.updateHighlight(updated)
            activeHighlight = updated
            return
        }
        scope.launch {
            val h = addHighlight(span, color)
            activeHighlight = h
            selection = h.span
        }
    }

    /** What the note field holds right now; saved if the sheet is dismissed with Back or by tapping outside. */
    var noteDraft by mutableStateOf("")

    fun dismissNote() {
        val existing = activeHighlight?.note.orEmpty()
        if (noteDraft.trim() != existing.trim() && noteDraft.isNotBlank()) saveNote(noteDraft) else sheet = ReaderSheet.None
    }

    fun saveNote(text: String) {
        val note = text.trim().ifEmpty { null }
        val active = activeHighlight
        if (active != null) {
            book.annotations.updateHighlight(active.copy(note = note))
        } else {
            val span = selection
            if (span != null) scope.launch {
                val h = addHighlight(span, HighlightColor.Yellow)
                book.annotations.updateHighlight(h.copy(note = note))
            }
        }
        sheet = ReaderSheet.None
        clearSelection()
    }

    // A page's end is the next page's start, unless the page ends with an image: then the end is that image's anchor.
    fun bookmarksOn(page: Page, bookmarks: List<Bookmark>): List<Bookmark> {
        val endsWithImage = page.items.lastOrNull() is ImageItem
        return bookmarks.filter { it.anchor == page.anchor || it.anchor > page.anchor && (it.anchor < page.end || endsWithImage && it.anchor == page.end) }
    }

    fun toggleBookmark(page: Page) {
        val existing = bookmarksOn(page, book.annotations.bookmarks.value)
        if (existing.isNotEmpty()) existing.forEach { book.annotations.removeBookmark(it.id) }
        else scope.launch {
            val l = layout ?: return@launch
            val m = l.chapter(page.chapter)
            // The excerpt is the page's prose: a chapter heading ("LIV") would only repeat the card's chapter label.
            val body = page.items.filter { item -> item !is TextItem || (m.chapter.blocks.getOrNull(item.block) as? TextBlock)?.kind?.name?.startsWith("Heading") != true }
            val snippet = PageText.of(Page(page.chapter, body, page.anchor, page.end, page.chars), m).take(120).trim()
            book.annotations.addBookmark(page.anchor, snippet, chapterTitle(page.chapter))
        }
    }

    fun search(query: String) {
        searchQuery = query
        searchJob?.cancel()
        if (query.trim().length < 2) { searchResults = null; searching = false; return }
        searching = true
        searchJob = scope.launch {
            val needle = query.trim()
            val results = withContext(Dispatchers.Default) {
                val out = mutableListOf<SearchResult>()
                for (c in 0 until book.content.chapterCount) {
                    val chapter = book.content.chapter(c)
                    chapter.blocks.forEachIndexed { b, block ->
                        val text = (block as? TextBlock)?.text?.text ?: return@forEachIndexed
                        for (match in FoldedText(text).matches(needle).take(MaxSearchResults - out.size)) {
                            val i = match.first
                            val end = match.last + 1
                            // Snippets start and end on word boundaries.
                            var s = (i - 50).coerceAtLeast(0)
                            if (s > 0) text.indexOf(' ', s).let { sp -> if (sp in s until i) s = sp + 1 }
                            var e = (end + 70).coerceAtMost(text.length)
                            if (e < text.length) text.lastIndexOf(' ', e).let { sp -> if (sp > end) e = sp }
                            out += SearchResult(
                                TextSpan(Anchor(c, b, i), Anchor(c, b, end)), chapterTitle(c),
                                (if (s > 0) "…" else "") + text.substring(s, i), text.substring(i, end),
                                text.substring(end, e) + if (e < text.length) "…" else "",
                            )
                        }
                    }
                    if (out.size >= MaxSearchResults) break
                }
                out
            }
            searchResults = results
            searching = false
        }
    }

    /** Notes, index and the like after the body text, where the book declares them; "time left in book" stops short of them. Null until read. */
    var backMatter by mutableStateOf<List<TextSpan>?>(null)
        private set

    init {
        scope.launch {
            // It opens every chapter file, so it waits for the first page, and for the page count it is used with.
            val paged = snapshotFlow { layout?.takeIf { it.flat != null } }.filterNotNull().first()
            paged.flat?.getOrNull(paged.pageOf(anchor))?.let { paged.measure(it) }
            backMatter = book.content.backMatter()
        }
    }

    /** Characters left after the current page: in its chapter (null until that is paginated), and in the book's body text (null until fully paginated and [backMatter] is read). */
    fun charsLeft(list: List<Page>, index: Int): Pair<Int?, Int?> {
        val page = list.getOrNull(index) ?: return null to null
        var inChapter = page.chars / 2
        var i = index + 1
        while (i < list.size && list[i].chapter == page.chapter) inChapter += list[i++].chars
        // The chapter's end isn't paged yet, so what is left of it isn't known either.
        if (list === layout?.partial && layout?.partialComplete == false) return null to null
        return inChapter to if (list === layout?.flat) backMatter?.let { BackMatter.charsLeft(list, index, it) } else null
    }

    companion object {
        const val MaxSearchResults = 500
        const val JumpKeepPages = 5
        /** How long a selection drag holds past the page's text before the page turns: longer than a pause to aim. */
        const val EdgeHoldMillis = 600L
        /** How far back over the text (dp) the finger comes before holding can turn another page. */
        const val RearmDistance = 24f
        /** A note longer than this is a section, not a note: the link jumps there instead. */
        const val MaxNoteBlocks = 12
        const val MaxNoteChars = 6000
    }
}
