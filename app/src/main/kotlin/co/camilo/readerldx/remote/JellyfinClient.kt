package co.camilo.readerldx.remote

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Finds Jellyfin servers and signs in to them. Tokens live in memory only. */
class JellyfinClient(private val http: RemoteHttp, val deviceId: String, val deviceName: String, private val version: String) {
    /** A Jellyfin that answered: its address, redirects followed, and the name its owner gave it. */
    data class Found(val url: String, val name: String)

    private data class Account(val base: String, val username: String, val password: String)
    private class Session(val base: String, val token: String)

    private val sessions = ConcurrentHashMap<Account, Session>()
    /** Sign-ins that were turned down. Asking again and again could lock the account. */
    private val refused = ConcurrentHashMap.newKeySet<Account>()
    /** One sign-in at a time: Jellyfin ends a device's session when the same device signs in again. */
    private val signingIn = Mutex()

    /** The Jellyfin at [address], or null when something else answers there. Asks without a password. */
    suspend fun find(address: String): Found? {
        val base = homeOf(address) ?: return null
        val answer = try { http.get(base + InfoPath, null, "application/json", 64 * 1024) } catch (e: RemoteError.Network) { throw e } catch (_: RemoteError) { return null }
        val info = runCatching { JSONObject(answer.text) }.getOrNull() ?: return null
        // A sign-in stays with the host the reader typed.
        val here = info.optString("ProductName").startsWith("Jellyfin") && answer.url.endsWith(InfoPath) && URL(answer.url).host.equals(URL(base).host, ignoreCase = true)
        return if (here) Found(answer.url.removeSuffix(InfoPath), info.optString("ServerName")) else null
    }

    /** Runs [request] with the server's address and a sign-in, once more when the session has ended. */
    suspend fun <T> signedIn(server: Server, request: suspend (base: String, credentials: Credentials) -> T): T = withContext(Dispatchers.IO) {
        val account = Account(baseOf(server) ?: throw RemoteError.NotACatalog(), server.username, server.password)
        val session = session(account)
        try {
            request(session.base, credentials(session))
        } catch (_: RemoteError.Unauthorized) {
            sessions.remove(account, session)
            session(account).let { request(it.base, credentials(it)) }
        }
    }

    /** Lets a sign-in that was turned down be tried again, because the reader asked to. */
    fun allowRetry(server: Server) {
        refused.removeAll { it.base == baseOf(server) }
    }

    /** Sends a request with a JSON body or none, and returns the status with what came back. */
    fun call(method: String, url: String, credentials: Credentials?, body: String? = null): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            // The sign-in goes to this address only.
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("Authorization", credentials?.header ?: header(null))
            conn.setRequestProperty("Accept", "application/json, application/opds-progression+json")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = conn.responseCode
            return code to (if (code < 400) conn.inputStream else conn.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
        } catch (e: IOException) {
            throw RemoteError.Network(e)
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun session(account: Account): Session = signingIn.withLock {
        sessions[account]?.let { return it }
        if (account in refused || account.username.isEmpty()) throw RemoteError.Unauthorized()
        val base = find(account.base)?.url ?: throw RemoteError.NotACatalog()
        val (code, body) = call("POST", "$base/Users/AuthenticateByName", null, JSONObject().put("Username", account.username).put("Pw", account.password).toString())
        if (code in 400..403) { refused += account; throw RemoteError.Unauthorized() }
        if (code != 200) throw RemoteError.Http(code)
        val token = runCatching { JSONObject(body).getString("AccessToken") }.getOrElse { throw RemoteError.NotACatalog(it) }
        Session(base, token).also { sessions[account] = it }
    }

    private fun credentials(session: Session) = Credentials("", "", URL(session.base).host, header(session.token))

    private fun header(token: String?): String {
        val fields = listOfNotNull("Client" to "Lumbre", "Device" to deviceName, "DeviceId" to deviceId, "Version" to version, token?.let { "Token" to it })
        return "MediaBrowser " + fields.joinToString { (k, v) -> "$k=\"${URLEncoder.encode(v, "UTF-8")}\"" }
    }

    companion object {
        private const val InfoPath = "/System/Info/Public"
        private val CatalogPath = Regex("^(.*?)/opds(/.*)?$", RegexOption.IGNORE_CASE)
        private val WebPath = Regex("/web(/.*)?$", RegexOption.IGNORE_CASE)
        private val ItemId = Regex("[0-9a-f]{8}-?([0-9a-f]{4}-?){3}[0-9a-f]{12}", RegexOption.IGNORE_CASE)

        /** Where Jellyfin would be for a typed address, which may be copied from its web app; null for an OPDS address. */
        internal fun homeOf(address: String): String? = runCatching {
            val url = URL(address)
            if (url.path.contains("opds", ignoreCase = true)) null else url.origin + url.path.replace(WebPath, "").trimEnd('/')
        }.getOrNull()

        /** Where Jellyfin is for a library added by its own address or by its OPDS catalog's. */
        internal fun baseOf(server: Server): String? = if (server.kind == ServerKind.Jellyfin) server.url.trimEnd('/') else runCatching {
            val url = URL(server.url)
            CatalogPath.find(url.path)?.let { url.origin + it.groupValues[1] }
        }.getOrNull()

        private val URL.origin get() = "$protocol://${authority.substringAfterLast('@')}"

        /** Jellyfin's id for a book, given its id in the catalog. */
        internal fun itemOf(publication: String): String? = ItemId.find(publication)?.value
    }
}
