package co.camilo.readerldx.reader

import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import co.camilo.readerldx.App
import co.camilo.readerldx.book.OpenBook
import co.camilo.readerldx.book.Orientation
import co.camilo.readerldx.render.Anchor
import co.camilo.readerldx.render.Mark
import co.camilo.readerldx.render.Page
import co.camilo.readerldx.render.PageGeometry
import co.camilo.readerldx.render.PageText
import co.camilo.readerldx.render.PageView
import co.camilo.readerldx.render.TextSpan
import co.camilo.readerldx.ui.common.AfterDelay
import co.camilo.readerldx.ui.common.GlassScaffold
import co.camilo.readerldx.ui.common.SolidWhileRunning
import co.camilo.readerldx.ui.common.LocalCovered
import co.camilo.readerldx.ui.common.LeavingScreen
import co.camilo.readerldx.ui.common.LocalHidesBars
import co.camilo.readerldx.ui.common.backTransition
import co.camilo.readerldx.ui.common.screenTransition
import co.camilo.readerldx.ui.theme.ReaderLdxTheme
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

/** Page turns never overshoot (override 4 in docs/android-design.md). */
val PageTurnSpec = MotionScheme.standard().fastSpatialSpec<Float>()

/** Space inside the safe area (override 5). The horizontal margin comes from the reader's style. */
private val PageMarginTop = 24.dp
private val PageMarginBottom = 40.dp

/** Left and right tap zones turn pages; the middle toggles chrome (override 6). */
const val TapEdgeFraction = .3f

/** Per second, as the finger lifts: slower is a drag, not a flick. The same speed the pager goes by. */
private val FlickSpeed = 400.dp

/** Pages measured beyond the ones composed, relative to the current one: mostly forward, as people read. */
private val PreparedPages = intArrayOf(2, 3, -2)

/** How far from a link a tap still follows it: a note call is a superscript digit or two. */
private val LinkSlop = 12.dp

/** Size of the top-end corner that toggles the page's bookmark. */
private val BookmarkCorner = 56.dp

/**
 * The reader. The page is the content layer and the sole blur source; header, progress panel, sheets and
 * the selection menu are glass controls above it. [onOpened] is called once there is something to read. While
 * [closing] the page is only still drawn: Back, the system bars and the rest of the window are the next screen's.
 * See docs/android-design.md → Reader.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ReaderScreen(book: OpenBook, appDark: Boolean, pageKeys: Flow<Int>, closing: Boolean, onOpened: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as App
    // The controller's work ends with its book, also when the same one is opened again over itself.
    val scope = key(book) { rememberCoroutineScope() }
    var savedPane by rememberSaveable { mutableStateOf(ReaderPane.Page.name) }
    val controller = remember(book) {
        // A saved pane is there from the first frame, so it doesn't slide in over the page.
        ReaderController(context, book, app.settings, app.store, scope).apply { pane = ReaderPane.valueOf(savedPane).takeIf { it != ReaderPane.Search } ?: ReaderPane.Page }
    }
    // Read out here, where the scheme is still the app's own.
    val appColors = MaterialTheme.colorScheme
    val appPage = remember(appColors, appDark) { ReaderTheme.fromApp(appColors, appDark) }
    val theme = ReaderTheme.resolve(app.settings.readerTheme, appPage)

    // A font-scale or theme change recreates the activity: the Aa sheet and the open pane come back as they were.
    var dictionary by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var savedTypography by rememberSaveable { mutableStateOf(false) }
    var savedChrome by rememberSaveable { mutableStateOf(false) }
    // The note being written or the word being looked up: the sheet, its passage and highlight. The note
    // editor keeps the draft text itself.
    var savedNote by rememberSaveable { mutableStateOf<List<String>?>(null) }
    // The open footnote, as its call: where it is, its href, its label, whether it is a note call.
    var savedFootnote by rememberSaveable { mutableStateOf<List<String>?>(null) }
    // Where the last jump's way back leads, and whether the reader is back where it started.
    var savedJump by rememberSaveable { mutableStateOf<List<Int>?>(null) }
    LaunchedEffect(controller) {
        savedJump?.let { j -> controller.restoreJump(Anchor(j[0], j[1], j[2]), returned = j[3] == 1) }
        if (savedTypography) controller.sheet = ReaderSheet.Typography
        if (savedChrome) controller.chromeVisible = true
        savedNote?.let { note ->
            val n = note[1].split(',').map(String::toInt)
            controller.selection = TextSpan(Anchor(n[0], n[1], n[2]), Anchor(n[3], n[4], n[5]))
            controller.activeHighlight = note.getOrNull(2)?.let { id -> book.annotations.highlights.value.find { it.id == id } }
            controller.sheet = ReaderSheet.valueOf(note[0])
        }
        savedFootnote?.let { f ->
            val a = f[0].split(',').map(String::toInt)
            controller.followLink(Anchor(a[0], a[1], a[2]), f[1], f[2], noteRef = true)
        }
        snapshotFlow {
            val span = controller.selection
            val sheet = controller.sheet
            val note = if ((sheet == ReaderSheet.Note || sheet == ReaderSheet.LookUp) && span != null) listOfNotNull(
                sheet.name,
                listOf(span.start.chapter, span.start.block, span.start.char, span.end.chapter, span.end.block, span.end.char).joinToString(","),
                controller.activeHighlight?.id,
            ) else null
            val footnote = controller.footnote?.takeIf { controller.sheet == ReaderSheet.Footnote }?.let {
                listOf(listOf(it.from.chapter, it.from.block, it.from.char).joinToString(","), it.href, it.label)
            }
            Triple(controller.pane, controller.sheet, controller.chromeVisible) to (note to footnote)
        }.collect { (state, notes) ->
            val (note, footnote) = notes
            val (pane, sheet, chrome) = state
            savedPane = pane.name
            savedTypography = sheet == ReaderSheet.Typography
            savedChrome = chrome
            savedNote = note
            savedFootnote = footnote
        }
    }
    LaunchedEffect(controller) {
        snapshotFlow {
            controller.jumpFrom?.let { listOf(it.chapter, it.block, it.char, if (controller.jumpReturned) 1 else 0) }
        }.collect { savedJump = it }
    }

    val latestOnOpened by rememberUpdatedState(onOpened)
    LaunchedEffect(controller) {
        // A pane or the dictionary that came back needs no page, and a book without pages never shows one.
        snapshotFlow { controller.opened || controller.pane != ReaderPane.Page || dictionary != null || controller.layout?.flat?.isEmpty() == true }.first { it }
        controller.opened = true
        latestOnOpened()
    }

    if (!closing) WindowEffects(controller, app.settings.keepScreenOn, app.settings.orientation)
    LaunchedEffect(controller) { pageKeys.collect { if (controller.pane == ReaderPane.Page && (controller.sheet == ReaderSheet.None || controller.sheet == ReaderSheet.LookUp) && dictionary == null) controller.turn(it) } }

    // The page a pane uncovers as Back is dragged is the one that stays.
    val visits = remember { PaneVisits() }
    val pane = controller.pane
    val visit = remember(pane) { visits.enter(pane) }
    val panes = backTransition(visit, visits.page, enabled = !closing && pane != ReaderPane.Page, label = "pane") { controller.pane = ReaderPane.Page }
    // Leaving the book is the screens' own Back.
    val noteOrSheet = controller.sheet != ReaderSheet.None || controller.selection != null
    val jumped = controller.searchIndex != null || controller.jumpFrom != null && !controller.jumpReturned
    BackHandler(!closing && (noteOrSheet || pane == ReaderPane.Page && jumped)) {
        when {
            // What was typed is kept, as when the sheet is tapped away; its ✕ discards.
            controller.sheet == ReaderSheet.Note -> controller.dismissNote()
            // The Look up sheet goes with its selection: it may have come up by itself, so one Back leaves both.
            controller.sheet != ReaderSheet.None && controller.sheet != ReaderSheet.LookUp -> controller.sheet = ReaderSheet.None
            controller.selection != null -> controller.clearSelection()
            // After a jump, Back undoes it before it leaves the book: to the results after a search jump,
            // otherwise to the page the reader came from.
            controller.searchIndex != null -> controller.pane = ReaderPane.Search
            // Once undone, the chip still leads forward again, but Back leaves the book.
            else -> controller.returnToOrigin()
        }
    }

    // Chrome follows the page: every page color has surfaces built from its own paper (overrides 1 and 10).
    ReaderLdxTheme(
        darkTheme = theme.dark,
        dynamicColor = app.settings.dynamicColor,
        adapt = theme.chrome,
        barIcons = !closing,
    ) {
        // The dictionary arrives over the book like a deeper screen. The book stays composed underneath, so Back
        // returns to it exactly as it was, Look up sheet and all, without laying it out or looking up again.
        val request = dictionary
        val asked = backTransition(request != null, false, enabled = !closing && request != null, label = "dictionary") { dictionary = null }
        var shown by remember { mutableStateOf(request) }
        if (request != null) shown = request
        CompositionLocalProvider(LocalHidesBars provides true) { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            LayOutPages(controller)
            Box(if (request != null) Modifier.clearAndSetSemantics {} else Modifier) {
                CompositionLocalProvider(LocalCovered provides (request != null), LocalAppPage provides appPage) {
                    val keyboard = LocalSoftwareKeyboardController.current
                    panes.AnimatedContent(
                        contentKey = { it.pane },
                        transitionSpec = screenTransition { targetState.pane != ReaderPane.Page },
                    ) { shown -> transition.SolidWhileRunning { CompositionLocalProvider(LocalHidesBars provides (shown.pane == ReaderPane.Page)) { key(shown) {
                        // Full size from its first frame: Contents has nothing to show until its list is read.
                        Box(Modifier.fillMaxSize()) {
                            when (shown.pane) {
                                ReaderPane.Page -> ReadingPage(controller, theme, onClose) { name, word -> dictionary = listOf(name, word) }
                                ReaderPane.Contents -> ContentsPane(controller)
                                ReaderPane.Notebook -> NotebookPane(controller, theme)
                                ReaderPane.Search -> SearchPane(controller)
                            }
                            LeavingScreen(transition)
                            // Otherwise it would stay up until the pane has gone.
                            if (shown.pane == ReaderPane.Search && transition.targetState == EnterExitState.PostExit) LaunchedEffect(Unit) { keyboard?.hide() }
                        }
                    } } } }
                }
            }
            val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
            val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
            asked.AnimatedVisibility(
                { it },
                enter = slideInHorizontally(spatial) { it / 8 } + fadeIn(effects),
                exit = slideOutHorizontally(spatial) { it / 8 } + fadeOut(effects),
            ) {
                // Swallows touches the dictionary leaves unhandled, so none reach the page underneath.
                Box(Modifier.pointerInput(Unit) {}) {
                    // It fades while it slides, so its glass draws solid until it settles.
                    transition.SolidWhileRunning {
                        shown?.let { (name, word) -> DictionaryScreen(app.settings.dictionaries, name, word) { dictionary = null } }
                    }
                }
            }
        } }
    }
}

/** One showing of a pane, equal to no other. What a pane saves over recreation is found by its hash, so that one is shared. */
private class PaneVisit(val pane: ReaderPane) {
    override fun hashCode() = pane.ordinal
}

/** A pane returned to starts anew, also one still on its way out: the page opens where a jump led. */
private class PaneVisits {
    /** The page to return to from the pane that is open. */
    var page = PaneVisit(ReaderPane.Page)
        private set

    fun enter(pane: ReaderPane) = if (pane == ReaderPane.Page) page else PaneVisit(pane).also { page = PaneVisit(ReaderPane.Page) }
}

@Composable
private fun WindowEffects(controller: ReaderController, keepScreenOn: Boolean, orientation: Orientation) {
    val activity = LocalActivity.current ?: return
    val immersive = controller.pane == ReaderPane.Page && !controller.chromeVisible && (controller.sheet == ReaderSheet.None || controller.sheet == ReaderSheet.LookUp)
    DisposableEffect(immersive) {
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (immersive) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
    DisposableEffect(keepScreenOn) {
        if (keepScreenOn) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    DisposableEffect(orientation) {
        activity.requestedOrientation = when (orientation) {
            Orientation.Auto -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            Orientation.Portrait -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            Orientation.Landscape -> ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        }
        onDispose { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
}

/** Lays the book out for this window, whichever pane is open: the others show page numbers too. */
@Composable
private fun LayOutPages(controller: ReaderController) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val style = controller.style
    val pagePadding = pagePadding(controller)
    val geometry = with(density) {
        val left = pagePadding.calculateLeftPadding(direction).roundToPx()
        val right = pagePadding.calculateRightPadding(direction).roundToPx()
        val top = pagePadding.calculateTopPadding().roundToPx()
        val bottom = pagePadding.calculateBottomPadding().roundToPx()
        // Book text follows the reader's own size setting, not the system font scale (that one is for the chrome).
        PageGeometry(IntSize(constraints.maxWidth - left - right, constraints.maxHeight - top - bottom), Density(density.density, 1f))
    }
    LaunchedEffect(controller, geometry, style) { controller.relayout(geometry) }
}

/** Ignores bar visibility so showing the chrome never re-paginates. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun pageSafeArea() = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout).asPaddingValues()

@Composable
private fun pagePadding(controller: ReaderController): PaddingValues {
    val direction = LocalLayoutDirection.current
    val safe = pageSafeArea()
    val margin = controller.style.margins.dp.dp
    return PaddingValues(
        start = safe.calculateStartPadding(direction) + margin,
        end = safe.calculateEndPadding(direction) + margin,
        top = safe.calculateTopPadding() + PageMarginTop,
        bottom = safe.calculateBottomPadding() + PageMarginBottom,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ReadingPage(controller: ReaderController, theme: ReaderTheme, onClose: () -> Unit, onDictionary: (String, String) -> Unit) {
    val direction = LocalLayoutDirection.current
    val haptics = LocalHapticFeedback.current
    val highlights by controller.book.annotations.highlights.collectAsState()
    val bookmarks by controller.book.annotations.bookmarks.collectAsState()
    val safe = pageSafeArea()
    val pagePadding = pagePadding(controller)
    // How far the page is pushed up, in px, so the Look up sheet doesn't cover the selection.
    val lift = remember { Animatable(0f) }
    // The first page is ready a moment after the reader shows: it fades in on the paper instead of popping up.
    val ink by animateFloatAsState(if (controller.opened) 1f else 0f, MaterialTheme.motionScheme.fastEffectsSpec())

    GlassScaffold(
        background = theme.background,
        controls = { ReaderControls(controller, theme, highlights, pagePadding, lift, onClose, onDictionary) },
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer { translationY = -lift.value; alpha = ink }.selectsText(controller, pagePadding, direction, haptics)) {
            val layout = controller.layout
            val pages = layout?.flat ?: layout?.partial
            if (layout == null || pages == null) {
                // While the book opens, the app's own indicator is up (see PreparingBook).
                if (controller.opened) AfterDelay { LoadingIndicator(Modifier.align(Alignment.Center)) }
                return@Box
            }
            // The pager is rebuilt when the full book replaces the first chapter, at the same page. That chapter growing
            // to its end only adds pages after these.
            key(layout, layout.flat != null) {
                val pagerState = rememberPagerState(initialPage = controller.startPage()) { pages.size }
                SideEffect { controller.attach(pagerState, pages) }
                LaunchedEffect(pagerState, pages) {
                    controller.finishJump(pagerState)
                    snapshotFlow { pagerState.settledPage }.collect { controller.onSettled(it, pages) }
                }
                // The pager composes one page each way; the next ones are measured ahead so quick turns find them ready.
                LaunchedEffect(pagerState, pages) {
                    snapshotFlow { pagerState.currentPage }.collectLatest { current ->
                        for (ahead in PreparedPages) pages.getOrNull(current + ahead)?.let { layout.measure(it) }
                    }
                }
                // A jump target (search hit, notebook entry) flashes, then fades so it can't pass for a selection.
                val flash = controller.flash
                val flashAlpha = remember { Animatable(0f) }
                val effects = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
                LaunchedEffect(flash) {
                    if (flash == null) { flashAlpha.snapTo(0f); return@LaunchedEffect }
                    flashAlpha.snapTo(1f)
                    delay(1500)
                    flashAlpha.animateTo(0f, effects)
                }
                // An opened highlight shows in its own color; only a fresh selection gets the selection tint.
                // In search mode every match is tinted lightly and the current one fully.
                val searchIndex = controller.searchIndex
                val results = controller.searchResults
                val active = controller.activeHighlight
                val marks = remember(highlights, controller.selection, controller.activeHighlight, flash, flashAlpha.value, theme, searchIndex, results) {
                    // One being resized follows its handles, on every page it reaches.
                    highlights.map { Mark(controller.selection.takeIf { _ -> it.id == active?.id } ?: it.span, theme.highlight(it.color), underline = if (it.note != null) theme.text.copy(alpha = .6f) else null) } +
                        (if (searchIndex != null && results != null) results.mapIndexed { i, r ->
                            // Search hits are a neutral ink tint (the current one with a rule), unlike any highlight color or the selection.
                            if (i == searchIndex) Mark(r.span, theme.text.copy(alpha = .22f), underline = theme.text) else Mark(r.span, theme.text.copy(alpha = .1f))
                        } else emptyList()) +
                        listOfNotNull(
                            flash?.takeIf { flashAlpha.value > 0f }?.let { Mark(it, theme.selection.copy(alpha = theme.selection.alpha * flashAlpha.value)) },
                            controller.selection?.takeIf { controller.activeHighlight == null }?.let { Mark(it, theme.selection) },
                        )
                }
                // A selection that fits its page holds the page still. One that goes on elsewhere can be followed there.
                val swipes = !controller.selecting && controller.selection?.let { span ->
                    pages.getOrNull(pagerState.currentPage)?.let { !PageText.startsOn(it, span) || !PageText.endsOn(it, span) }
                } ?: true
                HorizontalPager(
                    pagerState, Modifier.fillMaxSize().turnsWhileSliding(controller, pagerState),
                    beyondViewportPageCount = 1, key = { it }, userScrollEnabled = swipes,
                ) { index ->
                    val page = pages[index]
                    Box(Modifier.fillMaxSize().pageTaps(controller, index, page, pagePadding, direction)) {
                        PageView(
                            page, layout, theme.text, theme.rule, theme.link, marks, Modifier.fillMaxSize().padding(pagePadding),
                            onLink = { controller.followLink(it.span.start, it.href, it.text, it.noteRef) },
                            onFirstShown = if (!controller.opened && index == pagerState.currentPage) ({ controller.opened = true }) else null,
                            opening = !controller.opened,
                        )
                        // The ribbon hides while the chrome is open; the panel's bookmark button shows the state then.
                        if (!controller.chromeVisible && controller.bookmarksOn(page, bookmarks).isNotEmpty()) {
                            BookmarkRibbon(Modifier.align(Alignment.TopEnd).padding(top = safe.calculateTopPadding(), end = 12.dp))
                        }
                    }
                }
                ProgressFooter(controller, theme, pages, pagerState.currentPage, Modifier.align(Alignment.BottomCenter).padding(bottom = safe.calculateBottomPadding()))
            }
        }
    }
}

/**
 * An edge tap or a flick while a page still slides turns one more page from where that slide was heading. The pager
 * takes the touch as a finger catching the slide, and it has to: it may be the start of a drag. So this only
 * watches, and turns once a quick touch lifts; one that stays down or lifts without speed is a drag, and the pager's alone.
 */
private fun Modifier.turnsWhileSliding(controller: ReaderController, pager: PagerState): Modifier = pointerInput(controller, pager) {
    awaitEachGesture {
        // Before the pager sees the touch and stops the slide.
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!pager.isScrollInProgress) return@awaitEachGesture
        val heading = controller.heading ?: return@awaitEachGesture
        val velocity = VelocityTracker().apply { addPointerInputChange(down) }
        val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            var change: PointerInputChange?
            do {
                change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                change?.let(velocity::addPointerInputChange)
            } while (change?.pressed == true)
            change
        } ?: return@awaitEachGesture
        val moved = up.position - down.position
        val fraction = down.position.x / size.width
        val delta = when {
            moved.getDistance() > viewConfiguration.touchSlop -> {
                val speed = velocity.calculateVelocity().x
                if (abs(speed) < FlickSpeed.toPx()) return@awaitEachGesture
                if (speed < 0) 1 else -1
            }
            fraction < TapEdgeFraction -> -1
            fraction > 1 - TapEdgeFraction -> 1
            // The middle turns nothing; the slide it stopped still finishes.
            else -> 0
        }
        controller.turn(delta, caught = heading)
    }
}

/**
 * Long press selects a word; dragging afterwards extends the selection, over as many pages as it turns. It sits
 * around the pager: the page it began on slides away under the finger and is let go of, and the pager itself is
 * replaced when the whole book is laid out.
 */
private fun Modifier.selectsText(controller: ReaderController, padding: PaddingValues, direction: LayoutDirection, haptics: HapticFeedback): Modifier = pointerInput(controller, padding, direction) {
    val origin = Offset(padding.calculateLeftPadding(direction).toPx(), padding.calculateTopPadding().toPx())
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val press = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
        val pager = controller.pager ?: return@awaitEachGesture
        // A finger that caught a page halfway through its slide holds no text still.
        if (pager.isScrollInProgress) return@awaitEachGesture
        // Where there is no word, on a cover say, the finger is still taken: its lift is no tap.
        val selecting = controller.selectWordAt(pager.currentPage, press.position - origin)
        if (selecting) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        try {
            do {
                // Before the page underneath, which would take the lift for a tap.
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == press.id } ?: break
                if (selecting && change.pressed && change.positionChanged()) controller.dragSelection(change.position - origin) { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
                change.consume()
            } while (change.pressed)
        } finally {
            if (selecting) controller.endDrag()
        }
    }
}

/** Taps: edges turn, middle toggles chrome, the footer cycles the progress line, a tap on a highlight opens it. */
private fun Modifier.pageTaps(controller: ReaderController, index: Int, page: Page, padding: PaddingValues, direction: LayoutDirection): Modifier = this
    .pointerInput(index, page, padding, direction) {
        val left = padding.calculateLeftPadding(direction).toPx()
        val top = padding.calculateTopPadding().toPx()
        val bottom = padding.calculateBottomPadding().toPx()
        detectTapGestures(
            onTap = { offset ->
                val fraction = offset.x / size.width
                when {
                    controller.selection != null -> controller.clearSelection()
                    controller.chromeVisible -> controller.chromeVisible = false
                    offset.y > size.height - bottom && fraction in TapEdgeFraction..(1 - TapEdgeFraction) -> controller.cycleProgress()
                    // The top-end corner, above the text, is where the ribbon hangs: a tap there sets or clears it.
                    offset.x > size.width - BookmarkCorner.toPx() && offset.y < maxOf(top, BookmarkCorner.toPx()) -> controller.toggleBookmark(page)
                    // A link (a note call above all) wins over the highlight it may sit in, and over the edges.
                    controller.openLinkAt(index, Offset(offset.x - left, offset.y - top), LinkSlop.toPx()) -> Unit
                    // A tap on a highlight opens it, even near an edge; elsewhere the edges turn and the middle shows the chrome.
                    controller.openHighlightAt(index, Offset(offset.x - left, offset.y - top)) -> Unit
                    fraction < TapEdgeFraction -> controller.turn(-1)
                    fraction > 1 - TapEdgeFraction -> controller.turn(1)
                    else -> controller.chromeVisible = true
                }
            },
        )
    }

