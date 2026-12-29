package co.camilo.readerldx.reader

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.speech.tts.TextToSpeech
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ManageSearch
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.produceState
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.ButtonDefaults
import co.camilo.readerldx.ui.common.GlassSheet
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.ui.unit.dp
import co.camilo.readerldx.R
import co.camilo.readerldx.book.Settings
import co.camilo.readerldx.book.Wikipedia
import co.camilo.readerldx.dictionary.DefinitionLine
import co.camilo.readerldx.dictionary.DictionaryResult
import co.camilo.readerldx.dictionary.dictionaryTitle
import co.camilo.readerldx.dictionary.LineKind
import co.camilo.readerldx.dictionary.definitions
import co.camilo.readerldx.dictionary.previewSize
import co.camilo.readerldx.render.ReaderFonts
import co.camilo.readerldx.ui.common.LocalSheetExpanded
import co.camilo.readerldx.ui.common.SegmentedRow
import co.camilo.readerldx.ui.common.conceal
import co.camilo.readerldx.ui.common.crossfadeTransition
import co.camilo.readerldx.ui.common.reveal
import java.util.Locale
import kotlin.concurrent.thread

/** The selection as a look-up query: one line, without the punctuation that clings to a word. */
internal fun lookUpQuery(text: String): String =
    text.replace(Regex("\\s+"), " ").trim().trim { !it.isLetterOrDigit() }.take(120)

/** Whether [text] is one word, inner hyphens and apostrophes included, give or take the punctuation around it. */
internal fun isSingleWord(text: String): Boolean {
    val query = lookUpQuery(text)
    return query.any(Char::isLetter) && query.all { it.isLetterOrDigit() || it in "'’-" }
}

/** How much of the screen the sheet opens to: enough for a definition, with the menu and the text still above it. */
internal const val LookUpPeek = .4f

/** Offline definitions precede the optional Wikipedia summary and the assistant and search actions. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BoxScope.LookUpSheet(controller: ReaderController, onDictionary: (String, String) -> Unit, onSearchBook: (String) -> Unit) {
    val visible = controller.sheet == ReaderSheet.LookUp
    // Kept while the sheet slides away, so its title doesn't blank out on the way.
    var selection by remember { mutableStateOf("") }
    LaunchedEffect(visible, controller.selection) { if (visible) selection = controller.selectedText() }
    val query = remember(selection) { lookUpQuery(selection) }
    val locale = remember(controller.book.content.locale) {
        controller.book.content.locale?.firstOrNull()?.toLanguageTag()?.let(Locale::forLanguageTag)
    }
    // The voice starts with the first look-up, not with the book, and then lasts as long as the reader.
    var voiced by remember { mutableStateOf(false) }
    if (visible && !voiced) SideEffect { voiced = true }
    val speaker = if (voiced) rememberSpeaker(locale) else null
    GlassSheet(
        visible, { controller.sheet = ReaderSheet.None }, stringResource(R.string.close), peekFraction = LookUpPeek, modal = false,
        topBar = { LookUpHeader(query, speaker, controller) },
    ) {
        if (query.isNotEmpty()) LookUpBody(controller, selection, query, locale, onDictionary, onSearchBook)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LookUpHeader(query: String, speaker: Speaker?, controller: ReaderController) {
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val spatial = MaterialTheme.motionScheme.fastSpatialSpec<Float>()

    val wordStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = ReaderFonts.family(controller.style.font))
    // One line: the speaker centers on the lowercase letters (half an x-height above the baseline), not on
    // the line box that accents and descenders stretch. Two lines: it centers on the block.
    var oneLine by remember(query) { mutableStateOf(true) }
    val xHalf = with(LocalDensity.current) { (wordStyle.fontSize * .23f).roundToPx() }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(48.dp).then(if (oneLine) Modifier.alignBy { it.measuredHeight / 2 + xHalf } else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            // Qualified: inside the Row, the RowScope overload would be picked and can't be called from a Box.
            androidx.compose.animation.AnimatedVisibility(speaker?.ready == true, enter = fadeIn(effects) + scaleIn(spatial, initialScale = .6f), exit = fadeOut(effects)) {
                IconButton(onClick = { speaker?.speak(query) }, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.AutoMirrored.Outlined.VolumeUp, stringResource(R.string.speak))
                }
            }
        }
        Text(
            query, Modifier.semantics { heading() }.weight(1f, fill = false).then(if (oneLine) Modifier.alignBy(FirstBaseline) else Modifier),
            style = wordStyle, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            onTextLayout = { oneLine = it.lineCount == 1 },
        )
        Spacer(Modifier.size(48.dp))
    }
}

@Composable
private fun ColumnScope.LookUpBody(controller: ReaderController, selection: String, query: String, locale: Locale?, onDictionary: (String, String) -> Unit, onSearchBook: (String) -> Unit) {
    val context = LocalContext.current
    DictionaryCards(controller, selection, query, locale?.language, onDictionary)
    if (controller.settings.wikipedia) {
        WikipediaCard(query, Wikipedia.wiki(locale?.language))
        Spacer(Modifier.height(12.dp))
    }

    // One row asks the reader's AI app about the selection; a long press asks another app just this once.
    val ai = askAiRows(controller, query, after = 2)
    val count = ai + 2
    SegmentedRow(
        ai, count, stringResource(R.string.search_in_book), icon = Icons.AutoMirrored.Outlined.ManageSearch,
        rowModifier = Modifier.clickable(role = Role.Button) { onSearchBook(query) },
        trailing = { Chevron() }, minHeight = 48.dp,
    )
    SegmentedRow(
        ai + 1, count, stringResource(R.string.search_web), icon = Icons.Outlined.TravelExplore,
        rowModifier = Modifier.clickable(role = Role.Button) { searchWeb(context, query) },
        trailing = { Chevron() }, minHeight = 48.dp,
    )
}

/** A row's chevron; [turned] points it up, for a row that has unfolded. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Chevron(turned: Boolean = false, description: String? = null) {
    val angle by animateFloatAsState(if (turned) -90f else 0f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "chevron")
    Icon(
        Icons.AutoMirrored.Outlined.KeyboardArrowRight, description, Modifier.padding(end = 8.dp).rotate(angle),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun DictionaryCards(controller: ReaderController, selection: String, query: String, language: String?, onDictionary: (String, String) -> Unit) {
    val store = controller.settings.dictionaries
    val dictionaries by store.installed.collectAsState()
    if (dictionaries.none { it.enabled }) {
        TextButton({ onDictionary("", query) }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.open_dictionary)) }
        return
    }
    val entries by produceState<List<DictionaryResult>?>(null, dictionaries, selection, language) {
        value = null
        val results = definitions(dictionaries, selection, query, language)
        value = results
        if (controller.lookupPending && controller.sheet == ReaderSheet.LookUp) {
            controller.lookupPending = false
            results.firstOrNull { !it.lines.isNullOrEmpty() }?.let { match ->
                val source = dictionaries.first { it.dictionary.name == match.name }
                store.history.record(source.id, match.word)
            }
        }
    }
    // The card fades in over "Looking up" as the sheet grows around it; a new selection fades the next one in.
    AnimatedContent(
        entries, contentKey = { it?.let { m -> if (m.isEmpty()) "none" else selection } },
        transitionSpec = crossfadeTransition(), label = "definitions",
    ) { matches -> Column {
        when {
            matches == null -> Text(stringResource(R.string.looking_up), style = MaterialTheme.typography.bodyMedium)
            matches.isEmpty() -> {
                Text(
                    stringResource(R.string.no_definition), Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton({ onDictionary(dictionaries.first { it.enabled }.dictionary.name, query) }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.open_dictionary))
                }
            }
            else -> {
                // One card: the first dictionary that answered, with the others folded inside it.
                val primary = matches.indexOfFirst { it.lines != null }.coerceAtLeast(0)
                DictionaryCard(matches[primary], matches.filterIndexed { i, _ -> i != primary }, selection, onDictionary)
            }
        }
    } }
    Spacer(Modifier.height(12.dp))
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DictionaryCard(result: DictionaryResult, others: List<DictionaryResult>, selection: String, onDictionary: (String, String) -> Unit) {
    val (name, lines) = result
    var expanded by remember(selection, name, result.baseForm) { mutableStateOf(false) }
    var clipped by remember(selection, name, result.baseForm) { mutableStateOf(false) }
    val visible = lines?.previewSize() ?: 0
    val canToggle = others.isNotEmpty() || lines != null && (clipped || visible < lines.size)
    val toggle = if (canToggle) Modifier.clickable(
        role = Role.Button, onClickLabel = stringResource(if (expanded) R.string.collapse else R.string.expand),
    ) { expanded = !expanded } else Modifier
    val onOpen = { onDictionary(name, result.word) }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Column {
            // The header is a 48 dp row, so the card's top padding is shorter to keep the name 16 dp in.
            // Its size animates as the preview unfolds; the other dictionaries unfold below it on their own.
            Column(toggle.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)) {
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    DictionaryLabel(result, Modifier.weight(1f))
                    OpenDictionaryButton(onOpen)
                    if (canToggle) Chevron(turned = expanded)
                }
                if (lines == null) {
                    Text(stringResource(R.string.definition_failed), style = MaterialTheme.typography.bodyMedium)
                } else {
                    repeat(if (expanded) lines.size else visible) { i ->
                        val lastPreview = i == visible - 1
                        DefinitionRow(lines[i], limitLines = lastPreview && !expanded) { if (lastPreview) clipped = it }
                    }
                }
            }
            // The other dictionaries only appear once the card is open, each folded to its name.
            AnimatedVisibility(expanded && others.isNotEmpty(), enter = reveal(), exit = conceal()) {
                Column(Modifier.padding(bottom = 8.dp)) {
                    others.forEach { other ->
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        NestedDictionary(other, selection) { onDictionary(other.name, other.word) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DictionaryLabel(result: DictionaryResult, modifier: Modifier = Modifier) {
    // The base form stays visible; a long dictionary name gives way first.
    val label = MaterialTheme.typography.titleSmall
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier) {
        Text(dictionaryTitle(result.name), Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = label, color = color)
        result.baseForm?.let { Text(" · $it", maxLines = 1, style = label, color = color) }
    }
}

@Composable
private fun NestedDictionary(result: DictionaryResult, selection: String, onOpen: () -> Unit) {
    var open by remember(selection, result.name, result.baseForm) { mutableStateOf(false) }
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(
                role = Role.Button, onClickLabel = stringResource(if (open) R.string.collapse else R.string.expand),
            ) { open = !open }.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DictionaryLabel(result, Modifier.weight(1f))
            OpenDictionaryButton(onOpen)
            Chevron(turned = open)
        }
        AnimatedVisibility(open, enter = reveal(), exit = conceal()) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
                val lines = result.lines
                if (lines == null) Text(stringResource(R.string.definition_failed), style = MaterialTheme.typography.bodyMedium)
                else lines.forEach { DefinitionRow(it) }
            }
        }
    }
}

@Composable
private fun OpenDictionaryButton(onOpen: () -> Unit) {
    // A short action beside the name, like the Wikipedia card's, so the definition starts right under the header.
    val description = stringResource(R.string.open_dictionary)
    TextButton(onOpen, shapes = ButtonDefaults.shapes(), Modifier.semantics { contentDescription = description }) { Text(stringResource(R.string.open)) }
}

@Composable
internal fun DefinitionRow(line: DefinitionLine, limitLines: Boolean = false, onOverflow: (Boolean) -> Unit = {}) {
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    val style = when (line.kind) {
        LineKind.Heading -> type.titleMedium
        LineKind.Meaning -> type.bodyLarge
        else -> type.bodyMedium
    }
    val color = when (line.kind) {
        LineKind.Heading -> colors.primary
        LineKind.Pronunciation, LineKind.Forms, LineKind.Detail -> colors.onSurfaceVariant
        else -> colors.onSurface
    }
    val gap = when (line.kind) {
        LineKind.Heading -> 14.dp
        LineKind.Pronunciation, LineKind.Forms, LineKind.Detail -> 4.dp
        else -> 8.dp
    }
    Row(Modifier.fillMaxWidth().padding(top = gap, start = if (line.kind == LineKind.Detail) 24.dp else 0.dp)) {
        line.marker?.let { marker ->
            Text(marker, Modifier.alignByBaseline().padding(end = 8.dp), style = type.labelLarge, color = colors.primary)
        }
        Text(
            line.text, Modifier.weight(1f).alignByBaseline(), style = style, color = color,
            maxLines = if (limitLines) 4 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
            onTextLayout = { onOverflow(it.hasVisualOverflow || it.lineCount > 4) },
        )
    }
}

/** "Wikipedia" and the card's one action share the top line; the summary folds to four lines. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WikipediaCard(query: String, lang: String) {
    val context = LocalContext.current
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val arrive = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val loading = stringResource(R.string.wikipedia_loading)
    var attempt by remember(query) { mutableIntStateOf(0) }
    var expanded by remember(query) { mutableStateOf(false) }
    // Swiping the sheet up unfolds the whole summary too.
    val sheetExpanded = LocalSheetExpanded.current
    val result by produceState<Wikipedia.Result?>(null, query, lang, attempt) { value = null; value = Wikipedia.summary(lang, query) }

    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Column(Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()).padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
            val label = when (result) {
                is Wikipedia.Result.Found -> stringResource(R.string.wikipedia_read)
                Wikipedia.Result.NotFound -> stringResource(R.string.wikipedia_search)
                is Wikipedia.Result.Offline -> stringResource(R.string.retry)
                null -> null
            }
            val action: () -> Unit = {
                when (val r = result) {
                    is Wikipedia.Result.Found -> openUrl(context, r.summary.url)
                    Wikipedia.Result.NotFound -> openUrl(context, Wikipedia.searchUrl(lang, query))
                    is Wikipedia.Result.Offline -> attempt++
                    null -> Unit
                }
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.wikipedia), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AnimatedContent(label, transitionSpec = { fadeIn(effects) togetherWith fadeOut(effects) }, label = "wikipedia action") { l ->
                    if (l != null) TextButton(action, shapes = ButtonDefaults.shapes(), Modifier.offset(x = 12.dp)) { Text(l) }
                    else LoadingIndicator(Modifier.size(24.dp).semantics { contentDescription = loading })
                }
            }
            // The summary fades in as it arrives; the card's size animates around it.
            AnimatedContent(
                result, contentKey = { it?.let { r -> r::class } },
                transitionSpec = { fadeIn(arrive) togetherWith fadeOut(effects) using null },
                label = "wikipedia",
            ) { shown -> Column { when (val r = shown) {
                null -> Unit
                is Wikipedia.Result.Found -> {
                    val s = r.summary
                    if (!s.title.equals(query, ignoreCase = true)) {
                        Text(s.title, Modifier.padding(bottom = 2.dp), style = MaterialTheme.typography.titleMedium)
                    }
                    // A tap unfolds the rest.
                    Text(
                        s.extract, Modifier.clickable(role = Role.Button, onClickLabel = stringResource(if (expanded) R.string.collapse else R.string.expand)) { expanded = !expanded },
                        style = MaterialTheme.typography.bodyMedium, maxLines = if (expanded || sheetExpanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(R.string.wikipedia_license), Modifier.padding(top = 6.dp),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Wikipedia.Result.NotFound -> Text(stringResource(R.string.wikipedia_none, query), style = MaterialTheme.typography.bodyMedium)
                is Wikipedia.Result.Offline -> {
                    Text(stringResource(R.string.wikipedia_offline), style = MaterialTheme.typography.bodyMedium)
                    Text(r.reason, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            } } }
        }
    }
}

/**
 * The Ask AI row, first in the sheet's group, followed by [after] more rows. Tapping it asks the default
 * app; with no default yet (or "Choose each time"), and on a long press, it unfolds in place into the
 * installed apps and the share sheet. Returns how many rows it drew.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun askAiRows(controller: ReaderController, query: String, after: Int): Int {
    val context = LocalContext.current
    val settings = controller.settings
    val loaded = rememberAiApps()
    val apps = loaded.orEmpty()
    val default = apps.firstOrNull { it.packageName == settings.askAi }
    val paragraph by produceState<Triple<String, Int, Int>?>(null, controller.selection) { value = controller.selectionParagraph() }
    // null: folded; true: picking for this question only; false: the pick becomes the default.
    var picking by remember(controller.selection) { mutableStateOf<Boolean?>(null) }

    val book = controller.book.book
    val source = book.author?.let { stringResource(R.string.ask_ai_book_by, book.title, it) } ?: stringResource(R.string.ask_ai_book, book.title)
    val passage = paragraph?.let { (text, s, e) -> passageAround(text, s, e) }.orEmpty()
    val prompt = if (passage.isNotEmpty() && query.length < 60 && passage.length > query.length + 20)
        stringResource(R.string.ask_ai_word_prompt, query, source, passage)
    else stringResource(R.string.ask_ai_passage_prompt, source, passage.ifEmpty { query })

    val open = picking != null
    val rows = if (open) apps.size + 2 else 1
    val count = rows + after
    SegmentedRow(
        0, count,
        when (picking) {
            null -> default?.label ?: stringResource(R.string.ask_ai)
            true -> stringResource(R.string.ask_ai_once)
            false -> stringResource(R.string.ask_ai_choose)
        },
        icon = if (default == null || open) Icons.Outlined.AutoAwesome else null,
        titleStyle = if (open) MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurfaceVariant) else MaterialTheme.typography.bodyLarge,
        rowModifier = Modifier.combinedClickable(
            role = Role.Button, onLongClickLabel = stringResource(R.string.ask_ai_once),
            onLongClick = { if (loaded == null) Unit else if (apps.isEmpty()) askAi(context, null, prompt) else picking = true },
        ) {
            when {
                loaded == null -> Unit // still listing the apps; a tap now would wrongly fall to the share sheet
                open -> picking = null
                default != null -> askAi(context, default, prompt)
                apps.isEmpty() -> askAi(context, null, prompt)
                // No default yet, or "Choose each time" in Settings.
                else -> picking = settings.askAi == Settings.AskEachTime
            }
        },
        leading = if (open) null else default?.let { { AiIcon(it) } },
        trailing = { Chevron(turned = open, description = if (open) stringResource(R.string.collapse) else null) },
        minHeight = 48.dp,
    )
    // The apps unfold under the row and fold back into it.
    AnimatedVisibility(
        open,
        enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec(), expandFrom = Alignment.Top) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
        exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec(), shrinkTowards = Alignment.Top) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
    ) { Column {
        val pick = { app: AiApp? ->
            if (picking == false && app != null) settings.updateAskAi(app.packageName)
            picking = null
            askAi(context, app, prompt)
        }
        apps.forEachIndexed { i, app ->
            SegmentedRow(
                1 + i, count, app.label,
                rowModifier = Modifier.clickable(role = Role.Button) { pick(app) },
                leading = { AiIcon(app) },
                trailing = if (app.packageName == settings.askAi) ({ Icon(Icons.Outlined.Check, null, Modifier.padding(end = 8.dp), tint = MaterialTheme.colorScheme.primary) }) else null,
                minHeight = 48.dp,
            )
        }
        SegmentedRow(
            apps.size + 1, count, stringResource(R.string.ask_ai_other), icon = Icons.Outlined.Apps,
            rowModifier = Modifier.clickable(role = Role.Button) { pick(null) }, minHeight = 48.dp,
        )
    } }
    return rows
}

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
    @Volatile private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            val engine = tts ?: return@TextToSpeech
            if (status != TextToSpeech.SUCCESS) return@TextToSpeech
            // Picking the voice is a call into the speech service: off the main thread, which is busy
            // animating the sheet in. No voice for the book's language: no button, rather than reading it
            // in another language.
            thread(name = "lookup-tts") {
                val ok = locale == null || runCatching { engine.setLanguage(locale) >= TextToSpeech.LANG_AVAILABLE }.getOrDefault(false)
                if (ok && tts != null) ready = true
            }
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
