package com.savegram.app.ui

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.savegram.app.R
import com.savegram.app.data.update.PendingUpdate
import com.savegram.app.data.update.UpdateManifest
import com.savegram.app.data.update.UpdateStep
import com.savegram.app.ui.update.UpdateScreen
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "vi-w411dp-h891dp")
class UpdateScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var step by mutableStateOf(UpdateStep.WAITING)
    private var skipped = 0
    private fun text(id: Int) = compose.activity.getString(id)

    /** FileProvider compares paths with a fixed '/', which fails when the tests run on Windows. */
    private val apk by lazy {
        object : File(compose.activity.cacheDir, "update/10100.apk") {
            override fun getCanonicalPath() = "${parentFile!!.canonicalPath}/$name"
        }
    }

    private fun show() = compose.setContent {
        val manifest = UpdateManifest(10_100, "1.1.0", "https://example.com/a.apk", "", 50_000_000, "Ghi chú\n".repeat(200))
        UpdateScreen(PendingUpdate(manifest, step, apk), {}, { skipped++ })
    }

    @Test fun opensTheInstallerOnceTheFileIsReady() {
        show()
        compose.waitForIdle()
        assertNull(shadowOf(compose.activity).nextStartedActivity)
        step = UpdateStep.READY
        compose.waitForIdle()
        val intent = shadowOf(compose.activity).nextStartedActivity
        assertEquals("content://com.savegram.app.files/update/10100.apk", intent.dataString)
        assertEquals("application/vnd.android.package-archive", intent.type)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        compose.onNodeWithText(text(R.string.update_later)).assertDoesNotExist()
        // Still reachable below very long notes, for whoever closed the installer.
        compose.onNodeWithText(text(R.string.update_install)).assertIsDisplayed().performClick()
        assertEquals(intent.dataString, shadowOf(compose.activity).nextStartedActivity.dataString)
    }

    @Test @Config(qualifiers = "vi-w891dp-h411dp-land") fun theNotesStayReadableSideways() {
        show()
        assertTrue(compose.onNodeWithText("Ghi chú", substring = true).fetchSemanticsNode().size.height > 1_000)
        compose.onNodeWithText("(", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun onlyABrokenReleaseCanBeSkipped() {
        show()
        // READY is covered above: FileProvider remembers the data folder of the first test that uses it.
        listOf(UpdateStep.WAITING, UpdateStep.DOWNLOADING, UpdateStep.NO_NETWORK).forEach {
            step = it
            compose.onNodeWithText(text(R.string.update_later)).assertDoesNotExist()
        }
        step = UpdateStep.BROKEN
        compose.onNodeWithText(text(R.string.update_later)).assertIsDisplayed().performClick()
        assertEquals(1, skipped)
    }
}
