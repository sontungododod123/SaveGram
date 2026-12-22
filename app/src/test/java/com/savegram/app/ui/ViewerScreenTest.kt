package com.savegram.app.ui

import android.content.Intent
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.navigation.NavController
import com.savegram.app.R
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.MediaVariant
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Quality
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.DownloadRequest
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.fakeImages
import com.savegram.app.ui.viewer.Preview
import com.savegram.app.ui.viewer.ViewerScreen
import com.savegram.app.ui.viewer.ViewerViewModel
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "vi-w411dp-h891dp")
class ViewerScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error("${method.name} not expected") } as T

    private val saved = MutableStateFlow(emptySet<String>())
    private val asked = mutableListOf<DownloadRequest>()
    private val forgotten = mutableListOf<String>()
    private val downloads = object : DownloadRepository by unused() {
        override val downloadedKeys = saved
        override suspend fun find(uri: String): DownloadTask? = null
        override suspend fun forgetFiles(uris: List<String>) { forgotten += uris }
        override suspend fun enqueue(requests: List<DownloadRequest>, skipExisting: Boolean): Int = requests.size.also { asked += requests }
    }
    private val settings = object : SettingsRepository by unused() {
        override val settings = flowOf(AppSettings(quality = Quality.HD720))
    }

    private fun text(id: Int) = compose.activity.getString(id)
    private fun picture() = compose.onAllNodes(isRoot()).onFirst()

    private fun show(vararg previews: Preview, start: Int = 0) {
        val vm = ViewerViewModel(OkHttpClient(), downloads, settings, com.savegram.app.data.download.MediaSaver(compose.activity, settings))
        val go = Navigator(NavController(compose.activity))
        compose.setContent { MaterialTheme { ViewerScreen(previews.toList(), start, go, vm) } }
        compose.waitForIdle()
    }

    @Before fun prepare() {
        fakeImages()
        shadowOf(compose.activity.application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test fun aSwipeOpensTheNextFileUnlessThePictureIsEnlarged() {
        show(*Array(3) { Preview("content://media/$it", MediaType.IMAGE) }, start = 1)
        compose.onNodeWithText("2 / 3").assertIsDisplayed()
        picture().performTouchInput { swipeLeft() }
        compose.onNodeWithText("3 / 3").assertIsDisplayed()
        picture().performTouchInput { doubleClick() }
        compose.waitForIdle()
        picture().performTouchInput { swipeRight(startX = centerX, endX = centerX + 200) }
        compose.onNodeWithText("3 / 3").assertIsDisplayed()
        picture().performTouchInput { swipeRight() }
        compose.onNodeWithText("3 / 3").assertIsDisplayed()
        // Its edge is reached now.
        picture().performTouchInput { swipeRight() }
        compose.onNodeWithText("2 / 3").assertIsDisplayed()
    }

    @Test fun whatIsPreviewedCanBeDownloadedRightThere() {
        val item = MediaItem(
            Platform.INSTAGRAM, "p", 0, "demo", MediaType.IMAGE, listOf(1080, 720, 360).map { MediaVariant("https://img/$it", it, it) }, "s",
        )
        show(Preview("https://img/360", MediaType.IMAGE, request = DownloadRequest(item, null)))
        compose.onNodeWithText(text(R.string.download)).performClick()
        compose.waitForIdle()
        assertEquals("the size from the settings, not the small one shown here", "https://img/720", asked.single().variant!!.url)
        saved.value = setOf(item.key)
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.already_saved)).assertIsDisplayed()
    }

    @Test fun aSavedFileCanBeShared() {
        show(Preview("content://media/7", MediaType.VIDEO, mime = "video/mp4").copy(type = MediaType.IMAGE))
        compose.onNodeWithText(text(R.string.share)).performClick()
        val chooser = shadowOf(compose.activity).nextStartedActivity
        val send = if (Build.VERSION.SDK_INT >= 33) chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!! else error("sdk")
        assertEquals("video/mp4", send.type)
    }

    /** Android's gallery is empty here, and deleting what is not there counts as done. */
    @Test fun aFileCanBeDeletedAndTheNextOneTakesItsPlace() {
        Robolectric.buildContentProvider(LibraryTest.Gallery::class.java).create("media")
        show(Preview("content://media/7", MediaType.IMAGE), Preview("content://media/8", MediaType.IMAGE))
        compose.onNodeWithText(text(R.string.delete)).performClick()
        compose.onNodeWithText(text(R.string.cancel)).performClick()
        compose.onNodeWithText("1 / 2").assertIsDisplayed()
        compose.onNodeWithText(text(R.string.delete)).performClick()
        compose.onNode(hasText(text(R.string.delete)) and hasAnyAncestor(isDialog())).performClick()
        compose.waitUntil(10_000) { compose.waitForIdle(); forgotten.isNotEmpty() }
        compose.waitForIdle()
        assertEquals(listOf("content://media/7"), forgotten)
        compose.onNodeWithText("1 / 2").assertDoesNotExist()
        compose.onNodeWithText(text(R.string.delete)).assertIsDisplayed()
    }

    @Test fun aPictureCanBecomeTheWallpaperAndAVideoGivesAFrame() {
        show(Preview("content://media/7", MediaType.IMAGE, mime = "image/jpeg"), Preview("content://media/gone", MediaType.VIDEO))
        compose.onNodeWithText(text(R.string.save_frame)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.wallpaper)).performClick()
        val attach = shadowOf(compose.activity).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_ATTACH_DATA to "image/jpeg", attach.action to attach.type)
    }

    @Test fun aDeletedFileIsExplained() {
        show(Preview("content://media/gone", MediaType.IMAGE), Preview("content://media/8", MediaType.IMAGE))
        // Pictures are read on another thread.
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text(R.string.viewer_gone)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text(R.string.viewer_gone)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.retry)).assertIsDisplayed()
        picture().performTouchInput { swipeLeft() }
        compose.onNodeWithText("2 / 2").assertIsDisplayed()
        compose.onNodeWithText(text(R.string.viewer_gone)).assertIsNotDisplayed()
    }
}
