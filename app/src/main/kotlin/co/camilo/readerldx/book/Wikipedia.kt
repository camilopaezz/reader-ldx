package co.camilo.readerldx.book

import co.camilo.readerldx.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Article summaries for the Look up sheet. The app's only network access, and only when the reader has
 * turned the Wikipedia setting on. Results are kept for the session so reopening a word costs nothing.
 */
object Wikipedia {
    data class Summary(val title: String, val extract: String, val url: String, val disambiguation: Boolean)

    sealed interface Result {
        data class Found(val summary: Summary) : Result
        data object NotFound : Result
        /** Wikipedia couldn't be reached; [reason] is the error, shown so a blocked connection can be told apart. */
        data class Offline(val reason: String) : Result
    }

    private val cache = object : LinkedHashMap<String, Result>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Result>?) = size > 64
    }

    /** The wiki for [language] (an ISO 639 code); English when the book declares none. */
    fun wiki(language: String?): String = language?.lowercase()?.takeIf { it.matches(Regex("[a-z]{2,3}")) } ?: "en"

    /** The page that lists every article matching [query], for the browser. */
    fun searchUrl(lang: String, query: String) = "https://$lang.wikipedia.org/w/index.php?search=${encode(query)}"

    /**
     * The article titled [query], following redirects; failing that, the best full-text match. Offline and
     * server errors come back as [Result.Offline] and aren't cached, so a retry tries again.
     */
    suspend fun summary(lang: String, query: String): Result {
        val key = "$lang:$query"
        synchronized(cache) { cache[key] }?.let { return it }
        val result = withContext(Dispatchers.IO) {
            try {
                fetchSummary(lang, query) ?: bestMatch(lang, query)?.let { fetchSummary(lang, it) } ?: Result.NotFound
            } catch (e: IOException) {
                Result.Offline(listOfNotNull(e.javaClass.simpleName, e.message).joinToString(": "))
            }
        }
        if (result !is Result.Offline) synchronized(cache) { cache[key] = result }
        return result
    }

    private fun fetchSummary(lang: String, title: String): Result.Found? {
        val json = get("https://$lang.wikipedia.org/api/rest_v1/page/summary/${encode(title.replace(' ', '_'))}?redirect=true") ?: return null
        val extract = json.optString("extract").trim()
        if (extract.isEmpty()) return null
        val url = json.optJSONObject("content_urls")?.optJSONObject("mobile")?.optString("page")?.takeIf { it.isNotEmpty() }
            ?: "https://$lang.m.wikipedia.org/wiki/${encode(title.replace(' ', '_'))}"
        return Result.Found(Summary(json.optString("title", title), extract, url, json.optString("type") == "disambiguation"))
    }

    private fun bestMatch(lang: String, query: String): String? {
        val json = get("https://$lang.wikipedia.org/w/api.php?action=query&list=search&srlimit=1&format=json&formatversion=2&srsearch=${encode(query)}") ?: return null
        return json.optJSONObject("query")?.optJSONArray("search")?.optJSONObject(0)?.optString("title")?.takeIf { it.isNotEmpty() }
    }

    /** The JSON body, or null on 404. Other failures throw, so they read as offline. */
    private fun get(url: String): JSONObject? {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            // Wikimedia asks API clients to name themselves.
            connection.setRequestProperty("User-Agent", "readerldx/${BuildConfig.VERSION_NAME} (Android e-reader)")
            connection.setRequestProperty("Accept", "application/json")
            return when (connection.responseCode) {
                HttpURLConnection.HTTP_OK -> JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                HttpURLConnection.HTTP_NOT_FOUND -> null
                else -> throw IOException("HTTP ${connection.responseCode}")
            }
        } catch (e: org.json.JSONException) {
            throw IOException(e)
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
