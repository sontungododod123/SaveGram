package com.savegram.app.ui

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.savegram.app.R
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.fakeImages
import com.savegram.app.noDownloads
import com.savegram.app.ui.common.Entrance
import com.savegram.app.ui.common.LocalSharedMedia
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.SharedMedia
import com.savegram.app.ui.common.TaskActions
import com.savegram.app.ui.common.TaskRow
import com.savegram.app.ui.common.arriving
import com.savegram.app.ui.common.rememberEntrance
import com.savegram.app.ui.common.sharedMedia
import com.savegram.app.ui.common.sharedMediaKey
import com.savegram.app.ui.viewer.Preview
import com.savegram.app.ui.viewer.ViewerScreen
import com.savegram.app.ui.viewer.ViewerViewModel
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "vi-w411dp-h891dp")
class MotionTest {
    private var speed = 1f
    private val scale = object : MotionDurationScale {
        override val scaleFactor get() = speed
    }

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>(scale)

    @Test fun theThumbnailGrowsIntoTheViewerAndBack() {
        var bounds = Rect.Zero // of what is inside the shared frame of the viewer
        lateinit var nav: NavController
        compose.setContent {
            val controller = rememberNavController().also { nav = it }
            SharedTransitionLayout(Modifier.fillMaxSize()) {
                NavHost(
                    controller, "list",
                    enterTransition = { Motion.mediaIn }, exitTransition = { ExitTransition.KeepUntilTransitionsFinished },
                    popEnterTransition = { EnterTransition.None }, popExitTransition = { Motion.mediaOut },
                ) {
                    composable("list") {
                        CompositionLocalProvider(LocalSharedMedia provides SharedMedia(this@SharedTransitionLayout, this, "list")) {
                            Box(Modifier.padding(start = 40.dp, top = 500.dp).sharedMedia("content://a").size(60.dp).testTag("thumb").clickable { controller.navigate("viewer") })
                        }
                    }
                    composable("viewer") {
                        CompositionLocalProvider(LocalSharedMedia provides SharedMedia(this@SharedTransitionLayout, this, "list")) {
                            Box(Modifier.fillMaxSize()) {
                                Box(Modifier.fillMaxSize().sharedMedia("content://a", fullScreen = true).onGloballyPositioned { bounds = it.boundsInRoot() }.fillMaxSize())
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val thumb = compose.onNodeWithTag("thumb").fetchSemanticsNode().boundsInRoot
        val root = compose.activity.window.decorView.run { width.toFloat() }
        compose.mainClock.autoAdvance = false

        fun widths(steps: Int) = List(steps) { compose.mainClock.advanceTimeByFrame(); compose.waitForIdle(); bounds.width }
        compose.onNodeWithTag("thumb").performClick()
        val opening = widths(60).filter { it > 0 }
        assertTrue("starts at the thumbnail (${thumb.width}): ${opening.take(3)}", opening.first() < thumb.width * 1.6f)
        assertTrue("passes through the middle: $opening", opening.any { it in root * 0.3f..root * 0.7f })
        assertEquals("fills the screen", root, opening.last(), 1f)

        compose.runOnUiThread { nav.popBackStack() }
        val closing = widths(60)
        assertTrue("shrinks through the middle: $closing", closing.any { it in root * 0.3f..root * 0.7f })
        assertTrue("ends near the thumbnail: ${closing.min()}", closing.min() < root * 0.3f)
        assertEquals("the thumbnail is where it was", thumb, compose.onNodeWithTag("thumb").fetchSemanticsNode().boundsInRoot)
    }

    @Test fun theBackGestureClosesTheViewerOnlyWhenItIsFinished() {
        lateinit var nav: NavController
        fakeImages()
        val viewer = ViewerViewModel(OkHttpClient(), nothingSaved, defaults, MediaSaver(compose.activity, defaults, noDownloads))
        compose.setContent {
            val controller = rememberNavController().also { nav = it }
            NavHost(controller, "home") {
                composable("home") {}
                composable("list") {}
                composable("viewer") { ViewerScreen(remember { mutableStateListOf(Preview("content://a", MediaType.IMAGE)) }, 0, Navigator(controller), viewer) }
            }
        }
        compose.runOnUiThread { nav.navigate("list"); nav.navigate("viewer") }
        compose.waitForIdle()
        val back = compose.activity.onBackPressedDispatcher
        fun drag() = compose.runOnUiThread {
            back.dispatchOnBackStarted(BackEventCompat(0f, 400f, 0f, BackEventCompat.EDGE_LEFT))
            back.dispatchOnBackProgressed(BackEventCompat(200f, 400f, 0.6f, BackEventCompat.EDGE_LEFT))
        }
        drag()
        compose.waitForIdle()
        compose.runOnUiThread { back.dispatchOnBackCancelled() }
        compose.waitForIdle()
        assertEquals("let go too early", "viewer", nav.currentDestination?.route)
        drag()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { back.onBackPressed() }
        compose.mainClock.advanceTimeBy(48)
        assertEquals("list", nav.currentDestination?.route)
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.close)).performClick()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals("a tap while it closes must not close the list too", "list", nav.currentDestination?.route)
    }

    @Test fun theSameFileOnTwoScreensIsNotConnected() {
        assertEquals(sharedMediaKey("library", "content://a"), sharedMediaKey("library", "content://a"))
        assertNotEquals(sharedMediaKey("library", "content://a"), sharedMediaKey("history", "content://a"))
    }

    @Test fun rowsArriveOneAfterTheOther() {
        fun starts(index: Int) = (0..600).first { Motion.entrance(it.toFloat(), index) > 0f } - 1
        assertEquals(35, starts(1) - starts(0))
        assertEquals(245, starts(7) - starts(0))
        assertEquals("no further waiting", starts(7), starts(30))
        assertEquals(1f, Motion.entrance(Motion.ENTRANCE_MS.toFloat(), 30))
    }

    /** With the clock stopped nothing else tells Compose that a value has changed. */
    private fun change(block: () -> Unit) = compose.runOnUiThread {
        block()
        Snapshot.sendApplyNotifications()
    }

    private lateinit var entrance: Entrance
    private var shown by mutableStateOf(true)

    private fun list() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            if (shown) holder.SaveableStateProvider("screen") {
                entrance = rememberEntrance()
                LazyColumn(state = rememberLazyListState()) { items(40) { Box(Modifier.arriving(entrance, it).size(80.dp)) } }
            }
        }
    }

    @Test fun theEntrancePlaysOnce() {
        list()
        compose.mainClock.advanceTimeBy(100)
        assertTrue(entrance.progress(0) > entrance.progress(1) && entrance.progress(7) == 0f)
        compose.mainClock.advanceTimeBy(600)
        assertEquals(1f, entrance.progress(7))
        val first = entrance
        change { shown = false }
        compose.mainClock.advanceTimeBy(100)
        change { shown = true }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        assertNotEquals("the screen was left and opened again", first, entrance)
        assertEquals("nothing moves on coming back", 1f, entrance.progress(7))
    }

    @Test fun nobodyWaitsWithAnimationsTurnedOff() {
        speed = 0f
        list()
        repeat(4) { compose.mainClock.advanceTimeByFrame() }
        assertEquals(1f, entrance.progress(7))
    }

    private val nothingSaved = object : DownloadRepository by unused() {
        override val favourites = flowOf(emptySet<String>())
        override val downloadedKeys = flowOf(emptySet<String>())
    }
    private val defaults = object : SettingsRepository by unused() {
        override val settings = flowOf(AppSettings())
    }
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error("${method.name} not expected") } as T

    private val downloads = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(DownloadRepository::class.java)) { _, method, _ ->
        error("${method.name} not expected")
    } as DownloadRepository

    @Test fun aFinishedDownloadIsFeltOnce() {
        val felt = mutableListOf<HapticFeedbackType>()
        val haptics = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                felt += hapticFeedbackType
            }
        }
        var task by mutableStateOf(
            DownloadTask(
                id = 1, mediaKey = "k", platform = Platform.TIKTOK, username = "demo", postId = "1", itemIndex = 0, type = MediaType.VIDEO, extractAudio = false,
                url = "u", sourceUrl = "s", thumbnailUrl = null, caption = "", takenAt = 0, createdAt = 0, status = DownloadStatus.RUNNING,
            ),
        )
        compose.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides haptics) {
                MaterialTheme {
                    if (shown) TaskRow(task, null, TaskActions(CoroutineScope(Dispatchers.Main), downloads), {})
                }
            }
        }
        // The bar of unknown length never rests.
        compose.mainClock.autoAdvance = false
        fun settle() = compose.mainClock.advanceTimeBy(1_000)
        settle()
        assertEquals(emptyList<HapticFeedbackType>(), felt)
        change { task = task.copy(status = DownloadStatus.DONE, outputUri = "content://a", finishedAt = 1) }
        settle()
        assertEquals(listOf(HapticFeedbackType.Confirm), felt)
        change { shown = false }
        settle()
        change { shown = true }
        settle()
        assertEquals("not again when the row comes back", 1, felt.size)

        fun left() = compose.onNodeWithText("@demo", useUnmergedTree = true).fetchSemanticsNode().positionInRoot.x
        val still = left()
        change { task = task.copy(status = DownloadStatus.FAILED) }
        compose.mainClock.advanceTimeBy(80)
        assertNotEquals("a failure shakes the row", still, left())
        change { task = task.copy(status = DownloadStatus.RUNNING) }
        settle()
        assertEquals("and never leaves it out of place", still, left())
    }
}
