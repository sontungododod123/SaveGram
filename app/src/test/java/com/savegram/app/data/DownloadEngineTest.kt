package com.savegram.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.savegram.app.data.db.AppDatabase
import com.savegram.app.data.download.DownloadEngine
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.ErrorKind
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
import com.savegram.app.domain.model.mediaKey
import com.savegram.app.domain.repository.MediaRepository
import com.savegram.app.domain.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Runs the real queue against a real database and a local server; only the gallery is simulated. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DownloadEngineTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    private val dao = db.downloads()
    private val server = MockWebServer()
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(5_000)
    private val active = AtomicInteger()
    private val mostActive = AtomicInteger()
    private var lookUps = 0

    private val settings = object : SettingsRepository {
        override val settings = MutableStateFlow(AppSettings(parallel = 3))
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
                    listOf(MediaVariant(server.url(if (it == 2) "/mp4" else "/ok").toString())), target.url,
                )
            }
            return listOf(MediaPost(Platform.INSTAGRAM, target.id, "demo", "", "", 0, target.url, items))
        }
        override suspend fun resolve(input: String) = error("not used")
        override suspend fun profile(platform: Platform, username: String) = error("not used")
        override suspend fun page(profile: Profile, tab: ProfileTab, cursor: String?) = error("not used")
        override suspend fun highlights(profile: Profile): List<Highlight> = error("not used")
        override suspend fun avatar(profile: Profile): MediaItem? = error("not used")
    }
    private val engine = DownloadEngine(context, dao, media, settings, MediaSaver(context, settings), OkHttpClient())

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                mostActive.accumulateAndGet(active.incrementAndGet(), ::maxOf)
                Thread.sleep(20)
                active.decrementAndGet()
                return when (request.url.encodedPath) {
                    "/ok" -> MockResponse.Builder().body(Buffer().write(jpeg)).build()
                    "/mp4" -> MockResponse.Builder().body(Buffer().writeInt(24).writeUtf8("ftypisom").write(ByteArray(5_000))).build()
                    "/slow" -> MockResponse.Builder().body(Buffer().write(jpeg)).bodyDelay(30, TimeUnit.SECONDS).build()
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
        assertEquals("SaveGram", settings.settings.value.folder)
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
        val rows = dao.history("", null).first()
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

    @Test fun picksUpWhatAKilledWorkerLeft() = runBlocking {
        dao.insert(listOf(task("Left1111111", "/ok").copy(status = DownloadStatus.RUNNING)))
        withTimeout(10_000) { engine.drain() }
        assertEquals(DownloadStatus.DONE, dao.status(1))
    }
}
