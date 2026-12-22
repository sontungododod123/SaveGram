package com.savegram.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.savegram.app.data.db.AppDatabase
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPage
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Platform.FACEBOOK
import com.savegram.app.domain.model.Platform.INSTAGRAM
import com.savegram.app.domain.model.Platform.TIKTOK
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.domain.repository.MediaRepository
import java.io.File
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class PageRepositoryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()

    private fun post(platform: Platform, id: String, takenAt: Long = 0) =
        MediaPost(platform, id, "x", "", "", takenAt, "s", listOf(MediaItem(platform, id, 0, "x", MediaType.IMAGE, emptyList(), "s")))
    private fun of(platform: Platform, name: String) = Profile(platform, "1", name, "Name of $name", "", "https://a/$name?sig=1", 1, 1, 1, false)

    /** What each page answers, and which were asked. */
    private val answers = mutableMapOf<String, () -> List<MediaPost>>()
    private val asked = mutableListOf<String>()
    private val media = object : MediaRepository by unused() {
        override suspend fun profile(platform: Platform, username: String): Profile {
            asked += username
            return of(platform, username)
        }
        override suspend fun page(profile: Profile, tab: ProfileTab, cursor: String?) = MediaPage(answers.getValue(profile.username)(), null)
    }
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error("${method.name} not expected") } as T
    private val pages = PageRepositoryImpl(db.pages(), media)

    @After fun close() = db.close()

    @Test fun onlyLaterPostsAreNew() = runBlocking {
        val page = of(INSTAGRAM, "demo")
        assertEquals("not pinned", emptySet<String>(), pages.visit("demo", page, listOf(post(INSTAGRAM, "a", 10))))
        pages.pin("demo", page, listOf(post(INSTAGRAM, "stuck", 1), post(INSTAGRAM, "b", 20), post(INSTAGRAM, "a", 10)))
        // "a" was deleted, so an older one that nobody has seen moved up. It is not news.
        val now = listOf(post(INSTAGRAM, "stuck", 1), post(INSTAGRAM, "c", 30), post(INSTAGRAM, "b", 20), post(INSTAGRAM, "old", 5))
        assertEquals("whatever the case of the name", setOf("c"), pages.visit("DEMO", page, now))
        assertEquals("seen by now", emptySet<String>(), pages.visit("demo", page, now))
    }

    /** Facebook does not tell when things in a list were published. */
    @Test fun withoutDatesNewPostsAreThoseOnTop() = runBlocking {
        val page = of(FACEBOOK, "demo")
        pages.pin("demo", page, null)
        assertEquals("never looked at before", emptySet<String>(), pages.visit("demo", page, listOf(post(FACEBOOK, "b"), post(FACEBOOK, "a"))))
        assertEquals("nothing came back this time", emptySet<String>(), pages.visit("demo", page, emptyList()))
        assertEquals(setOf("d", "c"), pages.visit("demo", page, listOf("d", "c", "b", "older").map { post(FACEBOOK, it) }))
    }

    @Test fun aCheckCountsNewPostsWithoutMarkingThemAsSeen() = runBlocking {
        val page = of(TIKTOK, "demo")
        pages.pin("demo", page, listOf(post(TIKTOK, "a", 10)))
        answers["demo"] = { listOf(post(TIKTOK, "c", 30), post(TIKTOK, "b", 20), post(TIKTOK, "a", 10)) }
        assertNull(pages.check { _, _ -> })
        assertNull(pages.check { _, _ -> })
        assertEquals(2, pages.pages.first().single().fresh)
        assertEquals(setOf("c", "b"), pages.visit("demo", page, answers.getValue("demo")()))
        assertEquals("looked at", 0, pages.pages.first().single().fresh)
    }

    @Test fun aPlatformThatRefusesIsLeftAlone() = runBlocking {
        suspend fun pin(platform: Platform, name: String) = pages.pin(name, of(platform, name), listOf(post(platform, "a", 10)))
        pin(TIKTOK, "tiktok")
        pin(INSTAGRAM, "second")
        pin(INSTAGRAM, "first")
        pin(INSTAGRAM, "gone")
        answers["gone"] = { throw AppException(ErrorKind.DELETED) }
        answers["first"] = { throw AppException(ErrorKind.RATE_LIMITED) }
        answers["tiktok"] = { listOf(post(TIKTOK, "b", 20)) }
        val steps = mutableListOf<Int>()
        assertEquals(ErrorKind.RATE_LIMITED, pages.check { done, of -> steps += done; assertEquals(4, of) }?.kind)
        assertEquals("a missing page says nothing about the next, a limit does", listOf("gone", "first", "tiktok"), asked)
        assertEquals(listOf(0, 1, 2, 3), steps)
        assertEquals("what is new comes first", listOf("tiktok" to 1, "gone" to 0), pages.pages.first().map { it.username to it.fresh }.take(2))
    }

    @Test fun withoutANetworkNothingElseIsTried() = runBlocking {
        listOf("b", "a").forEach { name -> pages.pin(name, of(TIKTOK, name), null); answers[name] = { throw AppException(ErrorKind.NETWORK) } }
        assertEquals(ErrorKind.NETWORK, pages.check { _, _ -> }?.kind)
        assertEquals(1, asked.size)
    }

    @Test fun aPageUnpinnedMeanwhileStaysAway() = runBlocking {
        pages.pin("demo", of(TIKTOK, "demo"), null)
        answers["demo"] = { runBlocking { pages.unpin(TIKTOK, "demo") }; listOf(post(TIKTOK, "a", 1)) }
        pages.check { _, _ -> }
        assertEquals(emptyList<PinnedPage>(), pages.pages.first())
    }

    @Test fun thereIsRoomForTwenty() = runBlocking {
        repeat(PinnedPage.MAX) { assertEquals(true, pages.pin("p$it", of(TIKTOK, "p$it"), null)) }
        assertEquals(false, pages.pin("more", of(TIKTOK, "more"), null))
        assertEquals(PinnedPage.MAX, pages.pages.first().size)
    }

    /** Every phone goes through this with the update, and a mistake would keep the app from starting. */
    @Test fun theDatabaseOfTheVersionBeforeIsTakenOver() = runBlocking {
        val file = context.getDatabasePath("old.db").apply { parentFile!!.mkdirs() }
        val schema = Json.parseToJsonElement(File("schemas/com.savegram.app.data.db.AppDatabase/3.json").readText()).jsonObject.getValue("database").jsonObject
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            schema.getValue("entities").jsonArray.map { it.jsonObject }.forEach { entity ->
                val table = entity.getValue("tableName").jsonPrimitive.content
                val indices = entity["indices"]?.jsonArray.orEmpty().map { it.jsonObject }
                (listOf(entity) + indices).forEach { old.execSQL(it.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table)) }
            }
            schema.getValue("setupQueries").jsonArray.forEach { old.execSQL(it.jsonPrimitive.content) }
            old.execSQL(
                """INSERT INTO downloads (mediaKey, platform, username, postId, itemIndex, type, extractAudio, url, sourceUrl, caption, takenAt, createdAt, status, totalBytes, outputUri, finishedAt)
                   VALUES ('k', 'TIKTOK', 'demo', 'p', 0, 'VIDEO', 0, 'u', 's', '', 0, 0, 'DONE', 5, 'content://media/1', 6)""",
            )
            old.version = 3
        }
        val now = Room.databaseBuilder(context, AppDatabase::class.java, "old.db").build()
        assertEquals("demo", now.downloads().byFile("content://media/1")?.username)
        now.pages().put(PinnedPage(TIKTOK, "Demo", "", null, 1))
        assertEquals("Demo", now.pages().get(TIKTOK, "demo")?.username)
        now.close()
    }
}
