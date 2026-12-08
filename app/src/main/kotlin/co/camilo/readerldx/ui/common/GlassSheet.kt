package co.camilo.readerldx.ui.common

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
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BoxScope.GlassSheet(visible: Boolean, onDismiss: () -> Unit, dismissLabel: String, content: @Composable ColumnScope.() -> Unit) {
    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    AnimatedVisibility(visible, Modifier.matchParentSize(), enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()), exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec())) {
        Box(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = .12f))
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
        GlassSurface(Modifier.fillMaxWidth().heightIn(max = 640.dp), shape = shape, blurred = !keyboardOpen) {
            Column(
                Modifier.windowInsetsPadding(LocalFloatingInsets.current.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .windowInsetsPadding(WindowInsets.ime.only(WindowInsetsSides.Bottom))
                    .verticalScroll(rememberScrollState())
                    .padding(start = GlassTokens.Gutter, end = GlassTokens.Gutter, bottom = 16.dp),
            ) {
                Box(Modifier.fillMaxWidth().heightIn(min = SheetHandleArea), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(32.dp).size(32.dp, 4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f), CircleShape))
                }
                content()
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
