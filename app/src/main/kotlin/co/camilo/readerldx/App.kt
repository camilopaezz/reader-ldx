package co.camilo.readerldx

import android.app.Application
import co.camilo.readerldx.book.BookStore
import co.camilo.readerldx.book.Settings
import co.camilo.readerldx.reader.SharedImages
import co.camilo.readerldx.remote.RemoteLibrary
import co.camilo.readerldx.remote.ServerStore
import co.camilo.readerldx.update.Updates
import kotlin.concurrent.thread

/** Process-wide singletons. Small enough that a DI framework would cost more than it saves. */
class App : Application() {
    val store by lazy { BookStore(this) }
    val settings by lazy { Settings(this) }
    val servers by lazy { ServerStore(this) }
    val remote by lazy { RemoteLibrary(this, store, userAgent) }
    val updates by lazy { Updates(this, userAgent) }
    private val userAgent = "Lumbre/${BuildConfig.VERSION_NAME}"

    override fun onCreate() {
        super.onCreate()
        thread(name = "clean-shared-images") { SharedImages(this).clean() }
    }
}
