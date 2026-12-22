package com.savegram.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.text.SpannableString
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.savegram.app.data.db.AppDatabase
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** A word that is no link is shared, so that nothing is looked up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "vi-w411dp-h891dp")
class ShareTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun opensTheResult(text: CharSequence, flags: Int = 0): Boolean {
        val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).addFlags(flags)
        return ActivityScenario.launch<MainActivity>(intent).use {
            compose.waitForIdle()
            compose.onAllNodesWithText(context.getString(R.string.result_title)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun sharedTextIsLookedUp() = assertEquals(true, opensTheResult("hello world"))
    @Test fun styledTextCountsAsWell() = assertEquals(true, opensTheResult(SpannableString("hello world")))

    /** From the shortcut of the icon or the quick settings. */
    @Test fun theShortcutSaysWhenNoLinkWasCopied() {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("x", "no link"))
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_PASTE)).use {
            compose.waitForIdle()
            assertEquals(context.getString(R.string.paste_none), ShadowToast.getTextOfLatestToast())
            compose.onNodeWithText(context.getString(R.string.home_title)).assertIsDisplayed()
        }
    }

    /** From the notification about a single file. */
    @Test fun theNotificationLeadsToItsFile() {
        val id = 5L
        Room.databaseBuilder(context, AppDatabase::class.java, "savegram.db").build().apply {
            val file = DownloadTask(
                id, "k", Platform.TIKTOK, "demo", "p", 0, MediaType.IMAGE, false, "", "https://www.tiktok.com/@demo", null, "", 0, 0, DownloadStatus.DONE,
                mime = "image/jpeg", outputUri = "content://media/external/images/media/9",
            )
            runBlocking { downloads().insert(listOf(file)) }
            close()
        }
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN).putExtra(MainActivity.EXTRA_TASK, id)).use {
            compose.waitUntil(30_000) { compose.onAllNodesWithText(context.getString(R.string.wallpaper)).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    /** From the notification: several files are saved, or the one is gone by now. */
    @Test fun theNotificationLeadsToTheLibrary() {
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN).putExtra(MainActivity.EXTRA_TASK, 77L)).use {
            compose.waitUntil(30_000) { compose.onAllNodesWithText(context.getString(R.string.library_empty)).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    /** Android repeats the old request then, and with automatic downloads everything came down a second time. */
    @Test fun openingTheAppFromTheRecentOnesDoesNotShareAgain() =
        assertEquals(false, opensTheResult("hello world", Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
}
