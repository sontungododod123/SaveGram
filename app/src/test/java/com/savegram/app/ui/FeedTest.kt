package com.savegram.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.navigation.NavController
import com.savegram.app.R
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Origin
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.ThemeMode
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.fakeImages
import com.savegram.app.noDownloads
import com.savegram.app.ui.theme.SaveGramTheme
import com.savegram.app.ui.viewer.FeedScreen
import com.savegram.app.ui.viewer.Preview
import com.savegram.app.ui.viewer.ViewerViewModel
import com.savegram.app.ui.viewer.posts
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "vi-w411dp-h891dp")
class FeedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error("${method.name} not expected") } as T

    private val liked = MutableStateFlow(emptySet<String>())
    private val downloads = object : DownloadRepository by unused() {
        override val downloadedKeys = flowOf(emptySet<String>())
        override val favourites = liked
        override suspend fun favour(uri: String, on: Boolean) { liked.value = if (on) liked.value + uri else liked.value - uri }
        override suspend fun origins() = emptyMap<String, Origin>()
        override suspend fun find(uri: String) = DownloadTask(
            1, "k", Platform.TIKTOK, "user${uri.last()}", "p", 0, MediaType.VIDEO, false, "", "s", null, "Caption ${uri.last()}", 0, 0, DownloadStatus.DONE, outputUri = uri,
        )
    }
    private val settings = object : SettingsRepository by unused() { override val settings = flowOf(AppSettings()) }
    private fun origin(uri: String, post: String, index: Int, type: MediaType = MediaType.IMAGE) = Origin(uri, Platform.TIKTOK, "demo", post, index, type, 0)

    @Test fun theFilesOfAPostStandBesideEachOther() {
        val files = listOf("b2", "x", "b1", "cut").map { Preview(it, MediaType.IMAGE) }
        val origins = listOf(origin("b1", "b", 0), origin("b2", "b", 1), origin("song", "b", 0, MediaType.AUDIO), origin("x", "x", 0)).associateBy { it.outputUri }
        val posts = posts(files, origins)
        assertEquals("in their own order, where the first of them was", listOf(listOf("b1", "b2"), listOf("x"), listOf("cut")), posts.map { post -> post.files.map { it.uri } })
        assertEquals("with the sound that was saved with them", listOf("song", null, null), posts.map { it.sound })
    }

    @Test fun aSwipeLeadsToTheNextVideoAndADoubleTapLikesIt() {
        fakeImages()
        val vm = ViewerViewModel(OkHttpClient(), downloads, settings, MediaSaver(compose.activity, settings, noDownloads))
        val videos = listOf("content://media/1", "content://media/2").map { Preview(it, MediaType.VIDEO, mime = "video/mp4") }
        compose.setContent { SaveGramTheme(ThemeMode.DARK) { FeedScreen(videos, Navigator(NavController(compose.activity)), vm = vm) } }
        fun picture() = compose.onNode(isRoot())
        compose.waitUntil(10_000) { compose.waitForIdle(); compose.onAllNodesWithContentDescription("@user1").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Caption 1").assertIsDisplayed()
        picture().performTouchInput { doubleClick() }
        compose.waitForIdle()
        assertEquals(setOf("content://media/1"), liked.value)
        picture().performTouchInput { doubleClick() }
        compose.waitForIdle()
        assertEquals("only the button takes it back", setOf("content://media/1"), liked.value)
        picture().performTouchInput { swipeUp() }
        compose.waitUntil(10_000) { compose.waitForIdle(); compose.onAllNodesWithContentDescription("@user2").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Caption 2").assertIsDisplayed()
        compose.onNodeWithText("Caption 1").assertIsNotDisplayed()
        // There are no such files here.
        val gone = compose.activity.getString(R.string.viewer_gone)
        compose.waitUntil(10_000) { compose.waitForIdle(); compose.onAllNodesWithText(gone).fetchSemanticsNodes().isNotEmpty() }
    }
}
