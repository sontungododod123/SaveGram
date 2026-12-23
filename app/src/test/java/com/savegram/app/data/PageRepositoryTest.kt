package com.savegram.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.savegram.app.data.db.AppDatabase
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.Favourite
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
        override suspend fun profile(platform: Platform, username: String, onGlimpse: (Profile) -> Unit): Profile {
            asked += username
            return of(platform, username)
        }
        override suspend fun page(profile: Profile, tab: ProfileTab, cursor: String?) =
            MediaPage(answers.getValue(if (tab == ProfileTab.STORY) "${profile.username}/story" else profile.username)(), null)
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
        assertNull(pages.check(false) { _, _ -> })
        assertNull(pages.check(false) { _, _ -> })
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
        assertEquals(ErrorKind.RATE_LIMITED, pages.check(false) { done, of -> steps += done; assertEquals(4, of) }?.kind)
        assertEquals("a missing page says nothing about the next, a limit does", listOf("gone", "first", "tiktok"), asked)
        assertEquals(listOf(0, 1, 2, 3), steps)
        assertEquals("what is new comes first", listOf("tiktok" to 1, "gone" to 0), pages.pages.first().map { it.username to it.fresh }.take(2))
    }

    @Test fun storiesAreOnlyLookedForWhenWanted() = runBlocking {
        val page = of(INSTAGRAM, "demo")
        pages.pin("demo", page, listOf(post(INSTAGRAM, "a", 10)))
        answers["demo"] = { listOf(post(INSTAGRAM, "b", 20), post(INSTAGRAM, "a", 10)) }
        assertNull(pages.check(false) { _, _ -> })
        assertEquals(1 to 0, pages.pages.first().single().run { fresh to freshStories })
        answers["demo/story"] = { listOf(post(INSTAGRAM, "s1"), post(INSTAGRAM, "s2")) }
        assertNull(pages.check(true) { _, _ -> })
        assertEquals(1 to 2, pages.pages.first().single().run { fresh to freshStories })
        // Looking at the posts says nothing about the stories, and the other way round.
        pages.visit("demo", page, answers.getValue("demo")())
        assertEquals(0 to 2, pages.pages.first().single().run { fresh to freshStories })
        assertEquals(setOf("s1", "s2"), pages.visitStories(INSTAGRAM, "DEMO", answers.getValue("demo/story")()))
        answers["demo/story"] = { listOf(post(INSTAGRAM, "s2"), post(INSTAGRAM, "s3")) }
        assertNull(pages.check(true) { _, _ -> })
        assertEquals(0 to 1, pages.pages.first().single().run { fresh to freshStories })
        assertEquals("not pinned", emptySet<String>(), pages.visitStories(INSTAGRAM, "other", listOf(post(INSTAGRAM, "x"))))
    }

    @Test fun withoutALoginPostsAreStillFound() = runBlocking {
        listOf("second", "first").forEach { name ->
            pages.pin(name, of(INSTAGRAM, name), listOf(post(INSTAGRAM, "a", 10)))
            answers[name] = { listOf(post(INSTAGRAM, "b", 20)) }
        }
        var storyRequests = 0
        answers["first/story"] = { storyRequests++; throw AppException(ErrorKind.LOGIN_REQUIRED) }
        answers["second/story"] = { storyRequests++; emptyList() }
        assertEquals("said once, after everything else is done", ErrorKind.LOGIN_REQUIRED, pages.check(true) { _, _ -> }?.kind)
        assertEquals("asking for the next one would be in vain", 1, storyRequests)
        assertEquals(listOf(1, 1), pages.pages.first().map { it.fresh })
    }

    @Test fun everythingNewCanBeFetchedAtOnce() = runBlocking {
        listOf("b", "a").forEach { name ->
            pages.pin(name, of(INSTAGRAM, name), listOf(post(INSTAGRAM, "old", 10)))
            answers[name] = { listOf(post(INSTAGRAM, "new-$name", 20), post(INSTAGRAM, "old", 10)) }
            answers["$name/story"] = { listOf(post(INSTAGRAM, "story-$name")) }
        }
        pages.check(true) { _, _ -> }
        val looks = asked.size
        val news = pages.news { _, _ -> }
        assertEquals(setOf("new-a", "story-a", "new-b", "story-b"), news.posts.map { it.id }.toSet())
        assertEquals("known from the check", looks, asked.size)

        // After a restart only the numbers are left.
        val restarted = PageRepositoryImpl(db.pages(), media)
        restarted.visit("a", of(INSTAGRAM, "a"), answers.getValue("a")())
        restarted.visitStories(INSTAGRAM, "a", answers.getValue("a/story")())
        assertEquals(listOf("new-b", "story-b"), restarted.news { _, _ -> }.posts.map { it.id })
        assertEquals("only the page that has something", "b", asked.drop(looks).single())
        restarted.visitAll()
        assertEquals(listOf(0 to 0, 0 to 0), restarted.pages.first().map { it.fresh to it.freshStories })
        assertEquals(emptyList<MediaPost>(), restarted.news { _, _ -> }.posts)
    }

    @Test fun withoutANetworkNothingElseIsTried() = runBlocking {
        listOf("b", "a").forEach { name -> pages.pin(name, of(TIKTOK, name), null); answers[name] = { throw AppException(ErrorKind.NETWORK) } }
        assertEquals(ErrorKind.NETWORK, pages.check(false) { _, _ -> }?.kind)
        assertEquals(1, asked.size)
    }

    @Test fun aPageUnpinnedMeanwhileStaysAway() = runBlocking {
        pages.pin("demo", of(TIKTOK, "demo"), null)
        answers["demo"] = { runBlocking { pages.unpin(TIKTOK, "demo") }; listOf(post(TIKTOK, "a", 1)) }
        pages.check(false) { _, _ -> }
        assertEquals(emptyList<PinnedPage>(), pages.pages.first())
    }

    @Test fun thereIsRoomForTwenty() = runBlocking {
        repeat(PinnedPage.MAX) { assertEquals(true, pages.pin("p$it", of(TIKTOK, "p$it"), null)) }
        assertEquals(false, pages.pin("more", of(TIKTOK, "more"), null))
        assertEquals(PinnedPage.MAX, pages.pages.first().size)
    }

    /** Every phone goes through this with the update, and a mistake would keep the app from starting. */
    @Test fun databasesOfEarlierVersionsAreTakenOver() = (2..5).forEach(::takeOver)

    private fun takeOver(version: Int) = runBlocking {
        val file = context.getDatabasePath("old$version.db").apply { parentFile!!.mkdirs() }
        val schema = Json.parseToJsonElement(File("schemas/com.savegram.app.data.db.AppDatabase/$version.json").readText()).jsonObject.getValue("database").jsonObject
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
            if (version >= 4) old.execSQL("INSERT INTO pages (platform, username, name, pinnedAt, seen, newest, fresh) VALUES ('TIKTOK', 'Kept', 'n', 1, 'a', 5, 2)")
            old.version = version
        }
        val now = Room.databaseBuilder(context, AppDatabase::class.java, "old$version.db").build()
        assertEquals("demo" to false, now.downloads().byFile("content://media/1")?.run { username to ahead })
        now.pages().put(PinnedPage(TIKTOK, "Demo", "", null, 1))
        assertEquals("Demo", now.pages().get(TIKTOK, "demo")?.username)
        if (version >= 4) assertEquals(listOf(2, 0, null), now.pages().get(TIKTOK, "kept")!!.run { listOf(fresh, freshStories, stories) })
        now.downloads().favour(Favourite("content://media/1", 1))
        assertEquals(listOf("content://media/1"), now.downloads().favourites().first())
        now.close()
    }
}
