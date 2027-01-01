package co.camilo.readerldx.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import co.camilo.readerldx.R
import co.camilo.readerldx.book.Bookmark
import co.camilo.readerldx.book.Highlight
import co.camilo.readerldx.book.HighlightColor
import co.camilo.readerldx.render.Anchor
import co.camilo.readerldx.render.ReaderFonts
import co.camilo.readerldx.render.TocEntry
import co.camilo.readerldx.ui.common.DefaultFloatingInsets
import co.camilo.readerldx.ui.common.FloatingHeader
import co.camilo.readerldx.ui.common.FloatingSearchHeader
import co.camilo.readerldx.ui.common.GlassScaffold
import co.camilo.readerldx.ui.common.GlassSnackbarHost
import co.camilo.readerldx.ui.common.GlassTokens
import co.camilo.readerldx.ui.common.LocalGlassSolid
import co.camilo.readerldx.ui.common.MenuAction
import co.camilo.readerldx.ui.common.OverflowMenu
import co.camilo.readerldx.ui.common.ScrollEdgeBand
import co.camilo.readerldx.ui.common.bleed
import co.camilo.readerldx.ui.common.segmentedRowShape
import kotlinx.coroutines.launch

@Composable
internal fun PaneList(
    header: @Composable () -> Unit,
    initialItem: Int = 0,
    snackbar: SnackbarHostState? = null,
    resetKey: Any? = null,
    content: LazyListScope.() -> Unit,
) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (initialItem - 2).coerceAtLeast(0))
    LaunchedEffect(resetKey) { if (resetKey != null) list.scrollToItem(0) }
    val canScrollBack by remember { derivedStateOf { list.canScrollBackward } }
    val canScrollForward by remember { derivedStateOf { list.canScrollForward } }
    val density = LocalDensity.current
    val insets = DefaultFloatingInsets
    val bars = insets.asPaddingValues()
    val bottom = bars.calculateBottomPadding()
    val inline = WindowInsets.ime.getBottom(density) > 0 ||
        LocalConfiguration.current.screenHeightDp < GlassTokens.ShortWindowDp
    var height by remember { mutableStateOf(0) }
    val top = if (height > 0) with(density) { height.toDp() } else
        bars.calculateTopPadding() + GlassTokens.HeaderTop + GlassTokens.HeaderHeight + GlassTokens.HeaderBottom
    GlassScaffold(controls = {
        if (!inline) ScrollEdgeBand(top = true, visible = canScrollBack, height = top + GlassTokens.EdgeBandExtra,
            modifier = Modifier.align(Alignment.TopCenter))
        ScrollEdgeBand(top = false, visible = canScrollForward, height = bottom + GlassTokens.EdgeBandExtra,
            modifier = Modifier.align(Alignment.BottomCenter))
        // Keep the text field mounted when the keyboard opens so focus and composing text survive.
        Box(Modifier.align(Alignment.TopCenter).onSizeChanged { height = it.height }) {
            CompositionLocalProvider(LocalGlassSolid provides (inline || LocalGlassSolid.current)) { header() }
        }
        if (snackbar != null) GlassSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }) {
        LazyColumn(
            modifier = Modifier.windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal))
                .padding(top = if (inline) top else 0.dp),
            state = list,
            contentPadding = PaddingValues(start = GlassTokens.Gutter, end = GlassTokens.Gutter,
                top = if (inline) 16.dp else top + 16.dp, bottom = bottom + 24.dp),
            content = content,
        )
    }
}

@Composable
fun ContentsPane(controller: ReaderController) {
    val toc by produceState<List<TocEntry>?>(null) { value = controller.book.content.toc() }
    val currentChapter = controller.anchor.chapter
    val entries0 = toc
    if (entries0 == null) return
    val currentIndex = entries0.indexOfLast { it.anchor <= controller.anchor }.coerceAtLeast(0)
    PaneList(initialItem = currentIndex, header = {
        FloatingHeader(stringResource(R.string.reader_contents), Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), { controller.pane = ReaderPane.Page })
    }) {
        val entries = toc ?: return@PaneList
        // The current entry is the last one at or before the reading position.
        val current = entries.indexOfLast { it.anchor <= controller.anchor }.takeIf { it >= 0 && entries[it].anchor.chapter == currentChapter }
        itemsIndexed(entries) { index, entry ->
            val selected = index == current
            val page = controller.layout?.takeIf { it.flat != null }?.pageOf(entry.anchor)?.plus(1)
            Surface(
                Modifier.fillMaxWidth().padding(top = if (index == 0) 0.dp else 2.dp),
                shape = segmentedRowShape(index, entries.size),
                color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
            ) {
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { controller.jumpTo(entry.anchor) }.heightIn(min = 48.dp)
                        .padding(start = 16.dp + 16.dp * entry.depth.coerceAtMost(3), end = 16.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(controller.chapterLabel(entry.title) ?: entry.title, Modifier.weight(1f), style = if (entry.depth == 0) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium)
                    if (page != null) Text(page.toString(), style = MaterialTheme.typography.labelMedium, color = LocalContentColor.current.copy(alpha = .75f), modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}

private enum class NotebookFilter { All, Highlights, Notes, Bookmarks }

@Composable
fun NotebookPane(controller: ReaderController, theme: ReaderTheme) {
    val context = LocalContext.current
    val highlights by controller.book.annotations.highlights.collectAsState()
    val bookmarks by controller.book.annotations.bookmarks.collectAsState()
    var filter by rememberSaveable { mutableStateOf(NotebookFilter.All) }
    var color by rememberSaveable { mutableStateOf<HighlightColor?>(null) }
    val book = controller.book.book
    val resources = LocalResources.current
    val markdown = { controller.book.annotations.toMarkdown(book.title, book.author) { resources.getString(R.string.notebook_bookmark, it) } }
    val saved = stringResource(R.string.notebook_saved)
    val fileName = stringResource(R.string.notebook_file, book.title)
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(markdown().toByteArray()) }
            Toast.makeText(context, saved, Toast.LENGTH_SHORT).show()
        }
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val highlightDeleted = stringResource(R.string.highlight_deleted)
    val bookmarkDeleted = stringResource(R.string.bookmark_deleted)
    val undo = stringResource(R.string.undo)
    fun offerUndo(message: String, restore: () -> Unit) = scope.launch {
        snackbar.currentSnackbarData?.dismiss()
        if (snackbar.showSnackbar(message, undo, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) restore()
    }
    val items: List<Any> = remember(highlights, bookmarks, filter, color) {
        val hs = highlights.filter { h -> (color == null || h.color == color) && (filter != NotebookFilter.Notes || h.note != null) }
        when (filter) {
            NotebookFilter.All -> (hs.map { it.span.start to it } + (if (color == null) bookmarks.map { it.anchor to it } else emptyList())).sortedBy { it.first }.map { it.second }
            NotebookFilter.Highlights, NotebookFilter.Notes -> hs
            NotebookFilter.Bookmarks -> bookmarks
        }
    }
    PaneList(snackbar = snackbar, header = {
        FloatingHeader(stringResource(R.string.reader_notebook), Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), { controller.pane = ReaderPane.Page }) {
            // Exporting is one labelled menu: a bare download icon read as "download the book".
            OverflowMenu(stringResource(R.string.export_notebook), listOf(
                MenuAction(stringResource(R.string.share_notebook), Icons.Outlined.Share) {
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, book.title).putExtra(Intent.EXTRA_TEXT, markdown()), null))
                },
                MenuAction(stringResource(R.string.save_notebook), Icons.Outlined.FileDownload) { save.launch(fileName) },
            ))
        }
    }) {
        item {
            // One row: type filters, then color filters; it scrolls edge to edge, past the gutter.
            Row(
                Modifier.bleed(GlassTokens.Gutter).horizontalScroll(rememberScrollState()).padding(start = GlassTokens.Gutter, end = GlassTokens.Gutter, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                NotebookFilter.entries.forEach { f ->
                    FilterChip(filter == f, { filter = f }, label = { Text(stringResource(filterLabel(f))) }, modifier = Modifier.revealOnPick(filter == f))
                }
                // Only colors in use; one color alone filters nothing the type chips don't.
                val used = HighlightColor.entries.filter { c -> c == color || highlights.any { it.color == c } }
                if (used.size > 1 || color != null) {
                    VerticalDivider(Modifier.height(24.dp).padding(horizontal = 4.dp))
                    used.forEach { c ->
                        FilterChip(
                            color == c, { color = if (color == c) null else c }, modifier = Modifier.revealOnPick(color == c),
                            label = { Text(colorName(c).replaceFirstChar { it.uppercase() }, maxLines = 1) },
                            leadingIcon = { Box(Modifier.size(14.dp).background(theme.swatch(c), CircleShape)) },
                        )
                    }
                }
            }
        }
        if (items.isEmpty()) item {
            val filtered = highlights.isNotEmpty() || bookmarks.isNotEmpty()
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (filtered) {
                        Text(stringResource(R.string.notebook_no_match), style = MaterialTheme.typography.titleMedium)
                        FilledTonalButton(onClick = { filter = NotebookFilter.All; color = null }, shapes = ButtonDefaults.shapes(), Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.clear_filters)) }
                    } else {
                        Text(stringResource(R.string.notebook_empty_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.notebook_empty_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        items(items, key = { (it as? Highlight)?.id ?: (it as Bookmark).id }) { item ->
            when (item) {
                is Highlight -> NotebookCard(
                    chapter = controller.chapterLabel(item.chapterTitle), page = pageLabel(controller, item.span.start),
                    leading = { Box(Modifier.width(4.dp).heightIn(min = 40.dp).fillMaxHeight().background(theme.swatch(item.color), RoundedCornerShape(2.dp))) },
                    deleteLabel = stringResource(R.string.delete_highlight_named, item.text.take(40)),
                    extra = listOf(
                        MenuAction(stringResource(if (item.note != null) R.string.edit_note else R.string.add_note), Icons.Outlined.EditNote) { controller.editNote(item) },
                        MenuAction(stringResource(R.string.copy), Icons.Outlined.ContentCopy) { copyText(context, item.text) },
                        MenuAction(stringResource(R.string.action_share), Icons.Outlined.Share) { shareText(context, item.text, book.title, book.author) },
                        MenuAction(stringResource(R.string.action_share_image), Icons.Outlined.Image) { scope.launch {
                            shareQuoteImage(context, controller, theme, controller.quoteLines(item.span).ifEmpty { quoteLines(item.text) }, item.color)
                        } },
                    ),
                    menuTop = { close ->
                        // The highlight's color as one row of dots, like the selection menu's.
                        ColorDots(theme, item.color) { c ->
                            close()
                            if (c != item.color) controller.book.annotations.updateHighlight(item.copy(color = c))
                        }
                    },
                    onOpen = { controller.flash = item.span; controller.jumpTo(item.span.start) },
                    onDelete = {
                        controller.book.annotations.removeHighlight(item.id)
                        offerUndo(highlightDeleted) { controller.book.annotations.restoreHighlight(item) }
                    },
                ) {
                    // The quote in the book's face; the reader's own note stands out under it, marked as theirs.
                    Text(item.text, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = ReaderFonts.family(controller.style.font)), maxLines = 8, overflow = TextOverflow.Ellipsis)
                    item.note?.let { note ->
                        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.EditNote, stringResource(R.string.note), Modifier.size(18.dp).padding(top = 2.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                is Bookmark -> NotebookCard(
                    chapter = controller.chapterLabel(item.chapterTitle), page = pageLabel(controller, item.anchor),
                    leading = { Icon(Icons.Filled.Bookmark, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) },
                    deleteLabel = stringResource(R.string.delete_bookmark),
                    onOpen = { controller.jumpTo(item.anchor) },
                    onDelete = {
                        controller.book.annotations.removeBookmark(item.id)
                        offerUndo(bookmarkDeleted) { controller.book.annotations.restoreBookmark(item) }
                    },
                ) {
                    Text(item.snippet, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = ReaderFonts.family(controller.style.font)), maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun pageLabel(controller: ReaderController, anchor: Anchor): String? =
    controller.layout?.takeIf { it.flat != null }?.pageOf(anchor)?.let { stringResource(R.string.page_number, it + 1) }

/** Content card: data swatch, chapter and page, then the quote. Swipe it away to delete (with undo). */
@Composable
private fun LazyItemScope.NotebookCard(
    chapter: String?, page: String?, leading: @Composable () -> Unit, deleteLabel: String, extra: List<MenuAction> = emptyList(),
    menuTop: (@Composable (close: () -> Unit) -> Unit)? = null,
    onOpen: () -> Unit, onDelete: () -> Unit, body: @Composable () -> Unit,
) {
    val dismiss = rememberSwipeToDismissBoxState()
    val shape = MaterialTheme.shapes.extraLarge
    SwipeToDismissBox(
        dismiss,
        modifier = Modifier.animateItem().padding(bottom = 12.dp),
        enableDismissFromStartToEnd = false,
        onDismiss = { onDelete() },
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer, shape).padding(horizontal = 24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.onErrorContainer) }
        },
    ) {
    Surface(
        Modifier.fillMaxWidth().semantics { customActions = listOf(CustomAccessibilityAction(deleteLabel) { onDelete(); true }) },
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(Modifier.clickable(role = Role.Button, onClick = onOpen).padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 4.dp)) {
            // Same leading slot for every card, so headers and text line up.
            Box(Modifier.width(18.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) { leading() }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(listOfNotNull(chapter, page).joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
                body()
            }
            OverflowMenu(stringResource(R.string.more), extra + MenuAction(stringResource(R.string.delete), Icons.Outlined.Delete, destructive = true, onClick = onDelete), menuTop)
        }
    }
    }
}


/** Scrolls a chip fully into view, gutter included, when it becomes [selected] (it may sit at the row's clipped edge). */
@Composable
private fun Modifier.revealOnPick(selected: Boolean): Modifier {
    val requester = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val margin = with(LocalDensity.current) { GlassTokens.Gutter.toPx() }
    LaunchedEffect(selected, size) {
        if (selected && size.width > 0) requester.bringIntoView(Rect(-margin, 0f, size.width + margin, size.height.toFloat()))
    }
    return bringIntoViewRequester(requester).onSizeChanged { size = it }
}

/** Highlight colors as tappable dots; the current one is ringed and checked. */
@Composable
private fun ColorDots(theme: ReaderTheme, current: HighlightColor, onPick: (HighlightColor) -> Unit) {
    Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        HighlightColor.entries.forEach { c ->
            val selected = c == current
            val label = colorName(c).replaceFirstChar { it.uppercase() }
            Box(
                Modifier.size(48.dp).selectable(selected, role = Role.RadioButton) { onPick(c) }.semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(28.dp).background(theme.swatch(c), CircleShape)
                        .border(if (selected) 2.dp else 0.dp, if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { if (selected) Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = if (theme.dark) Color.White else Color.Black) }
            }
        }
    }
}

private fun filterLabel(f: NotebookFilter) = when (f) {
    NotebookFilter.All -> R.string.filter_all
    NotebookFilter.Highlights -> R.string.filter_highlights
    NotebookFilter.Notes -> R.string.filter_notes
    NotebookFilter.Bookmarks -> R.string.filter_bookmarks
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SearchPane(controller: ReaderController) {
    val focus = remember { FocusRequester() }
    val results = controller.searchResults
    PaneList(header = {
        FloatingSearchHeader(
            controller.searchQuery, controller::search, stringResource(R.string.search_placeholder),
            Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), { controller.pane = ReaderPane.Page }, focusRequester = focus,
            clearLabel = stringResource(R.string.clear_search),
        )
    }) {
        when {
            controller.searching -> item { Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { LoadingIndicator() } }
            results == null -> item {
                Text(stringResource(R.string.search_hint), Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            results.isEmpty() -> item {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.extraLarge) {
                    Text(stringResource(R.string.search_none, controller.searchQuery), Modifier.fillMaxWidth().padding(24.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            else -> {
                item {
                    Text(
                        stringResource(if (results.size >= ReaderController.MaxSearchResults) R.string.search_many else R.string.search_count, results.size),
                        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
                    )
                }
                // Hits grouped by chapter: the chapter is said once, each row gives its page.
                val groups = results.withIndex().toList().groupConsecutive { it.value.span.start.chapter }
                groups.forEach { group ->
                    val first = group.first().value
                    item(key = "h${group.first().index}") {
                        Text(
                            controller.chapterLabel(first.chapterTitle) ?: stringResource(R.string.untitled_chapter),
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp).semantics { heading() },
                        )
                    }
                    group.forEachIndexed { k, (index, r) ->
                        item(key = index) {
                            Surface(
                                Modifier.fillMaxWidth().padding(top = if (k == 0) 0.dp else 2.dp),
                                shape = segmentedRowShape(k, group.size),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().clickable(role = Role.Button) { controller.openSearchResult(index) }
                                        .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                                ) {
                                    pageLabel(controller, r.span.start)?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                    Text(
                                        buildAnnotatedString {
                                            append(r.before)
                                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(r.match) }
                                            append(r.after)
                                        },
                                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { if (controller.searchQuery.isEmpty()) runCatching { focus.requestFocus() } }
}

private fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("quote", text))
}

private fun shareText(context: Context, text: String, title: String, author: String?) {
    val body = "“$text”\n\n— ${listOfNotNull(author, title).joinToString(", ")}"
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body), null))
}

/** Splits into runs of consecutive elements sharing a key. */
private fun <T, K> List<T>.groupConsecutive(key: (T) -> K): List<List<T>> {
    val out = ArrayList<MutableList<T>>()
    for (e in this) if (out.isNotEmpty() && key(out.last().last()) == key(e)) out.last() += e else out += mutableListOf(e)
    return out
}
