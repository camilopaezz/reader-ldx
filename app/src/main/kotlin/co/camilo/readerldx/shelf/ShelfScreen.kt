package co.camilo.readerldx.shelf

import android.graphics.BitmapFactory
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import co.camilo.readerldx.R
import co.camilo.readerldx.book.StoredBook
import co.camilo.readerldx.ui.common.DockPrimaryButton
import co.camilo.readerldx.ui.common.GlassScaffold
import co.camilo.readerldx.ui.common.GlassSnackbarHost
import co.camilo.readerldx.ui.common.GlassSurface
import co.camilo.readerldx.ui.common.Morph
import co.camilo.readerldx.ui.common.GlassTokens
import co.camilo.readerldx.ui.common.LargeFontScale
import co.camilo.readerldx.ui.common.MenuAction
import co.camilo.readerldx.ui.common.OverflowMenu
import co.camilo.readerldx.ui.common.ScreenBars
import co.camilo.readerldx.ui.common.ScrollEdgeBand
import co.camilo.readerldx.ui.common.floatingBottomPadding
import co.camilo.readerldx.ui.common.floatingHeaderPadding
import co.camilo.readerldx.ui.common.listItemMotion
import co.camilo.readerldx.ui.common.segmentedRowShape
import co.camilo.readerldx.update.UpdateNotice
import co.camilo.readerldx.update.Updates
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val DockClearance = 52.dp + 32.dp

/** Recent books (MVP stand-in for the library). */
@Composable
fun ShelfScreen(
    books: List<StoredBook>,
    updates: Updates,
    snackbar: SnackbarHostState,
    onOpen: (StoredBook) -> Unit,
    onRemove: (StoredBook) -> Unit,
    onPick: () -> Unit,
    onDictionary: () -> Unit,
    onSettings: () -> Unit,
    onLibraries: () -> Unit,
) {
    val list = rememberLazyListState()
    val canScrollBack by remember { derivedStateOf { list.canScrollBackward } }
    val canScrollForward by remember { derivedStateOf { list.canScrollForward } }
    val bars = ScreenBars.asPaddingValues()
    GlassScaffold(controls = {
        ScrollEdgeBand(top = true, visible = canScrollBack, height = bars.calculateTopPadding() + GlassTokens.HeaderTop + GlassTokens.HeaderHeight + GlassTokens.EdgeBandExtra, modifier = Modifier.align(Alignment.TopCenter))
        ScrollEdgeBand(top = false, visible = canScrollForward, height = bars.calculateBottomPadding() + DockClearance + GlassTokens.EdgeBandExtra, modifier = Modifier.align(Alignment.BottomCenter))
        Row(Modifier.align(Alignment.TopEnd).floatingHeaderPadding(), horizontalArrangement = Arrangement.End) {
            GlassSurface(morph = Morph.TopBar) {
                Row {
                    IconButton(onClick = onDictionary, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(GlassTokens.HeaderHeight)) {
                        Icon(Icons.AutoMirrored.Outlined.MenuBook, stringResource(R.string.dictionary))
                    }
                    IconButton(onClick = onSettings, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(GlassTokens.HeaderHeight)) {
                        Icon(Icons.Outlined.Settings, stringResource(R.string.settings))
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).floatingBottomPadding(), contentAlignment = Alignment.Center) {
            GlassSurface(morph = Morph.Dock, morphAlignment = Alignment.Center) { Row(verticalAlignment = Alignment.CenterVertically) {
                // The primary gives up width first, so the libraries button stays in the dock at any text size.
                DockPrimaryButton(Icons.Outlined.FileOpen, stringResource(R.string.open_book), onPick, Modifier.weight(1f, fill = false), singleLine = true)
                IconButton(onClick = onLibraries, shapes = IconButtonDefaults.shapes(), modifier = Modifier.padding(end = 4.dp).size(48.dp)) { Icon(Icons.Outlined.LocalLibrary, stringResource(R.string.libraries)) }
            } }
        }
        GlassSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = DockClearance))
    }) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(
                start = GlassTokens.Gutter, end = GlassTokens.Gutter,
                top = bars.calculateTopPadding() + GlassTokens.HeaderTop + GlassTokens.HeaderHeight + 8.dp,
                bottom = bars.calculateBottomPadding() + DockClearance + 24.dp,
            ),
        ) {
            item {
                Text(stringResource(R.string.shelf_title), style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(bottom = 24.dp))
            }
            item { UpdateNotice(updates) }
            if (books.isEmpty()) item(key = "empty") {
                Surface(listItemMotion(), color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.extraLarge) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.shelf_empty_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.shelf_empty_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            itemsIndexed(books, key = { _, b -> b.id }) { index, book ->
                BookRow(book, index, books.size, listItemMotion(), onOpen = { onOpen(book) }, onRemove = { onRemove(book) })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BookRow(book: StoredBook, index: Int, count: Int, modifier: Modifier, onOpen: () -> Unit, onRemove: () -> Unit) {
    val cover by produceState<ImageBitmap?>(null, book.cover) {
        value = book.cover?.let { f -> withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(f.path)?.asImageBitmap() }.getOrNull() } }
    }
    Surface(modifier.fillMaxWidth().padding(top = if (index == 0) 0.dp else 2.dp), color = MaterialTheme.colorScheme.surfaceContainer, shape = segmentedRowShape(index, count)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).heightIn(min = 104.dp).padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.width(52.dp).height(78.dp).clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                // It is read from disk a moment after its row shows, and fades in over the placeholder.
                Crossfade(cover, Modifier.matchParentSize(), animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(), label = "cover") { image ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (image != null) Image(image, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else Icon(Icons.AutoMirrored.Outlined.MenuBook, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Text(book.title, style = MaterialTheme.typography.bodyLarge, maxLines = if (LocalDensity.current.fontScale >= LargeFontScale) 3 else 2, overflow = TextOverflow.Ellipsis)
                book.author?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                val progress = book.progression
                val label = progress?.let { stringResource(R.string.shelf_progress, (it * 100).roundToInt()) } ?: stringResource(R.string.shelf_not_started)
                if (book.missing) Text(stringResource(R.string.shelf_missing), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Bar and label side by side; at large font scales the label goes under a full-width bar.
                else if (LocalDensity.current.fontScale >= LargeFontScale) Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (progress != null) LinearProgressIndicator(progress = { progress.toFloat() }, modifier = Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (progress != null) LinearProgressIndicator(progress = { progress.toFloat() }, modifier = Modifier.weight(1f), trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
                    // A fixed label column keeps every bar ending at the same x.
                    Text(label, Modifier.widthIn(min = 64.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
                }
            }
            OverflowMenu(stringResource(R.string.more_for, book.title), listOf(MenuAction(stringResource(R.string.remove), Icons.Outlined.Delete, destructive = true, onClick = onRemove)))
        }
    }
}
