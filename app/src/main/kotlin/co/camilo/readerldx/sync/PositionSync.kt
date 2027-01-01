package co.camilo.readerldx.sync

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import co.camilo.readerldx.App
import co.camilo.readerldx.book.BookStore
import co.camilo.readerldx.remote.JellyfinClient
import co.camilo.readerldx.remote.RemoteError
import co.camilo.readerldx.remote.RemoteLibrary
import co.camilo.readerldx.remote.Server
import co.camilo.readerldx.remote.ServerStore
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps reading positions in step with the Jellyfin servers books were downloaded from, where the Lumbre plugin is
 * installed. The newest position wins. Whatever can't be sent now goes as soon as there is a network, app open or not.
 */
class PositionSync(
    private val context: Context,
    private val store: BookStore,
    private val library: RemoteLibrary,
    private val servers: ServerStore,
    private val plugin: LumbrePlugin,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** One at a time, so the same position isn't sent twice. */
    private val sending = Mutex()

    /** The position another device left [bookId] at, if it is newer than this one's. */
    suspend fun newer(bookId: String): RemotePosition? {
        val (server, item) = source(bookId) ?: return null
        // As it is now: pages turned while the server answers don't hide that the other device was ahead.
        val moved = store.moved(bookId)
        return quietly { plugin.get(server, item) }.getOrNull()?.takeIf { it.modified > moved }
    }

    /** Sends every position that hasn't been. */
    fun push() {
        if (pending().isEmpty()) return
        // Now if possible, and later in case there is no network or the app goes away first.
        val jobs = context.getSystemService(JobScheduler::class.java)
        jobs.schedule(
            JobInfo.Builder(JobId, ComponentName(context, PositionSyncJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setMinimumLatency(LaterMillis).build(),
        )
        scope.launch { if (pushPending()) jobs.cancel(JobId) }
    }

    /** Whether nothing is left to send, or nothing that trying again would help. */
    suspend fun pushPending(): Boolean = sending.withLock {
        // Servers out of reach, each tried once: every book of theirs would only wait as long again.
        val away = mutableSetOf<Server>()
        for (id in pending()) {
            val (server, item) = source(id)?.takeIf { it.first !in away } ?: continue
            val moved = store.moved(id)
            val position = store.position(id) ?: continue
            // One the server turned down for a newer one is settled too: the next opening goes there.
            quietly { plugin.put(server, item, RemotePosition.of(position, moved)) }
                .onSuccess { store.setSynced(id, moved) }
                .onFailure { if (it is RemoteError.Network || it is IOException || it is RemoteError.Http && it.code >= 500) away += server }
        }
        away.isEmpty()
    }

    private fun pending() = store.unsynced().filter { source(it) != null }

    /** The server [bookId] was downloaded from, with its id there. */
    private fun source(bookId: String) = library.sources(bookId).firstNotNullOfOrNull { (serverId, publication) ->
        val server = servers.get(serverId)?.takeIf { it.username.isNotEmpty() && JellyfinClient.baseOf(it) != null }
        val item = JellyfinClient.itemOf(publication)
        if (server != null && item != null) server to item else null
    }

    /** Reading never waits for sync or hears of its failures. */
    private suspend fun <T> quietly(work: suspend () -> T): Result<T> = runCatching { work() }.onFailure {
        if (it is CancellationException) throw it
        Log.i("PositionSync", "Not synced: $it")
    }

    private companion object {
        const val JobId = 1
        const val LaterMillis = 15_000L
    }
}

/** Sends positions once there is a network. */
class PositionSyncJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = CoroutineScope(Dispatchers.IO).launch { jobFinished(params, !(application as App).sync.pushPending()) }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }
}
