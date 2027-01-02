package co.camilo.readerldx.book

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BookStoreTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val store = BookStore(app)

    private fun add(content: String, name: String? = "$content.epub", title: String? = null) = runBlocking {
        store.adopt(File.createTempFile("book", ".epub", app.cacheDir).apply { writeText(content) }, name, title)
    }

    @Test fun `a book that was never opened is listed by the catalog's title, or its file name`() {
        add("one", title = "The First")
        add("two")
        assertEquals(setOf("The First", "two"), store.recent().map { it.title }.toSet())
        assertEquals(null, store.lastRead())
    }

    @Test fun `a removal is final once it is finished, and only then`() {
        val file = add("one")
        val book = store.recent().single()
        val undone = store.hide(book)
        assertEquals(emptyList<StoredBook>(), store.recent())
        assertEquals(null, store.file(book.id))
        store.restore(book)
        store.finishRemoval(book, undone)
        assertEquals(listOf(book.id), store.recent().map { it.id })
        store.finishRemoval(book, store.hide(book))
        assertFalse(file.exists())
    }

    @Test fun `adding a book again while its removal can be undone keeps it`() {
        val file = add("one")
        val book = store.recent().single()
        val first = store.hide(book)
        add("one")
        store.finishRemoval(book, first)
        assertTrue(file.exists())
        assertEquals(listOf(book.id), store.recent().map { it.id })
        // Removed again, with the first removal's Undo only passing now.
        store.hide(book)
        store.finishRemoval(book, first)
        assertTrue(file.exists())
        store.restore(book)
        assertEquals(listOf(book.id), store.recent().map { it.id })
    }

    @Test fun `a removal cut short by the process's death is finished by the next one`() {
        val file = add("one")
        store.hide(store.recent().single())
        assertEquals(emptyList<StoredBook>(), BookStore(app).recent())
        assertFalse(file.exists())
    }
}
