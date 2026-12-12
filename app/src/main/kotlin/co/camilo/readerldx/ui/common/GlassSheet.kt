package co.camilo.readerldx.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.heading
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.RowScope
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.launch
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
    /** Shown in the sheet's top bar beside the close button; null when the content opens with its own heading. */
    title: String? = null,
    titleStyle: TextStyle = MaterialTheme.typography.titleMedium,
    /** What the top bar's close button does and says; by default the same as dismissing. */
    onClose: () -> Unit = onDismiss,
    closeLabel: String = dismissLabel,
    /** The sheet's confirm action at the end of the top bar (Connect, Save), as a labeled filled button. */
    confirm: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val keyboardOpen = WindowInsets.ime.getBottom(density) > 0
    val screen = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    // Reset when the sheet opens, never when it closes: a dragged-down or expanded sheet must leave from
    // where it is, not snap back to its resting place and slide out again (seen as a second sheet).
    var expanded by remember { mutableStateOf(false) }
    val fullHeight = minOf(640.dp, screen * .85f)
    val maxHeight by animateDpAsState(
        if (peekFraction == null || expanded || keyboardOpen) fullHeight else screen * peekFraction,
        MaterialTheme.motionScheme.defaultSpatialSpec(), label = "sheet",
    )
    // Expanded, a peeking sheet takes its full height even when its content is shorter, so the swipe up
    // always visibly does something; content can also unfold more through [LocalSheetExpanded].
    val minHeight by animateDpAsState(
        if (peekFraction != null && expanded && !keyboardOpen) fullHeight else 0.dp,
        MaterialTheme.motionScheme.defaultSpatialSpec(), label = "sheet floor",
    )
    var drag by remember { mutableFloatStateOf(0f) }
    val threshold = with(density) { 48.dp.toPx() }
    // How far the sheet has been pulled down; it moves with the finger only when letting go would close it.
    var pull by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(visible) { if (visible) { pull = 0f; expanded = false } }
    val dismissDistance = with(density) { 96.dp.toPx() }
    val dismissVelocity = with(density) { 1000.dp.toPx() }
    val scope = rememberCoroutineScope()
    val settleSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val closesOnPull = peekFraction == null || !expanded
    fun release(velocity: Float) {
        if (pull > dismissDistance || (pull > 0f && velocity > dismissVelocity)) onDismiss()
        else scope.launch { animate(pull, 0f, animationSpec = settleSpec) { v, _ -> pull = v } }
    }
    val pullToClose = remember(visible) {
        object : NestedScrollConnection {
            // Downward travel while expanded, and whether this gesture already collapsed the sheet: one step per drag.
            var collapseTravel = 0f
            var collapsed = false
            // Upward travel on a peeking sheet, which expands it before the content scrolls.
            var expandTravel = 0f
            // Content scrolls back up before the sheet does.
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // A swipe up on the content expands a peeking sheet first, as one on the handle does, even
                // when the content is short enough not to scroll at all.
                if (peekFraction != null && !expanded && pull <= 0f && available.y < 0f && source == NestedScrollSource.UserInput) {
                    expandTravel -= available.y
                    if (expandTravel > threshold) expanded = true
                    return Offset(0f, available.y)
                }
                if (pull <= 0f || available.y >= 0f) return Offset.Zero
                val used = maxOf(available.y, -pull)
                pull += used
                return Offset(0f, used)
            }
            // A downward drag the content can't use (it is at its top) pulls the sheet.
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                // An expanded sheet collapses first, as it does from the handle.
                if (collapsed) return Offset(0f, available.y)
                if (peekFraction != null && expanded) {
                    collapseTravel += available.y
                    if (collapseTravel > threshold) { expanded = false; collapsed = true }
                    return Offset(0f, available.y)
                }
                pull += available.y
                return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                expandTravel = 0f
                collapseTravel = 0f
                collapsed = false
                if (pull <= 0f) return Velocity.Zero
                release(available.y)
                return available
            }
        }
    }
    val expandLabel = stringResource(R.string.expand)
    val collapseLabel = stringResource(R.string.collapse)
    AnimatedVisibility(visible, Modifier.matchParentSize(), enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()), exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec())) {
        Box(
            // A peeking sheet changes the page above it, so the page stays unshaded; a full sheet dims it a little.
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = if (peekFraction != null) 0f else .12f))
                .semantics { contentDescription = dismissLabel }
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    // The sheet floats: inset from the screen edges, above the navigation bar and the keyboard, all corners round.
    val below = LocalFloatingInsets.current.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal).union(WindowInsets.ime.only(WindowInsetsSides.Bottom))
    // It slides in from below the screen edge, so it travels its height plus the gap under it.
    val travel = below.getBottom(density) + with(density) { GlassTokens.SheetInset.roundToPx() }
    AnimatedVisibility(
        visible, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(below).padding(GlassTokens.SheetInset),
        // Slides only, both ways: fading glass shows the page through a half-transparent blur (doubled text).
        enter = slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it + travel },
        exit = slideOutVertically(tween(SheetExitMillis, easing = FastOutLinearInEasing)) { it + travel },
    ) {
        GlassSurface(
            Modifier.fillMaxWidth().heightIn(min = minOf(minHeight, maxHeight), max = maxHeight).graphicsLayer { translationY = pull }.nestedScroll(pullToClose),
            shape = MaterialTheme.shapes.extraLarge, blurred = !keyboardOpen, tintAlpha = GlassTokens.SheetTintAlpha) {
            // Content keeps the screens' 20 dp text edge: the 8 dp inset plus 12 dp inside.
            Column(Modifier.padding(start = GlassTokens.Gutter - GlassTokens.SheetInset, end = GlassTokens.Gutter - GlassTokens.SheetInset)) {
                val handle = Modifier
                    .draggable(
                        rememberDraggableState { delta ->
                            drag += delta
                            if (closesOnPull) pull = (pull + delta).coerceAtLeast(0f)
                        },
                        Orientation.Vertical,
                        onDragStarted = { drag = 0f },
                        onDragStopped = { velocity ->
                            when {
                                peekFraction != null && drag < -threshold -> expanded = true
                                peekFraction != null && drag > threshold && expanded -> expanded = false
                                else -> release(velocity)
                            }
                        },
                    )
                    .then(if (peekFraction == null) Modifier else Modifier.semantics {
                        customActions = listOf(CustomAccessibilityAction(if (expanded) collapseLabel else expandLabel) { expanded = !expanded; true })
                    })
                // The handle and the top bar are one drag area; the buttons in the bar still take taps.
                Column(Modifier.fillMaxWidth().then(handle)) {
                    Box(Modifier.fillMaxWidth().heightIn(min = SheetHandleArea), contentAlignment = Alignment.Center) {
                        Box(Modifier.width(32.dp).size(32.dp, 4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f), CircleShape))
                    }
                    SheetTopBar(title, titleStyle, closeLabel, onClose, confirm)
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
                TextButton(onClick = { data.performAction() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(label, color = MaterialTheme.colorScheme.primary) }
            }
            if (data.visuals.withDismissAction) IconButton(onClick = { data.dismiss() }) { Icon(Icons.Default.Close, stringResource(R.string.dismiss)) }
        }
    }
}

/**
 * A sheet's top bar: a tonal close circle at the start, the title, and the confirm action at the end. Tonal, not
 * glass, since it sits on the sheet's glass (one glass surface per control).
 */
@Composable
private fun SheetTopBar(title: String?, titleStyle: TextStyle, closeLabel: String, onClose: () -> Unit, confirm: (@Composable RowScope.() -> Unit)?) {
    // At large text the title gets its own line under the buttons instead of being squeezed between them.
    val stacked = LocalDensity.current.fontScale >= LargeFontScale
    val heading = @Composable { modifier: Modifier ->
        Text(title.orEmpty(), modifier.semantics { heading() }, style = titleStyle, maxLines = if (stacked) 4 else 2, overflow = TextOverflow.Ellipsis)
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(onClick = onClose, Modifier.size(SheetCloseSize), shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Close, closeLabel, Modifier.size(20.dp)) }
            }
            if (stacked) Spacer(Modifier.weight(1f)) else heading(Modifier.weight(1f))
            confirm?.invoke(this)
        }
        if (stacked && title != null) heading(Modifier.padding(start = 4.dp, top = 8.dp))
    }
}

/** The close circle's drawn size; its touch target is still 48 dp. */
private val SheetCloseSize = 40.dp
