package co.camilo.readerldx

import android.app.Application
import android.os.Build
import android.provider.Settings as SystemSettings
import co.camilo.readerldx.book.BookStore
import co.camilo.readerldx.book.Settings
import co.camilo.readerldx.reader.SharedImages
import co.camilo.readerldx.remote.JellyfinClient
import co.camilo.readerldx.remote.RemoteHttp
import co.camilo.readerldx.remote.RemoteLibrary
import co.camilo.readerldx.remote.ServerStore
import co.camilo.readerldx.sync.LumbrePlugin
import co.camilo.readerldx.sync.PositionSync
import java.util.UUID
import kotlin.concurrent.thread

/** Process-wide singletons. Small enough that a DI framework would cost more than it saves. */
class App : Application() {
    val store by lazy { BookStore(this) }
    val settings by lazy { Settings(this) }
    val servers by lazy { ServerStore(this) }
    private val http by lazy { RemoteHttp("Lumbre/${BuildConfig.VERSION_NAME}") }
    private val jellyfin by lazy { JellyfinClient(http, deviceId(), deviceName(), BuildConfig.VERSION_NAME) }
    val remote by lazy { RemoteLibrary(this, store, http, jellyfin) }

    val sync by lazy { PositionSync(this, store, remote, servers, LumbrePlugin(http, jellyfin)) }

    /** Names this installation to servers; random, so it says nothing about the device. */
    private fun deviceId(): String = getSharedPreferences("sync", MODE_PRIVATE).run {
        getString("device", null) ?: UUID.randomUUID().toString().also { edit().putString("device", it).apply() }
    }

    private fun deviceName(): String = SystemSettings.Global.getString(contentResolver, SystemSettings.Global.DEVICE_NAME)?.ifBlank { null } ?: Build.MODEL

    override fun onCreate() {
        super.onCreate()
        thread(name = "clean-shared-images") { SharedImages(this).clean() }
    }
}
