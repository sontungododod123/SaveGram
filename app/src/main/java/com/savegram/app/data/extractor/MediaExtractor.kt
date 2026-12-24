package com.savegram.app.data.extractor

import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.Highlight
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPage
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab

/**
 * Turns a link into downloadable media. When a platform changes its pages, its implementation is the only file to fix.
 * Implementations report problems as [com.savegram.app.domain.model.AppException].
 */
interface MediaExtractor {
    fun supports(target: LinkTarget): Boolean
    suspend fun extract(target: LinkTarget): List<MediaPost>
}

/** A [MediaExtractor] that can also list everything a user has published. */
interface ProfileExtractor : MediaExtractor {
    val platform: Platform
    suspend fun profile(username: String, onGlimpse: (Profile) -> Unit = {}): Profile
    suspend fun page(profile: Profile, tab: ProfileTab, cursor: String?): MediaPage
    suspend fun highlights(profile: Profile): List<Highlight> = emptyList()

    /** See [com.savegram.app.domain.repository.MediaRepository.highlightsAtHand]. */
    suspend fun highlightsAtHand(profile: Profile): List<Highlight>? = null

    /** The profile picture in the best size available. */
    suspend fun avatar(profile: Profile): MediaItem?
}
