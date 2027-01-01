package co.camilo.readerldx.update

import org.json.JSONArray
import org.json.JSONObject

/** A published version and its APK. [sha256] is the checksum GitHub computed when the file was uploaded. */
data class Release(val version: Version, val apkUrl: String, val sha256: String, val size: Long, val pageUrl: String) {
    companion object {
        /**
         * The newest release in GitHub's list that is newer than [installed], or null. Prereleases are only
         * offered to someone already running one, who also moves on to the stable release when it comes.
         */
        fun newest(json: String, installed: Version): Release? {
            val list = JSONArray(json)
            return (0 until list.length()).mapNotNull { parse(list.getJSONObject(it)) }
                .filter { it.version > installed && (installed.isPrerelease || !it.version.isPrerelease) }
                .maxByOrNull { it.version }
        }

        /** Null for drafts and for releases with no APK that could be checked after downloading. */
        private fun parse(json: JSONObject): Release? {
            if (json.optBoolean("draft")) return null
            val parsed = Version.parse(json.optString("tag_name")) ?: return null
            // A release marked as a prerelease by hand is one, whatever its tag says.
            val version = if (json.optBoolean("prerelease")) parsed.copy(isPrerelease = true) else parsed
            val assets = json.optJSONArray("assets") ?: return null
            val apk = (0 until assets.length()).map(assets::getJSONObject).firstOrNull { it.optString("name").endsWith(".apk") } ?: return null
            val url = apk.optString("browser_download_url").takeIf { it.startsWith("https://") } ?: return null
            val digest = apk.optString("digest").takeIf { it.startsWith("sha256:") }?.substringAfter(':') ?: return null
            return Release(version, url, digest.lowercase(), apk.optLong("size"), json.optString("html_url"))
        }
    }
}

/** A version name such as `1.0.0` or `1.0.0-beta.2`, ordered as semver orders them. */
data class Version(val name: String, val isPrerelease: Boolean) : Comparable<Version> {
    private val numbers get() = name.substringBefore('-').split('.').map(String::toLong)
    private val suffix get() = name.substringAfter('-', "").split('.').filter { it.isNotEmpty() }

    override fun compareTo(other: Version): Int {
        numbers.zip(other.numbers).forEach { (a, b) -> if (a != b) return a.compareTo(b) }
        // 1.0.0 comes after every 1.0.0-something.
        if (suffix.isEmpty() || other.suffix.isEmpty()) return other.suffix.size.coerceAtMost(1) - suffix.size.coerceAtMost(1)
        suffix.zip(other.suffix).forEach { (a, b) ->
            val x = a.toLongOrNull()
            val y = b.toLongOrNull()
            val order = when {
                x != null && y != null -> x.compareTo(y)
                x != null -> -1
                y != null -> 1
                else -> a.compareTo(b)
            }
            if (order != 0) return order
        }
        return suffix.size - other.suffix.size
    }

    override fun toString() = name

    companion object {
        private val Format = Regex("""v?(\d{1,9}\.\d{1,9}\.\d{1,9}(?:-[0-9A-Za-z.-]+)?)(?:\+.*)?""")

        fun parse(text: String): Version? = Format.matchEntire(text.trim())?.groupValues?.get(1)?.let { Version(it, '-' in it) }
    }
}
