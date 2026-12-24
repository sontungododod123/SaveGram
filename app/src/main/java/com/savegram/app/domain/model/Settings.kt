package com.savegram.app.domain.model

import com.savegram.app.domain.FileNamer
import com.savegram.app.domain.link.LinkParser
import kotlinx.serialization.Serializable

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** The colour of the app itself. [PHONE] takes it from the wallpaper, which Android tells from version 12 on. */
enum class Accent { VIOLET, LAGOON, FOREST, EMBER, PLUM, NIGHT, PHONE }

@Serializable
data class AppSettings(
    val folder: String = "SaveGram",
    /** Where files were saved before the folder was changed. */
    val earlierFolders: List<String> = emptyList(),
    val nameTemplate: String = FileNamer.DEFAULT_TEMPLATE,
    val parallel: Int = 3,
    val quality: Quality = Quality.BEST,
    val watermark: Boolean = false,
    val wifiOnly: Boolean = false,
    val autoDownloadOnShare: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val accent: Accent = Accent.VIOLET,
    val debugLog: Boolean = false,
    /** Public Instagram and Facebook content is only looked at as a guest; stories and highlights still need the account. */
    val guestOnly: Boolean = false,
    /** How long an account rests after the platform asked to slow down. */
    val coolDownMinutes: Int = 10,
    /** Looking for new posts on the pinned pages includes their stories. */
    val checkStories: Boolean = false,
    /** The app looks at the pinned pages by itself, this many hours apart. 0 turns it off. */
    val watchHours: Int = 3,
    /** The feed goes on to the next post by itself. */
    val feedAuto: Boolean = false,
    /** How large the pictures in the library are, from the largest, 0, on. */
    val cells: Int = 1,
    /** The number of the version whose news were read. */
    val newsSeen: Int = 0,
    /** The month or year that was looked back at last. */
    val recapSeen: String = "",
    /** The app opens and closes with a short animation. */
    val curtain: Boolean = true,
    /** The app only opens for the fingerprint or the screen lock of the phone. */
    val locked: Boolean = false,
    /** Links the user looked up, latest first. */
    val searches: List<String> = emptyList(),
) {
    /** The part after "?" mostly tracks who shared a link, but some Facebook links have the number of the post there. */
    fun withSearches(links: List<String>) = copy(
        searches = (links.map { link -> link.substringBefore('?').takeIf { LinkParser.parse(it) == LinkParser.parse(link) } ?: link } + searches).distinctBy { LinkParser.parse(it) ?: it }.take(MAX_SEARCHES),
    )

    companion object {
        private const val MAX_SEARCHES = 30
        val WATCH_HOURS = listOf(0, 1, 3, 6, 12)
    }
}

/** [expired]: the site no longer takes the session, so the person has to log in again. */
data class Account(val platform: Platform, val userId: String, val username: String, val active: Boolean, val expired: Boolean = false)
