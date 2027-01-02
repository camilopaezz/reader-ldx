package co.camilo.readerldx.update

import android.app.DownloadManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import co.camilo.readerldx.BuildConfig
import co.camilo.readerldx.R
import co.camilo.readerldx.remote.RemoteError
import co.camilo.readerldx.remote.RemoteHttp
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException

sealed interface UpdateState {
    /** Not checked yet, or the last check failed for [error]. */
    data class Unknown(val error: String? = null) : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: Release, val error: String? = null) : UpdateState
    data class Downloading(val release: Release, val progress: Float?) : UpdateState
    /** Checked and saved in Downloads, which has been opened and can be opened again. */
    data class Ready(val release: Release) : UpdateState
}

/**
 * Updates from the project's GitHub releases. The APK is saved in Downloads for the reader to open from there:
 * installing it from here takes REQUEST_INSTALL_PACKAGES, which may be why Play Protect blocked 1.0.0-beta.2.
 * Android refuses an APK not signed with the installed app's key.
 */
class Updates(private val context: Context, userAgent: String) {
    /** Debug and preview builds have their own package and key, so a release can't update them. */
    val supported = BuildConfig.BUILD_TYPE == "release"

    private val http = RemoteHttp(userAgent)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val dir = File(context.cacheDir, "updates")
    private val installed = Version.parse(BuildConfig.VERSION_NAME)
    private var job: Job? = null
    private var checkedAt: Long? = null

    var state by mutableStateOf<UpdateState>(UpdateState.Unknown())
        private set
    var automatic by mutableStateOf(prefs.getBoolean("automatic", true))
        private set

    fun updateAutomatic(v: Boolean) {
        automatic = v
        prefs.edit().putBoolean("automatic", v).apply()
        checkIfDue()
    }

    /** The automatic check: once per launch, and daily while the app stays in memory. Failures keep quiet. */
    fun checkIfDue() {
        if (!supported || !automatic) return
        if (checkedAt?.let { SystemClock.elapsedRealtime() - it < TimeUnit.DAYS.toMillis(1) } == true) return
        check(quiet = true)
    }

    fun check(quiet: Boolean = false) {
        if (state is UpdateState.Downloading || state is UpdateState.Ready) return
        if (job?.isActive == true) {
            // An automatic check is already asking; show it.
            if (!quiet) state = UpdateState.Checking
            return
        }
        val before = state
        if (!quiet) state = UpdateState.Checking
        job = scope.launch {
            state = try {
                val json = http.get(ReleasesUrl, null, accept = "application/vnd.github+json").text
                val release = installed?.let { Release.newest(json, it) }
                checkedAt = SystemClock.elapsedRealtime()
                // Whatever an earlier update left behind has been installed by now.
                if (release == null) withContext(Dispatchers.IO) { dir.deleteRecursively() }
                release?.let { UpdateState.Available(it) } ?: UpdateState.UpToDate
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A request cut short by cancelling can still fail on its own; what came after it stands.
                coroutineContext.ensureActive()
                // Checking is on screen only if someone asked, maybe after this check began quietly.
                if (state is UpdateState.Checking) UpdateState.Unknown(reason(e)) else before
            }
        }
    }

    /** Saves the release on offer in Downloads, unless it is there already, and opens Downloads. */
    fun update() {
        // A tap on Update while an automatic check runs wins over it.
        val release = when (val s = state) {
            is UpdateState.Available -> s.release
            is UpdateState.Ready -> s.release
            else -> return
        }
        // Android 9 lets an app write to Downloads only with access to all storage; the browser already can.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            open(Intent(Intent.ACTION_VIEW, Uri.parse(release.apkUrl)))
            return
        }
        job?.cancel()
        state = UpdateState.Downloading(release, null)
        job = scope.launch {
            val me = coroutineContext[Job]
            try {
                val name = "lumbre-v${release.version}.apk"
                if (!withContext(Dispatchers.IO) { isSaved(release) }) {
                    // Downloads only ever gets a file that passed the check.
                    val apk = File(dir, name)
                    withContext(Dispatchers.IO) {
                        dir.deleteRecursively()
                        if (!dir.mkdirs()) throw IOException("Can't create $dir")
                    }
                    var last: Float? = null
                    http.download(release.apkUrl, null, apk) { p ->
                        // Whole percents are enough for the screen.
                        val rounded = p?.let { (it * 100).toInt() / 100f }
                        if (rounded != last) {
                            last = rounded
                            scope.launch { if (job === me && state is UpdateState.Downloading) state = UpdateState.Downloading(release, rounded) }
                        }
                    }
                    withContext(Dispatchers.IO) {
                        if (apk.inputStream().use(::sha256) != release.sha256) throw DamagedDownload()
                        save(apk, name)
                        dir.deleteRecursively()
                    }
                }
                state = UpdateState.Ready(release)
                openDownloads()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                coroutineContext.ensureActive()
                state = UpdateState.Available(release, reason(e))
            }
        }
    }

    fun cancelDownload() {
        val downloading = state as? UpdateState.Downloading ?: return
        job?.cancel()
        state = UpdateState.Available(downloading.release)
    }

    /**
     * Opens the Downloads folder as part of the phone's storage. The system's own Downloads list comes second: up
     * to Android 13 it names the app that saved the APK to the installer, which then quits without a word because
     * that app, this one, can't install packages.
     */
    private fun openDownloads() {
        val folder = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:${Environment.DIRECTORY_DOWNLOADS}")
        if (!open(Intent(Intent.ACTION_VIEW).setDataAndType(folder, DocumentsContract.Document.MIME_TYPE_DIR))) {
            open(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
        }
    }

    /** False on a device with no app for [intent]. */
    private fun open(intent: Intent): Boolean =
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

    /**
     * Whether an earlier tap left the release in Downloads. Only files this app saved are visible to it. Found by
     * size because Android renames the copy when a browser already saved a file with the same name.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun isSaved(release: Release): Boolean {
        val resolver = context.contentResolver
        val uris = resolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.SIZE} = ?", arrayOf(release.size.toString()), null,
        )?.use { rows -> buildList { while (rows.moveToNext()) add(ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, rows.getLong(0))) } }
        // The row can outlive a file deleted behind MediaStore's back.
        return uris.orEmpty().any { uri -> runCatching { resolver.openInputStream(uri)?.use(::sha256) }.getOrNull() == release.sha256 }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun save(apk: File, name: String) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Can't write to Downloads")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("Can't write to Downloads")
            out.use { apk.inputStream().use { input -> input.copyTo(it) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    private fun reason(e: Exception): String = when (e) {
        // GitHub answers 403 or 429 once an address has asked too often in an hour.
        is RemoteError.Unauthorized -> context.getString(R.string.update_rate_limited)
        is RemoteError.Http -> if (e.code == 429) context.getString(R.string.update_rate_limited) else context.getString(R.string.update_server_error, e.code)
        is RemoteError.Network -> context.getString(R.string.update_no_connection)
        is JSONException, is RemoteError.NotACatalog -> context.getString(R.string.update_unreadable)
        is DamagedDownload -> context.getString(R.string.update_damaged)
        else -> e.message ?: e.javaClass.simpleName
    }

    private class DamagedDownload : Exception()

    private companion object {
        const val ReleasesUrl = "https://api.github.com/repos/camilopaezz/reader-ldx/releases?per_page=20"
    }
}

private fun sha256(input: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        digest.update(buffer, 0, n)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
