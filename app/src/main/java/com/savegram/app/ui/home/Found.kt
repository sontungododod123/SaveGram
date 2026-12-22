package com.savegram.app.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.savegram.app.R
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.Platform

/** What the text in the field leads to. [platform] is null when it is several, or not known yet. */
data class Found(val count: Int, val platform: Platform?, val first: LinkTarget)

val LinkTarget.site: Platform?
    get() = when (this) {
        is LinkTarget.Post -> platform
        is LinkTarget.Story -> platform
        is LinkTarget.Profile -> platform
        is LinkTarget.ShortLink -> platform
        is LinkTarget.Highlight -> Platform.INSTAGRAM
        is LinkTarget.Handle -> null
    }

fun find(text: String): Found? {
    val targets = LinkParser.findAll(text).mapNotNull(LinkParser::parse)
    val first = targets.firstOrNull() ?: return null
    // The beginning of an address that is being typed looks like a name.
    if (first is LinkTarget.Handle && ("https".startsWith(first.username) || first.username.startsWith("www"))) return null
    return Found(targets.size, targets.map { it.site }.distinct().singleOrNull(), first)
}

/** Two short lines. */
@Composable
fun Found.words(): String = when {
    count > 1 -> pluralStringResource(R.plurals.found_links, count, count)
    first is LinkTarget.Handle -> stringResource(R.string.found_page, first.username)
    first is LinkTarget.Profile -> stringResource(R.string.found_page, first.username)
    first is LinkTarget.Highlight -> stringResource(R.string.found_highlight, Platform.INSTAGRAM.label)
    // Facebook only names a number there.
    first is LinkTarget.Story ->
        if (first.platform == Platform.FACEBOOK) stringResource(R.string.found_story_on, first.platform.label)
        else stringResource(R.string.found_story, first.username)
    first is LinkTarget.Post && first.username?.any { !it.isDigit() } == true -> stringResource(R.string.found_post_by, first.username)
    else -> stringResource(R.string.found_post, platform?.label.orEmpty())
}
