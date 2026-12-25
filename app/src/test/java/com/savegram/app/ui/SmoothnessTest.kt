@file:OptIn(InternalComposeTracingApi::class)

package com.savegram.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.NavController
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPage
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.MediaVariant
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.domain.model.QueueSnapshot
import com.savegram.app.domain.model.ThemeMode
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.MediaRepository
import com.savegram.app.domain.repository.PageRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.fakeImages
import com.savegram.app.noDownloads
import com.savegram.app.ui.history.HistoryScreen
import com.savegram.app.ui.history.HistoryViewModel
import com.savegram.app.ui.profile.ProfileScreen
import com.savegram.app.ui.profile.ProfileViewModel
import com.savegram.app.ui.result.ResultScreen
import com.savegram.app.ui.result.ResultViewModel
import com.savegram.app.ui.theme.SaveGramTheme
import com.savegram.app.ui.viewer.Preview
import com.savegram.app.ui.viewer.ViewerScreen
import com.savegram.app.ui.viewer.ViewerViewModel
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Counts how often parts of a screen are composed: work that is not needed shows as stutter on slower phones. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "vi-w411dp-h891dp")
class SmoothnessTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val composed = mutableListOf<String>()
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error("${method.name} not expected") } as T

    private fun post(id: String, files: Int) = MediaPost(
        Platform.INSTAGRAM, id, "demo", "", "", 0, "https://www.instagram.com/p/$id/",
        List(files) { MediaItem(Platform.INSTAGRAM, id, it, "demo", MediaType.IMAGE, listOf(MediaVariant("https://img/$it")), "s", "https://img/$it") },
    )
    private val media = object : MediaRepository by unused() {
        override suspend fun profile(platform: Platform, username: String, onGlimpse: (Profile) -> Unit) = Profile(platform, "7", username, "Demo", "", null, 55, 1, 1, false)
        override suspend fun page(profile: Profile, tab: ProfileTab, cursor: String?) = MediaPage(List(30) { post("p$it", 1) }, null)
        override suspend fun resolve(input: String) = LinkParser.parse(input)!!
        override suspend fun extract(target: LinkTarget) = listOf(post("album", 9))
    }
    private val searched = mutableListOf<String>()
    private val downloads = object : DownloadRepository by unused() {
        override val favourites = flowOf(emptySet<String>())
        override suspend fun ofPost(platform: Platform, postId: String) = emptyList<DownloadTask>()
        override val downloadedKeys = flowOf(emptySet<String>())
        override val queue = MutableStateFlow(QueueSnapshot())
        override fun history(query: String, platform: Platform?) = flowOf(emptyList<DownloadTask>()).also { searched += query }
    }
    private val settings = object : SettingsRepository by unused() {
        override val settings = flowOf(AppSettings())
    }

    private val pages = object : PageRepository by unused() {
        override val pages = flowOf(emptyList<PinnedPage>())
        override suspend fun visit(username: String, profile: Profile, posts: List<MediaPost>) = emptySet<String>()
    }

    @Before fun watch() {
        fakeImages()
        Composer.setTracer(object : CompositionTracer {
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                composed += info.substringBefore(" (").substringAfterLast('.')
            }
            override fun traceEventEnd() = Unit
            override fun isTraceInProgress() = true
        })
    }

    @After fun stopWatching() = Composer.setTracer(object : CompositionTracer {
        override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) = Unit
        override fun traceEventEnd() = Unit
        override fun isTraceInProgress() = false
    })

    private fun count(name: String, action: () -> Unit): Int {
        compose.waitForIdle()
        composed.clear()
        action()
        compose.waitForIdle()
        return composed.count { it == name }
    }

    @Test fun tickingOnePostLeavesTheOthersAlone() {
        val vm = ProfileViewModel(SavedStateHandle(mapOf("platform" to "INSTAGRAM", "username" to "demo")), media, downloads, settings, pages)
        val go = Navigator(NavController(compose.activity))
        compose.setContent { SaveGramTheme(ThemeMode.LIGHT) { ProfileScreen(go, vm) } }
        compose.waitForIdle()
        vm.select(setOf("p0"))
        assertEquals(1, count("PostCell") { vm.toggle("p1") })
    }

    @Test fun tickingOneFileLeavesTheOthersAlone() {
        val vm = ResultViewModel(SavedStateHandle(mapOf("input" to "https://www.instagram.com/p/AbCdEfGhIjK/")), media, downloads, settings)
        val go = Navigator(NavController(compose.activity))
        compose.setContent { SaveGramTheme(ThemeMode.LIGHT) { ResultScreen(go, vm) } }
        assertEquals(1, count("MediaCell") { vm.toggle("INSTAGRAM:album:1:IMAGE") })
    }

    @Test fun enlargingAPictureComposesNothing() {
        val vm = ViewerViewModel(OkHttpClient(), downloads, settings, MediaSaver(compose.activity, settings, noDownloads))
        val go = Navigator(NavController(compose.activity))
        val files = List(2) { Preview("content://$it", MediaType.IMAGE) }.toMutableStateList()
        compose.setContent { SaveGramTheme(ThemeMode.LIGHT) { ViewerScreen(files, 0, go, vm) } }
        val picture = compose.onAllNodes(isRoot()).onFirst()
        val times = count("ZoomableImage") {
            picture.performTouchInput { down(0, center - Offset(50f, 0f)); down(1, center + Offset(50f, 0f)) }
            repeat(20) {
                picture.performTouchInput {
                    updatePointerBy(0, Offset(-8f, 0f))
                    updatePointerBy(1, Offset(8f, 0f))
                    move()
                }
                compose.waitForIdle()
            }
            picture.performTouchInput { up(0); up(1) }
        }
        picture.performTouchInput { swipeLeft(startX = centerX, endX = centerX - 200) }
        compose.onNodeWithText("1 / 2").assertIsDisplayed() // it has really been enlarged
        assertTrue("20 movements, composed $times times", times <= 6)
    }

    /** Keyboards for Vietnamese build a letter up in steps and lose track when the text comes back late. */
    @Test fun theSearchFieldAnswersAtOnce() {
        val vm = HistoryViewModel(downloads)
        val go = Navigator(NavController(compose.activity))
        compose.setContent { SaveGramTheme(ThemeMode.LIGHT) { HistoryScreen(go, vm) } }
        compose.waitForIdle()
        "tiếng".forEach { compose.onNode(hasSetTextAction()).performTextInput("$it") }
        compose.waitForIdle()
        assertEquals("tiếng", vm.query.value)
        compose.waitUntil(10_000) { compose.waitForIdle(); searched.last() == "tiếng" } // once nobody types any more
    }
}
