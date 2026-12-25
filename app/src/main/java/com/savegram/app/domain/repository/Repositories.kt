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
import com.savegram.app.domain.model.Origin
import com.savegram.app.domain.model.PageChange
import com.savegram.app.domain.model.PeoplePage
import com.savegram.app.domain.model.Person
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

    /** [onGlimpse] is told what is known while it still has to be found out whether somebody private lets this person in. */
    suspend fun profile(platform: Platform, username: String, onGlimpse: (Profile) -> Unit = {}): Profile

    /** [cursor] is null for the first page, then [MediaPage.nextCursor] of the previous one. */
    suspend fun page(profile: Profile, tab: ProfileTab, cursor: String?): MediaPage

    suspend fun highlights(profile: Profile): List<Highlight>

    /** Those that came along with the [profile] that was just looked up. Null when seeing them would take another request. */
    suspend fun highlightsAtHand(profile: Profile): List<Highlight>? = null

    suspend fun avatar(profile: Profile): MediaItem?
}

/** What the logged-in person sees on Instagram itself. Nearly everything here is a request with their account. */
interface SocialRepository {
    /** Those they follow who have a story now, in Instagram's order. An answer from a moment ago is given again unless [fresh]. */
    suspend fun tray(fresh: Boolean = false): List<Person>

    /** The stories of somebody from the [tray]. They are merely read, so nobody is reported as a viewer. */
    suspend fun stories(username: String): List<MediaPost>

    /** Posts of those they follow, from the top or, with [more], those further down. */
    suspend fun feed(more: Boolean): MediaPage

    /** Whom they follow, or who follows them, only those with [query] in their name if it is not empty. */
    suspend fun people(followers: Boolean, query: String, cursor: String?): PeoplePage
}

data class DownloadRequest(val item: MediaItem, val variant: MediaVariant?, val extractAudio: Boolean = false)

interface DownloadRepository {
    val queue: StateFlow<QueueSnapshot>

    /** Null while nothing stands in the way of downloading. */
    val waiting: Flow<Waiting?>

    /** Media keys that are already saved. */
    val downloadedKeys: Flow<Set<String>>

    /** The same with those whose files were deleted since. */
    suspend fun savedKeys(): Set<String>
    fun recent(): Flow<List<DownloadTask>>

    /** The latest finished ones, newest first. */
    fun saved(): Flow<List<DownloadTask>>

    /** How many files are still to come. */
    fun left(): Flow<Int>

    /** How many files were saved from [millis] on. */
    suspend fun savedSince(millis: Long): Int

    /** What is known about the saved file at [uri]. Null once the history was cleared. */
    suspend fun find(uri: String): DownloadTask?
    suspend fun get(id: Long): DownloadTask?

    /** The saved files of a post in their order. */
    suspend fun ofPost(platform: Platform, postId: String): List<DownloadTask>

    /** What is known about the saved files, by their addresses. */
    suspend fun origins(): Map<String, Origin>

    /** Whatever happens to the files with these media [keys]. */
    fun watch(keys: Collection<String>): Flow<List<DownloadTask>>

    /** Saved from [from] until before [to], oldest first. */
    suspend fun savedBetween(from: Long, to: Long): List<DownloadTask>

    /** Accents and capitals in [query] make no difference. */
    fun history(query: String, platform: Platform?): Flow<List<DownloadTask>>

    /** Addresses of the saved files that have [query] in their caption, the name of their page or their own. */
    suspend fun filesWith(query: String): Set<String>

    /** The hashtags of the saved files and how many have them, the most frequent first. */
    suspend fun hashtags(): List<Pair<String, Int>>

    /** Addresses of the saved files the person likes. */
    val favourites: Flow<Set<String>>
    suspend fun favour(uri: String, on: Boolean)

    /**
     * Returns how many files were queued. With [skipExisting], for whole pages, what was saved before or is waiting is left out.
     * Without it the files were picked one by one: they are saved again and go before everything that is waiting.
     */
    suspend fun enqueue(requests: List<DownloadRequest>, skipExisting: Boolean): Int

    /** Those of the saved [keys] whose files are no longer on the phone. */
    suspend fun missing(keys: Set<String>): Set<String>

    /** From now on these count as not downloaded. */
    suspend fun forget(keys: Set<String>)
    suspend fun pause(id: Long)
    /** Also used to retry a failed or cancelled download. */
    suspend fun resume(id: Long)
    suspend fun cancel(id: Long)
    suspend fun pauseAll()
    suspend fun resumeAll()

    /** Gives up what is paused, and forgets what was given up before. */
    suspend fun cancelPaused()

    /** Another try for everything that may work the next time. */
    suspend fun retryFailed()
    suspend fun remove(task: DownloadTask, deleteFile: Boolean)
    /**
     * Deletes the saved files at [uris], into Android's trash where the phone has one. They are not downloaded again unless somebody asks for them.
     * Returns those that could not be deleted.
     */
    suspend fun throwAway(uris: Collection<String>): Set<String>

    /** What [throwAway] has deleted last, as long as [restore] can bring it back and nobody has called [settle]. */
    val thrown: StateFlow<Set<String>>
    fun settle()

    /** Takes files out of the trash again. Returns those that stay there. */
    suspend fun restore(uris: Collection<String>): Set<String>

    /** Returns those that could not be deleted. */
    suspend fun deleteForGood(uris: Collection<String>): Set<String>

    /** Goes up whenever the app has deleted something or brought it back. */
    val galleryChanges: StateFlow<Int>

    /** Empties the list. What it said about the files that are still here is kept. */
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

    /** The same for the stories of the page. */
    suspend fun visitStories(platform: Platform, username: String, stories: List<MediaPost>): Set<String>

    /**
     * Looks what is different on every page that was looked at last before [before], one after the other. Whose stories Instagram names in a single
     * answer are always among it; the others are asked for one by one with [stories]. A platform that refuses is left alone for the rest of the
     * round; the first such refusal is returned.
     */
    suspend fun check(stories: Boolean, before: Long = Long.MAX_VALUE, onPage: (done: Int, of: Int) -> Unit): AppException?

    /** What was different, latest first. */
    val changes: Flow<List<PageChange>>
    suspend fun seeChanges()

    /** Everything the checks found that nobody has looked at yet. What was found before the app was started has to be looked up again. */
    suspend fun news(onPage: (done: Int, of: Int) -> Unit): News

    /** Nothing of what [news] returned is new any more. */
    suspend fun visitAll()
}

/** [posts] are the new posts and stories of all pinned pages. [problem] is why some could not be looked up again. */
class News(val posts: List<MediaPost>, val problem: AppException?)

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun update(change: (AppSettings) -> AppSettings)
}

interface AccountRepository {
    val accounts: Flow<List<Account>>

    /** The platforms that are left alone for a while because they asked for it, and until when. That moment may have passed already. */
    val resting: Flow<Map<Platform, Long>>

    /** Saves the session the user just created in the login page. False when there is no session yet. */
    suspend fun captureLogin(platform: Platform): Boolean
    suspend fun activate(account: Account)
    suspend fun logout(account: Account)

    /** All logins as text, for a backup. Whoever has it is logged in, so it must not be stored or logged as it is. */
    suspend fun sessions(): String

    /** Adds those of [sessions] that are not there yet, and tells how many. */
    suspend fun addSessions(sessions: String): Int
}
