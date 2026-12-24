package com.savegram.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.savegram.app.data.db.AppDatabase
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ChangeKind
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.Favourite
import com.savegram.app.domain.model.Highlight
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPage
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.PageChange
import com.savegram.app.domain.model.Person
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Platform.FACEBOOK
import com.savegram.app.domain.model.Platform.INSTAGRAM
import com.savegram.app.domain.model.Platform.TIKTOK
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.domain.repository.MediaRepository
import com.savegram.app.domain.repository.SocialRepository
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

    private fun post(platform: Platform, id: String, takenAt: Long = 0, caption: String = "") =
        MediaPost(platform, id, "x", "", caption, takenAt, "s", listOf(MediaItem(platform, id, 0, "x", MediaType.IMAGE, emptyList(), "s")))
    private fun of(platform: Platform, name: String) = Profile(platform, "1", name, "Name of $name", "", "https://a/$name?sig=1", 1, 1, 1, false)

    /** What each page answers, and which were asked. */
    private val answers = mutableMapOf<String, () -> List<MediaPost>>()
    private val asked = mutableListOf<String>()
    private val media = object : MediaRepository by unused() {
        override suspend fun profile(platform: Platform, username: String, onGlimpse: (Profile) -> Unit): Profile {
            asked += username
            return of(platform, username).let { edits[username]?.invoke(it) ?: it }
        }
        override suspend fun highlightsAtHand(profile: Profile) = atHand[profile.username]
        override suspend fun page(profile: Profile, tab: ProfileTab, cursor: String?) =
            MediaPage(answers.getValue(if (tab == ProfileTab.STORY) "${profile.username}/story" else profile.username)(), null)
    }
    private val edits = mutableMapOf<String, (Profile) -> Profile>()
    private val atHand = mutableMapOf<String, List<Highlight>>()

    /** Who has a story, as Instagram tells it to whoever is logged in. */
    private var row: () -> List<Person> = { throw AppException(ErrorKind.LOGIN_REQUIRED) }
    private val social = object : SocialRepository by unused() { override suspend fun tray(fresh: Boolean) = row() }
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error("${method.name} not expected") } as T
    private val pages = PageRepositoryImpl(db.pages(), media, social)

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
        val restarted = PageRepositoryImpl(db.pages(), media, social)
        restarted.visit("a", of(INSTAGRAM, "a"), answers.getValue("a")())
        restarted.visitStories(INSTAGRAM, "a", answers.getValue("a/story")())
        assertEquals(listOf("new-b", "story-b"), restarted.news { _, _ -> }.posts.map { it.id })
        assertEquals("only the page that has something", "b", asked.drop(looks).single())
        restarted.visitAll()
        assertEquals(listOf(0 to 0, 0 to 0), restarted.pages.first().map { it.fresh to it.freshStories })
        assertEquals(emptyList<MediaPost>(), restarted.news { _, _ -> }.posts)
    }

    private fun told() = runBlocking { pages.changes.first() }

    @Test fun whateverIsDifferentIsToldOnce() = runBlocking {
        pages.pin("demo", of(INSTAGRAM, "demo"), null)
        answers["demo"] = { listOf(post(INSTAGRAM, "a", 10, "Hello")) }
        edits["demo"] = { it.copy(bio = "Coffee and trains") }
        atHand["demo"] = listOf(Highlight("1", "Trip", null, 1))
        assertNull(pages.check(false) { _, _ -> })
        assertEquals("nothing to compare with yet", emptyList<PageChange>(), told())

        answers["demo"] = { listOf(post(INSTAGRAM, "b", 20, "Later"), post(INSTAGRAM, "a", 10, "Hello there")) }
        edits["demo"] = { it.copy(bio = "Coffee and ships", fullName = "Demo", avatarUrl = "https://a/other?sig=2") }
        atHand["demo"] = listOf(Highlight("2", "Food", null, 1), Highlight("1", "Trips", null, 1))
        repeat(2) { pages.check(false) { _, _ -> } }
        assertEquals(
            mapOf(
                ChangeKind.POST to ("" to "Later"), ChangeKind.CAPTION to ("Hello" to "Hello there"), ChangeKind.BIO to ("Coffee and trains" to "Coffee and ships"),
                ChangeKind.NAME to ("Name of demo" to "Demo"), ChangeKind.PICTURE to ("" to ""), ChangeKind.HIGHLIGHT to ("" to "Food"), ChangeKind.HIGHLIGHT_TITLE to ("Trip" to "Trips"),
            ),
            told().associate { it.kind to (it.before to it.after) },
        )
        assertEquals("each of them once", 7, told().size)

        // The same picture under another address, and an answer that lacks half of it.
        edits["demo"] = { it.copy(fullName = "Demo", avatarUrl = "https://b/other?sig=3") }
        atHand.clear()
        pages.check(false) { _, _ -> }
        assertEquals(7, told().size)
        assertEquals(7, told().count { !it.seen })
        pages.visit("demo", of(INSTAGRAM, "demo").copy(fullName = "Demo", avatarUrl = null), answers.getValue("demo")())
        assertEquals("whoever opens the page has seen them", 0, told().count { !it.seen })
        pages.unpin(INSTAGRAM, "demo")
        assertEquals(emptyList<PageChange>(), told())
    }

    @Test fun aPrivatePageStillTellsWhatEverybodySees() = runBlocking {
        pages.pin("demo", of(INSTAGRAM, "demo"), listOf(post(INSTAGRAM, "a", 10)))
        edits["demo"] = { it.copy(isPrivate = true, bio = "One") }
        pages.check(false) { _, _ -> }
        edits["demo"] = { it.copy(isPrivate = true, bio = "Two") }
        pages.check(false) { _, _ -> }
        assertEquals(ChangeKind.BIO, told().single().kind)
        assertEquals("nothing is known about the posts", 0, pages.pages.first().single().fresh)
    }

    /** Looking at each page would be a request with the account for every one of them. */
    @Test fun oneAnswerTellsWhoHasNewStories() = runBlocking {
        listOf("quiet", "demo").forEach { pages.pin(it, of(INSTAGRAM, it), listOf(post(INSTAGRAM, "a", 10))); answers[it] = { listOf(post(INSTAGRAM, "a", 10)) } }
        fun person(at: Long, vararg ids: String) = Person("1", "Demo", "", null, storyAt = at, storyIds = ids.toList())
        suspend fun stories() = pages.pages.first().associate { it.username to it.freshStories }
        row = { listOf(person(50, "s1", "s2")) }
        repeat(2) { assertNull(pages.check(false) { _, _ -> }) }
        assertEquals(mapOf("demo" to 2, "quiet" to 0), stories())
        assertEquals(listOf(ChangeKind.STORY, ChangeKind.STORY), told().map { it.kind })
        pages.visitStories(INSTAGRAM, "demo", listOf(post(INSTAGRAM, "s1", 40), post(INSTAGRAM, "s2", 50)))
        assertEquals(0 to 0, stories().getValue("demo") to told().count { !it.seen })
        row = { listOf(person(60, "s2", "s3")) }
        pages.check(false) { _, _ -> }
        assertEquals(1, stories()["demo"])
        // Not every answer names them. Then the time has to do.
        pages.visitStories(INSTAGRAM, "demo", listOf(post(INSTAGRAM, "s3", 60)))
        row = { listOf(person(60)) }
        pages.check(false) { _, _ -> }
        assertEquals(0, stories()["demo"])
        row = { listOf(person(70)) }
        pages.check(false) { _, _ -> }
        assertEquals(1, stories()["demo"])
        row = { emptyList() }
        pages.check(false) { _, _ -> }
        assertEquals("over after a day", 0, stories()["demo"])
    }

    @Test fun anAccountThatShouldRestIsLeftAlone() = runBlocking {
        listOf(TIKTOK to "tiktok", INSTAGRAM to "insta").forEach { (platform, name) -> pages.pin(name, of(platform, name), null); answers[name] = { listOf(post(platform, "a", 10)) } }
        row = { throw AppException(ErrorKind.CHECKPOINT) }
        assertEquals(ErrorKind.CHECKPOINT, pages.check(false) { _, _ -> }?.kind)
        assertEquals(listOf("tiktok"), asked)
    }

    @Test fun whatDidNotWorkIsNotAskedForAgainByItself() = runBlocking {
        pages.pin("insta", of(INSTAGRAM, "insta"), null)
        answers["insta"] = { throw AppException(ErrorKind.VERIFY) }
        var rows = 0
        row = { rows++; throw AppException(ErrorKind.PARSE) }
        repeat(2) { pages.check(false, System.currentTimeMillis() + 1) { _, _ -> } }
        assertEquals(1, rows)
        pages.check(false) { _, _ -> }
        assertEquals("but the person may", 2, rows)
    }

    @Test fun aRoundGoesOnWhereTheLastOneStopped() = runBlocking {
        listOf("b", "a").forEach { pages.pin(it, of(TIKTOK, it), null); answers[it] = { listOf(post(TIKTOK, "x", 10)) } }
        val now = System.currentTimeMillis()
        answers["a"] = { throw AppException(ErrorKind.NETWORK) }
        pages.check(false, now) { _, _ -> }
        answers["a"] = { listOf(post(TIKTOK, "x", 10)) }
        asked.clear()
        assertNull(pages.check(false, now) { _, _ -> })
        val second = asked.toList()
        asked.clear()
        assertNull(pages.check(false, now) { _, _ -> })
        assertEquals("everything has been looked at by now", emptyList<String>(), asked)
        assertEquals("a", second.first())
    }

    @Test fun aNotificationNamesWhatHasChanged() {
        fun change(name: String, kind: ChangeKind, ref: String) = PageChange(INSTAGRAM, name, kind, ref, 1)
        val lines = PageWatch.lines(context, listOf(change("demo", ChangeKind.POST, "1"), change("other", ChangeKind.BIO, "1"), change("Demo", ChangeKind.POST, "2"), change("demo", ChangeKind.PICTURE, "1")))
        assertEquals(2, lines.size)
        assertEquals("@demo: " + context.words(ChangeKind.POST, 2) + ", " + context.words(ChangeKind.PICTURE, 1), lines[0])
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
    @Test fun databasesOfEarlierVersionsAreTakenOver() = (2..6).forEach(::takeOver)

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
        now.pages().tell(listOf(PageChange(TIKTOK, "Kept", ChangeKind.BIO, "x", 1)))
        assertEquals(1, now.pages().changes().first().size)
        assertEquals(listOf("content://media/1"), now.downloads().favourites().first())
        now.close()
    }
}
