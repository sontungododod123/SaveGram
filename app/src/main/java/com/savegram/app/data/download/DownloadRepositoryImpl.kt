package com.savegram.app.data.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.core.net.toUri
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.savegram.app.data.db.DownloadDao
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.Favourite
import com.savegram.app.domain.model.HOPELESS
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.QueueSnapshot
import com.savegram.app.domain.model.Waiting
import com.savegram.app.domain.model.mediaKey
import com.savegram.app.domain.plain
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.DownloadRequest
import com.savegram.app.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Singleton
class DownloadRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: DownloadDao,
    private val engine: DownloadEngine,
    private val saver: MediaSaver,
    private val settings: SettingsRepository,
) : DownloadRepository {
    override val queue: StateFlow<QueueSnapshot> = engine.state
    override val waiting: Flow<Waiting?> = combine(network(), settings.settings.map { it.wifiOnly }) { network, wifiOnly ->
        when {
            network?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != true -> Waiting.NETWORK
            wifiOnly && !network.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) -> Waiting.WIFI
            else -> null
        }
    }.distinctUntilChanged()
    override val downloadedKeys: Flow<Set<String>> = dao.doneKeys().map { it.toSet() }.distinctUntilChanged()

    init {
        // A changed limit or Wi-Fi rule restarts the worker; running files carry on from their partial data.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            settings.settings.map { it.parallel to it.wifiOnly }.distinctUntilChanged().drop(1).collect {
                if (dao.pending() > 0) start(restart = true)
            }
        }
    }

    override fun recent() = dao.recent()
    override fun saved() = dao.saved()
    override fun left() = dao.left().distinctUntilChanged()
    override suspend fun find(uri: String) = dao.byFile(uri)
    override suspend fun get(id: Long) = dao.get(id)

    // shortcut: the list stops at 1000 rows, older ones are reachable through search; use Paging if that is not enough.
    override fun history(query: String, platform: Platform?): Flow<List<DownloadTask>> {
        val words = query.plain()
        if (words.isEmpty()) return dao.history(platform, MAX_ROWS)
        // SQLite only knows the capitals of plain letters, and nothing of accents.
        return dao.history(platform, Int.MAX_VALUE).map { rows ->
            rows.filter { words in it.username.lowercase() || words in it.caption.plain() || words in it.fileName.orEmpty().lowercase() }.take(MAX_ROWS)
        }.flowOn(Dispatchers.Default)
    }

    override val favourites: Flow<Set<String>> = dao.favourites().map { it.toSet() }
    override suspend fun favour(uri: String, on: Boolean) =
        if (on) dao.favour(Favourite(uri, System.currentTimeMillis())) else dao.unfavour(listOf(uri))

    override suspend fun enqueue(requests: List<DownloadRequest>, skipExisting: Boolean): Int {
        val known = (if (skipExisting) dao.knownKeys() else dao.openKeys()).toSet()
        val now = System.currentTimeMillis()
        val (waiting, new) = requests.map { it.item.files to it.toTask(now).copy(ahead = !skipExisting) }.distinctBy { (_, task) -> task.mediaKey }
            .partition { (_, task) -> task.mediaKey in known }
        new.chunked(200).forEach { rows ->
            dao.deleteFailed(rows.map { (_, task) -> task.mediaKey })
            dao.insert(rows.map { (_, task) -> task })
        }
        val resumed = if (skipExisting) 0 else waiting.map { (_, task) -> task.mediaKey }.chunked(SQL_VALUES).sumOf { keys ->
            dao.moveAhead(keys)
            dao.resumeAhead(keys)
        }
        if (new.isNotEmpty() || resumed > 0) start()
        return new.sumOf { (files) -> files } + resumed
    }

    override suspend fun missing(keys: Set<String>): Set<String> {
        if (keys.isEmpty()) return emptySet()
        val there = saver.present() ?: return emptySet()
        return dao.savedAt().filter { it.mediaKey in keys }.groupBy { it.mediaKey }
            .filterValues { files -> files.none { it.outputUri?.toUri()?.let(saver::place) in there } }.keys
    }

    override suspend fun forget(keys: Set<String>) = keys.chunked(SQL_VALUES).forEach { dao.deleteSaved(it) }

    override suspend fun pause(id: Long) {
        dao.setStatus(id, DownloadStatus.PAUSED)
        engine.stop(id)
    }

    override suspend fun cancel(id: Long) {
        dao.setStatus(id, DownloadStatus.CANCELED)
        engine.stop(id)
        engine.discardPartial(id)
    }

    override suspend fun resume(id: Long) {
        dao.queueFirst(id)
        start()
    }

    override suspend fun pauseAll() {
        dao.pauseAll()
        engine.stopAll()
    }

    override suspend fun resumeAll() {
        dao.resumeAll()
        start()
    }

    override suspend fun retryFailed() {
        dao.retryFailed(HOPELESS)
        start()
    }

    override suspend fun remove(task: DownloadTask, deleteFile: Boolean) {
        engine.stop(task.id)
        engine.discardPartial(task.id)
        if (deleteFile) task.outputUri?.let {
            saver.delete(it.toUri())
            dao.unfavour(listOf(it))
        }
        dao.delete(task.id)
    }

    override suspend fun forgetFiles(uris: List<String>) = uris.chunked(SQL_VALUES).forEach {
        dao.deleteFiles(it)
        dao.unfavour(it)
    }

    override suspend fun clearHistory() {
        dao.deleteFinished()
        engine.removeLeftovers()
    }

    private fun network(): Flow<NetworkCapabilities?> = callbackFlow {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(capabilities)
            }

            override fun onLost(network: Network) {
                trySend(null)
            }
        }
        send(manager.getNetworkCapabilities(manager.activeNetwork))
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }

    private suspend fun start(restart: Boolean = false) {
        // Append while downloads run: with KEEP, a worker that is just finishing could miss the new rows. Otherwise
        // replace, because a worker waiting out its retry delay would hold back what the user just asked for.
        val policy = if (engine.isRunning && !restart) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE
        val network = if (settings.settings.first().wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val work = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, policy, work)
    }

    private companion object {
        const val WORK_NAME = "downloads"
        const val MAX_ROWS = 1000

        /** Older versions of Android take 999 at a time. */
        const val SQL_VALUES = 500
    }
}

internal fun DownloadRequest.toTask(now: Long): DownloadTask {
    val type = if (extractAudio) MediaType.AUDIO else item.type
    val sound = variant?.audioUrl
    return DownloadTask(
        mediaKey = mediaKey(item.platform, item.postId, item.index, type),
        platform = item.platform, username = item.username, postId = item.postId, itemIndex = item.index,
        type = type, extractAudio = extractAudio,
        url = sound?.takeIf { extractAudio } ?: variant?.url.orEmpty(), audioUrl = sound?.takeIf { !extractAudio }, sourceUrl = item.sourceUrl, thumbnailUrl = item.thumbnailUrl,
        caption = item.caption, takenAt = item.takenAt, createdAt = now, variant = variant?.name,
    )
}
