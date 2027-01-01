package co.camilo.readerldx.remote

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

/** How a library is browsed: through an OPDS catalog, or a Jellyfin's own API. */
enum class ServerKind { Opds, Jellyfin }

/** A library server the reader added: the address of its catalog, or of a Jellyfin, and how to sign in to it. */
data class Server(val id: String, val name: String, val url: String, val username: String, val password: String, val kind: ServerKind = ServerKind.Opds) {
    val credentials get() = Credentials(username, password, runCatching { java.net.URL(url).host }.getOrDefault(""))
    val host: String get() = runCatching { java.net.URL(url).let { if (it.port > 0) "${it.host}:${it.port}" else it.host } }.getOrDefault(url)
}

/**
 * The reader's servers, observable from Compose. Names, addresses and usernames live in SharedPreferences;
 * passwords are encrypted with a key that never leaves the Android Keystore, so a backup restored on another
 * device keeps the servers but asks for passwords again.
 */
class ServerStore(context: Context) {
    private val prefs = context.getSharedPreferences("servers", Context.MODE_PRIVATE)

    var servers by mutableStateOf(load())
        private set

    fun get(id: String): Server? = servers.firstOrNull { it.id == id }

    /** Adds [server] or replaces the one with its id. */
    fun save(server: Server) {
        servers = if (servers.any { it.id == server.id }) servers.map { if (it.id == server.id) server else it } else servers + server
        persist()
    }

    fun remove(id: String) {
        servers = servers.filterNot { it.id == id }
        persist()
    }

    fun newId(): String = UUID.randomUUID().toString()

    private fun persist() {
        val array = JSONArray()
        servers.forEach { s ->
            array.put(JSONObject().put("id", s.id).put("name", s.name).put("url", s.url).put("username", s.username).put("kind", s.kind.name)
                .put("password", if (s.password.isEmpty()) "" else runCatching { encrypt(s.password) }.getOrDefault("")))
        }
        prefs.edit().putString("servers", array.toString()).apply()
    }

    private fun load(): List<Server> = runCatching {
        val array = JSONArray(prefs.getString("servers", "[]"))
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            val secret = o.optString("password")
            Server(o.getString("id"), o.optString("name"), o.getString("url"), o.optString("username"),
                if (secret.isEmpty()) "" else runCatching { decrypt(secret) }.getOrDefault(""),
                // Libraries saved before there were kinds are all OPDS.
                ServerKind.entries.firstOrNull { it.name == o.optString("kind") } ?: ServerKind.Opds)
        }
    }.getOrDefault(emptyList())

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(KeyAlias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KeyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
        }.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(Transformation).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(plain.toByteArray())
        return Base64.encodeToString(sealed, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val sealed = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(Transformation).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, IvBytes)) }
        return String(cipher.doFinal(sealed, IvBytes, sealed.size - IvBytes))
    }

    private companion object {
        const val KeyAlias = "server-passwords"
        const val Transformation = "AES/GCM/NoPadding"
        const val IvBytes = 12
    }
}
