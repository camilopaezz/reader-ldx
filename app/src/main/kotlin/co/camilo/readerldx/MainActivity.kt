package co.camilo.readerldx

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import co.camilo.readerldx.book.AppTheme
import co.camilo.readerldx.book.OpenBook
import co.camilo.readerldx.reader.DictionaryScreen
import co.camilo.readerldx.reader.ReaderScreen
import co.camilo.readerldx.remote.CatalogScreen
import co.camilo.readerldx.remote.LibrariesScreen
import co.camilo.readerldx.settings.SettingsScreen
import co.camilo.readerldx.shelf.ShelfScreen
import co.camilo.readerldx.ui.common.LocalScreenScope
import co.camilo.readerldx.ui.common.LocalBlurAllowed
import co.camilo.readerldx.ui.common.LocalSharedTransitionScope
import co.camilo.readerldx.ui.common.SolidWhileRunning
import co.camilo.readerldx.ui.common.screenTransition
import co.camilo.readerldx.ui.theme.ReaderLdxTheme
import java.io.File
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val incoming = MutableStateFlow<Uri?>(null)
    private val pageKeys = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    private var readerOpen = false
    private val app get() = application as App

    @OptIn(ExperimentalSharedTransitionApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = app.store
        val settings = app.settings
        if (savedInstanceState == null) incoming.value = intent.bookUri()
        // Relaunching returns to the book that was open, like a reader should.
        val resumeId = savedInstanceState?.getString(KeyOpenBook) ?: if (session().getBoolean("inReader", false)) store.recent().firstOrNull()?.id else null

        setContent {
            val systemDark = isSystemInDarkTheme()
            val dark = when (settings.appTheme) { AppTheme.System -> systemDark; AppTheme.Light -> false; AppTheme.Dark -> true }
            val scope = rememberCoroutineScope()
            val snackbar = remember { SnackbarHostState() }
            var books by remember { mutableStateOf(store.recent()) }
            var open by remember { mutableStateOf<OpenBook?>(null) }
            // Screens under the reader: the shelf, dictionary, settings, the library servers and one server's catalog.
            var screen by rememberSaveable { mutableStateOf(Screen.Shelf) }
            var catalogServer by rememberSaveable { mutableStateOf<String?>(null) }
            var loading by remember { mutableStateOf(false) }

            fun openFile(file: File) = scope.launch {
                loading = true
                store.open(file)
                    .onSuccess { open = it; setOpenBook(it.book.id) }
                    .onFailure { snackbar.showSnackbar(getString(R.string.open_failed, it.message ?: "")) }
                loading = false
            }
            fun importUri(uri: Uri) = scope.launch {
                runCatching { store.import(uri) }
                    .onSuccess { openFile(it) }
                    .onFailure { snackbar.showSnackbar(getString(R.string.open_failed, it.message ?: "")) }
            }

            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(::importUri) }
            LaunchedEffect(Unit) {
                resumeId?.let { id -> File(filesDir, "books/$id.epub").takeIf { it.exists() }?.let(::openFile) }
                incoming.collect { uri -> if (uri != null) { incoming.value = null; importUri(uri) } }
            }

            ReaderLdxTheme(darkTheme = dark, dynamicColor = settings.dynamicColor) { CompositionLocalProvider(LocalBlurAllowed provides settings.glassBlur) {
                val book = open
                if (book != null) {
                    // The publication holds the EPUB open; it closes when the reader leaves or the activity goes.
                    DisposableEffect(book) { onDispose { book.content.publication.close() } }
                    ReaderScreen(book, dark, pageKeys) {
                        open = null
                        setOpenBook(null)
                        books = store.recent()
                    }
                // The top bar and dock morph into the next screen's while the screens slide (see Morph).
                } else SharedTransitionLayout { CompositionLocalProvider(LocalSharedTransitionScope provides this) { AnimatedContent(
                    screen, label = "screen",
                    // Screens are declared shallow to deep, so a deeper one slides in from the end and Back reverses it.
                    transitionSpec = screenTransition { targetState.ordinal > initialState.ordinal },
                // Screens fade while they slide, so their glass draws solid until the change settles.
                ) { shown -> CompositionLocalProvider(LocalScreenScope provides this) { transition.SolidWhileRunning { when {
                    shown == Screen.Dictionary -> DictionaryScreen(settings.dictionaries) { screen = Screen.Shelf }
                    shown == Screen.Settings -> SettingsScreen(settings) { screen = Screen.Shelf }
                    shown == Screen.Libraries -> LibrariesScreen(
                        app.servers, app.remote, snackbar,
                        onOpen = { catalogServer = it.id; screen = Screen.Catalog },
                        onBack = { screen = Screen.Shelf },
                    )
                    shown == Screen.Catalog && catalogServer?.let(app.servers::get) != null -> CatalogScreen(
                        app.servers.get(catalogServer!!)!!, app.remote, snackbar,
                        onOpenBook = { if (!loading) openFile(it) },
                        onEditServer = { screen = Screen.Libraries },
                        onBack = { screen = Screen.Libraries },
                    )
                    else -> ShelfScreen(
                        books = books,
                        snackbar = snackbar,
                        onOpen = { if (!loading) openFile(it.file) },
                        onRemove = { removed ->
                            // Remove from view now; delete for real only if the reader doesn't undo.
                            books = books - removed
                            scope.launch {
                                val result = snackbar.showSnackbar(getString(R.string.book_removed, removed.title), getString(R.string.undo), duration = SnackbarDuration.Long)
                                if (result == SnackbarResult.ActionPerformed) books = store.recent() else { store.remove(removed); books = store.recent() }
                            }
                        },
                        onPick = { picker.launch(arrayOf("application/epub+zip", "application/octet-stream")) },
                        onDictionary = { screen = Screen.Dictionary },
                        onSettings = { screen = Screen.Settings },
                        onLibraries = { screen = Screen.Libraries },
                    )
                } } } } } }
            } }
        }
    }

    private fun session() = getSharedPreferences("session", MODE_PRIVATE)

    private var openBookId: String? = null

    private fun setOpenBook(id: String?) {
        openBookId = id
        readerOpen = id != null
        session().edit().putBoolean("inReader", id != null).apply()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        openBookId?.let { outState.putString(KeyOpenBook, it) }
    }

    /** Volume keys turn pages when enabled and a book is open. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (readerOpen && app.settings.volumeKeys) when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> { pageKeys.tryEmit(1); return true }
            KeyEvent.KEYCODE_VOLUME_UP -> { pageKeys.tryEmit(-1); return true }
        }
        when (keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT -> if (readerOpen) { pageKeys.tryEmit(1); return true }
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_DPAD_LEFT -> if (readerOpen) { pageKeys.tryEmit(-1); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (readerOpen && app.settings.volumeKeys && (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP)) return true
        return super.onKeyUp(keyCode, event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.bookUri()?.let { incoming.value = it }
    }

    private fun Intent.bookUri(): Uri? = when (action) {
        Intent.ACTION_VIEW -> data
        Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)
        else -> null
    }

    private enum class Screen { Shelf, Dictionary, Settings, Libraries, Catalog }

    private companion object {
        const val KeyOpenBook = "openBook"
    }
}
