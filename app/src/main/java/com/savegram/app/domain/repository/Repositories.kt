package com.savegram.app.domain.repository

import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.Account
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.Highlight
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPage
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaVariant
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.domain.model.QueueSnapshot
import com.savegram.app.domain.model.Waiting
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Every function throws [com.savegram.app.domain.model.AppException] with a kind the UI can explain. */
interface MediaRepository {
    /** Parses [input], following short links. */
    suspend fun resolve(input: String): LinkTarget

    /** Media behind a post, story or highlight link. */
    suspend fun extract(target: LinkTarget): List<MediaPost>

    suspend fun profile(platform: Platform, username: String): Profile

    /** [cursor] is null for the first page, then [MediaPage.nextCursor] of the previous one. */
    suspend fun page(profile: Profile, tab: ProfileTab, cursor: String?): MediaPage

    suspend fun highlights(profile: Profile): List<Highlight>

    suspend fun avatar(profile: Profile): MediaItem?
}

data class DownloadRequest(val item: MediaItem, val variant: MediaVariant?, val extractAudio: Boolean = false)

interface DownloadRepository {
    val queue: StateFlow<QueueSnapshot>

    /** Null while nothing stands in the way of downloading. */
    val waiting: Flow<Waiting?>

    /** Media keys that are already saved. */
    val downloadedKeys: Flow<Set<String>>
    fun recent(): Flow<List<DownloadTask>>

    /** The latest finished ones, newest first. */
    fun saved(): Flow<List<DownloadTask>>

    /** How many files are still to come. */
    fun left(): Flow<Int>

    /** What is known about the saved file at [uri]. Null once the history was cleared. */
    suspend fun find(uri: String): DownloadTask?
    fun history(query: String, platform: Platform?): Flow<List<DownloadTask>>

    /** Returns how many were queued. What is already on its way is left out, with [skipExisting] also what was saved before. */
    suspend fun enqueue(requests: List<DownloadRequest>, skipExisting: Boolean): Int
    suspend fun pause(id: Long)
    /** Also used to retry a failed or cancelled download. */
    suspend fun resume(id: Long)
    suspend fun cancel(id: Long)
    suspend fun pauseAll()
    suspend fun resumeAll()

    /** Another try for everything that may work the next time. */
    suspend fun retryFailed()
    suspend fun remove(task: DownloadTask, deleteFile: Boolean)
    /** The saved files at [uris] were deleted: they count as not downloaded again. */
    suspend fun forgetFiles(uris: List<String>)
    suspend fun clearHistory()
}

/** Pages the person pinned, at most [PinnedPage.MAX]. */
interface PageRepository {
    val pages: Flow<List<PinnedPage>>

    /** [posts] is the start of its list as far as it was loaded, null when it was not. False when there are too many already. */
    suspend fun pin(username: String, profile: Profile, posts: List<MediaPost>?): Boolean
    suspend fun unpin(platform: Platform, username: String)

    /** The page was opened and shows [posts]. Returns the ids of the new ones; none for a page that is not pinned. */
    suspend fun visit(username: String, profile: Profile, posts: List<MediaPost>): Set<String>

    /**
     * Looks for new posts on every page, one after the other. A platform that refuses is left alone for the rest of the round;
     * the first such refusal is returned. Only ever started by the person: every look is a request with their account.
     */
    suspend fun check(onPage: (done: Int, of: Int) -> Unit): AppException?
}

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun update(change: (AppSettings) -> AppSettings)
}

interface AccountRepository {
    val accounts: Flow<List<Account>>

    /** Saves the session the user just created in the login page. False when there is no session yet. */
    suspend fun captureLogin(platform: Platform): Boolean
    suspend fun activate(account: Account)
    suspend fun logout(account: Account)
}
