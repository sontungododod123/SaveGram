package com.savegram.app.data.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.system.ErrnoException
import android.system.OsConstants
import android.util.LruCache
import com.savegram.app.data.db.DownloadDao
import com.savegram.app.data.log.AppLog
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Progress
import com.savegram.app.domain.model.QueueSnapshot
import com.savegram.app.domain.model.WHOLE_POST
import com.savegram.app.domain.repository.DownloadRequest
import com.savegram.app.domain.repository.MediaRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.domain.words
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

internal fun isNoSpace(e: Throwable): Boolean = generateSequence(e) { it.cause }
    .any { (it is ErrnoException && it.errno == OsConstants.ENOSPC) || "ENOSPC" in it.message.orEmpty() }

/** Works through the queued rows with a few parallel slots. Only [DownloadWorker] runs it. */
@Singleton
class DownloadEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: DownloadDao,
    private val media: MediaRepository,
    private val settings: SettingsRepository,
    private val saver: MediaSaver,
    client: OkHttpClient,
) {
    private val downloader = FileDownloader(client)
    private val partials = File(context.noBackupFilesDir, "partial")
    private val jobs = ConcurrentHashMap<Long, Job>()
    private val received = AtomicLong()
    private val turn = Mutex()
    private val _state = MutableStateFlow(QueueSnapshot())
    val state: StateFlow<QueueSnapshot> = _state

    /** What a post consisted of when it was looked up, and when that was. */
    private class Look(val posts: List<MediaPost>, val at: Long)

    private val looks = LruCache<LinkTarget, Look>(8)
    private val asking = Platform.entries.associateWith { Mutex() }

    /** How much room the running files have been promised, by task. */
    private val promised = HashMap<Long, Long>()
    private val room = Mutex()

    private val finished = AtomicInteger()
    private val failed = AtomicInteger()

    /** How many files were saved and how many failed since the last call. */
    fun takeResults(): Pair<Int, Int> {
        _state.update { it.copy(done = 0) }
        return finished.getAndSet(0) to failed.getAndSet(0)
    }

    val isRunning: Boolean get() = turn.isLocked

    /**
     * False when the network went away and the rest has to wait for it. A worker that replaces another one waits here
     * until the old one has let go of its files.
     */
    suspend fun drain(): Boolean = turn.withLock { drainQueue() }

    /** The platforms that still want to be left alone. */
    private fun resting(): Set<Platform> {
        val now = System.currentTimeMillis()
        return _state.updateAndGet { state -> if (state.resting.values.all { it > now }) state else state.copy(resting = state.resting.filterValues { it > now }) }.resting.keys
    }

    private suspend fun drainQueue(): Boolean {
        partials.mkdirs()
        dao.requeueRunning()
        removeLeftovers()
        val offline = AtomicBoolean()
        val busy = AtomicInteger()
        try {
            coroutineScope {
                val meter = launch { measureSpeed() }
                val slots = List(settings.settings.first().parallel) {
                    launch {
                        while (!offline.get()) {
                            busy.incrementAndGet()
                            val resting = resting()
                            val task = dao.claimNext(resting)
                            if (task == null) {
                                // Stay around while others work: the user may add more in the meantime. The same goes for files whose platform rests.
                                val later = resting.isNotEmpty() && dao.queuedOf(resting) > 0
                                if (busy.decrementAndGet() == 0 && !later) break
                                delay(if (later) 2_000 else 500)
                                continue
                            }
                            // Registered before it starts, so a pause always finds either the job or the changed status.
                            val earlier = jobs[task.id]
                            val job = launch(start = CoroutineStart.LAZY) {
                                // Paused and resumed while the file was going to the gallery: that has to end first, or it is saved twice.
                                withContext(NonCancellable) { earlier?.join() }
                                run(task, offline)
                            }
                            jobs[task.id] = job
                            job.start()
                            job.join()
                            jobs.remove(task.id, job)
                            _state.update { it.copy(progress = it.progress - task.id) }
                            busy.decrementAndGet()
                        }
                    }
                }
                slots.forEach { it.join() }
                meter.cancel()
            }
        } finally {
            jobs.clear()
            _state.update { QueueSnapshot(resting = it.resting, done = it.done) }
            // Stopped from outside, e.g. because the Wi-Fi is gone: what was running waits now, and should say so.
            withContext(NonCancellable) { dao.requeueRunning() }
        }
        return !offline.get()
    }

    /** Call after the row's status was changed; returns once the transfer has really stopped. */
    suspend fun stop(id: Long) {
        jobs[id]?.cancelAndJoin()
    }

    suspend fun stopAll() = jobs.values.toList().forEach { it.cancelAndJoin() }

    suspend fun discardPartial(id: Long): Unit = withContext(Dispatchers.IO) {
        partials.listFiles { _, name -> name.startsWith("$id.") }?.forEach { it.delete() }
    }

    /** Deletes the partial files of rows that are finished or gone. They can be as large as the files themselves. */
    suspend fun removeLeftovers(): Unit = withContext(Dispatchers.IO) {
        // Listed before the rows are read, so that a download starting right now is not mistaken for a leftover.
        val files = partials.listFiles().orEmpty()
        val open = dao.openIds().toSet()
        files.filter { it.name.substringBefore('.').toLongOrNull() !in open }.forEach { it.delete() }
    }

    private fun part(id: Long) = File(partials, "$id.part")

    /** The separate sound of a video, only there once it is complete. */
    private fun sound(id: Long) = File(partials, "$id.sound")

    private suspend fun measureSpeed() {
        while (true) {
            received.set(0)
            delay(1_000)
            val bytes = received.get()
            _state.update { it.copy(bytesPerSecond = bytes) }
        }
    }

    private suspend fun run(task: DownloadTask, offline: AtomicBoolean) {
        if (dao.status(task.id) != DownloadStatus.RUNNING) return
        val part = part(task.id)
        try {
            if (task.itemIndex < 0) return expand(task)
            val sound = transfer(task, part)
            // Once the file goes to the gallery the row must follow, or a late "pause" would save it twice.
            withContext(Dispatchers.IO + NonCancellable) { finish(task, part, sound) }
            finished.incrementAndGet()
            _state.update { it.copy(done = it.done + 1) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val kind = kindOf(e)
            if (kind == ErrorKind.NETWORK && !isOnline()) {
                offline.set(true)
                dao.leaveRunning(task.id, DownloadStatus.QUEUED, null)
                return
            }
            val retryAt = (e as? AppException)?.retryAt ?: 0
            if (kind == ErrorKind.RATE_LIMITED && retryAt > System.currentTimeMillis()) {
                // The other files would only be refused as well. They go on when the platform has had its rest.
                _state.update { it.copy(resting = it.resting + (task.platform to retryAt)) }
                dao.leaveRunning(task.id, DownloadStatus.QUEUED, null)
                return
            }
            AppLog.d("download", "#${task.id} ${task.platform} failed: $kind", e)
            dao.leaveRunning(task.id, DownloadStatus.FAILED, kind)
            failed.incrementAndGet()
            _state.update { it.copy(done = it.done + 1) }
            // Only the person can end this, so asking for the others has to wait for them.
            if (kind == ErrorKind.CHECKPOINT) dao.pauseAll(task.platform)
            // The next file would hit the same wall; keep the queue for when there is space again.
            if (kind == ErrorKind.NO_SPACE) {
                dao.pauseAll()
                jobs.forEach { (id, job) -> if (id != task.id) job.cancel() }
            }
        } finally {
            withContext(NonCancellable) { room.withLock { promised.remove(task.id) } }
        }
    }

    /** Waits until there is room for [bytes] beside what the other running files were promised. */
    private suspend fun reserve(id: Long, bytes: Long) {
        while (true) {
            room.withLock {
                promised.remove(id)
                val free = partials.usableSpace
                // The others only make it less.
                if (free < bytes) throw AppException(ErrorKind.NO_SPACE)
                if (free >= promised.values.sum() + bytes) {
                    promised[id] = bytes
                    return
                }
            }
            delay(500)
        }
    }

    /** Looks a whole post up once and queues its files. They go first, or a long page would look up all its posts before the first file. */
    private suspend fun expand(task: DownloadTask) {
        val config = settings.settings.first()
        val files = post(LinkParser.parse(task.sourceUrl), task).items
            .filter { task.itemIndex == WHOLE_POST || it.type == task.type }
            .map { DownloadRequest(it, it.pick(config.quality, config.watermark)).toTask(task.createdAt).copy(ahead = true) }
        dao.expand(task.id, files)
    }

    /** Looked up once for all files of a post: their links expire together. */
    private suspend fun post(target: LinkTarget?, task: DownloadTask): MediaPost {
        target ?: throw AppException(ErrorKind.BAD_LINK)
        val posts = asking.getValue(task.platform).withLock {
            looks[target]?.takeIf { System.currentTimeMillis() - it.at < LOOK_MS }?.posts
                ?: media.extract(target).also { looks.put(target, Look(it, System.currentTimeMillis())) }
        }
        return posts.find { it.id == task.postId } ?: throw AppException(ErrorKind.DELETED)
    }

    /** Fetches the file into [part]. Returns the file with the sound if that comes separately. */
    private suspend fun transfer(task: DownloadTask, part: File): File? {
        var source = task
        var total = task.totalBytes
        var refreshed = false
        var attempt = 0
        while (true) {
            try {
                if (source.url.isEmpty()) {
                    refreshed = true
                    source = fresh(task)
                }
                val sound = source.audioUrl?.let { url ->
                    sound(task.id).also { file ->
                        val partial = File(partials, "${task.id}.sound.part")
                        if (!file.exists()) downloader.download(url, partial).also { partial.renameTo(file) }
                    }
                }
                var lastShown = 0L
                downloader.download(
                    source.url, part, total,
                    onTotal = {
                        total = it
                        dao.setTotal(task.id, it)
                        // Twice the size: the file is copied into the gallery before the partial one goes away. Joining makes one more.
                        reserve(task.id, it * (if (sound == null) 2 else 3) + SPARE_BYTES)
                    },
                    onBytes = { read, done, size ->
                        received.addAndGet(read.toLong())
                        val now = System.currentTimeMillis()
                        if (now - lastShown > 250) {
                            lastShown = now
                            _state.update { it.copy(progress = it.progress + (task.id to Progress(done, size))) }
                        }
                    },
                )
                return sound
            } catch (e: HttpStatusException) {
                when {
                    // Signed links expire, which is normal for a long queue: ask the post page for a new one, once.
                    e.code in 400..410 && !refreshed -> {
                        refreshed = true
                        source = fresh(task)
                    }
                    (e.code < 500 && e.code != 429) || ++attempt > MAX_RETRIES -> throw e
                    else -> backOff(attempt)
                }
            } catch (e: IOException) {
                if (isNoSpace(e) || !isOnline() || ++attempt > MAX_RETRIES) throw e
                backOff(attempt)
            }
        }
    }

    private suspend fun backOff(attempt: Int) = delay((1_000L shl attempt) + Random.nextLong(1_000))

    /** [task] with addresses that were looked up just now. */
    private suspend fun fresh(task: DownloadTask): DownloadTask {
        val target = LinkParser.parse(task.sourceUrl) ?: throw AppException(ErrorKind.BAD_LINK)
        val item = if (target is LinkTarget.Profile) {
            media.avatar(media.profile(target.platform, target.username)) // the only file whose source is a profile
        } else {
            val post = post(target, task)
            if (task.type == MediaType.AUDIO && !task.extractAudio) post.audio else post.items.find { it.index == task.itemIndex }
        }
        val config = settings.settings.first()
        // The size chosen when the file was queued, as long as it still exists.
        val variant = item?.run { variants.find { it.name != null && it.name == task.variant } ?: pick(config.quality, config.watermark) }
            ?: throw AppException(ErrorKind.PARSE, "no URL in post")
        val found = DownloadRequest(item, variant, task.extractAudio).toTask(task.createdAt)
        dao.setUrl(task.id, found.url, found.audioUrl, found.variant)
        return task.copy(url = found.url, audioUrl = found.audioUrl)
    }

    private suspend fun finish(task: DownloadTask, part: File, sound: File?) {
        val made = File(partials, "${task.id}.out")
        try {
            if (FileKind.of(part, if (task.extractAudio) MediaType.VIDEO else task.type) == null) {
                part.delete()
                throw AppException(ErrorKind.PARSE, "server sent something that is not media")
            }
            val file = when {
                task.extractAudio -> made.also { Remuxer.sound(context, Uri.fromFile(part), it) }
                sound != null -> made.also { Remuxer.join(context, part, sound, it) }
                else -> part
            }
            val kind = FileKind.of(file, task.type) ?: throw AppException(ErrorKind.PARSE)
            val saved = try {
                saver.publish(file, kind, task)
            } catch (e: Exception) {
                throw if (isNoSpace(e)) e else AppException(ErrorKind.STORAGE, e.message, e)
            }
            dao.setDone(
                task.id, saved.name, saved.mime, saved.uri.toString(), file.length(), System.currentTimeMillis(), words(task.username, task.caption, saved.name),
            )
            discardPartial(task.id)
        } finally {
            made.delete()
        }
    }

    private fun isOnline(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        return manager.getNetworkCapabilities(manager.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    private fun kindOf(e: Exception): ErrorKind = when {
        e is AppException -> e.kind
        isNoSpace(e) -> ErrorKind.NO_SPACE
        e is HttpStatusException && e.code in setOf(404, 410) -> ErrorKind.DELETED
        e is HttpStatusException && e.code in 400..499 && e.code != 429 -> ErrorKind.VERIFY
        e is IOException -> ErrorKind.NETWORK
        else -> ErrorKind.UNKNOWN
    }

    private companion object {
        const val MAX_RETRIES = 4
        const val SPARE_BYTES = 20_000_000L

        /** Signed links live for hours. */
        const val LOOK_MS = 5 * 60_000L
    }
}
