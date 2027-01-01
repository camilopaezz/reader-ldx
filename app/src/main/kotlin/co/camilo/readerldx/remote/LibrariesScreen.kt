package co.camilo.readerldx.remote

import androidx.activity.compose.BackHandler
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.outlined.Check
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import co.camilo.readerldx.ui.common.SegmentedSectionLabel
import co.camilo.readerldx.ui.common.SegmentedFieldRow
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import co.camilo.readerldx.R
import co.camilo.readerldx.ui.common.DockPrimaryButton
import co.camilo.readerldx.ui.common.FloatingHeader
import co.camilo.readerldx.ui.common.GlassScaffold
import co.camilo.readerldx.ui.common.GlassSheet
import co.camilo.readerldx.ui.common.GlassSnackbarHost
import co.camilo.readerldx.ui.common.GlassSurface
import co.camilo.readerldx.ui.common.Morph
import co.camilo.readerldx.ui.common.GlassTokens
import co.camilo.readerldx.ui.common.MenuAction
import co.camilo.readerldx.ui.common.OverflowMenu
import co.camilo.readerldx.ui.common.ScrollEdgeBand
import co.camilo.readerldx.ui.common.SegmentedGroupGap
import co.camilo.readerldx.ui.common.SegmentedRow
import co.camilo.readerldx.ui.common.conceal
import co.camilo.readerldx.ui.common.crossfadeTransition
import co.camilo.readerldx.ui.common.listItemMotion
import co.camilo.readerldx.ui.common.reveal
import co.camilo.readerldx.ui.common.floatingBottomPadding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Room the bottom dock takes, so the last row and the snackbar clear it. */
internal val DockClearance = 52.dp + 32.dp

/** A new server being added, as opposed to the id of one being edited. */
private const val NewServer = "new"

/** The reader's library servers: open one to browse it, add, edit or remove them. */
@Composable
fun LibrariesScreen(
    servers: ServerStore,
    remote: RemoteLibrary,
    snackbar: SnackbarHostState,
    onOpen: (Server) -> Unit,
    onBack: () -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = editing == null, onBack = onBack)
    BackHandler(enabled = editing != null) { editing = null }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val list = rememberLazyListState()
    val canScrollBack by remember { derivedStateOf { list.canScrollBackward } }
    val canScrollForward by remember { derivedStateOf { list.canScrollForward } }
    val bars = WindowInsets.systemBars.asPaddingValues()
    val top = bars.calculateTopPadding() + GlassTokens.HeaderTop + GlassTokens.HeaderHeight + GlassTokens.HeaderBottom

    // The editor's state, fresh for each server opened; it survives rotation.
    val form = rememberSaveable(editing, saver = ServerForm.Saver) { ServerForm(editing?.let(servers::get)) }
    val badAddress = stringResource(R.string.error_bad_address)
    val errorText = remoteErrorText()
    // A check still running when its editor closes or another opens is cancelled, so it can't save or close that one.
    val check = remember { object { var job: Job? = null } }
    DisposableEffect(editing) { onDispose { check.job?.cancel() } }

    /**
     * Checks that the address answers with a catalog, or is a Jellyfin, then saves. A server that wants a sign-in the form doesn't
     * show yet opens the sign-in rows instead of failing: the address alone is enough for public catalogs.
     */
    fun connect() {
        val id = editing ?: return
        if (form.connecting) return
        val existing = servers.get(id)
        val address = normalizeAddress(form.url) ?: run { form.error = badAddress; return }
        form.url = address
        form.connecting = true
        form.error = null
        check.job = scope.launch {
            runCatching {
                val jellyfin = remote.findJellyfin(address)
                val server = Server(
                    existing?.id ?: servers.newId(), form.name.trim(), jellyfin?.url ?: address, form.username.trim(), form.password,
                    if (jellyfin != null) ServerKind.Jellyfin else ServerKind.Opds,
                )
                val title = remote.feed(server, server.url, refresh = true).title
                server.copy(name = server.name.ifEmpty { (jellyfin?.name ?: title).ifBlank { server.host } })
            }
                .onSuccess { saved ->
                    if (saved.kind == ServerKind.Jellyfin) remote.inheritDownloads(saved, servers.servers)
                    servers.save(saved)
                    remote.forget(saved.id)
                    editing = null
                }
                .onFailure { e ->
                    if (e is CancellationException) throw e
                    if (e is RemoteError.Unauthorized && !form.signIn) {
                        form.signIn = true
                        form.answered = address
                        form.signInAsked++
                    } else form.error = errorText(e)
                }
            form.connecting = false
        }
    }

    fun remove(server: Server) {
        servers.remove(server.id)
        remote.forget(server.id)
        scope.launch {
            val result = snackbar.showSnackbar(resources.getString(R.string.library_removed, server.name), resources.getString(R.string.undo), duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) servers.save(server)
        }
    }

    GlassScaffold(controls = {
        ScrollEdgeBand(top = true, visible = canScrollBack, height = top + GlassTokens.EdgeBandExtra, modifier = Modifier.align(Alignment.TopCenter))
        ScrollEdgeBand(top = false, visible = canScrollForward, height = bars.calculateBottomPadding() + DockClearance + GlassTokens.EdgeBandExtra, modifier = Modifier.align(Alignment.BottomCenter))
        FloatingHeader(stringResource(R.string.libraries), Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), onBack, Modifier.align(Alignment.TopCenter))
        Box(Modifier.align(Alignment.BottomCenter).floatingBottomPadding(), contentAlignment = Alignment.Center) {
            GlassSurface(morph = Morph.Dock, morphAlignment = Alignment.Center) {
                DockPrimaryButton(Icons.Outlined.Add, stringResource(R.string.add_library), { editing = NewServer })
            }
        }
        GlassSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = DockClearance))
        // The title stays put while the sheet slides away after closing.
        val shownEditing = remember { object { var id: String? = null } }
        editing?.let { shownEditing.id = it }
        GlassSheet(
            editing != null, onDismiss = { editing = null }, dismissLabel = stringResource(R.string.close),
            title = stringResource(if (shownEditing.id == NewServer) R.string.add_library else R.string.edit_library),
            confirm = { ConnectButton(form.connecting, enabled = form.url.isNotBlank(), onClick = ::connect) },
        ) {
            if (editing != null) ServerEditor(form, onDone = ::connect)
        }
    }) {
        LazyColumn(state = list, contentPadding = PaddingValues(start = GlassTokens.Gutter, end = GlassTokens.Gutter, top = top + SegmentedGroupGap, bottom = bars.calculateBottomPadding() + DockClearance + 24.dp)) {
            val all = servers.servers
            if (all.isEmpty()) item(key = "empty") {
                Surface(listItemMotion(), color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.extraLarge) {
                    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.libraries_empty_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.libraries_empty_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(
                            onClick = { servers.save(Server(servers.newId(), resources.getString(R.string.gutenberg), GutenbergUrl, "", "")) }, shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.heightIn(min = 48.dp).align(Alignment.Start),
                        ) { Text(stringResource(R.string.add_gutenberg)) }
                    }
                }
            }
            itemsIndexed(all, key = { _, s -> s.id }) { i, server ->
                SegmentedRow(
                    i, all.size, server.name, modifier = listItemMotion(), supporting = if (server.kind == ServerKind.Jellyfin) stringResource(R.string.library_jellyfin_at, server.host) else server.host, icon = Icons.Outlined.LocalLibrary,
                    rowModifier = Modifier.clickable(role = Role.Button) { onOpen(server) },
                    trailing = {
                        OverflowMenu(stringResource(R.string.more_for, server.name), listOf(
                            MenuAction(stringResource(R.string.edit_library), Icons.Outlined.Edit) { editing = server.id },
                            MenuAction(stringResource(R.string.remove), Icons.Outlined.Delete, destructive = true) { remove(server) },
                        ))
                    },
                )
            }
        }
    }
}

/** What the server editor holds while it's open. */
private class ServerForm(existing: Server?) {
    var url by mutableStateOf(existing?.url.orEmpty())
    var name by mutableStateOf(existing?.name.orEmpty())
    var username by mutableStateOf(existing?.username.orEmpty())
    var password by mutableStateOf(existing?.password.orEmpty())
    /** Sign-in rows show once the server asks for them, or from the start for a library that has a sign-in. */
    var signIn by mutableStateOf(existing != null && (existing.username.isNotEmpty() || existing.password.isNotEmpty()))
    var showPassword by mutableStateOf(false)
    var showHints by mutableStateOf(false)
    /** The address that answered by asking for a sign-in; it carries a check while it's unchanged. */
    var answered by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
    var connecting by mutableStateOf(false)
    /** Bumped when the server asks for a sign-in, to move the cursor to the username. */
    var signInAsked by mutableIntStateOf(0)

    companion object {
        val Saver = listSaver<ServerForm, Any?>(
            save = { listOf(it.url, it.name, it.username, it.password, it.signIn, it.showPassword, it.showHints, it.answered) },
            restore = {
                ServerForm(null).apply {
                    url = it[0] as String; name = it[1] as String; username = it[2] as String; password = it[3] as String
                    signIn = it[4] as Boolean; showPassword = it[5] as Boolean; showHints = it[6] as Boolean; answered = it[7] as String?
                }
            },
        )
    }
}

/** The sheet's confirm action; while the catalog is checked its label gives way to the loading shape. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ConnectButton(connecting: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, shapes = ButtonDefaults.shapes(), enabled = enabled, modifier = Modifier.heightIn(min = 40.dp)) {
        AnimatedContent(connecting, transitionSpec = crossfadeTransition(), label = "connect") { busy ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (busy) LoadingIndicator(Modifier.size(20.dp), color = LocalContentColor.current)
                Text(stringResource(if (busy) R.string.connecting else R.string.connect))
            }
        }
    }
}

/**
 * Address and name first, as a grouped form with labels at the start; the sign-in rows unfold only when the
 * server asks for them (or the library already has one). Footer lines explain each group.
 */
@Composable
private fun ServerEditor(form: ServerForm, onDone: () -> Unit) {
    val signInFocus = remember { FocusRequester() }
    LaunchedEffect(form.signInAsked) { if (form.signInAsked > 0) runCatching { signInFocus.requestFocus() } }
    val done = KeyboardActions(onDone = { onDone() })

    SegmentedFieldRow(
        stringResource(R.string.library_address), form.url, { form.url = it; form.error = null }, 0, 2,
        placeholder = stringResource(R.string.library_address_placeholder),
        trailing = if (form.answered != null && form.answered == form.url) {
            { Icon(Icons.Outlined.Check, stringResource(R.string.library_answered), Modifier.padding(end = 12.dp), tint = MaterialTheme.colorScheme.primary) }
        } else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false),
    )
    SegmentedFieldRow(
        stringResource(R.string.library_name), form.name, { form.name = it }, 1, 2,
        placeholder = stringResource(R.string.library_name_hint),
        keyboardOptions = KeyboardOptions(imeAction = if (form.signIn) ImeAction.Next else ImeAction.Done), keyboardActions = done,
    )
    Footer(stringResource(R.string.library_address_footer))
    // The per-server paths are a reference, folded away until asked for.
    TextButton(onClick = { form.showHints = !form.showHints }, shapes = ButtonDefaults.shapes(), Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.library_address_where))
        Icon(if (form.showHints) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.padding(start = 4.dp).size(20.dp))
    }
    AnimatedVisibility(form.showHints, enter = reveal(), exit = conceal()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(R.string.library_hint_jellyfin, R.string.library_hint_komga, R.string.library_hint_kavita, R.string.library_hint_calibre, R.string.library_hint_booklore).forEach {
                Footer(stringResource(it))
            }
        }
    }
    AnimatedVisibility(form.signIn, enter = reveal(), exit = conceal()) {
        Column {
            SegmentedSectionLabel(stringResource(if (form.answered != null) R.string.sign_in_needed else R.string.sign_in))
            SegmentedFieldRow(
                stringResource(R.string.username), form.username, { form.username = it; form.error = null }, 0, 2,
                placeholder = stringResource(R.string.required), focusRequester = signInFocus,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next, autoCorrectEnabled = false),
            )
            SegmentedFieldRow(
                stringResource(R.string.password), form.password, { form.password = it; form.error = null }, 1, 2,
                placeholder = stringResource(R.string.required),
                visualTransformation = if (form.showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false), keyboardActions = done,
                trailing = {
                    IconButton(onClick = { form.showPassword = !form.showPassword }, shapes = IconButtonDefaults.shapes()) {
                        Icon(if (form.showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, stringResource(if (form.showPassword) R.string.hide_password else R.string.show_password))
                    }
                },
            )
            Footer(stringResource(R.string.password_footer))
        }
    }
    val cleartext = form.signIn && form.url.trim().startsWith("http://", ignoreCase = true) && form.password.isNotEmpty()
    AnimatedVisibility(cleartext, enter = reveal(), exit = conceal()) {
        Box(Modifier.padding(top = 12.dp)) { Notice(Icons.Outlined.WarningAmber, stringResource(R.string.cleartext_warning)) }
    }
    // The last error stays on screen while it folds away.
    val lastError = remember { object { var text = "" } }
    form.error?.let { lastError.text = it }
    AnimatedVisibility(form.error != null, enter = reveal(), exit = conceal()) {
        Text(lastError.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))
    }
}

/** A grouped form's footer: small, quiet, under the group at the rows' text inset. */
@Composable
private fun Footer(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
}

@Composable
private fun Notice(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer, shape = MaterialTheme.shapes.large) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/**
 * Adds a scheme when it's missing: plain http for local addresses (home servers rarely have certificates),
 * https for everything else. Null when what's left isn't a URL.
 */
internal fun normalizeAddress(input: String): String? {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return null
    val withScheme = when {
        trimmed.contains("://") -> trimmed
        Regex("^(localhost|127\\.|10\\.|192\\.168\\.|172\\.(1[6-9]|2\\d|3[01])\\.|[^/:]+\\.local\\b)").containsMatchIn(trimmed) -> "http://$trimmed"
        else -> "https://$trimmed"
    }
    val parsed = runCatching { java.net.URL(withScheme) }.getOrNull() ?: return null
    if (parsed.protocol !in setOf("http", "https") || parsed.host.isNullOrBlank()) return null
    return withScheme
}

/** Turns a failure from the server into a sentence for the reader. */
@Composable
internal fun remoteErrorText(): (Throwable) -> String {
    val unauthorized = stringResource(R.string.error_unauthorized)
    val network = stringResource(R.string.error_network)
    val notCatalog = stringResource(R.string.error_not_catalog)
    val forbidden = stringResource(R.string.error_forbidden)
    val resources = LocalResources.current
    return { e ->
        when (e) {
            is RemoteError.Unauthorized -> unauthorized
            is RemoteError.Forbidden -> forbidden
            is RemoteError.Network -> network
            is RemoteError.Http -> resources.getString(R.string.error_http, e.code)
            else -> notCatalog
        }
    }
}

private const val GutenbergUrl = "https://www.gutenberg.org/ebooks.opds/"
