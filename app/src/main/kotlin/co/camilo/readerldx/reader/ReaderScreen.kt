package co.camilo.readerldx.reader

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import co.camilo.readerldx.R
import co.camilo.readerldx.book.OpenBook
import co.camilo.readerldx.book.ReadingPosition
import co.camilo.readerldx.render.Anchor
import co.camilo.readerldx.render.BookLayout
import co.camilo.readerldx.render.PageGeometry
import co.camilo.readerldx.render.PageView
import co.camilo.readerldx.render.ReaderStyle
import co.camilo.readerldx.ui.common.FloatingActionPanel
import co.camilo.readerldx.ui.common.FloatingHeader
import co.camilo.readerldx.ui.common.GlassScaffold
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Page margins inside the safe area. Overrides recorded in docs/android-design.md → Reader page. */
private val PageMarginHorizontal = 28.dp
private val PageMarginTop = 24.dp
private val PageMarginBottom = 40.dp

/** Left and right tap zones turn pages; the middle toggles chrome. */
private const val TapEdgeFraction = .3f

/**
 * The page is the content layer and the sole blur source; header and progress panel are glass controls
 * that appear on a center tap. See docs/android-design.md → Reader.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun ReaderScreen(book: OpenBook, onPosition: (ReadingPosition) -> Unit, onClose: () -> Unit) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var chromeVisible by remember { mutableStateOf(false) }
    var layout by remember { mutableStateOf<BookLayout?>(null) }
    var anchor by remember { mutableStateOf(book.position?.anchor ?: Anchor(0, 0, 0)) }
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    val style = remember { ReaderStyle() }
    val pageTurn = remember { MotionScheme.standard().fastSpatialSpec<Float>() }

    BackHandler { onClose() }

    // Immersive while reading: system bars follow the chrome.
    DisposableEffect(chromeVisible) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (chromeVisible) controller?.show(WindowInsetsCompat.Type.systemBars()) else controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }

    val textColor = MaterialTheme.colorScheme.onSurface
    val ruleColor = MaterialTheme.colorScheme.outlineVariant
    // Geometry ignores bar visibility so showing the chrome never re-paginates.
    val safe = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout).asPaddingValues()
    val direction = LocalLayoutDirection.current
    val pagerState = rememberPagerState { layout?.pages?.size ?: 0 }

    GlassScaffold(
        controls = {
            AnimatedVisibility(
                chromeVisible, Modifier.align(Alignment.TopCenter),
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) + slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { -it / 3 },
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) + slideOutVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { -it / 3 },
            ) {
                FloatingHeader(book.book.title, Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.close_book), onClose)
            }
            val current = layout
            AnimatedVisibility(
                chromeVisible && current != null, Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) + slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it / 3 },
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) + slideOutVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it / 3 },
            ) {
                if (current == null) return@AnimatedVisibility
                val lastPage = (current.pages.size - 1).coerceAtLeast(1)
                val shownPage = scrubbing?.let { (it * lastPage).roundToInt() } ?: pagerState.currentPage
                FloatingActionPanel {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            book.content.chapterTitles.getOrNull(current.chapterOf(shownPage)).orEmpty(), Modifier.weight(1f).padding(end = 12.dp),
                            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            stringResource(R.string.reader_page_of, shownPage + 1, current.pages.size),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val positionLabel = stringResource(R.string.reader_position)
                    Slider(
                        value = scrubbing ?: (pagerState.currentPage.toFloat() / lastPage),
                        onValueChange = { scrubbing = it },
                        onValueChangeFinished = {
                            scrubbing?.let { target -> scope.launch { pagerState.scrollToPage((target * lastPage).roundToInt()) } }
                            scrubbing = null
                        },
                        modifier = Modifier.semantics { contentDescription = positionLabel },
                    )
                }
            }
        },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val margins = with(density) {
                val left = (safe.calculateLeftPadding(direction) + PageMarginHorizontal).roundToPx()
                val right = (safe.calculateRightPadding(direction) + PageMarginHorizontal).roundToPx()
                val top = (safe.calculateTopPadding() + PageMarginTop).roundToPx()
                val bottom = (safe.calculateBottomPadding() + PageMarginBottom).roundToPx()
                PageGeometry(IntSize(constraints.maxWidth - left - right, constraints.maxHeight - top - bottom), density) to
                    Modifier.padding(
                        start = safe.calculateStartPadding(direction) + PageMarginHorizontal,
                        end = safe.calculateEndPadding(direction) + PageMarginHorizontal,
                        top = safe.calculateTopPadding() + PageMarginTop,
                        bottom = safe.calculateBottomPadding() + PageMarginBottom,
                    )
            }
            val (geometry, pagePadding) = margins

            LaunchedEffect(geometry, style) {
                val built = BookLayout.build(context, book.content, geometry, style)
                layout = built
                pagerState.scrollToPage(built.pageOf(anchor))
            }

            val current = layout
            if (current == null) {
                LoadingIndicator(Modifier.align(Alignment.Center).wrapContentSize())
            } else {
                LaunchedEffect(current) {
                    snapshotFlow { pagerState.settledPage }.collect { index ->
                        val page = current.pages.getOrNull(index) ?: return@collect
                        anchor = page.anchor
                        onPosition(ReadingPosition(page.anchor, index.toDouble() / (current.pages.size - 1).coerceAtLeast(1)))
                    }
                }
                HorizontalPager(pagerState, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { it }) { index ->
                    PageView(
                        current.pages[index], book.content, textColor, ruleColor,
                        Modifier.fillMaxSize()
                            .pointerInput(chromeVisible, index, current) {
                                detectTapGestures { offset ->
                                    val fraction = offset.x / size.width
                                    when {
                                        chromeVisible -> chromeVisible = false
                                        fraction < TapEdgeFraction -> scope.launch { if (index > 0) pagerState.animateScrollToPage(index - 1, animationSpec = pageTurn) }
                                        fraction > 1 - TapEdgeFraction -> scope.launch { if (index < current.pages.lastIndex) pagerState.animateScrollToPage(index + 1, animationSpec = pageTurn) }
                                        else -> chromeVisible = true
                                    }
                                }
                            }
                            .then(pagePadding),
                    )
                }
            }
        }
    }
}
