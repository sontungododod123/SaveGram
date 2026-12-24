package com.savegram.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.NavController
import com.savegram.app.R
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.ChangeKind
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPage
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.MediaVariant
import com.savegram.app.domain.model.PageChange
import com.savegram.app.domain.model.PeoplePage
import com.savegram.app.domain.model.Person
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ThemeMode
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.DownloadRequest
import com.savegram.app.domain.repository.PageRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.domain.repository.SocialRepository
import com.savegram.app.fakeImages
import com.savegram.app.ui.changes.ChangesScreen
import com.savegram.app.ui.changes.ChangesViewModel
import com.savegram.app.ui.changes.difference
import com.savegram.app.ui.changes.told
import com.savegram.app.ui.social.InstagramViewModel
import com.savegram.app.ui.social.PeopleScreen
import com.savegram.app.ui.social.PeopleViewModel
import com.savegram.app.ui.social.StoryScreen
import com.savegram.app.ui.social.StoryViewModel
import com.savegram.app.ui.social.watched
import com.savegram.app.ui.theme.SaveGramTheme
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What is different on pinned pages, and what is browsed on Instagram itself. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "vi-w411dp-h891dp")
class SocialTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error("${method.name} not expected") } as T

    private fun person(name: String, storyAt: Long = 0) = Person("id-$name", name, "Name $name", null, storyAt = storyAt)
    private fun post(id: String, user: String = "demo", takenAt: Long = 0) = MediaPost(
        Platform.INSTAGRAM, id, user, "", "", takenAt, "s",
        listOf(MediaItem(Platform.INSTAGRAM, id, 0, user, MediaType.IMAGE, listOf(MediaVariant("https://c/$id.jpg", 1080, 1350)), "s")),
    )

    private val asked = mutableListOf<String>()
    private var feed = ArrayDeque<List<MediaPost>>()
    private val social = object : SocialRepository {
        override suspend fun tray(fresh: Boolean) = listOf(person("old", 5), person("a", 50), person("b", 60))
        override suspend fun stories(username: String): List<MediaPost> {
            asked += username
            if (username == "b") throw AppException(ErrorKind.NETWORK)
            return listOf(post("$username-1", username, 40), post("$username-2", username, 50))
        }
        override suspend fun feed(more: Boolean) = MediaPage(feed.removeFirst(), "scroll")
        override suspend fun people(followers: Boolean, query: String, cursor: String?): PeoplePage {
            asked += "$followers/$query/$cursor"
            return when {
                query.isNotEmpty() -> PeoplePage(listOf(person("anna.far")), null)
                followers -> throw AppException(ErrorKind.RATE_LIMITED)
                cursor == null -> PeoplePage(listOf(person("anna"), person("bob")), "2")
                else -> PeoplePage(List(30) { person("p$it") }, "3")
            }
        }
    }
    private val visited = mutableListOf<String>()
    private val pinned = MutableStateFlow(listOf(PinnedPage(Platform.INSTAGRAM, "Bob", "Bob", null, 1)))
    private val changes = MutableStateFlow(emptyList<PageChange>())
    private val pages = object : PageRepository by unused() {
        override val pages = pinned
        override val changes = this@SocialTest.changes
        override suspend fun seeChanges() { this@SocialTest.changes.value = this@SocialTest.changes.value.map { it.copy(seen = true) } }
        override suspend fun visitStories(platform: Platform, username: String, stories: List<MediaPost>): Set<String> = emptySet<String>().also { visited += username }
        override suspend fun pin(username: String, profile: Profile, posts: List<MediaPost>?): Boolean { pinned.value += PinnedPage(profile.platform, username, profile.fullName, null, 1); return true }
        override suspend fun unpin(platform: Platform, username: String) { pinned.value = pinned.value.filterNot { it.username.equals(username, ignoreCase = true) } }
    }
    private val queued = mutableListOf<String>()
    private val downloads = object : DownloadRepository by unused() {
        override val downloadedKeys = flowOf(emptySet<String>())
        override suspend fun savedKeys() = emptySet<String>()
        override suspend fun missing(keys: Set<String>) = emptySet<String>()
        override suspend fun enqueue(requests: List<DownloadRequest>, skipExisting: Boolean) = requests.size.also { queued += requests.map { it.item.postId } }
    }
    private val settings = object : SettingsRepository by unused() { override val settings = flowOf(AppSettings()) }

    @Before fun start() {
        fakeImages()
        watched.clear()
        shadowOf(compose.activity.application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }
    private fun text(id: Int, vararg args: Any) = compose.activity.getString(id, *args)
    private fun show(content: @androidx.compose.runtime.Composable (Navigator) -> Unit) =
        compose.setContent { SaveGramTheme(ThemeMode.LIGHT) { content(Navigator(NavController(compose.activity))) } }

    @Test fun theWordsThatMakeTheDifferenceAreFound() {
        val (gone, come) = difference("Yêu cà phê và tàu hoả", "Yêu cà phê  sữa và\nmáy bay")
        assertEquals(listOf("tàu", "hoả"), gone.filter { it.second }.map { it.first })
        assertEquals(listOf("sữa", "máy", "bay"), come.filter { it.second }.map { it.first })
        assertEquals(emptyList<Any>() to emptyList<Any>(), difference("", " "))
    }

    private fun change(id: Long, kind: ChangeKind, at: Long, name: String = "demo", before: String = "", after: String = "") =
        PageChange(Platform.INSTAGRAM, name, kind, "$id", at, before, after, id = id)

    @Test fun postsFoundTogetherAreToldTogether() {
        val told = told(listOf(change(5, ChangeKind.POST, 9), change(4, ChangeKind.POST, 9, "Demo"), change(3, ChangeKind.CAPTION, 9), change(2, ChangeKind.CAPTION, 9), change(1, ChangeKind.POST, 3)))
        assertEquals(listOf(listOf(5L, 4L), listOf(3L), listOf(2L), listOf(1L)), told.map { entry -> entry.changes.map { it.id } })
    }

    @Test fun theListOfChangesMarksThemAsSeen() {
        val now = System.currentTimeMillis()
        changes.value = listOf(change(3, ChangeKind.POST, now), change(2, ChangeKind.POST, now), change(1, ChangeKind.BIO, now, before = "Yêu cà phê", after = "Yêu trà"))
        val vm = ChangesViewModel(pages)
        show { ChangesScreen(it, vm) }
        compose.seen(hasText(compose.activity.resources.getQuantityString(R.plurals.news_posts, 2, 2), ignoreCase = true)).assertIsDisplayed()
        compose.seen(hasText("Yêu trà")).assertIsDisplayed()
        assertEquals("still marked on the screen", setOf(1L, 2L, 3L), vm.new)
        assertEquals(true, changes.value.all { it.seen })
    }

    @Test fun peopleAreFilteredHereAndSearchedForThere() {
        val vm = PeopleViewModel(SavedStateHandle(mapOf("followers" to false)), social, pages)
        show { PeopleScreen(it, vm) }
        compose.seen(hasContentDescription(text(R.string.people_unpin, "bob"))).performClick()
        compose.seen(hasContentDescription(text(R.string.people_pin, "bob"))).performClick()
        compose.seen(hasContentDescription(text(R.string.people_unpin, "bob"))).assertIsDisplayed()
        // The end of a short list is in sight, so the next part has been asked for.
        compose.waitUntil(10_000) { compose.waitForIdle(); asked == listOf("false//null", "false//2") }

        compose.runOnUiThread { vm.type("ann") }
        compose.seen(hasText("@anna")).assertIsDisplayed()
        compose.gone(hasText("@bob"))
        assertEquals("typing asks nobody", 2, asked.size)
        compose.seen(hasText(text(R.string.people_ask, "ann"))).performClick()
        compose.seen(hasText("@anna.far")).assertIsDisplayed()
        compose.runOnUiThread { vm.type("") }
        compose.seen(hasText("@bob")).assertIsDisplayed()

        compose.runOnUiThread { vm.show(true) }
        compose.seen(hasText(text(R.string.error_rate_limited))).assertIsDisplayed()
        assertEquals("a refusal is not answered with another try", 1, asked.count { it.startsWith("true") })
    }

    @Test fun theSamePostsAreNotShownTwice() {
        feed.addAll(listOf(listOf(post("1"), post("2")), listOf(post("1"), post("2")), listOf(post("2"), post("3"))))
        val vm = InstagramViewModel(social, downloads, settings, OkHttpClient())
        compose.waitUntil(10_000) { compose.waitForIdle(); vm.posts.value.size == 2 && !vm.loading.value }
        vm.more() // another page was open in between, so the first ones come once more
        compose.waitUntil(10_000) { compose.waitForIdle(); !vm.loading.value }
        assertEquals(listOf("1", "2", "3"), vm.posts.value.map { it.id })
        vm.download(vm.posts.value[1])
        compose.waitUntil(10_000) { compose.waitForIdle(); vm.queued.value == 1 }
        assertEquals(listOf("2"), queued)
    }

    @Test fun storiesLeadFromOnePersonToTheNext() {
        val vm = StoryViewModel(SavedStateHandle(mapOf("username" to "a")), social, pages, downloads, settings, OkHttpClient())
        compose.mainClock.autoAdvance = false // the stories would go on by themselves
        show { StoryScreen(it, vm = vm) }
        fun until(what: () -> Boolean) = compose.waitUntil(10_000) { compose.mainClock.advanceTimeByFrame(); shadowOf(android.os.Looper.getMainLooper()).idle(); what() }
        until { asked == listOf("a") && visited == listOf("a") }
        until { watched["a"] == 40L }
        compose.onNode(isRoot()).performTouchInput { click(centerRight.copy(x = width * 0.8f)) }
        until { watched["a"] == 50L }
        assertEquals("only the one that is looked at", listOf("a"), asked)
        compose.onNode(isRoot()).performTouchInput { click(centerRight.copy(x = width * 0.8f)) }
        until { asked == listOf("a", "b") }
        until { compose.onAllNodes(hasText(text(R.string.error_network))).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun storiesGoOnByThemselves() {
        val vm = StoryViewModel(SavedStateHandle(mapOf("username" to "a")), social, pages, downloads, settings, OkHttpClient())
        compose.mainClock.autoAdvance = false
        show { StoryScreen(it, vm = vm) }
        val began = compose.mainClock.currentTime
        compose.waitUntil(20_000) { compose.mainClock.advanceTimeBy(100); shadowOf(android.os.Looper.getMainLooper()).idle(); watched["a"] == 50L }
        assertEquals("after five seconds", true, compose.mainClock.currentTime - began in 5_000..7_000)
    }
}
