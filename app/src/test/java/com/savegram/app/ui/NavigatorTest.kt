package com.savegram.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.savegram.app.domain.model.MediaType
import com.savegram.app.ui.viewer.Preview
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class NavigatorTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var nav: NavController
    private lateinit var go: Navigator

    private fun show() {
        compose.setContent {
            val controller = rememberNavController().also { nav = it }
            go = Navigator(controller)
            NavHost(controller, "home") {
                listOf(
                    "home", "result?input={input}&shared={shared}", "profile/{platform}/{username}", "viewer?uri={uri}&type={type}&thumbnail={thumbnail}&list={list}",
                    "feed?uri={uri}&type={type}&list={list}",
                ).forEach { composable(it) { Box(Modifier.fillMaxSize()) } }
            }
        }
        compose.waitForIdle()
    }

    /** Everything in [block] happens before a transition has got anywhere. */
    private fun atOnce(block: () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread(block)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }
    private val here get() = nav.currentDestination?.route?.substringBefore('?')
    private fun video(uri: String) = Preview(uri, MediaType.VIDEO)
    private fun shown(first: String) = go.files(nav.currentBackStackEntry?.arguments?.getString("list"), video(first)).map { it.uri }

    @Test fun aDoubleTapOpensAScreenOnce() {
        show()
        atOnce { go.result("x"); go.result("x") }
        assertEquals("result", here)
        atOnce { go.back() }
        assertEquals("home", here)
        atOnce { go.result("x") }
        assertEquals("the same can be opened again later", "result", here)
        atOnce { go.result("y") }
        atOnce { go.back() }
        assertEquals("something else lies on top of it", "result" to "x", here to nav.currentBackStackEntry?.arguments?.getString("input"))
    }

    @Test fun aDoubleTapOnBackLeavesOneScreen() {
        show()
        atOnce { go.result("x") }
        atOnce { go.result("y") }
        atOnce { go.back(); go.back() }
        assertEquals("x", nav.currentBackStackEntry?.arguments?.getString("input"))
        atOnce { go.back() }
        assertEquals("home", here)
        atOnce { go.back() }
        assertEquals("there is nothing below, only an empty window", "home", here)
    }

    @Test fun aScreenThatIsDoneLeavesOnlyItself() {
        show()
        atOnce { go.result("x") }
        atOnce { go.viewer(listOf(video("a")), "a") }
        // Two quick gestures, the second of which the viewer's successor has seen: both count.
        atOnce { go.back(); go.leave("result") }
        assertEquals("home", here)
        atOnce { go.result("x") }
        atOnce { go.viewer(listOf(video("a")), "a") }
        atOnce { go.back(); go.leave("viewer") }
        assertEquals("the viewer had left already", "result", here)
        atOnce { go.leave("home") }
        assertEquals("not the one on top", "result", here)
        atOnce { go.back() }
        atOnce { go.leave("home") }
        assertEquals("the first screen stays", "home", here)
    }

    @Test fun everyViewerKeepsItsOwnFiles() {
        show()
        atOnce { go.feed(listOf(video("a"), video("b"), Preview("song", MediaType.AUDIO), Preview("c", MediaType.IMAGE))) }
        assertEquals(listOf("a", "b", "c"), shown("a"))
        atOnce { go.viewer(listOf(video("b")), "b") }
        val viewer = go.files(nav.currentBackStackEntry?.arguments?.getString("list"), video("b"))
        assertEquals(listOf("b"), viewer.map { it.uri })
        go.gone("b", viewer)
        assertEquals("shown until it has closed", 1, viewer.size)
        atOnce { go.back() }
        assertEquals("the file is gone here as well", listOf("a", "c"), shown("a"))
        go.gone("a", viewer)
        go.gone("c", viewer)
        assertEquals("what was deleted does not come back", emptyList<String>(), shown("a"))
        repeat(9) { n -> atOnce { go.viewer(listOf(video("$n")), "$n") } }
        assertEquals("not kept for ever", listOf("first"), go.files("unknown", video("first")).map { it.uri })
        assertEquals("what was only looked at has to be looked up again", emptyList<String>(), go.files("unknown", video("https://signed")).map { it.uri })
        atOnce { go.viewer(listOf(video("x")), "not there") }
        assertEquals("8", nav.currentBackStackEntry?.arguments?.getString("uri"))
    }
}
