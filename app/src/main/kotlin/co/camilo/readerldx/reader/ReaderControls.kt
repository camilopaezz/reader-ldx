package co.camilo.readerldx.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.StickyNote2
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.ManageSearch
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Rect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.material3.SliderState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import co.camilo.readerldx.R
import co.camilo.readerldx.render.Page
import co.camilo.readerldx.book.Highlight
import co.camilo.readerldx.book.HighlightColor
import co.camilo.readerldx.book.ProgressMode
import co.camilo.readerldx.render.PageText
import co.camilo.readerldx.ui.common.FloatingActionPanel
import co.camilo.readerldx.ui.common.FloatingHeader
import co.camilo.readerldx.ui.common.GlassSheet
import co.camilo.readerldx.ui.common.GlassSnackbarHost
import co.camilo.readerldx.ui.common.GlassSurface
import co.camilo.readerldx.ui.common.GlassTokens
import co.camilo.readerldx.ui.common.floatingBottomPadding
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Everything in the reader's control layer. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BoxScope.ReaderControls(controller: ReaderController, theme: ReaderTheme, highlights: List<Highlight>, pagePadding: PaddingValues, onClose: () -> Unit) {
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val snackbar = remember { SnackbarHostState() }
    var panelHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val pager = controller.pager
    val pages = controller.pages
    val currentPage = pager?.currentPage ?: 0
    val page = pages?.getOrNull(currentPage)
    val bookmarks by controller.book.annotations.bookmarks.collectAsState()
    val bookmarked = page != null && controller.bookmarksOn(page, bookmarks).isNotEmpty()

    AnimatedVisibility(
        controller.chromeVisible, Modifier.align(Alignment.TopCenter),
        enter = fadeIn(effects) + slideInVertically(spatial) { -it / 3 },
        exit = fadeOut(effects) + slideOutVertically(spatial) { -it / 3 },
    ) {
        FloatingHeader(controller.book.book.title, Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.close_book), onClose) {
            IconButton(onClick = { controller.sheet = ReaderSheet.Typography; controller.chromeVisible = false }) { Icon(Icons.Outlined.TextFields, stringResource(R.string.reader_typography)) }
            IconButton(onClick = { controller.pane = ReaderPane.Search; controller.chromeVisible = false }) { Icon(Icons.Outlined.Search, stringResource(R.string.reader_search)) }
        }
    }

    AnimatedVisibility(
        controller.chromeVisible && pages != null, Modifier.align(Alignment.BottomCenter).onSizeChanged { panelHeight = it.height },
        enter = fadeIn(effects) + slideInVertically(spatial) { it / 3 },
        exit = fadeOut(effects) + slideOutVertically(spatial) { it / 3 },
    ) {
        if (pages != null) ProgressPanel(controller, currentPage, pages.size, bookmarked) { page?.let(controller::toggleBookmark) }
    }

    // "Back to page N" after a jump, until the reader turns a page; after a search jump it also steps through results.
    val origin = controller.jumpOrigin
    val searchIndex = controller.searchIndex
    AnimatedVisibility(
        (origin != null || searchIndex != null) && controller.selection == null && controller.sheet == ReaderSheet.None,
        Modifier.align(Alignment.BottomCenter),
        enter = fadeIn(effects), exit = fadeOut(effects),
    ) {
        // The panel's measured height already includes the bottom inset, so sit 12 dp above it; otherwise float above the inset.
        val place = if (controller.chromeVisible) Modifier.padding(bottom = with(density) { panelHeight.toDp() } + 12.dp) else Modifier.floatingBottomPadding()
        Box(place, contentAlignment = Alignment.Center) {
            GlassSurface {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val count = controller.searchResults?.size ?: 0
                    if (searchIndex != null) IconButton(onClick = { controller.stepSearch(-1) }, enabled = searchIndex > 0) {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, stringResource(R.string.previous_result))
                    }
                    if (origin != null) TextButton(onClick = controller::returnToOrigin, modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 4.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, null, Modifier.size(18.dp))
                        Text(stringResource(R.string.reader_back_to_page, origin + 1), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge)
                    }
                    if (searchIndex != null) IconButton(onClick = { controller.stepSearch(1) }, enabled = searchIndex < count - 1) {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, stringResource(R.string.next_result))
                    }
                }
            }
        }
    }

    SelectionLayer(controller, theme, pagePadding, snackbar)

    GlassSheet(controller.sheet == ReaderSheet.Typography, { controller.sheet = ReaderSheet.None }, stringResource(R.string.close), peekFraction = .5f) {
        TypographySettings(controller)
    }
    GlassSheet(controller.sheet == ReaderSheet.Note, { controller.sheet = ReaderSheet.None }, stringResource(R.string.close)) {
        NoteEditor(controller)
    }

    GlassSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
}

@Composable
private fun ProgressPanel(controller: ReaderController, currentPage: Int, pageCount: Int, bookmarked: Boolean, onToggleBookmark: () -> Unit) {
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    val last = (pageCount - 1).coerceAtLeast(1)
    val shown = scrubbing?.let { (it * last).roundToInt() } ?: currentPage
    val complete = controller.pages.let { it != null && it === controller.layout?.flat }
    val chapterStarts = controller.layout?.chapterStarts
    val stacked = LocalDensity.current.fontScale >= 1.5f
    FloatingActionPanel {
        val chapter = controller.pages?.getOrNull(shown)?.chapter ?: 0
        val chapterLabel: @Composable (Modifier) -> Unit = { m ->
            Text(controller.chapterTitle(chapter).orEmpty(), m, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val pageLabel: @Composable () -> Unit = {
            Text(
                if (complete) stringResource(R.string.reader_page_of, shown + 1, pageCount) else stringResource(R.string.reader_paginating),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // The chapter name gets the room; at large font scales the two stack.
        if (stacked) Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) { chapterLabel(Modifier); pageLabel() }
        else Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            chapterLabel(Modifier.weight(1f).padding(end = 12.dp))
            pageLabel()
        }
        val positionLabel = stringResource(R.string.reader_position)
        // Chapter starts are ticks drawn on the track itself, in the slider's tick colors.
        val colors = SliderDefaults.colors()
        val sliderState = remember { SliderState() }
        if (scrubbing == null) sliderState.value = currentPage.toFloat() / last
        Slider(
            state = sliderState,
            onValueChange = { scrubbing = it; sliderState.value = it },
            onValueChangeFinished = { scrubbing?.let { controller.jumpToPage((it * last).roundToInt()) }; scrubbing = null },
            enabled = complete,
            colors = colors,
            modifier = Modifier.semantics { contentDescription = positionLabel },
            track = { state: SliderState ->
                Box {
                    SliderDefaults.Track(state, colors = colors, enabled = complete)
                    if (complete && chapterStarts != null) Canvas(Modifier.matchParentSize()) {
                        val active = size.width * state.value
                        val tick = Size(2.dp.toPx(), size.height / 3)
                        // Books with many short chapters would read as a barcode; keep ticks at least 6 dp apart.
                        val minGap = 6.dp.toPx()
                        var previous = -minGap
                        chapterStarts.drop(1).forEach { start ->
                            val x = size.width * start / last
                            if (x - previous < minGap) return@forEach
                            previous = x
                            drawRoundRect(
                                (if (x < active) colors.activeTickColor else colors.inactiveTickColor).copy(alpha = .6f),
                                topLeft = Offset(x - tick.width / 2, (size.height - tick.height) / 2), size = tick,
                                cornerRadius = CornerRadius(tick.width / 2),
                            )
                        }
                    }
                }
            },
        )
        // Side by side normally; stacked at large font scales so the labels never break mid-word.
        val bookmarkLabel = stringResource(if (bookmarked) R.string.reader_remove_bookmark else R.string.reader_add_bookmark)
        val buttons: @Composable (Modifier) -> Unit = { m ->
            FilledTonalButton(onClick = { controller.pane = ReaderPane.Contents; controller.chromeVisible = false }, m.heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.FormatListBulleted, null, Modifier.size(18.dp))
                Text(stringResource(R.string.reader_contents), Modifier.padding(start = 8.dp), maxLines = 1)
            }
            FilledTonalButton(onClick = { controller.pane = ReaderPane.Notebook; controller.chromeVisible = false }, m.heightIn(min = 48.dp)) {
                Icon(Icons.AutoMirrored.Outlined.StickyNote2, null, Modifier.size(18.dp))
                Text(stringResource(R.string.reader_notebook), Modifier.padding(start = 8.dp), maxLines = 1)
            }
        }
        val bookmarkIcon = if (bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder
        if (stacked) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            buttons(Modifier.fillMaxWidth())
            FilledTonalButton(onClick = onToggleBookmark, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(bookmarkIcon, null, Modifier.size(18.dp))
                Text(bookmarkLabel, Modifier.padding(start = 8.dp), maxLines = 1)
            }
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            buttons(Modifier.weight(1f))
            FilledTonalIconToggleButton(bookmarked, { onToggleBookmark() }, Modifier.size(48.dp)) { Icon(bookmarkIcon, bookmarkLabel) }
        }
    }
}

/** The quiet progress line under the text (content layer). A tap cycles what it shows. */
@Composable
fun ProgressFooter(controller: ReaderController, theme: ReaderTheme, pages: List<Page>, currentPage: Int, modifier: Modifier = Modifier) {
    val mode = controller.settings.progressMode
    if (mode == ProgressMode.Off) return
    val (chapterChars, bookChars) = remember(pages, currentPage) { controller.charsLeft(pages, currentPage) }
    val speed = controller.settings.charsPerSecond
    val flat = pages.takeIf { it === controller.layout?.flat }
    val text = when (mode) {
        ProgressMode.ChapterTime -> chapterChars?.let { minutesLeft(it, speed, R.string.reader_left_in_chapter, R.string.reader_chapter_ends) }
        ProgressMode.BookTime -> bookChars?.let { minutesLeft(it, speed, R.string.reader_left_in_book, R.string.reader_book_ends) }
        ProgressMode.Page -> flat?.let { stringResource(R.string.reader_page_of, currentPage + 1, it.size) }
        ProgressMode.Percent -> flat?.let { stringResource(R.string.reader_percent, (currentPage * 100 / (it.size - 1).coerceAtLeast(1))) }
        ProgressMode.Off -> null
    }.orEmpty()
    Box(modifier.fillMaxWidth().height(40.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = theme.text.copy(alpha = .55f))
    }
}

@Composable
private fun minutesLeft(chars: Int, charsPerSecond: Float, leftRes: Int, endsRes: Int): String {
    val minutes = (chars / charsPerSecond / 60f).roundToInt()
    return when {
        minutes < 1 -> stringResource(endsRes)
        minutes < 60 -> pluralStringResource(R.plurals.minutes, minutes, minutes).let { stringResource(leftRes, it) }
        else -> stringResource(leftRes, stringResource(R.string.hours_minutes, minutes / 60, minutes % 60))
    }
}

@Composable
fun BookmarkRibbon(modifier: Modifier = Modifier) {
    Icon(Icons.Filled.Bookmark, stringResource(R.string.reader_bookmarked), modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
}

/** Selection handles and the glass selection menu, positioned over the page. */
@Composable
private fun BoxScope.SelectionLayer(controller: ReaderController, theme: ReaderTheme, pagePadding: PaddingValues, snackbar: SnackbarHostState) {
    val span = controller.selection ?: return
    if (controller.sheet != ReaderSheet.None) return
    val index = controller.pager?.currentPage ?: return
    val page = controller.pages?.getOrNull(index) ?: return
    val m = controller.layout?.peek(page.chapter) ?: return
    val ends = PageText.ends(page, m, span) ?: return
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val left = with(density) { pagePadding.calculateLeftPadding(direction).toPx() }
    val top = with(density) { pagePadding.calculateTopPadding().toPx() }
    val handle = with(density) { 22.dp.toPx() }

    // A teardrop whose point sits on the selection edge, inside a 48 dp touch box. The drag follows the
    // finger from the middle of the selected line, so the selection tracks the text the finger is on.
    @Composable
    fun Handle(edge: Rect, moveEnd: Boolean) {
        val label = stringResource(if (moveEnd) R.string.selection_end else R.string.selection_start)
        val x = (if (moveEnd) edge.right else edge.left) + left
        val y = edge.bottom + top
        val current by rememberUpdatedState(Offset(x - left, edge.center.y))
        val pageIndex by rememberUpdatedState(index)
        val touch = with(density) { 48.dp.toPx() }
        Box(
            Modifier.offset { IntOffset((x - touch / 2).roundToInt(), y.roundToInt()) }
                .size(48.dp)
                .semantics { contentDescription = label }
                .pointerInput(moveEnd) {
                    var origin = Offset.Zero
                    var moved = Offset.Zero
                    detectDragGestures(onDragStart = { origin = current; moved = Offset.Zero }) { change, delta ->
                        change.consume()
                        moved += delta
                        controller.extendSelection(pageIndex, origin + moved, moveEnd)
                    }
                },
        ) {
            val point = if (moveEnd) RoundedCornerShape(topStart = 0.dp, topEnd = 50.dp, bottomStart = 50.dp, bottomEnd = 50.dp)
            else RoundedCornerShape(topStart = 50.dp, topEnd = 0.dp, bottomStart = 50.dp, bottomEnd = 50.dp)
            Box(
                Modifier.align(Alignment.TopCenter).offset(x = if (moveEnd) 10.dp else (-10).dp).size(20.dp)
                    .background(MaterialTheme.colorScheme.primary, point),
            )
        }
    }
    if (controller.activeHighlight == null) {
        Handle(ends.first, moveEnd = false)
        Handle(ends.second, moveEnd = true)
    }

    var menuHeight by remember { mutableIntStateOf(0) }
    val gap = with(density) { 16.dp.toPx() }
    val above = ends.first.top + top - menuHeight - gap
    val y = if (above > top) above else ends.second.bottom + top + handle + gap
    Box(Modifier.fillMaxWidth().offset { IntOffset(0, y.roundToInt()) }.onSizeChanged { menuHeight = it.height }, contentAlignment = Alignment.TopCenter) {
        SelectionMenu(controller, theme, snackbar)
    }
}

@Composable
private fun SelectionMenu(controller: ReaderController, theme: ReaderTheme, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val active = controller.activeHighlight
    val deletedLabel = stringResource(R.string.highlight_deleted)
    val undoLabel = stringResource(R.string.undo)
    GlassSurface(Modifier.padding(horizontal = GlassTokens.Gutter), shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HighlightColor.entries.forEach { color ->
                    val selected = active?.color == color
                    val label = stringResource(R.string.highlight_color, colorName(color))
                    Box(
                        Modifier.size(48.dp).clip(CircleShape)
                            .semantics { contentDescription = label }
                            .selectable(selected, role = Role.RadioButton) { controller.highlight(color) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(28.dp).background(theme.swatch(color), CircleShape)
                                .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
                        )
                    }
                }
                IconButton(onClick = { controller.sheet = ReaderSheet.Note }) { Icon(Icons.Outlined.EditNote, stringResource(if (active?.note != null) R.string.edit_note else R.string.add_note)) }
                if (active != null) IconButton(onClick = {
                    controller.book.annotations.removeHighlight(active.id)
                    controller.clearSelection()
                    scope.launch {
                        if (snackbar.showSnackbar(deletedLabel, undoLabel, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) controller.book.annotations.restoreHighlight(active)
                    }
                }) { Icon(Icons.Outlined.Delete, stringResource(R.string.delete_highlight)) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { scope.launch { copy(context, controller.selectedText()); controller.clearSelection() } }) { Icon(Icons.Outlined.ContentCopy, stringResource(R.string.copy)) }
                IconButton(onClick = { scope.launch { shareQuote(context, controller); controller.clearSelection() } }) { Icon(Icons.Outlined.Share, stringResource(R.string.share)) }
                IconButton(onClick = { scope.launch { val q = controller.selectedText(); controller.clearSelection(); controller.pane = ReaderPane.Search; controller.search(q) } }) { Icon(Icons.Outlined.ManageSearch, stringResource(R.string.search_in_book)) }
                IconButton(onClick = { scope.launch { lookUp(context, controller.selectedText()); controller.clearSelection() } }) { Icon(Icons.Outlined.Translate, stringResource(R.string.look_up)) }
                if (controller.settings.wikipedia) IconButton(onClick = { scope.launch { wikipedia(context, controller.selectedText(), controller.book.content.locale); controller.clearSelection() } }) {
                    Icon(Icons.Outlined.Language, stringResource(R.string.wikipedia))
                }
            }
        }
    }
}

@Composable
fun colorName(color: HighlightColor) = stringResource(
    when (color) {
        HighlightColor.Yellow -> R.string.color_yellow
        HighlightColor.Blue -> R.string.color_blue
        HighlightColor.Pink -> R.string.color_pink
        HighlightColor.Orange -> R.string.color_orange
    },
)

@Composable
private fun NoteEditor(controller: ReaderController) {
    val existing = controller.activeHighlight?.note.orEmpty()
    var text by rememberSaveable(controller.activeHighlight?.id, controller.selection) { mutableStateOf(existing) }
    val quote by produceState("", controller.selection) { value = controller.selectedText() }
    Text(stringResource(if (existing.isEmpty()) R.string.add_note else R.string.edit_note), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 8.dp))
    if (quote.isNotEmpty()) Text("“${quote.take(240)}”", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp).heightIn(min = 120.dp), label = { Text(stringResource(R.string.note)) })
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        TextButton(onClick = { controller.sheet = ReaderSheet.None }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) }
        Button(onClick = { controller.saveNote(text) }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.save)) }
    }
    LaunchedEffect(Unit) { controller.chromeVisible = false }
}

private fun copy(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard.setPrimaryClip(ClipData.newPlainText("quote", text))
}

private suspend fun shareQuote(context: Context, controller: ReaderController) {
    val book = controller.book.book
    val text = "“${controller.selectedText()}”\n\n— ${listOfNotNull(book.author, book.title).joinToString(", ")}"
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
}

/** Hands the word to an installed dictionary through Android's process-text intent. */
private fun lookUp(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
        .putExtra(Intent.EXTRA_PROCESS_TEXT, text).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
    if (context.packageManager.queryIntentActivities(intent, 0).isEmpty()) {
        Toast.makeText(context, R.string.no_dictionary, Toast.LENGTH_LONG).show()
        return
    }
    context.startActivity(Intent.createChooser(intent, context.getString(R.string.look_up)))
}

/** Opens Wikipedia in the browser, in the book's language. The app itself never goes online. */
private fun wikipedia(context: Context, text: String, locale: androidx.compose.ui.text.intl.LocaleList?) {
    val lang = locale?.firstOrNull()?.language?.takeIf { it.length == 2 } ?: "en"
    val uri = Uri.parse("https://$lang.wikipedia.org/w/index.php").buildUpon().appendQueryParameter("search", text.take(200)).build()
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
}
