package com.savegram.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.NavController
import com.savegram.app.R
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.ErrorKind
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
import com.savegram.app.ui.profile.ProfileScreen
import com.savegram.app.ui.profile.ProfileViewModel
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "vi-w411dp-h891dp")
class ProfileScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val asked = mutableListOf<String?>()

    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error("${method.name} not expected") } as T

    private val media = object : MediaRepository by unused() {
        override suspend fun profile(platform: Platform, username: String, onGlimpse: (Profile) -> Unit) = Profile(platform, "7", username, "Demo", "", null, 55, 1, 1, false)
        override suspend fun page(profile: Profile, tab: ProfileTab, cursor: String?): MediaPage {
            asked += cursor
            if (cursor != null) throw AppException(ErrorKind.RATE_LIMITED, retryAt = System.currentTimeMillis() + 9 * 60_000 + 30_000)
            return MediaPage(
                List(12) {
                    val item = MediaItem(Platform.INSTAGRAM, "p$it", 0, "demo", MediaType.IMAGE, emptyList(), "https://www.instagram.com/p/p$it/")
                    MediaPost(Platform.INSTAGRAM, "p$it", "demo", "", "", 0, item.sourceUrl, listOf(item))
                },
                "older",
            )
        }
    }
    private val downloads = object : DownloadRepository by unused() {
        override val downloadedKeys = flowOf(emptySet<String>())
    }
    private val settings = object : SettingsRepository by unused() {
        override val settings = flowOf(AppSettings())
    }

    private val pages = object : PageRepository by unused() {
        override val pages = flowOf(emptyList<PinnedPage>())
        override suspend fun visit(username: String, profile: Profile, posts: List<MediaPost>) = emptySet<String>()
    }

    @Test fun olderPostsWaitForTheFirstScroll() {
        val vm = ProfileViewModel(SavedStateHandle(mapOf("platform" to "INSTAGRAM", "username" to "demo")), media, downloads, settings, pages)
        compose.setContent { MaterialTheme { ProfileScreen(Navigator(NavController(compose.activity)), vm) } }
        compose.waitForIdle()
        assertEquals("opening the profile must not use the account", listOf<String?>(null), asked)

        compose.onNode(hasScrollToIndexAction()).performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertEquals("one request, and none after it failed", listOf(null, "older"), asked)
        val left = compose.activity.resources.getQuantityString(R.plurals.retry_in, 10, 10)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(left))
        compose.onNodeWithText(left).assertIsDisplayed()
    }
}
