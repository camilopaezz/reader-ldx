package co.camilo.readerldx.reader

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.speech.tts.TextToSpeech
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ManageSearch
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import co.camilo.readerldx.R
import co.camilo.readerldx.book.Wikipedia
import co.camilo.readerldx.render.ReaderFonts
import co.camilo.readerldx.ui.common.SegmentedRow
import co.camilo.readerldx.ui.common.SegmentedSectionLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** The selection as a look-up query: one line, without the punctuation that clings to a word. */
internal fun lookUpQuery(text: String): String =
    text.replace(Regex("\\s+"), " ").trim().trim { !it.isLetterOrDigit() }.take(120)

/**
 * The Look up sheet: the selection spoken aloud, its Wikipedia summary (when the reader opted in), the
 * installed dictionary apps, and searches in the book and on the web. Dictionaries and translation of our
 * own come later; until then the installed apps stand in through Android's process-text intent.
 */
@Composable
fun ColumnScope.LookUpSheet(controller: ReaderController, onSearchBook: (String) -> Unit) {
    val context = LocalContext.current
    val query by produceState("", controller.selection) { value = lookUpQuery(controller.selectedText()) }
    if (query.isEmpty()) return
    val locale = remember(controller.book.content.locale) {
        controller.book.content.locale?.firstOrNull()?.toLanguageTag()?.let(Locale::forLanguageTag)
    }

    // The word, with a button that reads it in the book's language.
    val speaker = rememberSpeaker(locale)
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (speaker.ready) IconButton(onClick = { speaker.speak(query) }) {
            Icon(Icons.AutoMirrored.Outlined.VolumeUp, stringResource(R.string.speak))
        }
        Text(
            query, Modifier.padding(end = if (speaker.ready) 48.dp else 0.dp).weight(1f, fill = false),
            style = MaterialTheme.typography.titleLarge.copy(fontFamily = ReaderFonts.family(controller.style.font)),
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }

    if (controller.settings.wikipedia) WikipediaCard(query, Wikipedia.wiki(locale?.language))

    DictionaryApps(query)

    SegmentedSectionLabel(stringResource(R.string.look_up_search))
    SegmentedRow(
        0, 2, stringResource(R.string.search_in_book), icon = Icons.AutoMirrored.Outlined.ManageSearch,
        rowModifier = Modifier.clickable(role = Role.Button) { onSearchBook(query) },
        trailing = { Chevron() },
    )
    SegmentedRow(
        1, 2, stringResource(R.string.search_web), icon = Icons.Outlined.TravelExplore,
        rowModifier = Modifier.clickable(role = Role.Button) { searchWeb(context, query) },
        trailing = { Chevron() },
    )
}

@Composable
private fun Chevron() = Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.padding(end = 8.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WikipediaCard(query: String, lang: String) {
    val context = LocalContext.current
    var attempt by remember(query) { mutableIntStateOf(0) }
    var expanded by remember(query) { mutableStateOf(false) }
    val result by produceState<Wikipedia.Result?>(null, query, lang, attempt) { value = null; value = Wikipedia.summary(lang, query) }

    SegmentedSectionLabel(stringResource(R.string.wikipedia))
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()).padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 8.dp)) {
            val bodyEnd = Modifier.padding(end = 8.dp)
            when (val r = result) {
                null -> Row(Modifier.heightIn(min = 48.dp).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    LoadingIndicator(Modifier.size(32.dp))
                    Text(stringResource(R.string.wikipedia_loading), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is Wikipedia.Result.Found -> {
                    val s = r.summary
                    if (!s.title.equals(query, ignoreCase = true)) {
                        Text(s.title, bodyEnd.padding(bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
                    }
                    // Long extracts fold to six lines; a tap unfolds them.
                    Text(
                        s.extract, bodyEnd.clickable(role = Role.Button, onClickLabel = stringResource(if (expanded) R.string.collapse else R.string.expand)) { expanded = !expanded },
                        style = MaterialTheme.typography.bodyLarge, maxLines = if (expanded) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(R.string.wikipedia_license), bodyEnd.padding(top = 12.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CardAction(stringResource(R.string.wikipedia_read)) { openUrl(context, s.url) }
                }
                Wikipedia.Result.NotFound -> {
                    Text(stringResource(R.string.wikipedia_none, query), bodyEnd, style = MaterialTheme.typography.bodyLarge)
                    CardAction(stringResource(R.string.wikipedia_search)) { openUrl(context, Wikipedia.searchUrl(lang, query)) }
                }
                Wikipedia.Result.Offline -> {
                    Text(stringResource(R.string.wikipedia_offline), bodyEnd, style = MaterialTheme.typography.bodyLarge)
                    CardAction(stringResource(R.string.retry)) { attempt++ }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.CardAction(label: String, onClick: () -> Unit) {
    TextButton(onClick, Modifier.align(Alignment.End).heightIn(min = 48.dp)) { Text(label) }
}

private class DictionaryApp(val label: String, val icon: ImageBitmap?, val packageName: String, val activity: String)

/** Installed apps that offer an action on selected text (dictionaries, translators), each a row that opens it. */
@Composable
private fun DictionaryApps(query: String) {
    val context = LocalContext.current
    val apps by produceState<List<DictionaryApp>?>(null) {
        value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val size = (24 * context.resources.displayMetrics.density).toInt()
            pm.queryIntentActivities(processText(""), 0)
                .filter { it.activityInfo.packageName != context.packageName }
                .map { info ->
                    DictionaryApp(
                        info.loadLabel(pm).toString(),
                        runCatching { info.loadIcon(pm).toBitmap(size, size).asImageBitmap() }.getOrNull(),
                        info.activityInfo.packageName, info.activityInfo.name,
                    )
                }
                .sortedBy { it.label.lowercase() }
        }
    }
    val list = apps ?: return
    SegmentedSectionLabel(stringResource(R.string.dictionaries))
    if (list.isEmpty()) {
        SegmentedRow(0, 1, stringResource(R.string.no_dictionary), titleStyle = MaterialTheme.typography.bodyMedium)
        return
    }
    list.forEachIndexed { i, app ->
        SegmentedRow(
            i, list.size, app.label,
            rowModifier = Modifier.clickable(role = Role.Button) {
                runCatching { context.startActivity(processText(query).setClassName(app.packageName, app.activity)) }
            },
            leading = app.icon?.let { icon -> { Image(icon, null, Modifier.size(24.dp)) } },
            trailing = { Chevron() },
        )
    }
}

private fun processText(text: String) = Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
    .putExtra(Intent.EXTRA_PROCESS_TEXT, text).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)

private fun searchWeb(context: Context, query: String) {
    val search = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)
    runCatching { context.startActivity(search) }.onFailure {
        openUrl(context, "https://duckduckgo.com/?q=" + Uri.encode(query))
    }
}

private fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

/** Text-to-speech in [locale], ready once the engine has started; released when the sheet closes. */
private class Speaker(context: Context, locale: Locale?) {
    var ready by mutableStateOf(false)
        private set
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            val engine = tts ?: return@TextToSpeech
            if (status != TextToSpeech.SUCCESS) return@TextToSpeech
            // No voice for the book's language: no button, rather than reading it in another language.
            if (locale != null && engine.setLanguage(locale) < TextToSpeech.LANG_AVAILABLE) return@TextToSpeech
            ready = true
        }
    }

    fun speak(text: String) { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "lookup") }

    fun release() { tts?.shutdown(); tts = null; ready = false }
}

@Composable
private fun rememberSpeaker(locale: Locale?): Speaker {
    val context = LocalContext.current
    val speaker = remember(locale) { Speaker(context, locale) }
    DisposableEffect(speaker) { onDispose { speaker.release() } }
    return speaker
}
