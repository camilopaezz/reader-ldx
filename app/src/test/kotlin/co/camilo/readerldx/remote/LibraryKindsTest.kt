package co.camilo.readerldx.remote

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import co.camilo.readerldx.book.BookStore
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class LibraryKindsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun aLibraryKeepsItsKind() {
        ServerStore(context).save(Server("1", "Home", "http://10.0.0.2:8096", "me", "", ServerKind.Jellyfin))
        assertEquals(ServerKind.Jellyfin, ServerStore(context).get("1")!!.kind)
    }

    @Test fun librariesFromBeforeAreOpds() {
        context.getSharedPreferences("servers", 0).edit().putString("servers", """[{"id":"1","name":"Home","url":"http://10.0.0.2:8096/opds","username":"me","password":""}]""").commit()
        assertEquals(ServerKind.Opds, ServerStore(context).get("1")!!.kind)
    }

    @Test fun addingAJellyfinKeepsWhatItsCatalogGave() {
        val http = RemoteHttp("test")
        val library = RemoteLibrary(context, BookStore(context), http, JellyfinClient(http, "id", "name", "1"))
        val prefs = context.getSharedPreferences("remote", 0)
        val item = "56c231d1-4f8e-ed6b-8615-6d323ada3a5a"
        prefs.edit().putString("opds|$item", "book").putString("hers|$item", "hers").putString("other|$item", "elsewhere").commit()
        val new = Server("new", "", "http://10.0.0.2:8096", "me", "", ServerKind.Jellyfin)
        library.inheritDownloads(new, listOf(
            Server("opds", "", "http://10.0.0.2:8096/opds", "me", ""), Server("hers", "", "http://10.0.0.2:8096/opds", "her", ""),
            Server("other", "", "http://10.0.0.3:8096/opds", "me", ""),
        ))
        assertEquals("book", prefs.getString("new|$item", null))
        assertEquals("the old library still knows it too", listOf("new" to item, "opds" to item), library.sources("book"))
    }
}
