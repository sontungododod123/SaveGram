package com.savegram.app.ui

import androidx.lifecycle.SavedStateHandle
import com.savegram.app.domain.Plan
import com.savegram.app.domain.files
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.Highlight
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPage
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.MediaRepository
import com.savegram.app.domain.repository.PageRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.ui.profile.Filter
import com.savegram.app.ui.profile.ProfileViewModel
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ProfileViewModelTest {
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error("${method.name} not expected") } as T

    private fun post(id: String, takenAt: Long = 0) = MediaPost(
        Platform.FACEBOOK, id, "demo", "", "", takenAt, "s", listOf(MediaItem(Platform.FACEBOOK, id, 0, "demo", MediaType.IMAGE, emptyList(), "s")),
    )

    /** Every page is answered by hand: cursor and the answer it waits for. */
    private val asked = mutableListOf<Pair<String?, CompletableDeferred<MediaPage>>>()
    private val media = object : MediaRepository by unused() {
        override suspend fun profile(platform: Platform, username: String, onGlimpse: (Profile) -> Unit) = Profile(platform, "7", username, "", "", null, 9, 1, 1, false)
        override suspend fun highlights(profile: Profile) = listOf("111111", "222222", "333333").map { Highlight(it, "", null, 0) }
        override suspend fun extract(target: LinkTarget): List<MediaPost> {
            val id = (target as LinkTarget.Story).username
            opened += id
            return insides.getValue(id)()
        }
        override suspend fun page(profile: Profile, tab: ProfileTab, cursor: String?): MediaPage =
            CompletableDeferred<MediaPage>().also { asked += cursor to it }.await()
    }
    private val opened = mutableListOf<String>()
    private val insides = mutableMapOf<String, () -> List<MediaPost>>()
    private val pinned = MutableStateFlow(emptyList<PinnedPage>())
    private val pages = object : PageRepository by unused() {
        override val pages = pinned
        override suspend fun visit(username: String, profile: Profile, posts: List<MediaPost>) =
            pinned.value.singleOrNull()?.newIn(posts).orEmpty().mapTo(mutableSetOf()) { it.id }
        override suspend fun pin(username: String, profile: Profile, posts: List<MediaPost>?): Boolean {
            pinned.value = listOf(PinnedPage(profile.platform, username, "", null, 0).run { if (posts == null) this else visited(posts) })
            return true
        }
        override suspend fun unpin(platform: Platform, username: String) { pinned.value = emptyList() }
        override suspend fun visitStories(platform: Platform, username: String, stories: List<MediaPost>) = emptySet<String>()
    }
    private val vm = ProfileViewModel(
        SavedStateHandle(mapOf("platform" to "FACEBOOK", "username" to "demo")), media,
        object : DownloadRepository by unused() {
            override val downloadedKeys = flowOf(emptySet<String>())
            override suspend fun missing(keys: Set<String>) = emptySet<String>()
            override suspend fun savedKeys() = emptySet<String>()
        },
        object : SettingsRepository by unused() { override val settings = flowOf(AppSettings()) }, pages,
    )

    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idle()
    private fun answer(index: Int, cursor: String?, vararg posts: String) {
        asked[index].second.complete(MediaPage(posts.map(::post), cursor))
        idle()
    }

    @Test fun aLateAnswerFromBeforeTheRefreshIsIgnored() {
        idle()
        answer(0, "older", "new1")
        vm.loadMore()
        idle()
        vm.refresh()
        idle()
        assertEquals("the list starts from the top again", listOf(null, "older", null), asked.map { it.first })
        answer(1, "oldest", "old1")
        answer(2, "older", "newest", "new1")
        assertEquals(listOf("newest", "new1"), vm.ui.value.list.posts.map { it.id })
        assertEquals("older", vm.ui.value.list.cursor)
    }

    @Test fun lookingAtAnotherTabDoesNotAskTwice() {
        idle()
        answer(0, "2", "a")
        vm.loadMore()
        idle()
        vm.show(ProfileTab.REELS)
        idle()
        vm.show(ProfileTab.POSTS)
        assertEquals("still on its way", true, vm.ui.value.list.loading)
        vm.loadMore()
        idle()
        assertEquals(listOf(null, "2", null), asked.map { it.first })
    }

    @Test fun aScanCanBeStoppedAndContinued() {
        idle()
        answer(0, "2", "a")
        vm.planAll()
        idle()
        vm.stopAndOffer()
        idle()
        assertFalse(vm.ui.value.list.loading)
        assertEquals(1, plan().requests.files)
        vm.loadMore()
        idle()
        assertEquals(listOf(null, "2", "2"), asked.map { it.first })
    }

    /** Worked out on another thread. */
    private fun plan(): Plan {
        val end = System.currentTimeMillis() + 10_000
        while (vm.ui.value.plan == null && System.currentTimeMillis() < end) {
            Thread.sleep(5)
            idle()
        }
        return vm.ui.value.plan!!
    }
    private val planned get() = plan().requests.map { it.item.postId }

    /** Every page is a request with the person's account. */
    @Test fun noMorePagesAreAskedForThanWanted() {
        idle()
        answer(0, "2", "a", "b")
        vm.planAll(2)
        idle()
        assertEquals("there are enough already", 1 to listOf("a", "b"), asked.size to planned)
        vm.dismissPlan()
        vm.planAll(3)
        idle()
        answer(1, "3", "c", "d")
        assertEquals(2 to listOf("a", "b", "c"), asked.size to planned)
        vm.dismissPlan()
        vm.setFilter(Filter(oldestFirst = true))
        vm.planAll(1)
        idle()
        assertEquals("the latest, even if the oldest is shown first", listOf("a"), planned)
        vm.dismissPlan()
        vm.planAll()
        idle()
        answer(2, null, "e")
        assertEquals(setOf("a", "b", "c", "d", "e"), planned.toSet())
    }

    @Test fun aScanEndsWhereTheWantedDatesEnd() {
        idle()
        vm.setFilter(Filter(from = 100))
        fun page(index: Int, cursor: String?, vararg dates: Long) {
            asked[index].second.complete(MediaPage(dates.map { post("p$it", it) }, cursor))
            idle()
        }
        page(0, "2", 1, 2, 3, 4, 5, 6, 200, 199, 198, 197, 196, 195) // six old ones are stuck to the top
        vm.planAll()
        idle()
        page(1, "3", *LongArray(6) { 150L - it })
        page(2, "4", *LongArray(6) { 90L - it })
        assertEquals("older pages cannot have anything in it", 3, asked.size)
        assertEquals(12, planned.size)
    }

    @Test fun allHighlightsAreOpenedForADownload() {
        idle()
        answer(0, null, "a")
        vm.show(ProfileTab.HIGHLIGHTS)
        idle()
        insides["111111"] = { listOf(post("s1"), post("s2")) }
        insides["222222"] = { throw AppException(ErrorKind.DELETED) }
        insides["333333"] = { throw AppException(ErrorKind.RATE_LIMITED) }
        vm.planAll()
        idle()
        assertEquals("what could be read is offered", listOf("s1", "s2"), planned)
        assertEquals(ErrorKind.RATE_LIMITED, vm.ui.value.list.error)
        insides["333333"] = { listOf(post("s2"), post("s3")) }
        vm.dismissPlan()
        vm.planAll()
        idle()
        assertEquals("no request is repeated", listOf("111111", "222222", "333333", "333333"), opened)
        assertEquals(listOf("s1", "s2", "s3"), planned)
    }

    @Test fun aSearchAmongThePostsDoesNotHideTheStories() {
        idle()
        answer(0, null, "a")
        vm.setFilter(Filter(text = "beach", from = 5))
        assertEquals(emptyList<MediaPost>(), vm.ui.value.visible)
        vm.show(ProfileTab.STORY)
        idle()
        answer(1, null, "story")
        assertEquals(listOf("story"), vm.ui.value.visible.map { it.id })
        vm.setFilter(vm.ui.value.filter.copy(type = MediaType.VIDEO))
        assertEquals("what can be chosen there still counts", emptyList<MediaPost>(), vm.ui.value.visible)
    }

    @Test fun postsAreSearchedByTheirCaption() {
        val posts = listOf("Đà Nẵng mùa hè #DuLich", "da nang", "Hà Nội").mapIndexed { i, text -> post("$i").copy(caption = text) }
        fun found(text: String) = Filter(text = text).apply(posts).joinToString("") { it.id }
        assertEquals(listOf("01", "01", "0", "012", ""), listOf("đà nẵng", " Da Nang ", "#dulich", "", "sapa").map(::found))
        assertEquals(listOf(true, false), listOf(Filter(text = "x"), Filter(oldestFirst = true)).map { it.on })
    }

    @Test fun tickingAPostDoesNotSortTheListAgain() {
        idle()
        answer(0, null, "a", "b")
        val list = vm.ui.value.visible
        assertEquals(listOf("a", "b"), list.map { it.id })
        vm.toggle("a")
        assertSame(list, vm.ui.value.visible)
        vm.setFilter(Filter(type = MediaType.VIDEO))
        assertEquals(emptyList<MediaPost>(), vm.ui.value.visible)
    }

    @Test fun newPostsOfAPinnedPageCanBeTickedAtOnce() {
        idle()
        answer(0, null, "b", "a")
        assertEquals("not pinned", false, vm.pinned.value)
        vm.togglePin()
        idle()
        assertEquals(true, vm.pinned.value)
        vm.refresh()
        idle()
        answer(1, null, "d", "c", "b", "a")
        assertEquals(setOf("d", "c"), vm.ui.value.fresh)
        vm.setFilter(Filter(type = MediaType.VIDEO))
        vm.selectFresh()
        assertEquals("also with a filter that hid them", setOf("d", "c"), vm.ui.value.selected)
        assertEquals(true, vm.ui.value.selecting)
        vm.togglePin()
        idle()
        assertEquals(false, vm.pinned.value)
    }

    /** Facebook does not tell when things in a list were published. */
    @Test fun oldestFirstWorksWithoutDates() {
        val posts = listOf(post("c"), post("b"), post("a"))
        assertEquals(listOf("a", "b", "c"), Filter(oldestFirst = true).apply(posts).map { it.id })
        assertEquals(listOf("c", "b", "a"), Filter().apply(posts).map { it.id })
        assertEquals(listOf("x", "y"), Filter(oldestFirst = true).apply(listOf(post("y", 2), post("x", 1))).map { it.id })
    }
}
