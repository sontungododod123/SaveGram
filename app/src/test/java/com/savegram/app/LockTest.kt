package com.savegram.app

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.os.SystemClock
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.savegram.app.data.settings.SettingsStore
import com.savegram.app.ui.gone
import com.savegram.app.ui.lock.AppLock
import com.savegram.app.ui.seen
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

/** On Android 9, where a screen of Android's asks: the prompt of later versions is not there in these tests. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "vi-w411dp-h891dp")
class LockTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val phone = shadowOf(context.getSystemService(KeyguardManager::class.java))
    private fun text(id: Int) = context.getString(id)
    private fun shown(id: Int) = compose.onAllNodesWithText(text(id)).fetchSemanticsNodes().isNotEmpty()

    @Before fun prepare() {
        phone.setIsDeviceSecure(true)
        runBlocking { SettingsStore(context).update { it.copy(locked = true) } }
    }

    private fun ActivityScenario<MainActivity>.asked() = run {
        compose.waitForIdle()
        var ask: org.robolectric.shadows.ShadowActivity.IntentForResult? = null
        onActivity { ask = shadowOf(it).nextStartedActivityForResult }
        ask
    }

    private fun ActivityScenario<MainActivity>.answer(right: Boolean) {
        val ask = asked()
        assertNotNull("Android was asked", ask)
        onActivity { shadowOf(it).receiveResult(ask!!.intent, if (right) Activity.RESULT_OK else Activity.RESULT_CANCELED, null) }
        compose.waitForIdle()
    }

    private fun ActivityScenario<MainActivity>.leaveFor(seconds: Long) {
        moveToState(Lifecycle.State.CREATED)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(seconds))
        moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
    }

    @Test fun onlyTheOwnerGetsInAndFindsTheAppAsItWas() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.seen(hasText(text(R.string.lock_title)))
            assertFalse("nothing of the app is there", shown(R.string.home_title))
            it.answer(right = false)
            compose.onNodeWithText(text(R.string.lock_title)).assertIsDisplayed()
            assertNull("whoever cancels is not asked again at once", it.asked())

            compose.onNodeWithText(text(R.string.lock_open)).performClick()
            it.answer(right = true)
            compose.gone(hasText(text(R.string.lock_title)))
            compose.onAllNodesWithText(text(R.string.tab_history)).onLast().performClick()
            compose.seen(hasText(text(R.string.history_empty)))

            it.leaveFor(20)
            assertFalse("a short way to another app", shown(R.string.lock_title))
            it.leaveFor(61)
            compose.seen(hasText(text(R.string.lock_title)))
            assertFalse(shown(R.string.history_empty))
            it.answer(right = true)
            compose.seen(hasText(text(R.string.history_empty)))
        }
    }

    /** Otherwise nobody could ever get in again. */
    @Test fun aPhoneWithoutALockOpensTheApp() {
        phone.setIsDeviceSecure(false)
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.seen(hasText(text(R.string.home_title)))
            assertFalse(shown(R.string.lock_title))
        }
    }

    @Test fun aMinuteAwayShutsIt() {
        val lock = AppLock(context)
        lock.back()
        assertTrue("a new start", lock.shut)
        lock.open()
        lock.left()
        SystemClock.sleep(AppLock.STAYS_OPEN_MS - 1)
        lock.back()
        assertEquals(false, lock.shut)
        SystemClock.sleep(1)
        lock.back()
        assertEquals(true, lock.shut)
    }
}
