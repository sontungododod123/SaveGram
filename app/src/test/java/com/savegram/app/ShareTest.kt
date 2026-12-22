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
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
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

    /** Android repeats the old request then, and with automatic downloads everything came down a second time. */
    @Test fun openingTheAppFromTheRecentOnesDoesNotShareAgain() =
        assertEquals(false, opensTheResult("hello world", Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
}
