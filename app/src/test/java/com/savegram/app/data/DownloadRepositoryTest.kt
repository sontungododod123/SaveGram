package com.savegram.app.data

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.savegram.app.data.db.AppDatabase
import com.savegram.app.data.download.DownloadEngine
import com.savegram.app.data.download.DownloadRepositoryImpl
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.ChangeKind
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadStatus.CANCELED
import com.savegram.app.domain.model.DownloadStatus.DONE
import com.savegram.app.domain.model.DownloadStatus.FAILED
import com.savegram.app.domain.model.DownloadStatus.PAUSED
import com.savegram.app.domain.model.DownloadStatus.QUEUED
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.PageChange
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.ThemeMode
import com.savegram.app.domain.model.WHOLE_POST
import com.savegram.app.domain.model.mediaKey
import com.savegram.app.domain.plan
import com.savegram.app.domain.repository.AccountRepository
import com.savegram.app.domain.repository.DownloadRequest
import com.savegram.app.domain.repository.MediaRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.domain.start
import com.savegram.app.domain.words
import com.savegram.app.ui.LibraryTest.Gallery
import com.savegram.app.ui.LibraryTest.Row
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.lang.reflect.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What stands in the queue and in the list of saved files, without a worker that would empty it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DownloadRepositoryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    private val dao = db.downloads()
    private val config = MutableStateFlow(AppSettings())
    private val settings = object : SettingsRepository {
        override val settings = config
        override suspend fun update(change: (AppSettings) -> AppSettings) { config.value = change(config.value) }
    }
    private val nobody = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MediaRepository::class.java)) { _, method, _ ->
        error("${method.name} not expected")
    } as MediaRepository
    private val saver = MediaSaver(context, settings, dao)
    private val downloads by lazy { DownloadRepositoryImpl(context, dao, DownloadEngine(context, dao, nobody, settings, saver, OkHttpClient()), saver, settings) }

    @Before fun prepare() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(context, Configuration.Builder().setExecutor {}.build())
        Gallery.rows = mutableListOf(
            Row(1, "images", "/storage/emulated/0/Pictures/SaveGram/Instagram/nasa/one.jpg", 300, 1_000),
            Row(3, "video", "/storage/emulated/0/Movies/SaveGram/TikTok/demo/three.mp4", 100, 9_000),
        )
        Gallery.locked = emptySet()
        Robolectric.buildContentProvider(Gallery::class.java).create("media")
    }

    @After fun close() = db.close()

    private fun item(post: String, index: Int = 0, files: Int = 1) =
        MediaItem(Platform.INSTAGRAM, post, index, "nasa", MediaType.IMAGE, emptyList(), "https://www.instagram.com/p/$post/", files = files)
    private fun post(id: String, vararg items: MediaItem) = MediaPost(Platform.INSTAGRAM, id, "nasa", "", "", 0, "s", items.toList().ifEmpty { listOf(item(id)) })
    private fun request(post: String) = DownloadRequest(item(post), null)
    private fun row(post: String, status: DownloadStatus, uri: String? = null) = DownloadTask(
        mediaKey = item(post).key, platform = Platform.INSTAGRAM, username = "nasa", postId = post, itemIndex = 0, type = MediaType.IMAGE, extractAudio = false,
        url = "https://signed", sourceUrl = "https://www.instagram.com/p/$post/", thumbnailUrl = null, caption = "", takenAt = 0, createdAt = 0, status = status, outputUri = uri,
        fileName = "$post.jpg",
    )

    private suspend fun rows() = dao.history("", null, 100).first().reversed().map { it.postId to it.status }

    @Test fun whatWasPickedByHandGoesFirst() = runBlocking {
        assertEquals(3, downloads.enqueue(listOf("page1", "page2", "page3").map(::request), skipExisting = true))
        assertEquals(1, downloads.enqueue(listOf(request("picked")), skipExisting = false))
        assertEquals("already waiting, so it only moves up", 0, downloads.enqueue(listOf(request("page3")), skipExisting = false))
        assertEquals(listOf("page3", "picked", "page1", "page2"), List(4) { dao.claimNext()!!.postId })
        assertEquals("one row for each", 4, rows().size)
    }

    @Test fun thePageListShowsTheQueueInItsOrder() = runBlocking {
        downloads.enqueue(listOf("page1", "page2").map(::request), skipExisting = true)
        downloads.enqueue(listOf(request("picked")), skipExisting = false)
        assertEquals(listOf("picked", "page1", "page2"), dao.recent().first().map { it.postId })
    }

    @Test fun askingAgainGoesOnWithWhatWasPausedAndReplacesWhatFailed() = runBlocking {
        dao.insert(listOf(row("paused", PAUSED), row("failed", FAILED), row("stopped", CANCELED), row("saved", DONE, "content://media/external/images/media/1")))
        assertEquals("a page leaves the paused one alone", 2, downloads.enqueue(listOf("paused", "failed", "stopped", "saved").map(::request), skipExisting = true))
        assertEquals(listOf("paused" to PAUSED, "saved" to DONE, "failed" to QUEUED, "stopped" to QUEUED), rows())
        assertEquals(2, downloads.enqueue(listOf("paused", "saved").map(::request), skipExisting = false))
        assertEquals(listOf("paused" to QUEUED, "saved" to DONE, "failed" to QUEUED, "stopped" to QUEUED, "saved" to QUEUED), rows())
    }

    @Test fun oldFilesMoveIntoOneFolderAndKeepTheirOwner() = runBlocking {
        val old = "/storage/emulated/0/Pictures/SaveGram/Instagram/nasa"
        Gallery.rows = mutableListOf(
            Row(1, "images", "$old/one.jpg", 900, 1), Row(2, "images", "$old/solo_2500ms.jpg", 800, 1), Row(3, "images", "$old/Instagram_nasa_20250101_x_1.jpg", 700, 1),
            Row(4, "images", "$old/nobody_knows.jpg", 600, 1), Row(5, "images", "/storage/emulated/0/Pictures/Mine/two.jpg", 500, 1), Row(6, "images", "$old/locked.jpg", 400, 1),
            Row(7, "video", "/storage/emulated/0/Movies/SaveGram/TikTok/demo/one.mp4", 300, 1),
        )
        Gallery.locked = setOf(6)
        fun saved(post: String, id: Int) = row(post, DONE, "content://media/external/images/media/$id")
        dao.insert(
            listOf(
                saved("one", 1), saved("solo", 99), saved("locked", 6),
                saved("video", 7).copy(platform = Platform.TIKTOK, username = "demo", fileName = "one.mp4", outputUri = "content://media/external_primary/video/media/7"),
            ),
        )
        val before = saver.library().map { Triple(it.uri, it.platform, it.username) }
        saver.gather()
        val one = "/storage/emulated/0/DCIM/SaveGram"
        assertEquals(
            listOf("$one/one.jpg", "$one/solo_2500ms.jpg", "$one/Instagram_nasa_20250101_x_1.jpg", "$old/nobody_knows.jpg", "/storage/emulated/0/Pictures/Mine/two.jpg", "$old/locked.jpg", "$one/one.mp4"),
            Gallery.rows.map { it.path },
        )
        assertEquals("the same people as before, although two of them have a file of the same name", before, saver.library().map { Triple(it.uri, it.platform, it.username) })
    }

    @Test fun aPostCountsWithAllItsFiles() = runBlocking {
        val album = DownloadRequest(item("album", WHOLE_POST, files = 5), null)
        assertEquals(6, downloads.enqueue(listOf(album, request("single")), skipExisting = true))
    }

    @Test fun deletedFilesAreOfferedAgain() = runBlocking {
        // The first is in the gallery, although its address was written down in another way. The second is not, and a restored one never was.
        dao.insert(listOf(row("here", DONE, "content://media/external_primary/images/media/1"), row("deleted", DONE, "content://media/external/images/media/2"), row("restored", DONE)))
        val posts = listOf(post("here"), post("deleted"), post("restored"), post("new"))
        val plan = downloads.plan(posts, config.value)
        assertEquals(listOf("new"), plan.requests.map { it.item.postId })
        assertEquals(listOf("deleted", "restored"), plan.again.map { it.item.postId })
        assertEquals(1, downloads.start(plan, again = false))
        assertEquals("nothing is forgotten without being asked", 3, dao.savedAt().size)
        val later = downloads.plan(posts, config.value)
        assertEquals("only what was deleted; the new one is waiting already", 2, downloads.start(later, again = true))
        assertEquals(listOf("here" to DONE, "new" to QUEUED, "deleted" to QUEUED, "restored" to QUEUED), rows())
    }

    @Test fun oneMissingFileIsEnoughToOpenAnAlbumAgain() = runBlocking {
        fun file(index: Int, uri: String) = row("album", DONE, uri).copy(mediaKey = mediaKey(Platform.INSTAGRAM, "album", index, MediaType.IMAGE), itemIndex = index)
        dao.insert(listOf(file(0, "content://media/external/images/media/1"), file(1, "content://media/external/images/media/77")))
        val plan = downloads.plan(listOf(post("album", item("album", WHOLE_POST, files = 2))), config.value)
        assertEquals(0 to 1, plan.requests.size to plan.again.size)
        downloads.start(plan, again = true)
        assertEquals("the file that is still there keeps its row", listOf("album" to DONE, "album" to QUEUED), rows())
    }

    @Test fun onlyOneKindCanBeWanted() = runBlocking {
        val mixed = post("mixed", item("mixed"), item("mixed", 1).copy(type = MediaType.VIDEO))
        val list = post("list", item("list", WHOLE_POST, files = 3))
        val plan = downloads.plan(listOf(mixed, list), config.value, MediaType.VIDEO)
        assertEquals(listOf("INSTAGRAM:mixed:1:VIDEO", "INSTAGRAM:list:-2:VIDEO"), plan.requests.map { it.item.key })
    }

    @Test fun theHistoryIsSearchedWithoutAccents() = runBlocking {
        dao.insert(
            listOf(row("a", DONE).copy(caption = "Trời ĐẸP quá"), row("b", DONE).copy(username = "Le_Anh"), row("c", DONE).copy(fileName = "TikTok_x.mp4"))
                .map { it.copy(words = words(it.username, it.caption, it.fileName)) },
        )
        suspend fun found(query: String) = downloads.history(query, null).first().joinToString("") { it.postId }
        assertEquals(listOf("a", "a", "b", "", "c", "cba"), listOf("dep", "Đẹp", "le_a", "lexa", "tiktok_", "").map { found(it) })
        assertEquals("", downloads.history("dep", Platform.TIKTOK).first().joinToString { it.postId })
    }

    @Test fun likedFilesAreForgottenWithTheFile() = runBlocking {
        listOf("content://a", "content://b").forEach { downloads.favour(it, true) }
        downloads.favour("content://a", true)
        assertEquals(setOf("content://a", "content://b"), downloads.favourites.first())
        downloads.deleteForGood(listOf("content://a"))
        assertEquals(setOf("content://b"), downloads.favourites.first())
        downloads.favour("content://b", false)
        assertEquals(emptySet<String>(), downloads.favourites.first())
    }

    private var added: String? = null
    private val accounts = object : AccountRepository by Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(AccountRepository::class.java), { _, method, _ -> error("${method.name} not expected") },
    ) as AccountRepository {
        override suspend fun sessions() = "sessionid=SECRET"
        override suspend fun addSessions(sessions: String) = 2.also { added = sessions }
    }
    private fun backup() = Backup(dao, db.pages(), settings, saver, accounts)

    @Test fun loginsOnlyGoAlongLockedWithAPassword() = runBlocking {
        db.pages().put(PinnedPage(Platform.TIKTOK, "demo", "Demo", null, 5))
        val open = ByteArrayOutputStream().also { backup().write(it) }.toByteArray()
        val file = ByteArrayOutputStream().also { backup().write(it, "mật khẩu dài") }.toByteArray()
        assertFalse("SECRET" in open.decodeToString() || "SECRET" in file.decodeToString())
        withContext(Dispatchers.IO) { db.clearAllTables() }
        fun read(password: String?, withAccounts: Boolean = true) = runBlocking { backup().read(ByteArrayInputStream(file), password, withAccounts) }

        assertFalse(assertThrows(NeedsPassword::class.java) { read(null) }.wrong)
        assertTrue(assertThrows(NeedsPassword::class.java) { read("mật khẩu sai") }.wrong)
        assertEquals("nothing happens before the password is right", 0 to null, db.pages().count() to added)
        assertEquals("the rest does not need it", Restored(1, 0, 0), read(null, withAccounts = false))
        assertEquals(null, added)
        // The same words, typed on a keyboard that writes accents as letters of their own.
        assertEquals(Restored(0, 0, 2), read(java.text.Normalizer.normalize("mật khẩu dài", java.text.Normalizer.Form.NFD)))
        assertEquals("sessionid=SECRET", added)
    }

    @Test fun aBackupKeepsNewsAndFavourites() = runBlocking {
        val one = "content://media/external/images/media/1"
        db.pages().put(PinnedPage(Platform.TIKTOK, "demo", "Demo", null, 5))
        db.pages().tell(listOf("first", "second").map { PageChange(Platform.TIKTOK, "demo", ChangeKind.POST, it, 7) })
        downloads.favour(one, true)
        val file = ByteArrayOutputStream().also { backup().write(it) }.toByteArray()
        withContext(Dispatchers.IO) { db.clearAllTables() }
        backup().read(ByteArrayInputStream(file))
        assertEquals(listOf("second", "first"), db.pages().changes().first().map { it.ref })
        assertEquals(setOf(one), downloads.favourites.first())
    }

    @Test fun aBackupBringsEverythingBackButNoAddresses() = runBlocking {
        config.value = AppSettings(folder = "Idol", theme = ThemeMode.DARK, searches = listOf("https://www.instagram.com/nasa/"), debugLog = true)
        db.pages().put(PinnedPage(Platform.TIKTOK, "demo", "Demo", null, 5, seen = "a\nb", newest = 9))
        dao.insert(listOf(row("one", DONE, "content://media/external/images/media/1").copy(caption = "Xin chào \"bạn\""), row("away", DONE, "content://media/external/images/media/9"), row("waiting", QUEUED)))
        val file = ByteArrayOutputStream().also { backup().write(it) }.toByteArray()
        assertFalse("a signed address", "signed" in file.decodeToString())
        assertFalse("content://" in file.decodeToString())

        withContext(Dispatchers.IO) { db.clearAllTables() }
        config.value = AppSettings(searches = listOf("https://www.tiktok.com/@x"), locked = true)
        dao.insert(listOf(row("away", DONE)))
        assertEquals(Restored(1, 1), backup().read(ByteArrayInputStream(file)))
        assertEquals("Idol" to ThemeMode.DARK, config.value.folder to config.value.theme)
        assertFalse("not switched on by a file", config.value.debugLog)
        assertTrue("not unlocked by a file", config.value.locked)
        assertEquals(listOf("https://www.instagram.com/nasa/", "https://www.tiktok.com/@x"), config.value.searches)
        assertEquals("a\nb", db.pages().get(Platform.TIKTOK, "demo")!!.seen)
        val back = dao.finished().single { it.postId == "one" }
        assertEquals("found by its name", Uri.parse("content://media/external/images/media/1"), Uri.parse(back.outputUri))
        assertEquals("Xin chào \"bạn\"" to "", back.caption to back.url)
        assertEquals("a second time there is nothing new", Restored(0, 0), backup().read(ByteArrayInputStream(file)))
    }

    @Test fun aBackupCannotNameFilesToBeDeleted() = runBlocking {
        val evil = """{"savegram":1,"settings":{"folder":"../..","theme":"NEON","unknown":1},"pages":[],"files":[{"mediaKey":"k","platform":"TIKTOK","username":"x","postId":"p",
            "itemIndex":0,"type":"IMAGE","extractAudio":false,"url":"file:///data/secret","sourceUrl":"s","thumbnailUrl":"file:///x","caption":"","takenAt":0,"createdAt":0,
            "status":"QUEUED","outputUri":"content://media/external/images/media/1","fileName":"other.jpg"}]}"""
        backup().read(ByteArrayInputStream(evil.toByteArray()))
        val row = dao.finished().single()
        assertEquals(listOf(null, "", null, DONE), listOf(row.outputUri, row.url, row.thumbnailUrl, row.status))
        assertEquals(ThemeMode.SYSTEM, config.value.theme)
        listOf("", "not a backup", "{}", "[1]").forEach {
            assertThrows(it, SerializationException::class.java) { runBlocking { backup().read(ByteArrayInputStream(it.toByteArray())) } }
        }
        assertTrue(dao.finished().size == 1)
    }
}
