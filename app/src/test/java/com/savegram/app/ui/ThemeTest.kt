package com.savegram.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.savegram.app.domain.model.Accent
import com.savegram.app.domain.model.ThemeMode
import com.savegram.app.ui.theme.LocalOwnField
import com.savegram.app.ui.theme.SaveGramTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class ThemeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun contrast(a: Color, b: Color): Float = (maxOf(a.luminance(), b.luminance()) + 0.05f) / (minOf(a.luminance(), b.luminance()) + 0.05f)

    @Test fun wordsCanBeReadInEveryColourOfTheApp() {
        var now by mutableStateOf(Accent.VIOLET to ThemeMode.LIGHT)
        var pairs = emptyMap<String, Pair<Color, Color>>()
        compose.setContent {
            SaveGramTheme(now.second, now.first) {
                val field = LocalOwnField.current
                pairs = with(MaterialTheme.colorScheme) {
                    mapOf(
                        "button" to (onPrimary to primary), "container" to (onPrimaryContainer to primaryContainer), "link" to (primary to surface),
                        "undo" to (inversePrimary to inverseSurface), "block" to (Color.White to field.base), "quiet" to (Color.White to field.quiet),
                    )
                }
            }
        }
        (Accent.entries - Accent.PHONE).forEach { accent ->
            listOf(ThemeMode.LIGHT, ThemeMode.DARK).forEach { mode ->
                now = accent to mode
                compose.waitForIdle()
                pairs.forEach { (name, colors) -> assertTrue("$accent $mode $name ${contrast(colors.first, colors.second)}", contrast(colors.first, colors.second) >= 4.5f) }
            }
        }
    }
}
