package co.camilo.readerldx.remote

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Why a request to a library server failed, in terms the screen can explain. */
sealed class RemoteError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** 401/403: missing or wrong username, password or key. */
    class Unauthorized : RemoteError("Unauthorized")
    /** The sign-in is good, but the account may not do this. */
    class Forbidden : RemoteError("Forbidden")
    class Http(val code: Int) : RemoteError("HTTP $code")
    /** No connection, DNS failure, timeout, TLS error. */
    class Network(cause: IOException) : RemoteError(cause.message ?: "Network error", cause)
    /** The server answered with something that isn't a library. */
    class NotACatalog(cause: Throwable? = null) : RemoteError("Not a catalog", cause)
}

class Response(val body: ByteArray, val contentType: String?, val url: String) {
    val text: String get() {
        val name = contentType?.split(';')?.map { it.trim() }?.firstOrNull { it.startsWith("charset=", ignoreCase = true) }?.substringAfter('=')?.trim('"')
        val charset = name?.let { runCatching { java.nio.charset.Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
        return String(body, charset)
    }
}

/**
 * A small HTTP client for library servers: Basic auth sent up front, Digest when the server asks for it
 * (calibre's content server over plain HTTP), redirects followed by hand so credentials never leak to another host.
 */
class RemoteHttp(private val userAgent: String) {
    /** Digest challenges by host, so later requests answer without a round trip. */
    private val digests = ConcurrentHashMap<String, DigestChallenge>()

    suspend fun get(url: String, credentials: Credentials?, accept: String = FeedAccept, maxBytes: Int = 16 shl 20): Response =
        withContext(Dispatchers.IO) {
            request(url, credentials, accept) { conn, finalUrl ->
                val bytes = conn.inputStream.use { it.readLimited(maxBytes) }
                Response(bytes, conn.contentType, finalUrl)
            }
        }

    /** Downloads to [target], reporting progress as a fraction when the server sends a length. */
    suspend fun download(url: String, credentials: Credentials?, target: File, onProgress: (Float?) -> Unit): String? =
        withContext(Dispatchers.IO) {
            request(url, credentials, "application/epub+zip, */*") { conn, _ ->
                val length = conn.contentLengthLong.takeIf { it > 0 }
                var read = 0L
                conn.inputStream.use { input ->
                    target.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            read += n
                            onProgress(length?.let { (read.toFloat() / it).coerceIn(0f, 1f) })
                        }
                    }
                }
                fileName(conn.getHeaderField("Content-Disposition"))
            }
        }

    private suspend fun <T> request(url: String, credentials: Credentials?, accept: String, read: suspend (HttpURLConnection, String) -> T): T {
        var current = url
        var digestRetried = false
        repeat(MaxRedirects) {
            val target = runCatching { URL(current) }.getOrElse { throw RemoteError.NotACatalog(it) }
            // Credentials go only to the server's own host, never to a link or redirect pointing elsewhere.
            val creds = credentials?.takeIf { target.host.equals(it.host, ignoreCase = true) && !it.isEmpty }
            val conn = try {
                (target.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", userAgent)
                    setRequestProperty("Accept", accept)
                    if (creds != null) authorization(target, creds)?.let { setRequestProperty("Authorization", it) }
                }
            } catch (e: IOException) { throw RemoteError.Network(e) }
            try {
                val code = try { conn.responseCode } catch (e: IOException) { throw RemoteError.Network(e) }
                when {
                    code in 300..399 && conn.getHeaderField("Location") != null -> {
                        current = URL(target, conn.getHeaderField("Location")).toString()
                        return@repeat
                    }
                    code == 401 && creds != null && !digestRetried -> {
                        val challenge = conn.headerFields.filterKeys { it.equals("WWW-Authenticate", ignoreCase = true) }.values.flatten()
                            .firstNotNullOfOrNull { DigestChallenge.parse(it) }
                        val known = digests[target.host]
                        // Answer a new or refreshed (stale) Digest challenge once; a second 401 means wrong credentials.
                        if (challenge != null && (known == null || challenge.stale || known.nonce != challenge.nonce)) {
                            digests[target.host] = challenge
                            digestRetried = true
                            return@repeat
                        }
                        throw RemoteError.Unauthorized()
                    }
                    code == 403 && creds?.header != null -> throw RemoteError.Forbidden()
                    code == 401 || code == 403 -> throw RemoteError.Unauthorized()
                    code !in 200..299 -> throw RemoteError.Http(code)
                }
                return try { read(conn, current) } catch (e: IOException) { throw RemoteError.Network(e) }
            } finally {
                conn.disconnect()
            }
        }
        throw RemoteError.Http(310)
    }

    private fun authorization(url: URL, creds: Credentials): String? {
        creds.header?.let { return it }
        digests[url.host]?.let { return it.answer(creds, "GET", url.file.ifEmpty { "/" }) }
        if (creds.username.isEmpty()) return null
        return "Basic " + Base64.getEncoder().encodeToString("${creds.username}:${creds.password}".toByteArray())
    }

    private fun InputStream.readLimited(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > max) throw RemoteError.NotACatalog()
        }
        return out.toByteArray()
    }

    companion object {
        private const val MaxRedirects = 6
        const val FeedAccept = "application/opds+json, application/atom+xml;profile=opds-catalog, application/atom+xml, application/xml;q=0.9, */*;q=0.5"

        /** `attachment; filename="Dune.epub"` → `Dune.epub`. */
        fun fileName(disposition: String?): String? {
            if (disposition == null) return null
            Regex("filename\\*=(?:UTF-8'')?([^;]+)", RegexOption.IGNORE_CASE).find(disposition)?.let {
                return runCatching { java.net.URLDecoder.decode(it.groupValues[1].trim('"', ' '), "UTF-8") }.getOrNull()
            }
            return Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(disposition)?.groupValues?.get(1)?.trim()
        }
    }
}

/** A sign-in for one server; [host] is the only host it is ever sent to. [header] is sent as it is, in place of the rest. */
data class Credentials(val username: String, val password: String, val host: String, val header: String? = null) {
    val isEmpty get() = username.isEmpty() && password.isEmpty() && header == null
}

/** RFC 7616 Digest (MD5, qop=auth), as calibre and some reverse proxies use it. */
class DigestChallenge(val realm: String, val nonce: String, val opaque: String?, val qop: String?, val algorithm: String?, val stale: Boolean) {
    private var count = 0

    @Synchronized
    fun answer(creds: Credentials, method: String, uri: String): String {
        val md5 = { s: String -> MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }
        val cnonce = ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val nc = "%08x".format(++count)
        var ha1 = md5("${creds.username}:$realm:${creds.password}")
        if (algorithm.equals("MD5-sess", ignoreCase = true)) ha1 = md5("$ha1:$nonce:$cnonce")
        val ha2 = md5("$method:$uri")
        val useQop = qop?.split(',')?.map { it.trim() }?.firstOrNull { it == "auth" }
        val response = if (useQop != null) md5("$ha1:$nonce:$nc:$cnonce:$useQop:$ha2") else md5("$ha1:$nonce:$ha2")
        return buildString {
            append("Digest username=\"${creds.username}\", realm=\"$realm\", nonce=\"$nonce\", uri=\"$uri\", response=\"$response\"")
            if (algorithm != null) append(", algorithm=$algorithm")
            if (opaque != null) append(", opaque=\"$opaque\"")
            if (useQop != null) append(", qop=$useQop, nc=$nc, cnonce=\"$cnonce\"")
        }
    }

    companion object {
        fun parse(header: String): DigestChallenge? {
            if (!header.trimStart().startsWith("Digest", ignoreCase = true)) return null
            val params = Regex("(\\w+)=(?:\"([^\"]*)\"|([^,\\s]*))").findAll(header.trimStart().substring(6))
                .associate { it.groupValues[1].lowercase() to (it.groups[2]?.value ?: it.groupValues[3]) }
            return DigestChallenge(
                realm = params["realm"] ?: "", nonce = params["nonce"] ?: return null, opaque = params["opaque"],
                qop = params["qop"], algorithm = params["algorithm"], stale = params["stale"].equals("true", ignoreCase = true),
            )
        }
    }
}
