package com.savegram.app.ui

import androidx.lifecycle.SavedStateHandle
import com.savegram.app.domain.model.AppSettings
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
import kotlinx.coroutines.Dispatchers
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
        override suspend fun profile(platform: Platform, username: String) = Profile(platform, "7", username, "", "", null, 9, 1, 1, false)
        override suspend fun page(profile: Profile, tab: ProfileTab, cursor: String?): MediaPage =
            CompletableDeferred<MediaPage>().also { asked += cursor to it }.await()
    }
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
    }
    private val vm = ProfileViewModel(
        SavedStateHandle(mapOf("platform" to "FACEBOOK", "username" to "demo")), media,
        object : DownloadRepository by unused() { override val downloadedKeys = flowOf(emptySet<String>()) },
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
        assertEquals(1, vm.ui.value.plan!!.files)
        vm.loadMore()
        idle()
        assertEquals(listOf(null, "2", "2"), asked.map { it.first })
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
