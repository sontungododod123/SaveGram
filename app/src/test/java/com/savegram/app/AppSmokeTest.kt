package com.savegram.app

import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.WebView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.core.view.children
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Starts the real app (Hilt graph, manifest, navigation) and walks through its screens. No network involved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "vi-w411dp-h891dp")
class AppSmokeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private fun View.descendants(): Sequence<View> =
        sequenceOf(this) + ((this as? ViewGroup)?.children?.flatMap { it.descendants() } ?: emptySequence())
    private fun text(id: Int, vararg args: Any) = compose.activity.getString(id, *args)
    private fun tab(id: Int) = compose.onAllNodesWithText(text(id)).onLast().performClick()

    /** Nobody is told that a list is empty before it has been read, which happens on another thread. */
    private fun appears(id: Int) = compose.waitUntil(30_000) { compose.onAllNodesWithText(text(id)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun everyTabOpens() {
        appears(R.string.recent_empty)
        tab(R.string.tab_history)
        appears(R.string.history_empty)
        tab(R.string.tab_library)
        appears(R.string.library_empty)
        tab(R.string.tab_settings)
        // Not a dialog with a text field: at phone size the test framework itself re-measures those forever.
        // Asked directly: scrolled into view it lies under the dock, where a finger would first scroll on.
        compose.onNodeWithText(text(R.string.theme)).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText(text(R.string.cancel)).performClick()
        compose.onNodeWithText(text(R.string.about_text)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(text(R.string.update_check)).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText(text(R.string.update_version, BuildConfig.VERSION_NAME)).assertIsDisplayed()
    }

    @Test fun bothLoginsStartFromTheHomeScreen() {
        listOf("Instagram", "TikTok").forEach { name ->
            val login = text(R.string.login_to, name)
            compose.onNodeWithContentDescription(login).assertIsDisplayed().performClick()
            compose.onNodeWithText(text(R.string.login_note)).assertIsDisplayed()
            val page = compose.activity.window.decorView.descendants().filterIsInstance<WebView>().single()
            assertEquals("Instagram's phone page stays black otherwise", MATCH_PARENT, page.layoutParams.height)
            compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            appears(R.string.recent_empty)
        }
    }

    @Test fun aBareUsernameAsksForThePlatform() {
        compose.onNode(hasSetTextAction()).performTextInput("@abc")
        compose.onAllNodesWithText(text(R.string.download)).onFirst().assertIsEnabled().performClick()
        compose.onNodeWithText(text(R.string.which_platform)).assertIsDisplayed()
    }

    @Test fun searchesAreKeptUntilRemoved() {
        fun shown() = compose.onAllNodesWithText("@demo").fetchSemanticsNodes().isNotEmpty()
        runBlocking { compose.activity.settings.update { it.withSearches(listOf("https://www.instagram.com/demo/")) } }
        compose.waitUntil(30_000) { shown() }
        compose.onNodeWithContentDescription(text(R.string.searches_forget), useUnmergedTree = true).performClick()
        compose.waitUntil(30_000) { !shown() }
        assertEquals(emptyList<String>(), runBlocking { compose.activity.settings.settings.first() }.searches)
    }

    @Test fun anUnknownLinkIsExplained() {
        compose.onNode(hasSetTextAction()).performTextInput("https://example.com/x")
        compose.onAllNodesWithText(text(R.string.download)).onFirst().performClick()
        compose.onNodeWithText(text(R.string.error_bad_link)).assertIsDisplayed()
    }
}
