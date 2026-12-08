package co.camilo.readerldx

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.activity.ComponentActivity
import co.camilo.readerldx.book.BookStore
import co.camilo.readerldx.book.OpenBook
import co.camilo.readerldx.reader.ReaderScreen
import co.camilo.readerldx.shelf.ShelfScreen
import co.camilo.readerldx.ui.theme.ReaderLdxTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    private val incoming = MutableStateFlow<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = BookStore(applicationContext)
        val openId = savedInstanceState?.getString(KeyOpenBook) ?: if (savedInstanceState == null) store.recent().firstOrNull()?.takeIf { it.lastOpened > 0 && lastSessionInReader() }?.id else null
        if (savedInstanceState == null) incoming.value = intent.bookUri()

        setContent {
            val dark = isSystemInDarkTheme()
            val scope = rememberCoroutineScope()
            var books by androidx.compose.runtime.remember { mutableStateOf(store.recent()) }
            var open by androidx.compose.runtime.remember { mutableStateOf<OpenBook?>(null) }

            fun openFile(file: File) = scope.launch {
                store.open(file)
                    .onSuccess { open = it; currentBookId = it.book.id }
                    .onFailure { Toast.makeText(this@MainActivity, getString(R.string.open_failed, it.message), Toast.LENGTH_LONG).show() }
            }
            fun importUri(uri: Uri) = scope.launch {
                runCatching { store.import(uri) }
                    .onSuccess { openFile(it) }
                    .onFailure { Toast.makeText(this@MainActivity, getString(R.string.open_failed, it.message), Toast.LENGTH_LONG).show() }
            }

            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(::importUri) }
            LaunchedEffect(Unit) {
                openId?.let { id -> File(filesDir, "books/$id.epub").takeIf { it.exists() }?.let(::openFile) }
                incoming.collect { uri -> if (uri != null) { incoming.value = null; importUri(uri) } }
            }

            ReaderLdxTheme(darkTheme = dark) {
                val book = open
                if (book != null) {
                    ReaderScreen(book, onPosition = { store.savePosition(book.book.id, it) }, onClose = {
                        open = null
                        currentBookId = null
                        books = store.recent()
                    })
                } else {
                    ShelfScreen(
                        books = books,
                        onOpen = { openFile(it.file) },
                        onRemove = { store.remove(it); books = store.recent() },
                        onPick = { picker.launch(arrayOf("application/epub+zip")) },
                    )
                }
            }
        }
    }

    private var currentBookId: String? = null
        set(value) {
            field = value
            getSharedPreferences("session", MODE_PRIVATE).edit().putBoolean("inReader", value != null).apply()
        }

    private fun lastSessionInReader() = getSharedPreferences("session", MODE_PRIVATE).getBoolean("inReader", false)

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        currentBookId?.let { outState.putString(KeyOpenBook, it) }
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

    private companion object {
        const val KeyOpenBook = "openBook"
    }
}
