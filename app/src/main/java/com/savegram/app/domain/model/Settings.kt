package com.savegram.app.domain.model

import com.savegram.app.domain.FileNamer
import com.savegram.app.domain.link.LinkParser
import kotlinx.serialization.Serializable

enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Serializable
data class AppSettings(
    val folder: String = "SaveGram",
    val nameTemplate: String = FileNamer.DEFAULT_TEMPLATE,
    val parallel: Int = 3,
    val quality: Quality = Quality.BEST,
    val watermark: Boolean = false,
    val wifiOnly: Boolean = false,
    val autoDownloadOnShare: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val debugLog: Boolean = false,
    /** Public Instagram and Facebook content is only looked at as a guest; stories and highlights still need the account. */
    val guestOnly: Boolean = false,
    /** How long an account rests after the platform asked to slow down. */
    val coolDownMinutes: Int = 10,
    /** Looking for new posts on the pinned pages includes their stories. */
    val checkStories: Boolean = false,
    /** Links the user looked up, latest first. */
    val searches: List<String> = emptyList(),
) {
    /** The part after "?" mostly tracks who shared a link, but some Facebook links have the number of the post there. */
    fun withSearches(links: List<String>) = copy(
        searches = (links.map { link -> link.substringBefore('?').takeIf { LinkParser.parse(it) == LinkParser.parse(link) } ?: link } + searches).distinctBy { LinkParser.parse(it) ?: it }.take(MAX_SEARCHES),
    )

    private companion object {
        const val MAX_SEARCHES = 30
    }
}

/** [expired]: the site no longer takes the session, so the person has to log in again. */
data class Account(val platform: Platform, val userId: String, val username: String, val active: Boolean, val expired: Boolean = false)
