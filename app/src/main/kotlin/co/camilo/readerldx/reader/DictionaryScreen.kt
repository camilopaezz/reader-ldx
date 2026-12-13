package co.camilo.readerldx.reader

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import co.camilo.readerldx.R
import co.camilo.readerldx.dictionary.DefinitionLine
import co.camilo.readerldx.dictionary.dictionaryTitle
import co.camilo.readerldx.dictionary.DictionaryStore
import co.camilo.readerldx.dictionary.Neighborhood
import co.camilo.readerldx.dictionary.dictionaryKey
import co.camilo.readerldx.settings.DictionarySettings
import co.camilo.readerldx.ui.common.FloatingHeader
import co.camilo.readerldx.ui.common.FloatingSearchHeader
import co.camilo.readerldx.ui.common.LargeFontScale
import co.camilo.readerldx.ui.common.SegmentedRow
import co.camilo.readerldx.ui.common.SegmentedSectionLabel
import co.camilo.readerldx.ui.common.crossfadeTransition
import co.camilo.readerldx.ui.common.listItemMotion
import co.camilo.readerldx.ui.common.screenTransition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private data class Entry(val words: Neighborhood, val lines: List<DefinitionLine>)

/** Which way the headword moved: toward the next entry, the previous one, or neither (typed or picked). */
private enum class Step { Back, None, Forward }

@Composable
internal fun DictionaryScreen(store: DictionaryStore, initialName: String = "", initialWord: String = "", onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val installed by store.installed.collectAsState()
    val enabled = installed.filter { it.enabled }
    val history = store.history
    val recent by history.recent.collectAsState()
    var name by rememberSaveable { mutableStateOf(initialName) }
    var query by rememberSaveable { mutableStateOf(initialWord) }
    val dict = (enabled.find { it.dictionary.name == name } ?: enabled.firstOrNull())?.dictionary
    val back = Icons.AutoMirrored.Filled.ArrowBack
    val backLabel = stringResource(R.string.back)
    if (dict == null) {
        PaneList(header = { FloatingHeader(stringResource(R.string.dictionary), back, backLabel, onBack) }) {
            item {
                Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                    Text(stringResource(R.string.dictionary_setup), Modifier.padding(24.dp), style = MaterialTheme.typography.bodyMedium)
                }
                DictionarySettings(store)
            }
        }
        return
    }

    var confirmClear by rememberSaveable { mutableStateOf(false) }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(stringResource(R.string.clear_lookups_title)) },
        confirmButton = {
            TextButton({ history.clear(); confirmClear = false }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.clear_lookups)) }
        },
        dismissButton = { TextButton({ confirmClear = false }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.cancel)) } },
    )

    var typing by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf(Step.None) }
    val focus = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    fun open(word: String, toward: Step = Step.None) {
        step = toward
        typing = false
        manager.clearFocus()
        query = word
    }
    val term = remember(query) { dictionaryKey(query.replace(Regex("\\s+"), " ")) }
    val result by produceState<Result<Entry>?>(null, dict, term) {
        // The previous entry stays up while the next one loads, so typing never flashes "Looking up".
        if (term.isEmpty()) return@produceState
        // Only typing waits for the next key; a word opened from the book or a tap shows at once.
        if (typing) delay(100)
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val words = dict.headwords.nearby(term)
                Entry(words, words.exact?.let(dict::lookup).orEmpty())
            }
        }
        value = loaded
        val entry = loaded.getOrNull()
        if (entry != null && entry.lines.isNotEmpty()) {
            // A prefix can itself be a word. Give typing time to continue.
            if (typing) delay(500)
            history.record(dict.dir.name, term)
        }
    }
    Box(Modifier.imePadding()) {
        PaneList(resetKey = dict to term, header = {
            FloatingSearchHeader(query, { typing = true; step = Step.None; query = it }, stringResource(R.string.search_dictionary),
                back, backLabel, onBack, focusRequester = focus, clearLabel = stringResource(R.string.clear_search))
        }) {
            item(key = "dictionary") {
                if (enabled.size == 1) Text(dictionaryTitle(dict.name), Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else Box {
                    var expanded by remember { mutableStateOf(false) }
                    TextButton({ expanded = true }, shapes = ButtonDefaults.shapes()) {
                        Text(dictionaryTitle(dict.name), Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Default.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded, { expanded = false }) {
                        enabled.forEach { item ->
                            DropdownMenuItem(text = { Text(dictionaryTitle(item.dictionary.name)) }, onClick = {
                                name = item.dictionary.name
                                expanded = false
                            })
                        }
                    }
                }
            }
            if (term.isEmpty()) {
                val rows = recent.mapNotNull { lookup ->
                    enabled.find { it.id == lookup.dictionaryId }?.let { lookup to it.dictionary.name }
                }
                if (rows.isEmpty()) return@PaneList
                item(key = "recent") {
                    Row(listItemMotion().fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.recent_lookups), Modifier.weight(1f).semantics { heading() },
                            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton({ manager.clearFocus(); confirmClear = true }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.clear_lookups)) }
                    }
                }
                itemsIndexed(rows, key = { _, row -> "r:" + row.first.word }) { index, (lookup, source) ->
                    SegmentedRow(index, rows.size, lookup.word, listItemMotion(), supporting = dictionaryTitle(source).takeIf { enabled.size > 1 },
                        rowModifier = Modifier.clickable(role = Role.Button) { name = source; open(lookup.word) },
                        trailing = {
                            IconButton({ history.remove(lookup) }, shapes = IconButtonDefaults.shapes()) {
                                Icon(Icons.Outlined.Close, stringResource(R.string.remove_lookup, lookup.word))
                            }
                        })
                }
                return@PaneList
            }
            val entry = result?.getOrNull()
            if (entry == null) {
                item(key = "status") { Text(stringResource(if (result == null) R.string.looking_up else R.string.definition_failed), listItemMotion().padding(16.dp)) }
                return@PaneList
            }
            val words = entry.words
            val suggestions = if (words.exact == null) words.after.takeWhile { it.startsWith(term) } else emptyList()
            if (words.exact != null) {
                item(key = "entry") {
                    Surface(listItemMotion(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        // Stepping to a neighbor slides the entry the way the word moved; typing crossfades it.
                        AnimatedContent(entry, contentKey = { it.words.exact }, label = "entry",
                            transitionSpec = if (step == Step.None) crossfadeTransition() else screenTransition { step == Step.Forward }) { shown ->
                            HeadwordEntry(shown, ::open)
                        }
                    }
                }
            } else if (suggestions.isEmpty()) {
                item(key = "none") { Text(stringResource(R.string.no_entry), listItemMotion().padding(16.dp), style = MaterialTheme.typography.bodyMedium) }
            }
            val nearby = suggestions.ifEmpty { words.before + words.after }.distinct()
            if (nearby.isNotEmpty()) {
                item(key = "nearby") {
                    val label = if (suggestions.isNotEmpty()) R.string.dictionary_suggestions else R.string.nearby_words
                    Box(listItemMotion()) { SegmentedSectionLabel(stringResource(label)) }
                }
                itemsIndexed(nearby, key = { _, word -> "n:$word" }) { index, word ->
                    SegmentedRow(index, nearby.size, word, listItemMotion(), rowModifier = Modifier.clickable(role = Role.Button) { open(word) })
                }
            }
        }
    }
}

@Composable
private fun HeadwordEntry(entry: Entry, open: (String, Step) -> Unit) {
    val words = entry.words
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Text(words.exact.orEmpty(), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        val previous = words.before.lastOrNull()
        val next = words.after.firstOrNull()
        if (LocalDensity.current.fontScale >= LargeFontScale) {
            previous?.let { Neighbor(it, true, Modifier.fillMaxWidth(), open) }
            next?.let { Neighbor(it, false, Modifier.fillMaxWidth(), open) }
        } else Row(Modifier.fillMaxWidth()) {
            previous?.let { Neighbor(it, true, Modifier.weight(1f), open) }
            next?.let { Neighbor(it, false, Modifier.weight(1f), open) }
        }
        if (entry.lines.isEmpty()) Text(stringResource(R.string.definition_failed))
        entry.lines.forEach { DefinitionRow(it) }
    }
}

@Composable
private fun Neighbor(word: String, previous: Boolean, modifier: Modifier, open: (String, Step) -> Unit) {
    TextButton({ open(word, if (previous) Step.Back else Step.Forward) }, shapes = ButtonDefaults.shapes(), modifier) {
        if (previous) Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.previous_entry))
        Text(word, Modifier.weight(1f, fill = false))
        if (!previous) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.next_entry))
    }
}
