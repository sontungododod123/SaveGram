package com.savegram.app.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.savegram.app.R
import com.savegram.app.data.download.Frames
import com.savegram.app.domain.model.ThemeMode
import com.savegram.app.ui.theme.SaveGramTheme
import com.savegram.app.ui.viewer.CutControls
import com.savegram.app.ui.viewer.fit
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "vi-w411dp-h891dp")
class CutTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun s(seconds: Double) = (seconds * 1_000_000).toLong()

    /** Ten frames a second for six seconds, every twentieth a complete picture. */
    private val frames = Frames(List(60) { it * 100_000L }, listOf(0, s(2.0), s(4.0)))

    @Test fun theBeginningJumpsAndTheEndDoesNot() {
        assertEquals(s(6.0), frames.length)
        val whole = 0..s(6.0)
        fun moved(range: LongRange, from: Double, to: Double) = frames.fit(range, s(from), s(to)).let { it.first / 1e6 to it.last / 1e6 }
        assertEquals("to the nearest", 2.0 to 6.0, moved(whole, 1.2, 6.0))
        assertEquals(0.0 to 6.0, moved(whole, 0.9, 6.0))
        assertEquals("a second is left at least", 4.0 to 6.0, moved(whole, 5.9, 6.0))
        assertEquals(2.0 to 4.5, moved(0..s(4.5), 4.4, 4.5))
        assertEquals(0.0 to 3.3, moved(whole, 0.0, 3.3))
        assertEquals("not past the beginning", 2.0 to 3.0, moved(s(2.0)..s(6.0), 2.0, 0.1))
        assertEquals("not past the end", 2.0 to 6.0, moved(s(2.0)..s(5.0), 2.0, 9.0))
        assertEquals("rounded on the way, not moved", s(2.0)..s(5.0), frames.fit(s(2.0)..s(5.0), s(2.0) - 400, s(5.0) + 700))
        val short = Frames(listOf(0, 300_000), listOf(0))
        assertEquals("shorter than the shortest part", 0L..600_000L, short.fit(0L..600_000L, 200_000, 600_000))
    }

    @Test fun bothEndsCanBeDragged() {
        Locale.setDefault(Locale.forLanguageTag("vi"))
        var range by mutableStateOf(0..frames.length)
        var saving by mutableStateOf(false)
        var released = 0
        val saved = mutableListOf<LongRange>()
        compose.setContent {
            SaveGramTheme(ThemeMode.DARK) {
                CutControls(frames, List(8) { Bitmap.createBitmap(90, 160, Bitmap.Config.ARGB_8888) }, range, { 0 }, saving, { range = it }, { released++ }) { saved += range }
            }
        }
        compose.onNodeWithText("6,0 giây").assertIsDisplayed()
        fun drag(from: Float, to: Float) {
            compose.onNode(isRoot()).performTouchInput {
                val y = 62.dp.toPx() + 32.dp.toPx()
                swipe(Offset(width * from, y), Offset(width * to, y), 400)
            }
            compose.waitForIdle()
        }
        drag(0.06f, 0.42f)
        assertEquals("the nearest complete picture", s(2.0), range.first)
        assertEquals(1, released)
        drag(0.94f, 0.75f)
        assertTrue("$range", range.last in s(4.0)..s(5.2))
        assertEquals("the other end stays", s(2.0), range.first)
        compose.onNodeWithText("0:02,0").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.cut_save)).performClick()
        assertEquals(listOf(range), saved)
        saving = true
        compose.onNodeWithText(compose.activity.getString(R.string.cut_saving)).assertIsNotEnabled()
    }
}
