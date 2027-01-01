package co.camilo.readerldx.sync

import co.camilo.readerldx.remote.JellyfinClient
import co.camilo.readerldx.remote.RemoteError
import co.camilo.readerldx.remote.RemoteHttp
import co.camilo.readerldx.remote.Server
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject

/** Reading positions on the Jellyfin servers that have the Lumbre plugin. */
class LumbrePlugin(private val http: RemoteHttp, private val jellyfin: JellyfinClient) {
    /** Addresses the plugin answered from. */
    private val installed = ConcurrentHashMap.newKeySet<String>()

    /** The book's position on [server]; null when it has none yet. */
    suspend fun get(server: Server, item: String): RemotePosition? {
        val (code, body) = call(server, "GET", item)
        if (code != 200) throw RemoteError.Http(code)
        return if (body.isBlank()) null else RemotePosition.fromJson(body) ?: throw IOException("Not a position")
    }

    /** Stores [position]; false when the server has a newer one. */
    suspend fun put(server: Server, item: String, position: RemotePosition): Boolean {
        val (code, _) = call(server, "PUT", item, position.toJson(jellyfin.deviceId, jellyfin.deviceName).toString())
        if (code != 200 && code != 409) throw RemoteError.Http(code)
        return code == 200
    }

    private suspend fun call(server: Server, method: String, item: String, body: String? = null): Pair<Int, String> {
        // The plugin answers first and without a password: a library that isn't Jellyfin, or has no plugin, gets no sign-in from here.
        val home = JellyfinClient.baseOf(server) ?: throw Missing()
        if (home !in installed) {
            val name = runCatching { JSONObject(http.get("$home/Lumbre/Info", null, "application/json", 64 * 1024).text).optString("name") }
                .onFailure { if (it is RemoteError.Network) throw it }.getOrNull()
            if (name != "lumbre-sync") throw Missing()
            installed += home
        }
        return jellyfin.signedIn(server) { base, credentials ->
            jellyfin.call(method, "$base/Lumbre/Progress/$item", credentials, body).also { if (it.first == 401) throw RemoteError.Unauthorized() }
        }
    }

    /** The server has no Lumbre plugin, or isn't Jellyfin at all. */
    class Missing : Exception("No Lumbre plugin")
}
