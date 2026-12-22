package com.savegram.app.domain.repository

import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.Account
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.Highlight
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPage
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaVariant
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
    /** The saved file at [uri] was deleted: it counts as not downloaded again. */
    suspend fun forgetFile(uri: String)
    suspend fun clearHistory()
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
