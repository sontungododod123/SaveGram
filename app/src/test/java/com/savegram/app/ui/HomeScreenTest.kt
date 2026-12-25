package com.savegram.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.savegram.app.R
import com.savegram.app.domain.model.Account
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.ChangeKind
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.PageChange
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.QueueSnapshot
import com.savegram.app.domain.model.ThemeMode
import com.savegram.app.domain.model.Waiting
import com.savegram.app.domain.model.mediaKey
import com.savegram.app.domain.repository.AccountRepository
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.DownloadRequest
import com.savegram.app.domain.repository.News
import com.savegram.app.domain.repository.PageRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.ui.home.HomeScreen
import com.savegram.app.ui.home.HomeViewModel
import com.savegram.app.ui.home.find
import com.savegram.app.ui.theme.SaveGramTheme
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

private const val VIDEO = "https://www.tiktok.com/@demo/video/7301234567890123456"
private const val REEL = "https://www.instagram.com/reel/C1aB2c3D4e5/"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "vi-w411dp-h891dp")
class HomeScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error("${method.name} not expected") } as T

    private val downloads = object : DownloadRepository by unused() {
        override val queue = MutableStateFlow(QueueSnapshot())
        override val waiting = flowOf<Waiting?>(null)
        override fun recent() = flowOf(emptyList<DownloadTask>())
        override fun saved() = flowOf(emptyList<DownloadTask>())
        override fun left() = flowOf(0)
        override suspend fun savedKeys() = setOf(mediaKey(Platform.TIKTOK, "saved", 0, MediaType.VIDEO), mediaKey(Platform.TIKTOK, "deleted", 0, MediaType.VIDEO))
        override suspend fun missing(keys: Set<String>) = keys.filterTo(mutableSetOf()) { "deleted" in it }
        override suspend fun forget(keys: Set<String>) { forgotten += keys }
        override suspend fun enqueue(requests: List<DownloadRequest>, skipExisting: Boolean): Int = requests.size.also { queued += requests.map { it.item.postId } }
    }
    private val queued = mutableListOf<List<String>>()
    private val forgotten = mutableListOf<String>()
    private val stored = MutableStateFlow(AppSettings())
    private val settings = object : SettingsRepository {
        override val settings = stored
        override suspend fun update(change: (AppSettings) -> AppSettings) { stored.value = change(stored.value) }
    }
    private val accounts = object : AccountRepository by unused() {
        override val accounts = flowOf(emptyList<Account>())
        override val resting = flowOf(emptyMap<Platform, Long>())
    }
    private val told = MutableStateFlow(emptyList<PageChange>())
    private val checks = mutableListOf<CompletableDeferred<AppException?>>()
    private val pages = object : PageRepository by unused() {
        override val pages = MutableStateFlow(listOf(PinnedPage(Platform.TIKTOK, "demo", "Demo", null, 1, fresh = 2)))
        override val changes = told
        override suspend fun check(stories: Boolean, before: Long, onPage: (done: Int, of: Int) -> Unit): AppException? {
            if (before != Long.MAX_VALUE) return null.also { unasked++ }
            withStories = stories
            onPage(0, 1)
            return CompletableDeferred<AppException?>().also { checks += it }.await()
        }
        override suspend fun news(onPage: (done: Int, of: Int) -> Unit) = News(listOf("new", "saved", "deleted").map(::post), null)
        override suspend fun visitAll() { pages.value = pages.value.map { it.copy(fresh = 0, freshStories = 0) } }
    }
    private var withStories = false
    private var unasked = 0
    private fun post(id: String) = MediaPost(
        Platform.TIKTOK, id, "demo", "", "", 0, "s", listOf(MediaItem(Platform.TIKTOK, id, 0, "demo", MediaType.VIDEO, emptyList(), "s")),
    )
    private lateinit var vm: HomeViewModel
    private lateinit var nav: NavController

    @Before fun forget() {
        shadowOf(compose.activity.application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        compose.activity.getSystemService(ClipboardManager::class.java).clearPrimaryClip()
    }

    private fun text(id: Int, vararg args: Any) = compose.activity.getString(id, *args)
    private fun copy(text: String) = compose.runOnUiThread { compose.activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("x", text)) }
    private fun show() {
        vm = HomeViewModel(downloads, settings, accounts, pages)
        compose.setContent {
            val controller = rememberNavController().also { nav = it }
            SaveGramTheme(ThemeMode.LIGHT) {
                NavHost(controller, "home") {
                    composable("home") { HomeScreen(Navigator(controller), vm) }
                    composable("result?input={input}&shared={shared}") {}
                    composable("profile/{platform}/{username}") {}
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun whatIsPastedIsRecognised() {
        assertEquals(Platform.TIKTOK, find(VIDEO)!!.platform)
        assertEquals(2 to null, find("$VIDEO\n$REEL")!!.run { count to platform })
        assertEquals(Platform.INSTAGRAM, find("xem đi $REEL hay lắm")!!.platform)
        assertNull("which site is not known yet", find("@demo")!!.platform)
        listOf("", "h", "https", "https:/", "www.tik", "https://www.tiktok.com/", "https://example.com/x").forEach { assertNull(it, find(it)) }
    }

    @Test fun aCopiedLinkIsReadyAndMakesRoomForTheNextOne() {
        copy("Xem này: $VIDEO")
        show()
        compose.seen(hasText("Bài của\n@demo")).assertIsDisplayed()
        compose.seen(hasText(text(R.string.home_from_clip))).assertIsDisplayed()
        compose.seen(hasText(text(R.string.download))).performClick()
        compose.waitForIdle()
        assertEquals("result?input={input}&shared={shared}", nav.currentDestination?.route)
        assertEquals(listOf(VIDEO), stored.value.searches)
        compose.runOnUiThread { nav.popBackStack() }
        compose.waitForIdle()
        compose.seen(hasText(text(R.string.home_title))).assertIsDisplayed()
        compose.seen(hasText(text(R.string.paste))).assertIsDisplayed()
    }

    @Test fun whatIsNewIsCountedOnThePageAndOnTheBell() {
        show()
        compose.waitUntil(10_000) { compose.waitForIdle(); unasked == 1 } // looked for by itself
        compose.seen(hasContentDescription(text(R.string.changes))).assertIsDisplayed()
        val page = compose.activity.resources.getQuantityString(R.plurals.page_fresh, 2, "@demo", 2)
        compose.seen(hasContentDescription(page)).assertIsDisplayed()
        fun change(kind: ChangeKind, seen: Boolean = false) = PageChange(Platform.TIKTOK, "Demo", kind, "x", 1, seen = seen)
        told.value = listOf(change(ChangeKind.POST), change(ChangeKind.BIO), change(ChangeKind.NAME, seen = true))
        compose.seen(hasContentDescription(text(R.string.changes_new, 2))).assertIsDisplayed()
        compose.seen(hasContentDescription(compose.activity.resources.getQuantityString(R.plurals.page_fresh, 3, "@demo", 3))).assertIsDisplayed()
    }

    @Test fun pastingSomethingElseSaysSo() {
        show()
        copy("chào bạn nhé")
        compose.seen(hasText(text(R.string.paste))).performClick()
        compose.seen(hasText(text(R.string.error_bad_link))).assertIsDisplayed()
        copy(REEL)
        compose.seen(hasSetTextAction()).performTextInput(" ") // the note goes away with the next letter
        compose.gone(hasText(text(R.string.error_bad_link)))
    }

    @Test fun lookingForNewPostsCanBeStoppedAndReportsBack() {
        show()
        compose.seen(hasText(text(R.string.pages_check))).performClick()
        compose.seen(hasText(text(R.string.pages_checking, 1, 1))).assertIsDisplayed()
        compose.seen(hasText(text(R.string.stop))).performClick()
        compose.waitForIdle()
        compose.seen(hasText(text(R.string.pages_check))).assertIsDisplayed()
        assertEquals("stopped, not run twice", 1 to true, checks.size to checks.single().isActive)
        assertNull(vm.checked.value)

        compose.seen(hasText(text(R.string.pages_check))).performClick()
        checks.last().complete(AppException(ErrorKind.RATE_LIMITED))
        compose.waitForIdle()
        compose.seen(hasText(text(R.string.error_rate_limited))).assertIsDisplayed() // and stays, as it says when to try again
        compose.seen(hasText(text(R.string.pages_check))).performClick()
        compose.waitForIdle()
        compose.gone(hasText(text(R.string.error_rate_limited)))
    }

    @Test fun everythingNewIsDownloadedAfterAQuestion() {
        pages.pages.value = listOf(PinnedPage(Platform.TIKTOK, "demo", "Demo", null, 1, fresh = 2, freshStories = 1))
        show()
        compose.seen(hasText("2 bài mới, 1 story mới")).performScrollTo().assertIsDisplayed()
        compose.seen(hasText(text(R.string.download_all))).performClick()
        compose.waitForIdle()
        assertEquals("nothing yet", 0, queued.size)
        compose.seen(hasText(text(R.string.cancel))).performClick()
        assertEquals("still new", 2, pages.pages.value.single().fresh)

        compose.seen(hasText(text(R.string.download_all))).performClick()
        compose.waitForIdle()
        compose.seen(hasText("Tải lại 1 file không còn thấy trên máy")).performClick()
        compose.seen(hasText(text(R.string.download)) and hasAnyAncestor(isDialog())).performClick()
        compose.waitForIdle()
        compose.waitUntil(10_000) { compose.waitForIdle(); queued.isNotEmpty() && ShadowToast.getTextOfLatestToast() != null }
        assertEquals("without what is saved already", listOf(listOf("new", "deleted")), queued)
        assertEquals(listOf(mediaKey(Platform.TIKTOK, "deleted", 0, MediaType.VIDEO)), forgotten)
        compose.gone(hasText("2 bài mới, 1 story mới"))
        assertEquals("Đã thêm 2 file vào hàng đợi", ShadowToast.getTextOfLatestToast())
    }

    @Test fun storiesAreLookedForWhenThatIsSwitchedOn() {
        show()
        compose.seen(hasText(text(R.string.pages_stories))).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(true, stored.value.checkStories)
        compose.seen(hasText(text(R.string.pages_check))).performClick()
        compose.waitForIdle()
        assertEquals(true, withStories)
    }
}
