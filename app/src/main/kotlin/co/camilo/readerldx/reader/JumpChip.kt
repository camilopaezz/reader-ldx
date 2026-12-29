package co.camilo.readerldx.reader

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import co.camilo.readerldx.R
import co.camilo.readerldx.ui.common.GlassSurface
import co.camilo.readerldx.ui.common.crossfadeTransition

/** What the chip says: the page it leads to and which way that is, and the search result the reader is on. */
private data class JumpChipState(val origin: Int?, val forward: Boolean, val searchIndex: Int?, val count: Int)

/**
 * "Back to page N", or a search's previous and next with a short way back. While it is [shown] it follows the
 * controller; leaving, it keeps what it last said and takes no more taps.
 */
@Composable
fun JumpChip(controller: ReaderController, currentPage: Int, shown: Boolean) {
    var state by remember { mutableStateOf<JumpChipState?>(null) }
    if (shown) {
        val searchIndex = controller.searchIndex
        // In a search the way back shows only with the controls.
        val origin = controller.jumpOrigin.takeIf { searchIndex == null || controller.chromeVisible }
        val last = state
        val forward = when {
            origin == null -> last?.forward == true
            origin != currentPage -> origin > currentPage
            // The page is about to change: going back, it heads to where the chip led until now.
            last?.origin == null || last.origin == origin -> last?.forward == true
            else -> origin > last.origin
        }
        state = JumpChipState(origin, forward, searchIndex, controller.searchResults?.size ?: 0)
    }
    val chip = state ?: return
    GlassSurface(if (shown) Modifier else Modifier.ignoreTouches()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(chip, transitionSpec = crossfadeTransition(), contentAlignment = Alignment.CenterStart, contentKey = { it.searchIndex != null }, label = "jump chip") {
                if (it.searchIndex != null) SearchSteps(controller, it, it.searchIndex) else if (it.origin != null) BackToPage(controller, it, it.origin)
            }
            IconButton(onClick = controller::clearJump, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Outlined.Close, stringResource(R.string.dismiss)) }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BackToPage(controller: ReaderController, state: JumpChipState, origin: Int) {
    TextButton(onClick = controller::returnToOrigin, shapes = ButtonDefaults.shapes(), modifier = Modifier.heightIn(min = 48.dp).padding(start = 4.dp)) {
        DirectionIcon(state.forward)
        SwappingText(stringResource(R.string.reader_back_to_page, origin + 1), Modifier.padding(start = 8.dp))
    }
}

/** Search mode: step through results, "4 of 53"; going back is an icon and a number to leave room. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SearchSteps(controller: ReaderController, state: JumpChipState, searchIndex: Int) {
    val motion = MaterialTheme.motionScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { controller.stepSearch(-1) }, shapes = IconButtonDefaults.shapes(), enabled = searchIndex > 0) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, stringResource(R.string.previous_result))
        }
        Box(contentAlignment = Alignment.Center) {
            // Holds the width of the longest position, so the arrows stay under the finger while stepping.
            Text(stringResource(R.string.search_position, state.count, state.count), Modifier.alpha(0f).clearAndSetSemantics {}, style = MaterialTheme.typography.labelLarge)
            SwappingText(stringResource(R.string.search_position, searchIndex + 1, state.count), live = true)
        }
        IconButton(onClick = { controller.stepSearch(1) }, shapes = IconButtonDefaults.shapes(), enabled = searchIndex < state.count - 1) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, stringResource(R.string.next_result))
        }
        // Folding away, it still says where it led.
        var origin by remember { mutableStateOf(state.origin) }
        if (state.origin != null) origin = state.origin
        AnimatedVisibility(
            state.origin != null,
            enter = expandHorizontally(motion.defaultSpatialSpec<IntSize>(), Alignment.Start) + fadeIn(motion.fastEffectsSpec()),
            exit = shrinkHorizontally(motion.defaultSpatialSpec<IntSize>(), Alignment.Start) + fadeOut(motion.fastEffectsSpec()),
        ) {
            val page = (origin ?: return@AnimatedVisibility) + 1
            val label = stringResource(R.string.reader_back_to_page, page)
            TextButton(
                onClick = controller::returnToOrigin, shapes = ButtonDefaults.shapes(),
                modifier = (if (state.origin != null) Modifier else Modifier.ignoreTouches()).heightIn(min = 48.dp).semantics { contentDescription = label },
            ) {
                DirectionIcon(state.forward)
                SwappingText(stringResource(R.string.back_short, page), Modifier.padding(start = 6.dp))
            }
        }
    }
}

/** The arrow points the way through the book. */
@Composable
private fun DirectionIcon(forward: Boolean) {
    AnimatedContent(forward, transitionSpec = crossfadeTransition(), label = "direction") {
        Icon(if (it) Icons.AutoMirrored.Outlined.Redo else Icons.AutoMirrored.Outlined.Undo, null, Modifier.size(18.dp))
    }
}

/** Text that crossfades to its next value, whole while its width follows; for accessibility it is one text that changes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SwappingText(value: String, modifier: Modifier = Modifier, live: Boolean = false) {
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val size = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()
    AnimatedContent(
        value, modifier.clearAndSetSemantics { text = AnnotatedString(value); if (live) liveRegion = LiveRegionMode.Polite },
        transitionSpec = { fadeIn(effects) togetherWith fadeOut(effects) using SizeTransform(clip = false) { _, _ -> size } },
        contentAlignment = Alignment.CenterStart, label = "chip text",
    ) { Text(it, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
}

/** Takes touches without acting on them, so a second tap on a leaving control doesn't fall through to the page. */
private fun Modifier.ignoreTouches() = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
}
