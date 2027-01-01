package co.camilo.readerldx.update

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import co.camilo.readerldx.BuildConfig
import co.camilo.readerldx.R
import co.camilo.readerldx.remote.RemoteError
import co.camilo.readerldx.remote.RemoteHttp
import java.io.File
import java.io.IOException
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
    /** Downloaded and checked; Android's installer has been opened with it and can be opened again. */
    data class Ready(val release: Release) : UpdateState
}

/**
 * Updates from the project's GitHub releases. Android's installer does the installing: it asks for permission
 * and confirmation, and refuses an APK not signed with the installed app's key.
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
    var automatic by mutableStateOf(prefs.getBoolean("automatic", false))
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

    /** Downloads the release on offer, unless it is here already, and opens the installer with it. */
    fun update() {
        // A tap on Update while an automatic check runs wins over it.
        val release = when (val s = state) {
            is UpdateState.Available -> s.release
            is UpdateState.Ready -> s.release
            else -> return
        }
        job?.cancel()
        state = UpdateState.Downloading(release, null)
        job = scope.launch {
            val me = coroutineContext[Job]
            try {
                val apk = File(dir, "lumbre-${release.version}.apk")
                if (!matches(apk, release)) {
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
                    if (!matches(apk, release)) throw DamagedDownload()
                }
                state = UpdateState.Ready(release)
                install(apk)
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

    private fun install(apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.shared", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private suspend fun matches(file: File, release: Release) = withContext(Dispatchers.IO) { file.isFile && sha256(file) == release.sha256 }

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

internal fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
