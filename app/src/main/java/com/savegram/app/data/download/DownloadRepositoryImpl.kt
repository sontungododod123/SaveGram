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
import com.savegram.app.data.log.AppLog
import com.savegram.app.domain.hashtags as hashtagsIn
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
import com.savegram.app.domain.words
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    // Thousands of keys, and they change with every file: not on the main thread.
    override val downloadedKeys: Flow<Set<String>> = dao.doneKeys().map { it.toSet() }.distinctUntilChanged().flowOn(Dispatchers.Default)
    override suspend fun savedKeys() = withContext(Dispatchers.Default) { dao.savedKeys().toSet() }

    init {
        // Neither is worth taking the app down for, should the phone refuse to read or write.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> AppLog.d("downloads", "left undone", e) })
        // A changed limit or Wi-Fi rule restarts the worker; running files carry on from their partial data.
        scope.launch {
            settings.settings.map { it.parallel to it.wifiOnly }.distinctUntilChanged().drop(1).collect {
                if (dao.pending() > 0) start(restart = true)
            }
        }
        // Files from before version 1.0.18 have not been read for the search yet.
        scope.launch {
            generateSequence { 0 }.forEach { _ ->
                val rows = dao.unworded().ifEmpty { return@launch }
                dao.setWords(rows.map { it.id to words(it.username, it.caption, it.fileName) })
            }
        }
    }

    override fun recent() = dao.recent()

    /** Without what was deleted in another app meanwhile. */
    override fun saved() = dao.saved().distinctUntilChanged().map { rows ->
        rows.filter { row -> row.outputUri?.toUri()?.takeIf { it.scheme == "content" }?.let { saver.isThere(it) } ?: true }
    }.flowOn(Dispatchers.IO)
    override fun left() = dao.left().distinctUntilChanged()
    override suspend fun savedSince(millis: Long) = dao.savedSince(millis)
    override suspend fun find(uri: String) = dao.byFile(uri)
    override suspend fun get(id: Long) = dao.get(id)
    override suspend fun ofPost(platform: Platform, postId: String) = dao.ofPost(platform, postId)
    override suspend fun origins() = withContext(Dispatchers.Default) { dao.origins().associateBy { it.outputUri } }
    override fun watch(keys: Collection<String>) = dao.watch(keys.take(SQL_VALUES))
    override suspend fun savedBetween(from: Long, to: Long) = dao.savedBetween(from, to)

    // shortcut: the list stops at 1000 rows, older ones are reachable through search; use Paging if that is not enough.
    override fun history(query: String, platform: Platform?) = dao.history(query.like(), platform, MAX_ROWS)
    override suspend fun filesWith(query: String) = dao.filesWith(query.like()).toSet()

    /** As it stands in [DownloadTask.words], and nothing in it means anything to SQLite. */
    private fun String.like() = trim().plain().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    override suspend fun hashtags(): List<Pair<String, Int>> = withContext(Dispatchers.Default) {
        // The same word is written with and without capitals. The way most people write it is shown.
        dao.taggedCaptions().flatMap { caption -> hashtagsIn(caption).distinctBy { it.lowercase() } }.groupBy { it.lowercase() }.values
            .map { same -> same.groupingBy { it }.eachCount().maxBy { it.value }.key to same.size }.sortedByDescending { it.second }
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
            val keys = rows.map { (_, task) -> task.mediaKey }
            dao.deleteFailed(keys)
            dao.deleteThrown(keys)
            dao.insert(rows.map { (_, task) -> task })
        }
        val resumed = if (skipExisting) 0 else waiting.map { (_, task) -> task.mediaKey }.chunked(SQL_VALUES).sumOf { keys ->
            dao.moveAhead(keys)
            dao.resumeAhead(keys)
        }
        if (new.isNotEmpty() || resumed > 0) start()
        return new.sumOf { (files) -> files } + resumed
    }

    override suspend fun missing(keys: Set<String>): Set<String> = withContext(Dispatchers.Default) {
        if (keys.isEmpty()) return@withContext emptySet()
        val there = saver.present() ?: return@withContext emptySet()
        dao.savedAt().filter { it.mediaKey in keys }.groupBy { it.mediaKey }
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
        val row = dao.get(id) ?: return
        // A file that is saved already keeps its row until, and even if never, the new one is here.
        if (row.status == DownloadStatus.DONE) dao.insert(
            listOf(
                row.copy(
                    id = 0, status = DownloadStatus.QUEUED, ahead = true, createdAt = System.currentTimeMillis(), totalBytes = 0,
                    fileName = null, mime = null, outputUri = null, finishedAt = 0,
                ),
            ),
        ) else dao.queueFirst(id)
        start()
    }

    override suspend fun cancelPaused() {
        dao.deletePaused()
        engine.removeLeftovers()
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
        val uri = task.outputUri
        if (uri == null) dao.delete(task.id) else if (deleteFile) throwAway(listOf(uri)) else dao.hide(task.id)
    }

    override val thrown = MutableStateFlow(emptySet<String>())
    override val galleryChanges = MutableStateFlow(0)

    override fun settle() {
        thrown.value = emptySet()
    }

    /** Leaving in the middle must not separate a file from what is written about it. */
    override suspend fun throwAway(uris: Collection<String>): Set<String> = withContext(NonCancellable) {
        val gone = uris.filterTo(mutableSetOf()) { if (saver.hasTrash) saver.trash(it.toUri()) else saver.delete(it.toUri()) }
        gone.chunked(SQL_VALUES).forEach {
            dao.setThrown(it, thrown = true)
            if (!saver.hasTrash) dao.unfavour(it) // otherwise it is liked again when it comes back
        }
        if (saver.hasTrash && gone.isNotEmpty()) thrown.value = gone
        galleryChanges.update { it + 1 }
        uris.toSet() - gone
    }

    override suspend fun restore(uris: Collection<String>): Set<String> = withContext(NonCancellable) {
        val back = uris.filterTo(mutableSetOf()) { saver.trash(it.toUri(), out = true) }
        back.chunked(SQL_VALUES).forEach { dao.setThrown(it, thrown = false) }
        thrown.update { it - back }
        galleryChanges.update { it + 1 }
        uris.toSet() - back
    }

    override suspend fun deleteForGood(uris: Collection<String>): Set<String> = withContext(NonCancellable) {
        val gone = uris.filterTo(mutableSetOf()) { saver.delete(it.toUri()) }
        gone.chunked(SQL_VALUES).forEach {
            dao.setThrown(it, thrown = true)
            dao.unfavour(it)
        }
        thrown.update { it - gone }
        galleryChanges.update { it + 1 }
        uris.toSet() - gone
    }

    override suspend fun clearHistory() {
        dao.clearHistory()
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
            // The rule above does the real waiting. A pause that doubles every time would grow to hours on a train.
            .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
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
        caption = item.caption, takenAt = item.takenAt, createdAt = now, variant = variant?.name, words = words(item.username, item.caption, null),
    )
}
