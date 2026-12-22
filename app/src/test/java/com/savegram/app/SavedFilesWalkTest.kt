package com.savegram.app

import android.content.Context
import android.provider.MediaStore
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.savegram.app.data.download.Remuxer
import com.savegram.app.ui.LibraryTest.Gallery
import com.savegram.app.ui.LibraryTest.Row
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** The way of a saved video through the real app: album, viewer, cut, feed, and out again. Only the gallery is played. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "vi-w411dp-h891dp")
class SavedFilesWalkTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before fun prepare() {
        fakeImages()
        fun clip(name: String): File {
            val data = javaClass.getResource("/av_$name.mp4")!!.readBytes()
            return File(context.cacheDir, "$name.mp4").apply { writeBytes(data) }
        }
        Gallery.source = File(context.cacheDir, "both.mp4").also { Remuxer.join(context, clip("video"), clip("sound"), it) }
        Gallery.locked = emptySet()
        Gallery.rows = mutableListOf(
            Row(1, "images", "/storage/emulated/0/Pictures/SaveGram/Instagram/nasa/one.jpg", 300, 1_000),
            Row(3, "video", "/storage/emulated/0/Movies/SaveGram/TikTok/demo/three.mp4", 100, 9_000),
        )
        Robolectric.buildContentProvider(Gallery::class.java).create("media")
    }

    @After fun clean() {
        Gallery.source = null
    }

    private fun text(id: Int) = context.getString(id)
    private fun named(id: Int) = hasText(text(id)) or hasContentDescription(text(id))
    private fun there(matcher: androidx.compose.ui.test.SemanticsMatcher) =
        compose.waitUntil(30_000) { compose.waitForIdle(); compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(matcher: androidx.compose.ui.test.SemanticsMatcher) {
        there(matcher)
        compose.onAllNodes(matcher).onLast().performClick()
        compose.waitForIdle()
    }

    @Test fun aSavedVideoIsCutWatchedAndDeleted() {
        ActivityScenario.launch(MainActivity::class.java).use {
            tap(hasText(text(R.string.tab_library)))
            tap(hasText("@demo"))
            tap(hasContentDescription("three.mp4"))
            tap(named(R.string.like))
            there(named(R.string.liked))

            tap(named(R.string.tools))
            tap(hasText(text(R.string.cut_title)))
            tap(hasText(text(R.string.cut_save)))
            compose.waitUntil(30_000) { compose.waitForIdle(); ShadowToast.getTextOfLatestToast() == text(R.string.cut_saved) }
            assertEquals("Movies/SaveGram/TikTok/demo", Gallery.inserted!!.getAsString(MediaStore.MediaColumns.RELATIVE_PATH))
            there(named(R.string.tools)) // the viewer is back, and with it the file

            tap(named(R.string.close))
            there(hasText(text(R.string.order_month)))
            tap(hasText(text(R.string.filter_liked)))
            tap(hasText(text(R.string.feed)) or hasContentDescription(text(R.string.feed_hint)))
            there(hasContentDescription("@demo"))
            tap(named(R.string.more))
            tap(named(R.string.delete))
            tap(hasText(text(R.string.delete)) and hasAnyAncestor(isDialog()))

            // Nothing is left to be watched and nothing of that page, so it goes all the way back to the albums.
            there(hasText(text(R.string.liked_empty)))
            tap(hasText(text(R.string.filter_liked)))
            there(hasText("@nasa"))
            compose.onNode(hasText("@nasa")).assertIsDisplayed()
            assertEquals(listOf(1), Gallery.rows.map { row -> row.id })
        }
    }
}
