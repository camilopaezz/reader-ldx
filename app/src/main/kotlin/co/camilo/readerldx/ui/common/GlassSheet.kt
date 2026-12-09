package co.camilo.readerldx.ui.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import co.camilo.readerldx.R
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Height of a sheet's drag handle area. */
private val SheetHandleArea = 24.dp

/**
 * Frosted bottom sheet sharing the screen's backdrop (control layer). Drawn inside the screen rather than in
 * a dialog window so it can blur the page. With the keyboard open it drops the blur for a solid fill.
 *
 * With [peekFraction] the sheet opens at that fraction of the screen so what it changes stays in view;
 * dragging the handle up expands it, dragging down collapses it and then dismisses it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BoxScope.GlassSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    dismissLabel: String,
    peekFraction: Float? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val keyboardOpen = WindowInsets.ime.getBottom(density) > 0
    val screen = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    var expanded by remember(visible) { mutableStateOf(false) }
    val maxHeight by animateDpAsState(
        if (peekFraction == null || expanded || keyboardOpen) minOf(640.dp, screen * .85f) else screen * peekFraction,
        MaterialTheme.motionScheme.defaultSpatialSpec(), label = "sheet",
    )
    var drag by remember { mutableFloatStateOf(0f) }
    val threshold = with(density) { 48.dp.toPx() }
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
    AnimatedVisibility(
        visible, Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it } + fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
        exit = slideOutVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it } + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
    ) {
        val shape = MaterialTheme.shapes.extraLarge.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp))
        GlassSurface(Modifier.fillMaxWidth().heightIn(max = maxHeight), shape = shape, blurred = !keyboardOpen, tintAlpha = GlassTokens.SheetTintAlpha) {
            Column(
                Modifier.windowInsetsPadding(LocalFloatingInsets.current.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .windowInsetsPadding(WindowInsets.ime.only(WindowInsetsSides.Bottom))
                    .padding(start = GlassTokens.Gutter, end = GlassTokens.Gutter),
            ) {
                val handle = if (peekFraction == null) Modifier else Modifier
                    .draggable(
                        rememberDraggableState { drag += it }, Orientation.Vertical,
                        onDragStarted = { drag = 0f },
                        onDragStopped = {
                            when {
                                drag < -threshold -> expanded = true
                                drag > threshold && expanded -> expanded = false
                                drag > threshold -> onDismiss()
                            }
                        },
                    )
                    .semantics {
                        customActions = listOf(CustomAccessibilityAction(if (expanded) collapseLabel else expandLabel) { expanded = !expanded; true })
                    }
                Box(Modifier.fillMaxWidth().heightIn(min = SheetHandleArea).then(handle), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(32.dp).size(32.dp, 4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f), CircleShape))
                }
                // The handle stays put; the options scroll under it, fading at an edge where more continues.
                // Not saveable: a reopened sheet always starts at its top (themes, size), never mid-list.
                val scroll = remember { androidx.compose.foundation.ScrollState(0) }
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
                    content = content,
                )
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
            if (data.visuals.withDismissAction) IconButton(onClick = { data.dismiss() }) { Icon(Icons.Default.Close, stringResource(androidx.compose.material3.R.string.m3c_snackbar_dismiss)) }
        }
    }
}
