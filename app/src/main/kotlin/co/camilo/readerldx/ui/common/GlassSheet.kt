package co.camilo.readerldx.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.RowScope
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.core.animate
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import co.camilo.readerldx.R

/** Whether the [GlassSheet] around this content has been swiped up to its full height. */
val LocalSheetExpanded = compositionLocalOf { false }

/**
 * True under a screen drawn over this one (the dictionary over the book). A covered sheet ignores the keyboard
 * that screen opens, so it neither relays out on every keyboard frame nor changes mode while nobody can see it.
 */
val LocalCovered = compositionLocalOf { false }

/** How long a sheet takes to leave; what it covered waits this long before coming back. */
const val SheetExitMillis = 220

/** Height of a sheet's drag handle area. */
private val SheetHandleArea = 24.dp

/**
 * Frosted bottom sheet sharing the screen's backdrop (control layer). Drawn inside the screen rather than in
 * a dialog window so it can blur the page. With the keyboard open it drops the blur for a solid fill.
 *
 * With [peekFraction] the sheet opens at that fraction of the screen so what it changes stays in view;
 * dragging the handle up expands it, dragging down collapses it and then dismisses it.
 *
 * Every sheet follows a downward drag, on the handle or on content already scrolled to its top, and
 * closes when let go far or fast enough; otherwise it settles back.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BoxScope.GlassSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    dismissLabel: String,
    peekFraction: Float? = null,
    /** False leaves the screen behind the sheet live: nothing covers it, and a touch there is its own to handle. */
    modal: Boolean = true,
    /** Shown in the sheet's top bar beside the close button; null when the content opens with its own heading. */
    title: String? = null,
    /** What the top bar's close button does and says; by default the same as dismissing. */
    onClose: () -> Unit = onDismiss,
    closeLabel: String = dismissLabel,
    /** The sheet's confirm action at the end of the top bar (Connect, Save), as a labeled filled button. */
    confirm: (@Composable RowScope.() -> Unit)? = null,
    topBar: @Composable () -> Unit = { SheetTopBar(title, closeLabel, onClose, confirm) },
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val covered = LocalCovered.current
    val keyboardOpen = !covered && WindowInsets.ime.getBottom(density) > 0
    val screen = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    // Reset when the sheet opens, never when it closes: a dragged-down or expanded sheet must leave from
    // where it is, not snap back to its resting place and slide out again (seen as a second sheet).
    var expanded by remember { mutableStateOf(false) }
    val fullHeight = minOf(640.dp, screen * .85f)
    val fullPx = with(density) { fullHeight.toPx() }
    // A peeking sheet whose height follows the finger; with the keyboard open it stays at full height.
    val stretchy = peekFraction != null && !keyboardOpen
    val peekPx = with(density) { (if (peekFraction != null) screen * peekFraction else fullHeight).toPx() }
    val ceilTarget = if (stretchy && !expanded) peekPx else fullPx
    // Expanded, a peeking sheet takes its full height even when its content is shorter, so the swipe up
    // always visibly does something; content can also unfold more through [LocalSheetExpanded].
    val floorTarget = if (stretchy && expanded) fullPx else 0f
    val ceil = remember { Animatable(ceilTarget) }
    val floor = remember { Animatable(floorTarget) }
    // While a finger moves a peeking sheet, its height in px (both floor and ceiling); null otherwise.
    var dragHeight by remember { mutableStateOf<Float?>(null) }
    // The sheet's laid-out height, and its height at rest collapsed: how low a drag can take it.
    var measured by remember { mutableFloatStateOf(0f) }
    var restHeight by remember { mutableFloatStateOf(peekPx) }
    var startedExpanded by remember { mutableStateOf(false) }
    val sheetSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(ceilTarget, floorTarget) {
        if (dragHeight != null) return@LaunchedEffect
        if (ceil.targetValue != ceilTarget) launch { ceil.animateTo(ceilTarget, sheetSpec) }
        if (floor.targetValue != floorTarget) launch { floor.animateTo(floorTarget, sheetSpec) }
    }
    val maxHeight = with(density) { (dragHeight ?: ceil.value).toDp() }
    val minHeight = with(density) { (dragHeight ?: floor.value).toDp() }
    // How far the sheet has been pulled down; it moves with the finger only when letting go would close it.
    var pull by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(visible) { if (visible) { pull = 0f; expanded = false; dragHeight = null } }
    val dismissDistance = with(density) { 96.dp.toPx() }
    val dismissVelocity = with(density) { 1000.dp.toPx() }
    val flingVelocity = with(density) { 600.dp.toPx() }
    val scope = rememberCoroutineScope()
    val settleSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    fun release(velocity: Float) {
        if (pull > dismissDistance || (pull > 0f && velocity > dismissVelocity)) onDismiss()
        else scope.launch { animate(pull, 0f, animationSpec = settleSpec) { v, _ -> pull = v } }
    }
    // Moves a peeking sheet's height by a drag delta (negative is up) between its resting and full heights;
    // returns the part of [delta] it used.
    val stretch by rememberUpdatedState { delta: Float ->
        if (!stretchy) 0f else {
            val from = dragHeight ?: measured.also { startedExpanded = expanded }
            val next = (from - delta).coerceIn(minOf(restHeight, peekPx), fullPx)
            if (dragHeight == null && next == from) 0f else {
                dragHeight = next
                from - next
            }
        }
    }
    // Lets go of a stretched sheet: it settles open or closed by the fling, else by the nearer height.
    val settle by rememberUpdatedState { velocity: Float ->
        dragHeight?.let { height ->
            val open = when {
                velocity < -flingVelocity -> true
                velocity > flingVelocity -> false
                else -> height > (minOf(restHeight, peekPx) + fullPx) / 2
            }
            expanded = open
            scope.launch {
                ceil.snapTo(height)
                floor.snapTo(height)
                launch(start = CoroutineStart.UNDISPATCHED) { ceil.animateTo(if (open) fullPx else peekPx, sheetSpec, -velocity) }
                launch(start = CoroutineStart.UNDISPATCHED) { floor.animateTo(if (open) fullPx else 0f, sheetSpec, -velocity) }
                dragHeight = null
            }
        }
    }
    // Pulls the sheet down to close it, or back up, from whatever of a drag the stretch didn't use.
    fun pullBy(delta: Float): Float = when {
        delta < 0f && pull > 0f -> maxOf(delta, -pull).also { pull += it }
        // Read here, not captured: the nested-scroll connection outlives a composition.
        delta > 0f && (peekFraction == null || !expanded) && !startedExpanded -> delta.also { pull += it }
        else -> 0f
    }
    fun dragBy(delta: Float): Float {
        if (delta < 0f && pull > 0f) return pullBy(delta)
        val used = stretch(delta)
        return used + pullBy(delta - used)
    }
    fun letGo(velocity: Float) {
        if (dragHeight != null) settle(velocity)
        if (pull > 0f) release(velocity)
        startedExpanded = false
    }
    val pullToClose = remember(visible) {
        object : NestedScrollConnection {
            // An upward swipe on the content grows a peeking sheet before the content scrolls, even when the
            // content is too short to scroll; once a stretch has started it follows the finger both ways.
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (available.y < 0f && pull > 0f) return Offset(0f, pullBy(available.y))
                if (dragHeight != null || (available.y < 0f && !expanded)) return Offset(0f, stretch(available.y))
                return Offset.Zero
            }
            // A downward drag the content can't use (it is at its top) shrinks an expanded sheet, or pulls it.
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                if (dragHeight == null && expanded) startedExpanded = true
                return Offset(0f, dragBy(available.y))
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                val held = dragHeight != null || pull > 0f
                letGo(available.y)
                return if (held) available else Velocity.Zero
            }
        }
    }
    val expandLabel = stringResource(R.string.expand)
    val collapseLabel = stringResource(R.string.collapse)
    if (modal) AnimatedVisibility(visible, Modifier.matchParentSize(), enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()), exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec())) {
        Box(
            // A peeking sheet changes the page above it, so the page stays unshaded; a full sheet dims it a little.
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = if (peekFraction != null) 0f else .12f))
                .semantics { contentDescription = dismissLabel }
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    // The sheet floats: inset from the screen edges, above the navigation bar and the keyboard, all corners round.
    val floating = LocalFloatingInsets.current.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
    val below = if (covered) floating else floating.union(WindowInsets.ime.only(WindowInsetsSides.Bottom))
    // It slides in from below the screen edge, so it travels its height plus the gap under it.
    val travel = below.getBottom(density) + with(density) { GlassTokens.SheetInset.roundToPx() }
    AnimatedVisibility(
        visible, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(below).padding(GlassTokens.SheetInset),
        // Slides only, both ways: fading glass shows the page through a half-transparent blur (doubled text).
        enter = slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it + travel },
        exit = slideOutVertically(tween(SheetExitMillis, easing = FastOutLinearInEasing)) { it + travel },
    ) {
        GlassSurface(
            Modifier.fillMaxWidth().heightIn(min = minOf(minHeight, maxHeight), max = maxHeight)
                .onSizeChanged { size ->
                    measured = size.height.toFloat()
                    if (!expanded && dragHeight == null && !ceil.isRunning && !floor.isRunning) restHeight = measured
                }.graphicsLayer { translationY = pull }.nestedScroll(pullToClose),
            shape = MaterialTheme.shapes.extraLarge, blurred = !keyboardOpen, tintAlpha = GlassTokens.SheetTintAlpha) {
            // Content keeps the screens' 20 dp text edge: the 8 dp inset plus 12 dp inside.
            Column(Modifier.padding(start = GlassTokens.Gutter - GlassTokens.SheetInset, end = GlassTokens.Gutter - GlassTokens.SheetInset)) {
                val handle = Modifier
                    .draggable(
                        rememberDraggableState { delta -> dragBy(delta) },
                        Orientation.Vertical,
                        onDragStarted = { startedExpanded = expanded },
                        onDragStopped = { velocity -> letGo(velocity) },
                    )
                    .then(if (peekFraction == null) Modifier else Modifier.semantics {
                        customActions = listOfNotNull(
                            CustomAccessibilityAction(if (expanded) collapseLabel else expandLabel) { expanded = !expanded; true },
                            // Without the scrim, nothing else here closes it.
                            if (modal) null else CustomAccessibilityAction(dismissLabel) { onDismiss(); true },
                        )
                    })
                // The handle and the top bar are one drag area; the buttons in the bar still take taps.
                Column(Modifier.fillMaxWidth().then(handle)) {
                    Box(Modifier.fillMaxWidth().heightIn(min = SheetHandleArea), contentAlignment = Alignment.Center) {
                        Box(Modifier.width(32.dp).size(32.dp, 4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f), CircleShape))
                    }
                    topBar()
                }
                // The handle stays put; the options scroll under it, fading at an edge where more continues.
                // Not saveable: a reopened sheet always starts at its top (themes, size), never mid-list.
                val scroll = remember { ScrollState(0) }
                // The content itself fades (a mask, not a tinted band), so it melts into whatever glass is behind.
                Column(
                    Modifier.weight(1f, fill = false)
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            val top = if (scroll.canScrollBackward) 20.dp.toPx() / size.height else 0f
                            val bottom = if (scroll.canScrollForward) 28.dp.toPx() / size.height else 0f
                            if (top > 0f || bottom > 0f) drawRect(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = if (top > 0f) 0f else 1f), top to Color.Black,
                                    1f - bottom to Color.Black, 1f to Color.Black.copy(alpha = if (bottom > 0f) 0f else 1f),
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                        .verticalScroll(scroll).padding(bottom = 16.dp),
                ) { CompositionLocalProvider(LocalSheetExpanded provides (peekFraction != null && expanded)) { content() } }
            }
        }
    }
}

/** Glass snackbar host, 12 dp above whatever bottom control the screen shows. */
@Composable
fun GlassSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(state, modifier.windowInsetsPadding(LocalFloatingInsets.current.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) { data -> GlassSnackbar(data) }
}

@Composable
private fun GlassSnackbar(data: SnackbarData) {
    GlassSurface(Modifier.padding(horizontal = GlassTokens.Gutter, vertical = 12.dp), shape = MaterialTheme.shapes.extraLarge) {
        Row(Modifier.fillMaxWidth().heightIn(min = GlassTokens.HeaderHeight).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(data.visuals.message, Modifier.weight(1f).padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
            data.visuals.actionLabel?.let { label ->
                TextButton(onClick = { data.performAction() }, shapes = ButtonDefaults.shapes(), modifier = Modifier.heightIn(min = 48.dp)) { Text(label, color = MaterialTheme.colorScheme.primary) }
            }
            if (data.visuals.withDismissAction) IconButton(onClick = { data.dismiss() }, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Default.Close, stringResource(R.string.dismiss)) }
        }
    }
}

/**
 * A sheet's top bar: a tonal close circle at the start, the title, and the confirm action at the end. Tonal, not
 * glass, since it sits on the sheet's glass (one glass surface per control).
 */
@Composable
private fun SheetTopBar(title: String?, closeLabel: String, onClose: () -> Unit, confirm: (@Composable RowScope.() -> Unit)?) {
    // At large text the title gets its own line under the buttons instead of being squeezed between them.
    val stacked = LocalDensity.current.fontScale >= LargeFontScale
    val heading = @Composable { modifier: Modifier ->
        Text(title.orEmpty(), modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, maxLines = if (stacked) 4 else 2, overflow = TextOverflow.Ellipsis)
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FilledTonalIconButton(
                onClick = onClose, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(SheetCloseSize),
                colors = IconButtonDefaults.filledTonalIconButtonColors(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurface),
            ) { Icon(Icons.Filled.Close, closeLabel, Modifier.size(20.dp)) }
            if (stacked) Spacer(Modifier.weight(1f)) else heading(Modifier.weight(1f))
            confirm?.invoke(this)
        }
        if (stacked && title != null) heading(Modifier.padding(start = 4.dp, top = 8.dp))
    }
}

/** The close circle's drawn size; its touch target is still 48 dp. */
private val SheetCloseSize = 40.dp
