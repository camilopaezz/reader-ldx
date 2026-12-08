package co.camilo.readerldx.shelf

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import co.camilo.readerldx.R
import co.camilo.readerldx.book.StoredBook
import co.camilo.readerldx.ui.common.GlassScaffold
import co.camilo.readerldx.ui.common.GlassSurface
import co.camilo.readerldx.ui.common.GlassTokens
import co.camilo.readerldx.ui.common.ScrollEdgeBand
import co.camilo.readerldx.ui.common.floatingBottomPadding
import kotlin.math.roundToInt

private val DockClearance = 52.dp + 32.dp

@Composable
fun ShelfScreen(books: List<StoredBook>, onOpen: (StoredBook) -> Unit, onRemove: (StoredBook) -> Unit, onPick: () -> Unit) {
    val list = rememberLazyListState()
    val canScrollBack by remember { derivedStateOf { list.canScrollBackward } }
    val canScrollForward by remember { derivedStateOf { list.canScrollForward } }
    val bars = WindowInsets.systemBars.asPaddingValues()
    GlassScaffold(controls = {
        ScrollEdgeBand(top = true, visible = canScrollBack, height = bars.calculateTopPadding() + GlassTokens.EdgeBandExtra, modifier = Modifier.align(Alignment.TopCenter))
        ScrollEdgeBand(top = false, visible = canScrollForward, height = bars.calculateBottomPadding() + DockClearance + GlassTokens.EdgeBandExtra, modifier = Modifier.align(Alignment.BottomCenter))
        Box(Modifier.align(Alignment.BottomCenter).floatingBottomPadding(), contentAlignment = Alignment.Center) {
            GlassSurface {
                Surface(
                    onClick = onPick,
                    modifier = Modifier.padding(6.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.FileOpen, null)
                        Text(stringResource(R.string.open_book), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(
                start = GlassTokens.Gutter, end = GlassTokens.Gutter,
                top = bars.calculateTopPadding() + 24.dp,
                bottom = bars.calculateBottomPadding() + DockClearance + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item {
                Text(
                    stringResource(R.string.shelf_title),
                    style = MaterialTheme.typography.displaySmall,
                    modifier = Modifier.padding(bottom = 24.dp),
                )
            }
            if (books.isEmpty()) item {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.extraLarge) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.shelf_empty_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.shelf_empty_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            itemsIndexed(books, key = { _, b -> b.id }) { index, book ->
                BookRow(book, first = index == 0, last = index == books.lastIndex, onOpen = { onOpen(book) }, onRemove = { onRemove(book) })
            }
        }
    }
}

@Composable
private fun BookRow(book: StoredBook, first: Boolean, last: Boolean, onOpen: () -> Unit, onRemove: () -> Unit) {
    val outer = MaterialTheme.shapes.large.topStart
    val inner = androidx.compose.foundation.shape.CornerSize(4.dp)
    val shape = RoundedCornerShape(
        topStart = if (first) outer else inner, topEnd = if (first) outer else inner,
        bottomStart = if (last) outer else inner, bottomEnd = if (last) outer else inner,
    )
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = shape) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).heightIn(min = 72.dp).padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f)) {
                Text(book.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val progress = book.progression?.let { stringResource(R.string.shelf_progress, (it * 100).roundToInt()) } ?: stringResource(R.string.shelf_not_started)
                Text(listOfNotNull(book.author, progress).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onRemove) { Icon(Icons.Outlined.Delete, stringResource(R.string.remove_book, book.title), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
