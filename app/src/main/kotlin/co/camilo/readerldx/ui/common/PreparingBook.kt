package co.camilo.readerldx.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import co.camilo.readerldx.R
import kotlinx.coroutines.delay

/** How long a wait lasts before it needs explaining. */
private const val LoadingDelayMillis = 250L

/** Shows [content] once the wait is long enough to need explaining; a wait that ends at once never flashes it. */
@Composable
fun AfterDelay(content: @Composable () -> Unit) {
    var waited by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(LoadingDelayMillis); waited = true }
    if (waited) content()
}

/**
 * Says a book is on its way, from asking for it until its first page shows. It sits over the shelf and the reader
 * alike, outside any screen's backdrop (so its glass is solid), and stays put while one gives way to the other.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PreparingBook(preparing: Boolean, modifier: Modifier = Modifier) {
    var waited by remember { mutableStateOf(false) }
    LaunchedEffect(preparing) {
        waited = false
        if (preparing) { delay(LoadingDelayMillis); waited = true }
    }
    val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    AnimatedVisibility(preparing && waited, modifier, enter = fadeIn(fade), exit = fadeOut(fade)) {
        GlassSurface(
            Modifier.windowInsetsPadding(LocalFloatingInsets.current.only(WindowInsetsSides.Horizontal)).padding(horizontal = GlassTokens.Gutter)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            // The colors of a contained loading indicator: a glass tint all but matches the shelf's rows (override 17).
            val c = MaterialTheme.colorScheme
            Row(
                Modifier.background(c.primaryContainer).heightIn(min = GlassTokens.HeaderHeight).padding(start = 12.dp, end = 20.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LoadingIndicator(Modifier.size(36.dp).clearAndSetSemantics {}, color = c.onPrimaryContainer)
                Text(stringResource(R.string.preparing_book), Modifier.weight(1f, fill = false).padding(vertical = 12.dp), color = c.onPrimaryContainer, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
