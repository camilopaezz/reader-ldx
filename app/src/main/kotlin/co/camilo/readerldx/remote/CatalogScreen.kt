package co.camilo.readerldx.remote

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import co.camilo.readerldx.R
import co.camilo.readerldx.ui.common.FloatingHeader
import co.camilo.readerldx.ui.common.FloatingSearchHeader
import co.camilo.readerldx.ui.common.GlassScaffold
import co.camilo.readerldx.ui.common.GlassSheet
import co.camilo.readerldx.ui.common.GlassSnackbarHost
import co.camilo.readerldx.ui.common.GlassTokens
import co.camilo.readerldx.ui.common.Morph
import co.camilo.readerldx.ui.common.LargeFontScale
import co.camilo.readerldx.ui.common.ScrollEdgeBand
import co.camilo.readerldx.ui.common.SolidWhileRunning
import co.camilo.readerldx.ui.common.SegmentedGroupGap
import co.camilo.readerldx.ui.common.SegmentedRow
import co.camilo.readerldx.ui.common.crossfadeTransition
import co.camilo.readerldx.ui.common.listItemMotion
import co.camilo.readerldx.ui.common.SegmentedSectionLabel
import co.camilo.readerldx.ui.common.segmentedRowShape
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** The catalog links to search but doesn't say how to fill it in. */
private class SearchUnavailable : Exception()

/** One catalog address as loaded so far: its first page plus any further pages scrolled into. */
private sealed interface Load {
    data object Loading : Load
    data class Failed(val error: Throwable) : Load
    data class Loaded(val pages: List<Feed>, val loadingMore: Boolean = false, val moreFailed: Boolean = false) : Load {
        val first get() = pages.first()
        val next get() = pages.last().next
        /** Sections with the same title across pages joined, so page two continues page one's list. */
        val sections: List<FeedSection> get() {
            val merged = LinkedHashMap<String?, FeedSection>()
            pages.flatMap { it.sections }.forEach { s ->
                merged[s.title] = merged[s.title]?.let { it.copy(navigation = it.navigation + s.navigation, publications = it.publications + s.publications) } ?: s
            }
            return merged.values.toList()
        }
    }
}

/**
 * Browses one server's catalog, OPDS or Jellyfin: folders push onto a stack (Back pops), books open a sheet that downloads
 * the EPUB into the library and opens it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CatalogScreen(
    server: Server,
    remote: RemoteLibrary,
    snackbar: SnackbarHostState,
    onOpenBook: (File) -> Unit,
    onEditServer: () -> Unit,
    onBack: () -> Unit,
) {
    // The stack of addresses survives rotation and process death; the pages come back from the feed cache.
    var stack by rememberSaveable(server.id) { mutableStateOf(listOf(server.url)) }
    var searching by rememberSaveable(server.id) { mutableStateOf(false) }
    var query by rememberSaveable(server.id) { mutableStateOf("") }
    var selectedId by rememberSaveable(server.id) { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var searchRetry by remember { mutableIntStateOf(0) }
    val current = stack.last()
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val errorText = remoteErrorText()

    // The listed address, or the search results while a query is typed.
    var load by remember(server.id, current, reload) { mutableStateOf<Load>(Load.Loading) }
    LaunchedEffect(server.id, current, reload) {
        load = runCatching { remote.feed(server, current, refresh = reload > 0) }.fold({ Load.Loaded(listOf(it)) }, { Load.Failed(it) })
    }
    val rootSearch by produceState<SearchLink?>(null, server.id) {
        value = runCatching { remote.feed(server, server.url).search }.getOrNull()
    }
    val search = (load as? Load.Loaded)?.first?.search ?: rootSearch
    var results by remember(server.id) { mutableStateOf<Load?>(null) }
    LaunchedEffect(searching, query, search, searchRetry) {
        val q = query.trim()
        if (!searching || q.isEmpty() || search == null) { results = null; return@LaunchedEffect }
        delay(500)
        results = Load.Loading
        results = runCatching {
            val url = remote.searchUrl(server, search, q) ?: throw SearchUnavailable()
            remote.feed(server, url)
        }.fold({ Load.Loaded(listOf(it)) }, { Load.Failed(it) })
    }
    val shown: Load? = if (searching) results else load
    fun updateShown(value: Load) { if (searching) results = value else load = value }

    fun push(url: String) { searching = false; query = ""; stack = stack + url }
    fun back() = when {
        selectedId != null -> selectedId = null
        searching -> { searching = false; query = "" }
        stack.size > 1 -> stack = stack.dropLast(1)
        else -> onBack()
    }
    BackHandler(onBack = ::back)

    val list = rememberLazyListState()
    // A new address or results start at the top.
    LaunchedEffect(current, searching) { list.scrollToItem(0) }
    // Load the next page when the end comes into view. The state holders change with every address, so the
    // collector reads the current ones through updated-state references, and writes to the one it started from,
    // only while it still holds the page it started from (a new query or retry replaces it).
    val latestShown by rememberUpdatedState(shown)
    val latestSet by rememberUpdatedState<(Load, Load) -> Unit> { old, v ->
        if (searching) { if (results === old) results = v } else if (load === old) load = v
    }
    LaunchedEffect(list, server.id) {
        snapshotFlow {
            val info = list.layoutInfo
            val nearEnd = (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 4
            (latestShown as? Load.Loaded)?.takeIf { nearEnd && it.next != null && !it.loadingMore && !it.moreFailed }
        }.filterNotNull().distinctUntilChanged().collect { loaded ->
            val set = latestSet
            val loading = loaded.copy(loadingMore = true)
            set(loaded, loading)
            runCatching { remote.feed(server, loaded.next!!) }
                .onSuccess { set(loading, loaded.copy(pages = loaded.pages + it)) }
                .onFailure { set(loading, loaded.copy(moreFailed = true)) }
        }
    }

    // Which downloaded entries are on the device; bumped when a download finishes.
    var downloadedVersion by remember { mutableIntStateOf(0) }
    var alive by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { alive = false } }
    val latestSelected by rememberUpdatedState(selectedId)
    // Why the last download failed, with its book's id.
    var failure by remember { mutableStateOf<Pair<String, String>?>(null) }
    fun download(publication: Publication) {
        failure = null
        remote.download(server, publication) { result ->
            downloadedVersion++
            if (!alive) return@download
            result.onSuccess { file ->
                // Still looking at this book: open it. Otherwise say it's ready.
                if (latestSelected == publication.id) { selectedId = null; onOpenBook(file) }
                else scope.launch {
                    val r = snackbar.showSnackbar(resources.getString(R.string.downloaded_title, publication.title), resources.getString(R.string.read_now), duration = SnackbarDuration.Long)
                    if (r == SnackbarResult.ActionPerformed) onOpenBook(file)
                }
            }.onFailure { e ->
                val reason = resources.getString(R.string.download_failed, publication.title, errorText(e))
                // The book's sheet would cover a snackbar, so it says it itself.
                if (latestSelected == publication.id) failure = publication.id to reason else scope.launch { snackbar.showSnackbar(reason) }
            }
        }
    }

    val canScrollBack by remember { derivedStateOf { list.canScrollBackward } }
    val canScrollForward by remember { derivedStateOf { list.canScrollForward } }
    val bars = WindowInsets.systemBars.asPaddingValues()
    val top = bars.calculateTopPadding() + GlassTokens.HeaderTop + GlassTokens.HeaderHeight + GlassTokens.HeaderBottom
    val title = if (stack.size == 1) server.name else (load as? Load.Loaded)?.first?.title?.ifBlank { null } ?: server.name
    val sections = (shown as? Load.Loaded)?.sections.orEmpty()
    val selected = selectedId?.let { id -> sections.firstNotNullOfOrNull { s -> s.publications.firstOrNull { it.id == id } } }

    GlassScaffold(controls = {
        ScrollEdgeBand(top = true, visible = canScrollBack, height = top + GlassTokens.EdgeBandExtra, modifier = Modifier.align(Alignment.TopCenter))
        ScrollEdgeBand(top = false, visible = canScrollForward, height = bars.calculateBottomPadding() + GlassTokens.EdgeBandExtra, modifier = Modifier.align(Alignment.BottomCenter))
        AnimatedContent(searching, Modifier.align(Alignment.TopCenter), transitionSpec = crossfadeTransition(), label = "search header") { inSearch -> transition.SolidWhileRunning {
            // Only the header being shown morphs into the next screen's, even mid-crossfade.
            val morph = if (inSearch == searching) Morph.TopBar else null
            if (inSearch) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                FloatingSearchHeader(
                    query, { query = it }, stringResource(R.string.search_library, server.name),
                    Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), ::back,
                    focusRequester = focus, clearLabel = stringResource(R.string.clear_search), morph = morph,
                )
            } else FloatingHeader(
                title, Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), ::back, morph = morph,
                actions = if (search != null) {{
                    IconButton(onClick = { searching = true }, shapes = IconButtonDefaults.shapes(), Modifier.size(48.dp)) { Icon(Icons.Outlined.Search, stringResource(R.string.search_library, server.name)) }
                }} else null,
            )
        } }
        GlassSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        GlassSheet(selected != null, onDismiss = { selectedId = null }, dismissLabel = stringResource(R.string.close)) {
            if (selected != null) key(selected.id, downloadedVersion) {
                PublicationSheet(server, selected, remote, failure?.takeIf { it.first == selected.id }?.second, onDownload = { download(selected) }, onRead = { file -> selectedId = null; onOpenBook(file) })
            }
        }
    }) {
        LazyColumn(state = list, contentPadding = PaddingValues(start = GlassTokens.Gutter, end = GlassTokens.Gutter, top = top + SegmentedGroupGap, bottom = bars.calculateBottomPadding() + 24.dp)) {
            when (val s = shown) {
                null -> if (searching) item(key = "hint") { QuietCard(stringResource(R.string.search_library_hint), listItemMotion()) }
                Load.Loading -> item(key = "loading") { Box(listItemMotion().fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.Center) { LoadingIndicator() } }
                is Load.Failed -> item(key = "failed") {
                    QuietCard(if (s.error is SearchUnavailable) stringResource(R.string.search_unavailable) else errorText(s.error), listItemMotion()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { if (searching) searchRetry++ else reload++ }, shapes = ButtonDefaults.shapes(), Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.retry)) }
                            if (s.error is RemoteError.Unauthorized) TextButton(onClick = onEditServer, shapes = ButtonDefaults.shapes(), Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.edit_library)) }
                        }
                    }
                }
                is Load.Loaded -> {
                    if (s.first.isEmpty) item(key = "empty") { QuietCard(if (searching) stringResource(R.string.search_none, query.trim()) else stringResource(R.string.catalog_empty), listItemMotion()) }
                    sections.forEachIndexed { i, section ->
                        section(section, first = i == 0, server, remote, downloadedVersion, onFolder = ::push, onBook = { selectedId = it.id })
                    }
                    if (s.loadingMore) item(key = "more-loading") { Box(listItemMotion().fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { LoadingIndicator() } }
                    if (s.moreFailed) item(key = "more-failed") {
                        Box(listItemMotion().fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                            TextButton(onClick = { updateShown(s.copy(moreFailed = false)); scope.launch { list.scrollToItem(maxOf(0, list.layoutInfo.totalItemsCount - 6)) } }, shapes = ButtonDefaults.shapes(), Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.retry)) }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.section(
    section: FeedSection, first: Boolean, server: Server, remote: RemoteLibrary, downloadedVersion: Int,
    onFolder: (String) -> Unit, onBook: (Publication) -> Unit,
) {
    if (section.title != null) item(key = "title:${section.title}") {
        if (first) Text(section.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = listItemMotion().fillMaxWidth().padding(start = 16.dp, bottom = 8.dp))
        else SegmentedSectionLabel(section.title, listItemMotion())
    }
    val nav = section.navigation
    val pubs = section.publications
    val more = section.more
    // "See all" closes the section's last group: the books, or the folders when there are no books.
    val navCount = nav.size + if (more != null && pubs.isEmpty()) 1 else 0
    itemsIndexed(nav, key = { i, n -> "nav:${section.title}:$i:${n.href}" }) { i, entry ->
        val supporting = entry.summary ?: entry.count?.let { pluralStringResource(R.plurals.items, it, it) }
        SegmentedRow(
            i, navCount, entry.title, modifier = listItemMotion(), supporting = supporting, icon = Icons.Outlined.Folder,
            rowModifier = Modifier.clickable(role = Role.Button, onClickLabel = stringResource(R.string.open_folder, entry.title)) { onFolder(entry.href) },
            trailing = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.padding(end = 8.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        )
    }
    if (nav.isNotEmpty() && pubs.isNotEmpty()) item(key = "gap:${section.title}") { Box(listItemMotion().height(12.dp)) }
    val count = if (pubs.isEmpty()) navCount else pubs.size + if (more != null) 1 else 0
    // Editions listed side by side under one title get their file's name so they can be told apart.
    val repeated = pubs.groupingBy { it.title }.eachCount().filterValues { it > 1 }.keys
    itemsIndexed(pubs, key = { i, p -> "pub:${section.title}:$i:${p.id}" }) { i, publication ->
        val edition = if (publication.title in repeated) (publication.epub ?: publication.acquisitions.firstOrNull())?.title else null
        PublicationRow(server, publication, remote, i, count, downloadedVersion, edition, listItemMotion()) { onBook(publication) }
    }
    if (more != null) item(key = "more:${section.title}") {
        SegmentedRow(
            count - 1, count, stringResource(R.string.see_all), modifier = listItemMotion(),
            rowModifier = Modifier.clickable(role = Role.Button) { onFolder(more) },
            trailing = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.padding(end = 8.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        )
    }
}

@Composable
private fun PublicationRow(server: Server, publication: Publication, remote: RemoteLibrary, index: Int, count: Int, downloadedVersion: Int, edition: String?, modifier: Modifier, onClick: () -> Unit) {
    val download = remote.downloads[remote.key(server, publication)]
    val onDevice = remember(publication.id, downloadedVersion) { remote.downloaded(server, publication) != null }
    val status = when {
        download != null -> RowStatus.Downloading
        onDevice -> RowStatus.OnDevice
        publication.epub == null -> RowStatus.NoEpub
        else -> RowStatus.None
    }
    Surface(modifier.fillMaxWidth().padding(top = if (index == 0) 0.dp else 2.dp), color = MaterialTheme.colorScheme.surfaceContainer, shape = segmentedRowShape(index, count)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 104.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            RemoteCover(server, publication.thumbnail ?: publication.cover, remote, 52.dp, 78.dp)
            Column(Modifier.weight(1f)) {
                Text(publication.title, style = MaterialTheme.typography.bodyLarge, maxLines = if (LocalDensity.current.fontScale >= LargeFontScale) 3 else 2, overflow = TextOverflow.Ellipsis)
                if (publication.authors.isNotEmpty()) Text(publication.authors.joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (edition != null) Text(edition, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                // The progress bar gives way to "On this device" with a crossfade as the download lands.
                AnimatedContent(status, transitionSpec = crossfadeTransition(), label = "row status") { shown ->
                    when (shown) {
                        RowStatus.Downloading -> DownloadProgress(download?.progress ?: 1f, Modifier.padding(top = 10.dp))
                        RowStatus.OnDevice -> Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.CheckCircle, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(stringResource(R.string.downloaded), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        RowStatus.NoEpub -> Text(stringResource(R.string.no_epub), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        RowStatus.None -> Box(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

/** The book's cover, title, authors and summary, with the one action that fits: download, cancel, or read. */
@Composable
private fun PublicationSheet(server: Server, publication: Publication, remote: RemoteLibrary, failure: String?, onDownload: () -> Unit, onRead: (File) -> Unit) {
    val download = remote.downloads[remote.key(server, publication)]
    val file = remember(publication.id) { remote.downloaded(server, publication) }
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        RemoteCover(server, publication.cover ?: publication.thumbnail, remote, 96.dp, 144.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(publication.title, style = MaterialTheme.typography.titleLarge)
            if (publication.authors.isNotEmpty()) Text(publication.authors.joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            publication.epub?.title?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val action = when {
            file != null -> SheetAction.Read
            download != null -> SheetAction.Downloading
            publication.epub != null -> SheetAction.Download
            else -> SheetAction.Unavailable
        }
        // Download turns into the progress row and back (on cancel) with a crossfade while the space resizes.
        AnimatedContent(action, transitionSpec = crossfadeTransition(), label = "sheet action") { shown -> when (shown) {
            SheetAction.Read -> Button(onClick = { file?.let(onRead) }, shapes = ButtonDefaults.shapes(), Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.read_now)) }
            SheetAction.Downloading -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val p = download?.progress
                DownloadProgress(p ?: if (download == null) 1f else null)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (p != null) stringResource(R.string.downloading_percent, (p * 100).toInt()) else stringResource(R.string.downloading),
                        Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { remote.cancel(server, publication) }, shapes = ButtonDefaults.shapes(), Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel_download)) }
                }
            }
            SheetAction.Download -> Button(onClick = onDownload, shapes = ButtonDefaults.shapes(), Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.download_and_read)) }
            SheetAction.Unavailable -> {
                val formats = publication.acquisitions.mapNotNull { it.format }.distinct()
                Text(
                    if (formats.isEmpty()) stringResource(R.string.no_epub) else stringResource(R.string.no_epub_formats, formats.joinToString(", ")),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } }
        if (failure != null && action == SheetAction.Download) Text(failure, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        val summary = remember(publication.summary) { publication.summary?.let(Opds::plainText)?.takeIf { it.isNotBlank() } }
        if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun RemoteCover(server: Server, url: String?, remote: RemoteLibrary, width: Dp, height: Dp) {
    val heightPx = with(LocalDensity.current) { height.roundToPx() }
    val image by produceState<ImageBitmap?>(url?.let(remote::cachedCover), url) {
        if (url != null && value == null) value = remote.cover(server, url, heightPx)
    }
    Box(Modifier.width(width).height(height).clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        // A cover fetched from the server fades in over the placeholder; one already cached shows at once.
        Crossfade(image, Modifier.matchParentSize(), animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(), label = "cover") { bitmap ->
            // Sized to the frame: an image that only matched its parent would size a parent sized by nothing.
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (bitmap != null) Image(bitmap, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Icon(Icons.AutoMirrored.Outlined.MenuBook, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun QuietCard(text: String, modifier: Modifier = Modifier, actions: (@Composable () -> Unit)? = null) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = if (actions != null) 12.dp else 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            actions?.invoke()
        }
    }
}

private enum class RowStatus { Downloading, OnDevice, NoEpub, None }

private enum class SheetAction { Read, Downloading, Download, Unavailable }

/** Download progress; the bar eases toward each new value instead of jumping. Null while the size is unknown. */
@Composable
private fun DownloadProgress(progress: Float?, modifier: Modifier = Modifier) {
    if (progress == null) LinearProgressIndicator(modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
    else {
        val eased by animateFloatAsState(progress, ProgressIndicatorDefaults.ProgressAnimationSpec, label = "download")
        LinearProgressIndicator(progress = { eased }, modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
    }
}
