package co.camilo.readerldx.reader

import co.camilo.readerldx.ui.common.LocalFloatingInsets
import co.camilo.readerldx.ui.common.screenTransition
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.animation.AnimatedContent
import androidx.activity.compose.BackHandler
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.material3.Surface
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.StickyNote2
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconToggleButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import co.camilo.readerldx.R
import co.camilo.readerldx.book.Highlight
import co.camilo.readerldx.book.HighlightColor
import co.camilo.readerldx.book.ProgressMode
import co.camilo.readerldx.render.ImageItem
import co.camilo.readerldx.render.Page
import co.camilo.readerldx.render.PageText
import co.camilo.readerldx.render.ReaderFonts
import co.camilo.readerldx.render.TextItem
import co.camilo.readerldx.ui.common.FloatingActionPanel
import co.camilo.readerldx.ui.common.FloatingHeader
import co.camilo.readerldx.ui.common.GlassSheet
import co.camilo.readerldx.ui.common.GlassSnackbarHost
import co.camilo.readerldx.ui.common.GlassSurface
import co.camilo.readerldx.ui.common.SolidWhileLeaving
import co.camilo.readerldx.ui.common.GlassTokens
import co.camilo.readerldx.ui.common.LargeFontScale
import co.camilo.readerldx.ui.common.SheetExitMillis
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Everything in the reader's control layer. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BoxScope.ReaderControls(controller: ReaderController, theme: ReaderTheme, highlights: List<Highlight>, pagePadding: PaddingValues, lift: Animatable<Float, AnimationVector1D>, onClose: () -> Unit, onDictionary: (String, String) -> Unit) {
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val scale = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val snackbar = remember { SnackbarHostState() }
    var panelHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val pager = controller.pager
    val pages = controller.pages
    val currentPage = pager?.currentPage ?: 0
    val page = pages?.getOrNull(currentPage)
    val bookmarks by controller.book.annotations.bookmarks.collectAsState()
    val bookmarked = page != null && controller.bookmarksOn(page, bookmarks).isNotEmpty()

    // Behind the header and panel the page fades out, so lines under them aren't cut in half.
    val statusTop = with(density) { WindowInsets.systemBars.getTop(this).toDp() }
    // Scrims, not glass: they fade in the draw layer and leave composition once hidden.
    val bg = theme.background
    val topScrim = remember(bg) { Brush.verticalGradient(0f to bg, .55f to bg.copy(alpha = .85f), 1f to bg.copy(alpha = 0f)) }
    val bottomScrim = remember(bg) { Brush.verticalGradient(0f to bg.copy(alpha = 0f), .3f to bg.copy(alpha = .85f), 1f to bg) }
    AnimatedVisibility(controller.chromeVisible, Modifier.align(Alignment.TopCenter), enter = fadeIn(effects), exit = fadeOut(effects)) {
        Box(Modifier.fillMaxWidth().height(statusTop + 120.dp).background(topScrim))
    }
    AnimatedVisibility(controller.chromeVisible && pages != null, Modifier.align(Alignment.BottomCenter), enter = fadeIn(effects), exit = fadeOut(effects)) {
        Box(Modifier.fillMaxWidth().height(with(density) { panelHeight.toDp() } + 40.dp).background(bottomScrim))
    }

    // Glass slides in and out without fading: a half-transparent blur shows the sharp page through it (doubled text).
    AnimatedVisibility(
        controller.chromeVisible, Modifier.align(Alignment.TopCenter),
        enter = slideInVertically(spatial) { -it }, exit = slideOutVertically(spatial) { -it },
    ) {
        FloatingHeader(controller.book.book.title, Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.close_book), onClose, titleMaxLines = 2) {
            IconButton(onClick = { controller.sheet = ReaderSheet.Typography; controller.chromeVisible = false }, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Outlined.TextFields, stringResource(R.string.reader_typography)) }
            IconButton(onClick = { controller.pane = ReaderPane.Search; controller.chromeVisible = false }, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Outlined.Search, stringResource(R.string.reader_search)) }
        }
    }

    AnimatedVisibility(
        controller.chromeVisible && pages != null, Modifier.align(Alignment.BottomCenter).onSizeChanged { if (it.height > 0) panelHeight = it.height },
        enter = slideInVertically(spatial) { it }, exit = slideOutVertically(spatial) { it },
    ) {
        if (pages != null) ProgressPanel(controller, currentPage, pages.size, bookmarked) { page?.let(controller::toggleBookmark) }
    }

    // "Back to page N" shows with the controls after a jump, until the reader reads on; it goes back and forth between the two ends of
    // the jump, its arrow pointing the way through the book. After a search jump the chip also steps through
    // results, and that part stays when the controls hide.
    val origin = controller.jumpOrigin
    val backIcon = if (origin != null && origin > currentPage) Icons.AutoMirrored.Outlined.Redo else Icons.AutoMirrored.Outlined.Undo
    val searchIndex = controller.searchIndex
    AnimatedVisibility(
        (searchIndex != null || origin != null && controller.chromeVisible && panelHeight > 0) && controller.selection == null && controller.sheet == ReaderSheet.None,
        Modifier.align(Alignment.BottomCenter),
        // Grows in like the selection menu; leaving, it draws solid for its short fade.
        enter = scaleIn(scale, initialScale = .85f), exit = scaleOut(scale, targetScale = .9f) + fadeOut(tween(80)),
    ) { transition.SolidWhileLeaving {
        // The panel's measured height already includes the bottom inset, so sit 12 dp above it; otherwise float above the inset.
        // Without the chrome it takes the progress line's 40 dp band (the line hides meanwhile), clear of the text.
        val safeBottom = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout).asPaddingValues().calculateBottomPadding()
        // Leaving, it fades where it is.
        var overPanel by remember { mutableStateOf(controller.chromeVisible) }
        if (searchIndex != null || origin != null && controller.chromeVisible) overPanel = controller.chromeVisible
        val place = if (overPanel) Modifier.padding(bottom = with(density) { panelHeight.toDp() } + 12.dp) else Modifier.padding(bottom = (safeBottom - 4.dp).coerceAtLeast(0.dp))
        Box(place, contentAlignment = Alignment.Center) {
            GlassSurface {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val count = controller.searchResults?.size ?: 0
                    val backLabel = origin?.let { stringResource(R.string.reader_back_to_page, it + 1) }
                    if (searchIndex != null) {
                        // Search mode: step through results, "4 of 53"; going back is an icon to leave room.
                        IconButton(onClick = { controller.stepSearch(-1) }, shapes = IconButtonDefaults.shapes(), enabled = searchIndex > 0) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, stringResource(R.string.previous_result))
                        }
                        Text(
                            stringResource(R.string.search_position, searchIndex + 1, count),
                            style = MaterialTheme.typography.labelLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        IconButton(onClick = { controller.stepSearch(1) }, shapes = IconButtonDefaults.shapes(), enabled = searchIndex < count - 1) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, stringResource(R.string.next_result))
                        }
                        if (origin != null && backLabel != null && controller.chromeVisible) TextButton(
                            onClick = controller::returnToOrigin, shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = backLabel },
                        ) {
                            Icon(backIcon, null, Modifier.size(18.dp))
                            Text(stringResource(R.string.back_short, origin + 1), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge)
                        }
                    } else if (backLabel != null) {
                        TextButton(onClick = controller::returnToOrigin, shapes = ButtonDefaults.shapes(), modifier = Modifier.heightIn(min = 48.dp).padding(start = 4.dp)) {
                            Icon(backIcon, null, Modifier.size(18.dp))
                            Text(backLabel, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    IconButton(onClick = controller::clearJump, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Outlined.Close, stringResource(R.string.dismiss)) }
                }
            }
        }
    } }

    SelectionLayer(controller, theme, pagePadding, lift, snackbar, rememberCoroutineScope())

    GlassSheet(controller.sheet == ReaderSheet.Typography, { controller.sheet = ReaderSheet.None }, stringResource(R.string.close), peekFraction = .57f, title = stringResource(R.string.reader_typography)) {
        TypographySettings(controller)
    }
    // Tapping outside or dragging it away keeps what was typed: a changed draft is saved. The close button discards.
    GlassSheet(
        controller.sheet == ReaderSheet.Note, { controller.dismissNote() }, stringResource(R.string.close),
        title = stringResource(if (controller.activeHighlight?.note.isNullOrEmpty()) R.string.add_note else R.string.edit_note),
        onClose = { controller.sheet = ReaderSheet.None }, closeLabel = stringResource(R.string.cancel),
        confirm = { Button(onClick = { controller.saveNote(controller.noteDraft) }, shapes = ButtonDefaults.shapes(), Modifier.heightIn(min = 40.dp)) { Text(stringResource(R.string.save)) } },
    ) {
        NoteEditor(controller, theme)
    }
    // Opens low, under the selection and its menu, which stay live above it.
    LookUpSheet(controller, onDictionary) { q -> controller.clearSelection(); controller.pane = ReaderPane.Search; controller.search(q) }

    GlassSheet(
        controller.sheet == ReaderSheet.Footnote, { controller.sheet = ReaderSheet.None }, stringResource(R.string.close),
        title = controller.footnote?.let { stringResource(R.string.footnote_title, it.label) },
    ) {
        controller.footnote?.let { FootnoteCard(controller, it) }
    }

    GlassSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
}

/** A note read over its page, in the book's face; "Go to note" opens it in place, with the way back. */
@Composable
private fun FootnoteCard(controller: ReaderController, note: Footnote) {
    // Its number is the sheet's title.
    Text(
        note.text, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        style = MaterialTheme.typography.bodyLarge.copy(fontFamily = ReaderFonts.family(controller.style.font)),
    )
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    TextButton(
        onClick = {
            controller.sheet = ReaderSheet.None
            controller.flash = note.target
            controller.jumpTo(note.target.start)
        }, shapes = ButtonDefaults.shapes(),
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 4.dp),
    ) { Text(stringResource(R.string.footnote_go_to)) }
}

@Composable
private fun ProgressPanel(controller: ReaderController, currentPage: Int, pageCount: Int, bookmarked: Boolean, onToggleBookmark: () -> Unit) {
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    val last = (pageCount - 1).coerceAtLeast(1)
    val shown = scrubbing?.let { (it * last).roundToInt() } ?: currentPage
    val complete = controller.pages.let { it != null && it === controller.layout?.flat }
    val chapterStarts = controller.layout?.chapterStarts
    val stacked = LocalDensity.current.fontScale >= LargeFontScale
    FloatingActionPanel {
        val chapter = controller.pages?.getOrNull(shown)?.chapter ?: 0
        val chapterLabel: @Composable (Modifier) -> Unit = { m ->
            Text(controller.chapterLabel(controller.chapterTitle(chapter)).orEmpty(), m, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                        val tick = Size(1.5.dp.toPx(), size.height / 3)
                        val starts = chapterStarts.drop(1)
                        // Many short chapters would read as a ruler: then only every nth chapter gets a tick, at least 16 dp apart.
                        val stride = if (starts.isEmpty()) 1 else ceil(16.dp.toPx() / (size.width / (starts.size + 1))).toInt().coerceAtLeast(1)
                        starts.filterIndexed { i, _ -> (i + 1) % stride == 0 }.forEach { start ->
                            val x = size.width * start / last
                            drawRoundRect(
                                (if (x < active) colors.activeTickColor else colors.inactiveTickColor).copy(alpha = .6f),
                                topLeft = Offset(x - tick.width / 2, (size.height - tick.height) / 2), size = tick,
                                cornerRadius = CornerRadius(tick.width / 2),
                            )
                        }
                        // The chapter under the thumb, as a bar beneath the track: where it starts and ends.
                        val from = chapterStarts.getOrNull(chapter) ?: return@Canvas
                        val to = chapterStarts.getOrNull(chapter + 1) ?: (last + 1)
                        val bar = 3.dp.toPx()
                        drawRoundRect(
                            colors.activeTrackColor,
                            topLeft = Offset((size.width * from / last).coerceAtMost(size.width - 12.dp.toPx()), size.height + 3.dp.toPx()),
                            size = Size((size.width * (to - from) / last).coerceAtLeast(12.dp.toPx()), bar), cornerRadius = CornerRadius(bar / 2),
                        )
                    }
                }
            },
        )
        // Side by side normally; stacked at large font scales so the labels never break mid-word.
        val bookmarkLabel = stringResource(if (bookmarked) R.string.reader_remove_bookmark else R.string.reader_add_bookmark)
        // Side by side the labels carry the buttons on their own; stacked, there is room for icons.
        val buttons: @Composable (Modifier) -> Unit = { m ->
            val padding = if (stacked) ButtonDefaults.ContentPadding else PaddingValues(horizontal = 12.dp)
            // Navigation reads lighter than state: outlined, so the panel's one filled control is the bookmark when set.
            OutlinedButton(onClick = { controller.pane = ReaderPane.Contents; controller.chromeVisible = false }, shapes = ButtonDefaults.shapes(), m.heightIn(min = 48.dp), contentPadding = padding) {
                if (stacked) Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, null, Modifier.size(24.dp))
                Text(stringResource(R.string.reader_contents), Modifier.padding(start = if (stacked) 8.dp else 0.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(onClick = { controller.pane = ReaderPane.Notebook; controller.chromeVisible = false }, shapes = ButtonDefaults.shapes(), m.heightIn(min = 48.dp), contentPadding = padding) {
                if (stacked) Icon(Icons.AutoMirrored.Outlined.StickyNote2, null, Modifier.size(24.dp))
                Text(stringResource(R.string.reader_notebook), Modifier.padding(start = if (stacked) 8.dp else 0.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val bookmarkIcon = if (bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder
        if (stacked) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            buttons(Modifier.fillMaxWidth())
            val colors = if (bookmarked) ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) else ButtonDefaults.filledTonalButtonColors()
            val content: @Composable RowScope.() -> Unit = {
                Icon(bookmarkIcon, null, Modifier.size(24.dp))
                Text(stringResource(if (bookmarked) R.string.bookmark_remove_short else R.string.bookmark_short), Modifier.padding(start = 8.dp))
            }
            if (bookmarked) FilledTonalButton(onClick = onToggleBookmark, shapes = ButtonDefaults.shapes(), Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = colors, content = content)
            else OutlinedButton(onClick = onToggleBookmark, shapes = ButtonDefaults.shapes(), Modifier.fillMaxWidth().heightIn(min = 48.dp), content = content)
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            buttons(Modifier.weight(1f))
            // Outlined when off, filled primary when set: the fill itself says "this page is bookmarked".
            OutlinedIconToggleButton(
                bookmarked, { onToggleBookmark() }, shapes = IconButtonDefaults.toggleableShapes(), Modifier.size(48.dp),
                colors = IconButtonDefaults.outlinedIconToggleButtonColors(
                    checkedContainerColor = MaterialTheme.colorScheme.primary, checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                // Same quiet stroke as the Contents and Notebook buttons beside it.
                border = if (bookmarked) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) { Icon(bookmarkIcon, bookmarkLabel) }
        }
    }
}

/** The quiet progress line under the text (content layer). A tap cycles what it shows. */
@Composable
fun ProgressFooter(controller: ReaderController, theme: ReaderTheme, pages: List<Page>, currentPage: Int, modifier: Modifier = Modifier) {
    val mode = controller.settings.progressMode
    // The panel shows position while the chrome is open; the quiet line would only peek out under it.
    if (mode == ProgressMode.Off || controller.chromeVisible) return
    // The search results chip takes this band while it shows.
    if (controller.searchIndex != null && controller.selection == null && controller.sheet == ReaderSheet.None) return
    // Covers and plates stay clean; a short text page (a chapter's last lines) keeps its line.
    val page = pages.getOrNull(currentPage) ?: return
    if (page.items.none { it is TextItem } || page.items.any { it is ImageItem } && page.chars < MinFooterChars) return
    val (chapterChars, bookChars) = remember(pages, currentPage, controller.backMatter) { controller.charsLeft(pages, currentPage) }
    val speed = controller.settings.charsPerSecond
    val flat = pages.takeIf { it === controller.layout?.flat }
    // Times start from a typical speed (250 wpm) and refine as this reader's pace is learned.
    val text = when (mode) {
        ProgressMode.ChapterTime -> chapterChars?.let { minutesLeft(it, speed, R.string.reader_left_in_chapter, R.string.reader_chapter_ends) }
        ProgressMode.BookTime -> bookChars?.let { minutesLeft(it, speed, R.string.reader_left_in_book, R.string.reader_book_ends) }
        // Until the whole book is paginated, say so rather than leave the line blank.
        ProgressMode.Page -> flat?.let { stringResource(R.string.reader_page_of, currentPage + 1, it.size) } ?: stringResource(R.string.reader_paginating)
        ProgressMode.Percent -> flat?.let { stringResource(R.string.reader_percent, (currentPage * 100 / (it.size - 1).coerceAtLeast(1))) } ?: stringResource(R.string.reader_paginating)
        ProgressMode.Off -> null
    }.orEmpty()
    // It lives in the page's fixed 40 dp bottom margin, so its scale is capped; TalkBack can cycle it.
    val density = LocalDensity.current
    val cycleLabel = stringResource(R.string.cycle_progress)
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.3f))) {
        Box(
            modifier.fillMaxWidth().height(40.dp).semantics { onClick(cycleLabel) { controller.cycleProgress(); true } },
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = MaterialTheme.typography.labelMedium, color = theme.text.copy(alpha = .55f), maxLines = 1)
        }
    }
}

/** Pages with an image and less text than this (a cover, a plate) show no footer. */
private const val MinFooterChars = 120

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

/**
 * Selection handles and the glass selection menu, positioned over the page. Both fade in and out, holding
 * the last extent while they leave. The menu waits until the finger lifts, so it never chases a drag. When the
 * selection goes on to another page, this one shows the menu by its own part of it, and only the handle it has.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BoxScope.SelectionLayer(controller: ReaderController, theme: ReaderTheme, pagePadding: PaddingValues, lift: Animatable<Float, AnimationVector1D>, snackbar: SnackbarHostState, scope: CoroutineScope) {
    val index = controller.pager?.currentPage
    // After a sheet closes, the handles and menu wait for it to slide away instead of appearing under it.
    var sheetGone by remember { mutableStateOf(true) }
    LaunchedEffect(controller.sheet) {
        if (controller.sheet == ReaderSheet.LookUp) sheetGone = true // it shares the page with them
        else if (controller.sheet != ReaderSheet.None) sheetGone = false
        else if (!sheetGone) { delay(SheetExitMillis.toLong()); sheetGone = true }
    }
    val sliding = controller.pager?.isScrollInProgress == true
    // A page is measured as it is turned to, so its text may come a moment after it.
    val layout = controller.layout
    val page = index?.let { controller.pages?.getOrNull(it) }
    var measured by remember(page, layout) { mutableStateOf(page?.let { layout?.peek(it) }) }
    if (controller.selection != null) LaunchedEffect(page, layout) { if (page != null && layout != null) measured = layout.measure(page) }
    val lookingUp = controller.sheet == ReaderSheet.LookUp
    val live = run {
        val span = controller.selection ?: return@run null
        if (!lookingUp && (controller.sheet != ReaderSheet.None || !sheetGone) || sliding || page == null) return@run null
        val m = measured ?: return@run null
        PageText.ends(page, m, span)?.let { (first, last) ->
            SelectionOnPage(first, last, PageText.startsOn(page, span), PageText.endsOn(page, span), controller.wordAtEnd(page, moveEnd = false), controller.wordAtEnd(page, moveEnd = true))
        }
    }
    val density = LocalDensity.current
    val pageTop = with(density) { pagePadding.calculateTopPadding().toPx() }
    val handle = with(density) { 22.dp.toPx() }
    val edge = with(density) { 8.dp.toPx() }
    val screen = LocalWindowInfo.current.containerSize.height.toFloat()
    val ceiling = WindowInsets.systemBars.getTop(density) + edge
    val sheetTop = screen * (1 - LookUpPeek) - LocalFloatingInsets.current.getBottom(density) - with(density) { GlassTokens.SheetInset.toPx() }
    // The page moves up as far as it takes to keep the selection's last line above the Look up sheet, but never its
    // first line off the top. It holds still under a finger, and while a page slides.
    val target = when {
        controller.selecting -> null
        !lookingUp -> 0f
        sliding || measured == null -> null
        else -> live?.let { (it.last.bottom + pageTop + handle + edge - sheetTop).coerceAtMost(it.first.top + pageTop - ceiling).coerceAtLeast(0f) } ?: 0f
    }
    val liftSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(target) { if (target != null) lift.animateTo(target, liftSpec) }
    val held = remember { mutableStateOf<SelectionOnPage?>(null) }
    SideEffect { if (live != null) held.value = live }
    val ends = live ?: held.value ?: return
    val direction = LocalLayoutDirection.current
    val left = with(density) { pagePadding.calculateLeftPadding(direction).toPx() }
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val spatial = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val haptics = LocalHapticFeedback.current

    // A teardrop whose point sits on the selection edge, inside a 48 dp touch box. The drag follows the
    // finger from the middle of the selected line, so the selection tracks the text the finger is on.
    @Composable
    fun Handle(edge: Rect, word: String, moveEnd: Boolean, drawn: Boolean) {
        val label = stringResource(if (moveEnd) R.string.selection_end else R.string.selection_start)
        val x = (if (moveEnd) edge.right else edge.left) + left
        val y = edge.bottom + pageTop
        val current by rememberUpdatedState(Offset(x - left, edge.center.y))
        val pageLabel = stringResource(if (moveEnd) R.string.selection_next_page else R.string.selection_previous_page)
        val forwardLabel = stringResource(R.string.selection_word_forward)
        val backLabel = stringResource(R.string.selection_word_back)
        val touch = with(density) { 48.dp.toPx() }
        Box(
            // Absolute: the page's text keeps its place on a right-to-left phone.
            Modifier.absoluteOffset { IntOffset((x - touch / 2).roundToInt(), (y - lift.value).roundToInt()) }
                .size(48.dp)
                .semantics {
                    contentDescription = label
                    stateDescription = word
                    // Dragging is no use without seeing the text: the same moves, a word or a page at a time.
                    customActions = listOf(
                        CustomAccessibilityAction(forwardLabel) { controller.stepEnd(moveEnd, forward = true); true },
                        CustomAccessibilityAction(backLabel) { controller.stepEnd(moveEnd, forward = false); true },
                        CustomAccessibilityAction(pageLabel) { controller.carryEnd(moveEnd); true },
                    )
                }
                .pointerInput(moveEnd) {
                    var origin = Offset.Zero
                    var moved = Offset.Zero
                    try {
                        detectDragGestures(
                            onDragStart = { origin = current; moved = Offset.Zero; controller.grabHandle(moveEnd, origin.y) },
                            onDragEnd = { controller.endDrag() },
                            onDragCancel = { controller.endDrag() },
                        ) { change, delta ->
                            change.consume()
                            moved += delta
                            controller.dragSelection(origin + moved) { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
                        }
                    } finally {
                        // Taken off the screen mid-drag, as when the page is laid out again.
                        if (controller.heldHandle == moveEnd) controller.endDrag()
                    }
                },
        ) {
            val point = if (moveEnd) AbsoluteRoundedCornerShape(topLeft = 0.dp, topRight = 50.dp, bottomLeft = 50.dp, bottomRight = 50.dp)
            else AbsoluteRoundedCornerShape(topLeft = 50.dp, topRight = 0.dp, bottomLeft = 50.dp, bottomRight = 50.dp)
            if (drawn) Box(
                Modifier.align(Alignment.TopCenter).absoluteOffset(x = if (moveEnd) 8.dp else (-8).dp, y = 2.dp).size(16.dp)
                    .background(MaterialTheme.colorScheme.primary, point),
            )
        }
    }
    // An opened highlight keeps its handles too: dragging them resizes it.
    // The one under the finger stays, unseen, while the page turns or its end is elsewhere: it carries the drag.
    for (moveEnd in listOf(false, true)) {
        val here = if (moveEnd) ends.endsHere else ends.startsHere
        val dragged = controller.heldHandle == moveEnd
        AnimatedVisibility(live != null && here || dragged, Modifier.matchParentSize(), enter = fadeIn(effects), exit = fadeOut(effects)) {
            Box(Modifier.fillMaxSize(), contentAlignment = AbsoluteAlignment.TopLeft) {
                Handle(if (moveEnd) ends.last else ends.first, if (moveEnd) ends.lastWord else ends.firstWord, moveEnd, drawn = here && (!dragged || live != null))
            }
        }
    }

    // Above the selection when it fits, else below the lower handle; never off screen. Placed from its own
    // measured height in the same frame, so it never lands somewhere first and jumps.
    // A line's height of clearance, so the line above the selection stays readable.
    val gap = ends.first.height + with(density) { 4.dp.toPx() }
    val bottomLimit = (if (lookingUp) sheetTop else screen - WindowInsets.systemBars.getBottom(density)) - edge
    // Grows out of the side that faces the selection.
    val placedAbove = remember { mutableStateOf(true) }
    AnimatedVisibility(
        live != null && !controller.selecting,
        Modifier.fillMaxWidth().layout { measurable, constraints ->
            val p = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
            val shift = pageTop - lift.value
            val above = ends.first.top + shift - p.height - gap
            val below = ends.last.bottom + shift + handle + gap
            val floor = bottomLimit - p.height
            placedAbove.value = above >= ceiling
            val y = when {
                above >= ceiling -> above
                below <= floor -> below
                else -> floor
            }.coerceAtLeast(ceiling)
            layout(p.width, p.height) { p.place(0, y.roundToInt()) }
        },
        // Glass grows in rather than fading: a half-transparent blur shows the sharp page through it, which
        // reads as doubled text. Leaving, only the last few frames fade, drawn solid.
        enter = scaleIn(spatial, initialScale = .85f, transformOrigin = TransformOrigin(.5f, if (placedAbove.value) 1f else 0f)),
        exit = scaleOut(spatial, targetScale = .9f, transformOrigin = TransformOrigin(.5f, if (placedAbove.value) 1f else 0f)) + fadeOut(tween(80)),
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            transition.SolidWhileLeaving { SelectionMenu(controller, theme, snackbar, scope) }
        }
    }
}

/** The part of the selection on the page shown: its first and last characters there, and whether either is a real end of it. */
private data class SelectionOnPage(val first: Rect, val last: Rect, val startsHere: Boolean, val endsHere: Boolean, val firstWord: String, val lastWord: String)

/** What the selection menu shows: its few actions, or one of them opened in their place. */
private enum class MenuLevel { Actions, Highlight, Share }

/**
 * The actions on the selection, in one row. Highlight marks it straight away in the last color used and opens the
 * colors in the row's place; Share opens its two forms the same way. Look up is there while its sheet isn't.
 */
@Composable
// [scope] outlives the menu: an undo snackbar must survive the selection closing.
private fun SelectionMenu(controller: ReaderController, theme: ReaderTheme, snackbar: SnackbarHostState, scope: CoroutineScope) {
    val active = controller.activeHighlight
    var level by remember { mutableStateOf(MenuLevel.Actions) }
    LaunchedEffect(controller.selecting) { if (controller.selecting) level = MenuLevel.Actions }
    BackHandler(level != MenuLevel.Actions) { level = MenuLevel.Actions }
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    val direction = LocalLayoutDirection.current
    val room = LocalConfiguration.current.screenWidthDp.dp - bars.calculateLeftPadding(direction) - bars.calculateRightPadding(direction) -
        GlassTokens.Gutter * 2 - 16.dp
    // One width for every level, so opening one never resizes the glass.
    val width = room.coerceAtMost(SelectionMenuWidth)
    GlassSurface(Modifier.padding(horizontal = GlassTokens.Gutter), shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp).width(width)) {
            // An opened highlight's note reads right here; tapping it edits.
            active?.note?.let { note ->
                Text(
                    note, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                        .clickable(role = Role.Button, onClickLabel = stringResource(R.string.edit_note)) { controller.sheet = ReaderSheet.Note }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
                HorizontalDivider(Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
            }
            AnimatedContent(level, transitionSpec = screenTransition { targetState != MenuLevel.Actions }, label = "selection menu") { shown ->
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (shown != MenuLevel.Actions) IconButton(onClick = { level = MenuLevel.Actions }, shapes = IconButtonDefaults.shapes()) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                    when (shown) {
                        MenuLevel.Actions -> SelectionActions(controller, theme, width, scope) { level = it }
                        MenuLevel.Highlight -> HighlightColors(controller, theme, snackbar, scope)
                        MenuLevel.Share -> ShareActions(controller, theme, width, scope)
                    }
                }
            }
        }
    }
}

/** Five labeled actions at 64 dp each. */
private val SelectionMenuWidth = 320.dp
private const val SelectionMenuActions = 5

@Composable
private fun RowScope.SelectionActions(controller: ReaderController, theme: ReaderTheme, width: Dp, scope: CoroutineScope, onOpen: (MenuLevel) -> Unit) {
    val context = LocalContext.current
    val active = controller.activeHighlight
    val labeled = selectionLabelsFit(width.value, SelectionMenuActions, LocalDensity.current.fontScale)
    SelectionAction(Icons.Outlined.BorderColor, stringResource(R.string.highlight), labeled, swatch = active?.let { theme.swatch(it.color) }) {
        if (active == null) controller.highlight(controller.settings.highlightColor)
        onOpen(MenuLevel.Highlight)
    }
    SelectionAction(Icons.Outlined.EditNote, stringResource(if (active?.note != null) R.string.edit_note else R.string.note), labeled) { controller.sheet = ReaderSheet.Note }
    SelectionAction(Icons.Outlined.ContentCopy, stringResource(R.string.copy), labeled) { scope.launch { copy(context, controller.selectedText()); controller.clearSelection() } }
    SelectionAction(Icons.Outlined.Share, stringResource(R.string.action_share), labeled) { onOpen(MenuLevel.Share) }
    if (controller.sheet != ReaderSheet.LookUp) SelectionAction(Icons.AutoMirrored.Outlined.MenuBook, stringResource(R.string.look_up), labeled, onClick = controller::lookUp)
}

@Composable
private fun RowScope.HighlightColors(controller: ReaderController, theme: ReaderTheme, snackbar: SnackbarHostState, scope: CoroutineScope) {
    val active = controller.activeHighlight
    val deletedLabel = stringResource(R.string.highlight_deleted)
    val undoLabel = stringResource(R.string.undo)
    Row(Modifier.weight(1f).selectableGroup()) {
        HighlightColor.entries.forEach { color ->
            val selected = active?.color == color
            val label = stringResource(R.string.highlight_color, colorName(color))
            Box(
                Modifier.weight(1f).height(48.dp).clip(CircleShape)
                    .selectable(selected, role = Role.RadioButton) { controller.settings.updateHighlightColor(color); controller.highlight(color) }
                    .semantics(mergeDescendants = true) { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(26.dp).background(theme.swatch(color), CircleShape)
                        .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
                )
            }
        }
    }
    // Its place is kept for the moment the highlight takes to be made.
    if (active == null) Spacer(Modifier.size(48.dp)) else IconButton(onClick = {
        controller.book.annotations.removeHighlight(active.id)
        controller.clearSelection()
        scope.launch {
            if (snackbar.showSnackbar(deletedLabel, undoLabel, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) controller.book.annotations.restoreHighlight(active)
        }
    }, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Outlined.Delete, stringResource(R.string.delete_highlight)) }
}

@Composable
private fun RowScope.ShareActions(controller: ReaderController, theme: ReaderTheme, width: Dp, scope: CoroutineScope) {
    val context = LocalContext.current
    val active = controller.activeHighlight
    val labeled = selectionLabelsFit(width.value, SelectionMenuActions, LocalDensity.current.fontScale)
    SelectionAction(Icons.AutoMirrored.Outlined.Notes, stringResource(R.string.action_share_text_short), labeled, stringResource(R.string.action_share_text)) {
        scope.launch { shareQuote(context, controller); controller.clearSelection() }
    }
    SelectionAction(Icons.Outlined.Image, stringResource(R.string.action_share_image_short), labeled, stringResource(R.string.action_share_image)) {
        scope.launch {
            val quote = controller.selection?.let { controller.quoteLines(it) }.orEmpty()
            controller.clearSelection()
            // A passage that isn't highlighted yet is drawn in yellow, like a new note's.
            shareQuoteImage(context, controller, theme, quote, active?.color ?: HighlightColor.Yellow)
        }
    }
    // As wide as the back button, so the two sit in the middle.
    Spacer(Modifier.size(48.dp))
}

/** An icon over its label; [swatch] draws a dot of that color in the icon's place. */
@Composable
private fun RowScope.SelectionAction(icon: ImageVector, label: String, labeled: Boolean, description: String = label, swatch: Color? = null, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).heightIn(min = 56.dp).clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick)
            .then(if (labeled && description == label) Modifier else Modifier.semantics { contentDescription = description })
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        if (swatch == null) Icon(icon, null, Modifier.size(22.dp)) else Box(Modifier.size(22.dp).background(swatch, CircleShape))
        // A label that differs from the description is read once, as the description.
        if (labeled) Text(
            label, style = MaterialTheme.typography.labelSmall, maxLines = 1,
            modifier = Modifier.padding(top = 4.dp).then(if (description == label) Modifier else Modifier.clearAndSetSemantics {}),
        )
    }
}

/** Whether each of [count] actions keeps a readable label in a menu [widthDp] wide; without room the icons stand alone. */
internal fun selectionLabelsFit(widthDp: Float, count: Int, fontScale: Float): Boolean = fontScale < 1.3f && 52f * fontScale * count <= widthDp

@Composable
fun colorName(color: HighlightColor) = stringResource(
    when (color) {
        HighlightColor.Yellow -> R.string.color_yellow
        HighlightColor.Blue -> R.string.color_blue
        HighlightColor.Pink -> R.string.color_pink
        HighlightColor.Orange -> R.string.color_orange
    },
)

/**
 * The note as a card in its highlight's color, written straight onto it: no field chrome, the passage quoted
 * above. Save and the close button live in the sheet's top bar.
 */
@Composable
private fun NoteEditor(controller: ReaderController, theme: ReaderTheme) {
    val existing = controller.activeHighlight?.note.orEmpty()
    var text by rememberSaveable(controller.activeHighlight?.id, controller.selection) { mutableStateOf(existing) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { controller.noteDraft = text; runCatching { focus.requestFocus() } }
    val quote by produceState("", controller.selection) { value = controller.selectedText() }
    // A new note gets a yellow highlight when saved, so it is drawn in yellow from the start.
    val swatch = theme.swatch(controller.activeHighlight?.color ?: HighlightColor.Yellow)
    // The passage as a block quote: a leading rule in the highlight's color, the book's own face.
    if (quote.isNotEmpty()) Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp).height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(swatch, CircleShape))
        Text(
            quote.take(240), Modifier.padding(start = 12.dp),
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = ReaderFonts.family(controller.style.font)),
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis,
        )
    }
    // The highlight's color washed into the field fill: pale in light themes, deep in dark ones, text stays legible.
    val card = lerp(MaterialTheme.colorScheme.surfaceContainerLowest, swatch, NoteTint)
    val noteLabel = stringResource(R.string.note)
    Surface(color = card, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        BasicTextField(
            text, { text = it; controller.noteDraft = it },
            Modifier.fillMaxWidth().heightIn(min = 120.dp).padding(16.dp).focusRequester(focus)
                .semantics { contentDescription = noteLabel },
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
            decorationBox = { inner ->
                Box {
                    if (text.isEmpty()) Text(stringResource(R.string.note_placeholder), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    inner()
                }
            },
        )
    }
    LaunchedEffect(Unit) { controller.chromeVisible = false }
}

/** How much of the highlight color tints the note card. */
private const val NoteTint = .3f

private fun copy(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard.setPrimaryClip(ClipData.newPlainText("quote", text))
}

private suspend fun shareQuote(context: Context, controller: ReaderController) {
    val book = controller.book.book
    val text = "“${controller.selectedText()}”\n\n— ${listOfNotNull(book.author, book.title).joinToString(", ")}"
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
}
