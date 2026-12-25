package com.savegram.app.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.inspector.MediaExtractorCompat
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.savegram.app.data.db.AppDatabase
import com.savegram.app.data.download.DownloadEngine
import com.savegram.app.data.download.DownloadRepositoryImpl
import com.savegram.app.data.download.DownloadWorker
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.data.download.Remuxer
import com.savegram.app.data.download.toTask
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.HOPELESS
import com.savegram.app.domain.model.Highlight
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.MediaVariant
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.domain.model.WHOLE_POST
import com.savegram.app.domain.model.WHOLE_POST_ONE_TYPE
import com.savegram.app.domain.model.Waiting
import com.savegram.app.domain.model.mediaKey
import com.savegram.app.domain.repository.DownloadRequest
import com.savegram.app.domain.repository.MediaRepository
import com.savegram.app.domain.repository.SettingsRepository
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

/** Runs the real queue against a real database and a local server; only the gallery is simulated. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@OptIn(UnstableApi::class)
class DownloadEngineTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    private val dao = db.downloads()
    private val server = MockWebServer()
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(5_000)
    private val active = AtomicInteger()
    private val mostActive = AtomicInteger()
    private var lookUps = 0

    /** While set, whoever asks for the settings waits, which holds a file between "downloaded" and "in the gallery". */
    @Volatile private var hold: CompletableDeferred<Unit>? = null
    private val config = MutableStateFlow(AppSettings(parallel = 3))
    private val settings = object : SettingsRepository {
        override val settings = config.onEach { hold?.await() }
        override suspend fun update(change: (AppSettings) -> AppSettings) = error("not used")
    }

    /** Answers with a working URL for every post but "gone". */
    private val media = object : MediaRepository {
        override suspend fun extract(target: LinkTarget): List<MediaPost> {
            target as LinkTarget.Post
            lookUps++
            if (target.id == "GoneGoneGon") throw AppException(ErrorKind.DELETED)
            val items = List(if (target.id.startsWith("Album")) 3 else 1) {
                MediaItem(
                    Platform.INSTAGRAM, target.id, it, "demo", if (it == 2) MediaType.VIDEO else MediaType.IMAGE,
                    if (target.id == "Sizes111111") listOf(1080, 720, 360).map { w -> MediaVariant(server.url("/ok?$w").toString(), w, w) }
                    else listOf(MediaVariant(server.url(if (it == 2) "/mp4" else "/ok").toString())),
                    target.url,
                )
            }
            return listOf(MediaPost(Platform.INSTAGRAM, target.id, "demo", "", "", 0, target.url, items))
        }
        override suspend fun resolve(input: String) = error("not used")
        override suspend fun profile(platform: Platform, username: String, onGlimpse: (Profile) -> Unit) = error("not used")
        override suspend fun page(profile: Profile, tab: ProfileTab, cursor: String?) = error("not used")
        override suspend fun highlights(profile: Profile): List<Highlight> = error("not used")
        override suspend fun avatar(profile: Profile): MediaItem? = error("not used")
    }
    private val engine = DownloadEngine(context, dao, media, settings, MediaSaver(context, settings, dao), OkHttpClient())

    /** Two seconds of a NASA video as Facebook serves them, VP9 and AAC. */
    private fun clip(name: String) = javaClass.getResource("/av_${name.removePrefix("/")}.mp4")!!.readBytes()

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                mostActive.accumulateAndGet(active.incrementAndGet(), ::maxOf)
                Thread.sleep(20)
                active.decrementAndGet()
                return when (request.url.encodedPath) {
                    "/ok" -> MockResponse.Builder().body(Buffer().write(jpeg)).build()
                    "/mp4" -> MockResponse.Builder().body(Buffer().writeInt(24).writeUtf8("ftypisom").write(ByteArray(5_000))).build()
                    "/held" -> {
                        hold = CompletableDeferred()
                        MockResponse.Builder().body(Buffer().write(jpeg)).build()
                    }
                    "/huge" -> MockResponse.Builder().body(Buffer().write(jpeg)).setHeader("Content-Length", "1000000000000000").build()
                    "/slow" -> MockResponse.Builder().body(Buffer().write(jpeg)).bodyDelay(30, TimeUnit.SECONDS).build()
                    "/video", "/sound" -> MockResponse.Builder().body(Buffer().write(clip(request.url.encodedPath))).build()
                    "/html" -> MockResponse(body = "<!DOCTYPE html><html></html>")
                    else -> MockResponse(code = 403)
                }
            }
        }
        server.start()
    }

    @After fun stop() {
        server.close()
        db.close()
    }

    private fun task(post: String, path: String?) = DownloadTask(
        mediaKey = post, platform = Platform.INSTAGRAM, username = "demo", postId = post, itemIndex = 0, type = MediaType.IMAGE,
        extractAudio = false, url = path?.let { server.url(it).toString() }.orEmpty(),
        sourceUrl = "https://www.instagram.com/p/$post/", thumbnailUrl = null, caption = "", takenAt = 1_700_000_000, createdAt = 0,
    )

    private fun run(vararg tasks: DownloadTask): List<DownloadTask> = runBlocking {
        dao.insert(tasks.toList())
        withTimeout(60_000) { assertTrue(engine.drain()) }
        tasks.indices.map { dao.get(it + 1L)!! }
    }

    @Test fun emptiesALongQueueWithinTheLimit() {
        val result = run(*Array(120) { task("Post%07d".format(it), "/ok") })
        assertEquals(mapOf(DownloadStatus.DONE to 120), result.groupingBy { it.status }.eachCount())
        assertEquals("SaveGram", config.value.folder)
        assertTrue(result.all { it.outputUri != null && it.mime == "image/jpeg" && it.fileName!!.endsWith(".jpg") })
        assertTrue("at most 3 at a time, was $mostActive", mostActive.get() in 2..3)
        assertEquals(0, lookUps)
    }

    @Test fun looksUpExpiredAndMissingLinks() {
        val (expired, missing) = run(task("Expired1111", "/403"), task("Missing1111", null))
        assertEquals(DownloadStatus.DONE, expired.status)
        assertEquals(DownloadStatus.DONE, missing.status)
        assertEquals(2, lookUps)
    }

    @Test fun theChosenSizeIsKeptWhenTheLinkExpires() {
        val (chosen, default) = run(task("Sizes111111", "/403").copy(variant = "720×720"), task("Sizes111111", null).copy(mediaKey = "x"))
        assertTrue(chosen.url, chosen.url.endsWith("?720"))
        assertTrue(default.url, default.url.endsWith("?1080"))
        assertEquals("1080×1080", default.variant)
    }

    @Test fun whatIsOnItsWayIsNotQueuedTwice() = runBlocking {
        if (!WorkManager.isInitialized()) WorkManager.initialize(context, Configuration.Builder().setExecutor {}.build())
        val downloads = DownloadRepositoryImpl(context, dao, engine, MediaSaver(context, settings, dao), settings)
        fun request(post: String) = DownloadRequest(
            MediaItem(Platform.INSTAGRAM, post, 0, "demo", MediaType.IMAGE, emptyList(), "https://www.instagram.com/p/$post/"), null,
        )
        assertEquals(1, downloads.enqueue(listOf(request("Once1111111")), skipExisting = false))
        assertEquals("a second tap", 0, downloads.enqueue(listOf(request("Once1111111")), skipExisting = false))
        dao.setDone(1, "a.jpg", "image/jpeg", "content://media/1", 5, 6, "")
        assertEquals("saved before, but wanted again", 1, downloads.enqueue(listOf(request("Once1111111")), skipExisting = false))
        dao.setThrown(listOf("content://media/1"), thrown = true)
        assertEquals("the deleted file does not count as saved", emptyList<String>(), dao.doneKeys().first())
        assertEquals(DownloadStatus.QUEUED, dao.status(2))
    }

    @Test fun onlyWhatMayWorkIsTriedAgain() = runBlocking {
        val failed = task("Failed11111", "/ok").copy(status = DownloadStatus.FAILED)
        dao.insert(listOf(failed.copy(error = ErrorKind.NETWORK), failed.copy(error = ErrorKind.PRIVATE), failed.copy(status = DownloadStatus.PAUSED)))
        dao.retryFailed(HOPELESS)
        assertEquals(listOf(DownloadStatus.QUEUED, DownloadStatus.FAILED, DownloadStatus.PAUSED), listOf(1L, 2L, 3L).map { dao.status(it) })
        assertEquals(null, dao.get(1)!!.error)
    }

    @Test fun theResultIsAnnouncedOnce() {
        run(task("GoneGoneGon", "/403"), task("Fine1111111", "/ok"), task("Fine2222222", "/ok"))
        val results = engine.takeResults()
        assertEquals(2 to 1, results)
        assertEquals(0 to 0, engine.takeResults())
        val vi = context.createConfigurationContext(android.content.res.Configuration().apply { setLocale(java.util.Locale.forLanguageTag("vi")) })
        assertEquals("Đã tải xong 2 file" to "1 file bị lỗi", DownloadWorker.summary(vi, results))
        assertEquals("3 file bị lỗi", DownloadWorker.summary(vi, 0 to 3)!!.first)
        assertEquals(null, DownloadWorker.summary(vi, 0 to 0))
    }

    @Test fun theReasonForWaitingIsKnown() = runBlocking {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val downloads = DownloadRepositoryImpl(context, dao, engine, MediaSaver(context, settings, dao), settings)
        fun connect(vararg capabilities: Int) {
            val network = ShadowNetworkCapabilities.newInstance()
            capabilities.forEach { shadowOf(network).addCapability(it) }
            shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, network)
        }
        connect()
        assertEquals(Waiting.NETWORK, downloads.waiting.first())
        connect(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        assertEquals(null, downloads.waiting.first())
        config.value = AppSettings(wifiOnly = true)
        assertEquals(Waiting.WIFI, downloads.waiting.first())
        connect(NetworkCapabilities.NET_CAPABILITY_INTERNET, NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        assertEquals(null, downloads.waiting.first())
    }

    @Test fun aWholePostBecomesItsFiles() = runBlocking {
        val saved = mediaKey(Platform.INSTAGRAM, "Album111111", 0, MediaType.IMAGE)
        dao.insert(
            listOf(
                task("Album111111", "/ok").copy(mediaKey = saved, status = DownloadStatus.DONE),
                task("Album111111", null).copy(itemIndex = WHOLE_POST),
                task("Album222222", null).copy(itemIndex = WHOLE_POST_ONE_TYPE, type = MediaType.IMAGE),
            ),
        )
        withTimeout(10_000) { assertTrue(engine.drain()) }
        val rows = dao.history("", null, 100).first()
        assertEquals("one look-up per post", 2, lookUps)
        assertEquals(
            "the saved file is not repeated, and only photos of the second post",
            setOf("Album111111:0", "Album111111:1", "Album111111:2", "Album222222:0", "Album222222:1"), rows.map { "${it.postId}:${it.itemIndex}" }.toSet(),
        )
        assertEquals(5, rows.size)
        assertEquals(emptyList<DownloadTask>(), rows.filter { it.status != DownloadStatus.DONE })
    }

    @Test fun oneFailureDoesNotStopTheOthers() {
        val (gone, html, fine) = run(task("GoneGoneGon", "/403"), task("Html1111111", "/html"), task("Fine1111111", "/ok"))
        assertEquals(DownloadStatus.FAILED to ErrorKind.DELETED, gone.status to gone.error)
        assertEquals(DownloadStatus.FAILED to ErrorKind.PARSE, html.status to html.error)
        assertEquals(DownloadStatus.DONE, fine.status)
    }

    @Test fun videoAndSoundAreJoined() {
        val both = task("Both1111111", "/video").copy(type = MediaType.VIDEO, audioUrl = server.url("/sound").toString())
        val (joined, expired) = run(both, both.copy(mediaKey = "x", postId = "AlbumBoth11", itemIndex = 2, sourceUrl = "https://www.instagram.com/p/AlbumBoth11/", audioUrl = server.url("/403").toString()))
        assertEquals(DownloadStatus.DONE to "video/mp4", joined.status to joined.mime)
        val size = clip("video").size + clip("sound").size
        assertTrue("${joined.totalBytes} of $size bytes", joined.totalBytes > size * 9L / 10)
        assertEquals("an expired sound is looked up like any other file", DownloadStatus.DONE to 1, expired.status to lookUps)
        assertEquals("nothing is left behind", emptyList<String>(), File(context.noBackupFilesDir, "partial").list()!!.toList())
    }

    /** Time and size of everything in one track. */
    private fun samples(file: File, track: Int): List<Pair<Long, Long>> = MediaExtractorCompat(context).run {
        setDataSource(Uri.fromFile(file), 0)
        selectTrack(track)
        generateSequence { if (sampleTrackIndex < 0) null else (sampleTime to sampleSize).also { advance() } }.toList().also { release() }
    }

    @Test fun joiningKeepsEveryFrame() {
        val files = listOf("video", "sound").map { name -> File(context.cacheDir, name).apply { writeBytes(clip(name)) } }
        val output = File(context.cacheDir, "joined.mp4")
        Remuxer.join(context, files[0], files[1], output)
        files.forEachIndexed { track, file ->
            val before = samples(file, 0).filter { it.first >= 0 }
            val after = samples(output, track)
            assertTrue("${before.size}", before.size > 20)
            assertEquals(before.map { it.second }, after.map { it.second })
            before.zip(after).forEach { (a, b) -> assertTrue("$a became $b", abs(a.first - b.first) < 1_000) }
        }
    }

    @Test fun onlyTheSoundIsFetchedWhenNothingElseIsWanted() {
        val item = MediaItem(Platform.FACEBOOK, "1", 0, "demo", MediaType.VIDEO, listOf(MediaVariant("v", audioUrl = "a")), "")
        assertEquals("a" to null, DownloadRequest(item, item.variants[0], extractAudio = true).toTask(0).let { it.url to it.audioUrl })
        assertEquals("v" to "a", DownloadRequest(item, item.variants[0]).toTask(0).let { it.url to it.audioUrl })
    }

    /** Version 1 is what everybody has who installed the app before 1.0.10. */
    @Test fun oldHistoryIsKept() = runBlocking {
        val schema = Json.parseToJsonElement(File("schemas/com.savegram.app.data.db.AppDatabase/1.json").readText()).jsonObject.getValue("database").jsonObject
        context.openOrCreateDatabase("old.db", 0, null).use { old ->
            schema.getValue("entities").jsonArray.forEach { entity ->
                old.execSQL(entity.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", "downloads"))
            }
            schema.getValue("entities").jsonArray.flatMap { it.jsonObject.getValue("indices").jsonArray }.forEach {
                old.execSQL(it.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", "downloads"))
            }
            schema.getValue("setupQueries").jsonArray.forEach { old.execSQL(it.jsonPrimitive.content) }
            old.execSQL(
                """INSERT INTO downloads (mediaKey, platform, username, postId, itemIndex, type, extractAudio, url, sourceUrl, caption, takenAt, createdAt,
                status, totalBytes, finishedAt) VALUES ('k','TIKTOK','demo','1',0,'VIDEO',0,'u','s','Hi',1,2,'DONE',3,4)""",
            )
            old.version = 1
        }
        val opened = Room.databaseBuilder(context, AppDatabase::class.java, "old.db").build()
        val row = opened.downloads().get(1)!!
        opened.close()
        assertEquals(listOf("k", "Hi", DownloadStatus.DONE, 3L, null), listOf(row.mediaKey, row.caption, row.status, row.totalBytes, row.audioUrl))
    }

    @Test fun pausingStopsARunningTransferAtOnce() = runBlocking {
        dao.insert(listOf(task("Slow1111111", "/slow")))
        val worker = async(Dispatchers.Default) { engine.drain() }
        withTimeout(10_000) { while (server.requestCount == 0) delay(20) }
        dao.setStatus(1, DownloadStatus.PAUSED)
        withTimeout(5_000) {
            engine.stop(1)
            assertTrue(worker.await())
        }
        assertEquals(DownloadStatus.PAUSED, dao.status(1))
    }

    @Test fun aStoppedWorkerLeavesNothingMarkedAsRunning() = runBlocking {
        dao.insert(listOf(task("Slow1111111", "/slow")))
        val worker = async(Dispatchers.Default) { engine.drain() }
        withTimeout(10_000) { while (server.requestCount == 0) delay(20) }
        worker.cancelAndJoin()
        assertEquals("e.g. the Wi-Fi is gone: the row waits, it does not run", DownloadStatus.QUEUED, dao.status(1))
    }

    @Test fun aFullDiskStopsTheOtherTransfersToo() = runBlocking {
        dao.insert(listOf(task("Slow1111111", "/slow"), task("Huge1111111", "/huge")))
        withTimeout(10_000) { assertTrue(engine.drain()) }
        assertEquals(DownloadStatus.PAUSED, dao.status(1))
        assertEquals(DownloadStatus.FAILED to ErrorKind.NO_SPACE, dao.get(2)!!.let { it.status to it.error })
    }

    @Test fun pausingAndResumingAtTheLastMomentSavesTheFileOnce() = runBlocking {
        dao.insert(listOf(task("Held1111111", "/held")))
        val worker = async(Dispatchers.Default) { engine.drain() }
        withTimeout(10_000) { while (hold == null) delay(5) }
        delay(300)
        dao.setStatus(1, DownloadStatus.PAUSED)
        val stopping = async(Dispatchers.Default) { engine.stop(1) }
        delay(100)
        dao.setStatus(1, DownloadStatus.QUEUED)
        delay(1_500) // long enough for another slot to look for work
        hold!!.complete(Unit)
        withTimeout(10_000) {
            stopping.await()
            assertTrue(worker.await())
        }
        assertEquals(DownloadStatus.DONE, dao.status(1))
        assertEquals("saved once", 1, shadowOf(context.contentResolver).insertStatements.size)
    }

    @Test fun partialFilesNobodyNeedsAreRemoved() = runBlocking {
        val folder = File(context.noBackupFilesDir, "partial").apply { mkdirs() }
        dao.insert(listOf(task("Failed11111", "/ok").copy(status = DownloadStatus.FAILED)))
        listOf("1.part", "7.part", "7.sound.part", "7.sound").forEach { File(folder, it).writeText("x") }
        engine.drain()
        assertEquals("a failed file can still be continued", listOf("1.part"), folder.list()!!.toList())
        File(folder, "1.sound.part").writeText("x")
        engine.discardPartial(1)
        assertEquals(emptyList<String>(), folder.list()!!.toList())
    }

    @Test fun aGalleryThatRefusesIsNotANetworkProblem() {
        Robolectric.buildContentProvider(FullGallery::class.java).create("media")
        assertEquals(DownloadStatus.FAILED to "STORAGE", run(task("Refused1111", "/ok")).single().let { it.status to it.error?.name })
    }

    class FullGallery : ContentProvider() {
        override fun onCreate() = true
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
        override fun getType(uri: Uri): String? = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    }

    @Test fun picksUpWhatAKilledWorkerLeft() = runBlocking {
        dao.insert(listOf(task("Left1111111", "/ok").copy(status = DownloadStatus.RUNNING)))
        withTimeout(10_000) { engine.drain() }
        assertEquals(DownloadStatus.DONE, dao.status(1))
    }
}
