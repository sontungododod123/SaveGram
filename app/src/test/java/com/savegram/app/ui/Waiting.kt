package com.savegram.app.ui

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeTestRule

/** Lists are worked out on other threads, which waitForIdle knows nothing of: on a busy computer it looks too early. */
fun ComposeTestRule.seen(matcher: SemanticsMatcher): SemanticsNodeInteraction {
    waitUntil(10_000) { waitForIdle(); onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    return onNode(matcher)
}

fun ComposeTestRule.gone(matcher: SemanticsMatcher) = waitUntil(10_000) { waitForIdle(); onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }
