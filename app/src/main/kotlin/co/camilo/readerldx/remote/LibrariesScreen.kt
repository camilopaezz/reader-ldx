package co.camilo.readerldx.remote

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import co.camilo.readerldx.R
import co.camilo.readerldx.ui.common.FloatingHeader
import co.camilo.readerldx.ui.common.GlassScaffold
import co.camilo.readerldx.ui.common.GlassSheet
import co.camilo.readerldx.ui.common.GlassSnackbarHost
import co.camilo.readerldx.ui.common.GlassSurface
import co.camilo.readerldx.ui.common.GlassTokens
import co.camilo.readerldx.ui.common.MenuAction
import co.camilo.readerldx.ui.common.OverflowMenu
import co.camilo.readerldx.ui.common.ScrollEdgeBand
import co.camilo.readerldx.ui.common.SegmentedRow
import co.camilo.readerldx.ui.common.floatingBottomPadding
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
            GlassSurface {
                Surface(
                    onClick = { editing = NewServer }, modifier = Modifier.padding(6.dp).semantics { role = Role.Button }, shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Add, null)
                        Text(stringResource(R.string.add_library), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        GlassSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = DockClearance))
        GlassSheet(editing != null, onDismiss = { editing = null }, dismissLabel = stringResource(R.string.close)) {
            val id = editing
            if (id != null) ServerEditor(
                existing = servers.get(id), remote = remote,
                newId = { servers.newId() },
                onSaved = { server -> servers.save(server); remote.forget(server.id); editing = null },
                onCancel = { editing = null },
            )
        }
    }) {
        LazyColumn(state = list, contentPadding = PaddingValues(start = GlassTokens.Gutter, end = GlassTokens.Gutter, top = top, bottom = bars.calculateBottomPadding() + DockClearance + 24.dp)) {
            val all = servers.servers
            if (all.isEmpty()) item {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.extraLarge) {
                    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.libraries_empty_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.libraries_empty_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(
                            onClick = { servers.save(Server(servers.newId(), resources.getString(R.string.gutenberg), GutenbergUrl, "", "")) },
                            modifier = Modifier.heightIn(min = 48.dp).align(Alignment.Start),
                        ) { Text(stringResource(R.string.add_gutenberg)) }
                    }
                }
            }
            itemsIndexed(all, key = { _, s -> s.id }) { i, server ->
                SegmentedRow(
                    i, all.size, server.name, supporting = server.host, icon = Icons.Outlined.LocalLibrary,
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

/** Address, sign-in and name. Connect checks that the address answers with a catalog before saving. */
@Composable
private fun ServerEditor(existing: Server?, remote: RemoteLibrary, newId: () -> String, onSaved: (Server) -> Unit, onCancel: () -> Unit) {
    val key = existing?.id ?: NewServer
    var url by rememberSaveable(key) { mutableStateOf(existing?.url.orEmpty()) }
    var username by rememberSaveable(key) { mutableStateOf(existing?.username.orEmpty()) }
    var password by rememberSaveable(key) { mutableStateOf(existing?.password.orEmpty()) }
    var name by rememberSaveable(key) { mutableStateOf(existing?.name.orEmpty()) }
    var showPassword by rememberSaveable(key) { mutableStateOf(false) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    var connecting by remember(key) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val badAddress = stringResource(R.string.error_bad_address)
    val errorText = remoteErrorText()

    fun connect() {
        val address = normalizeAddress(url) ?: run { error = badAddress; return }
        url = address
        val server = Server(existing?.id ?: newId(), name.trim(), address, username.trim(), password)
        connecting = true
        error = null
        scope.launch {
            runCatching { remote.feed(server, address, refresh = true) }
                .onSuccess { feed -> onSaved(server.copy(name = server.name.ifEmpty { feed.title.ifBlank { server.host } })) }
                .onFailure { error = errorText(it) }
            connecting = false
        }
    }

    Text(
        stringResource(if (existing == null) R.string.add_library else R.string.edit_library),
        style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            url, { url = it; error = null }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.library_address)) },
            placeholder = { Text("https://") },
            supportingText = { Text(stringResource(R.string.library_address_help)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false),
        )
        OutlinedTextField(
            username, { username = it; error = null }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.username)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next, autoCorrectEnabled = false),
        )
        OutlinedTextField(
            password, { password = it; error = null }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.password)) }, singleLine = true,
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next, autoCorrectEnabled = false),
            trailingIcon = {
                IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, stringResource(if (showPassword) R.string.hide_password else R.string.show_password))
                }
            },
        )
        OutlinedTextField(
            name, { name = it }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.library_name)) },
            supportingText = { Text(stringResource(R.string.library_name_hint)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        )
        if (url.trim().startsWith("http://", ignoreCase = true) && password.isNotEmpty()) Notice(Icons.Outlined.WarningAmber, stringResource(R.string.cleartext_warning))
        error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onClick = onCancel, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) }
            Button(onClick = ::connect, enabled = !connecting && url.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(if (connecting) R.string.connecting else R.string.connect))
            }
        }
    }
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
    val resources = LocalResources.current
    return { e ->
        when (e) {
            is RemoteError.Unauthorized -> unauthorized
            is RemoteError.Network -> network
            is RemoteError.Http -> resources.getString(R.string.error_http, e.code)
            else -> notCatalog
        }
    }
}

private const val GutenbergUrl = "https://www.gutenberg.org/ebooks.opds/"
