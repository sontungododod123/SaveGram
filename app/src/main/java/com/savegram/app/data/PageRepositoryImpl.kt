package com.savegram.app.data

import com.savegram.app.data.db.PageDao
import com.savegram.app.data.net.WebHost
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ChangeKind
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.Highlight
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.PageChange
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.domain.repository.MediaRepository
import com.savegram.app.domain.repository.News
import com.savegram.app.domain.repository.PageRepository
import com.savegram.app.domain.repository.SocialRepository
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@Singleton
class PageRepositoryImpl @Inject constructor(
    private val dao: PageDao,
    private val media: MediaRepository,
    private val social: SocialRepository,
) : PageRepository {
    override val pages = dao.all()
    override val changes = dao.changes()
    override suspend fun seeChanges() = dao.seeAll()

    /** The top of a page's list as the last check saw it, and its stories if those were wanted. */
    private class Look(val posts: List<MediaPost>, val stories: List<MediaPost>?)

    /** Until when nobody asks by itself who has a story, as that did not work. */
    @Volatile private var trayRest = 0L
    private val looks: MutableMap<String, Look> = ConcurrentHashMap()
    private val PinnedPage.key get() = "$platform:${username.lowercase()}"

    override suspend fun pin(username: String, profile: Profile, posts: List<MediaPost>?): Boolean {
        if (dao.count() >= PinnedPage.MAX) return false
        val page = PinnedPage(profile.platform, username, profile.fullName, profile.avatarUrl, System.currentTimeMillis())
        dao.put(if (posts == null) page else page.noted(profile, posts, null).visited(posts))
        return true
    }

    override suspend fun unpin(platform: Platform, username: String) {
        dao.get(platform, username)?.let { looks.remove(it.key) }
        dao.delete(platform, username)
        dao.forget(platform, username)
    }

    override suspend fun visit(username: String, profile: Profile, posts: List<MediaPost>): Set<String> {
        val page = dao.get(profile.platform, username) ?: return emptySet()
        dao.tell(page.changesTo(profile, posts, null, System.currentTimeMillis()))
        dao.see(profile.platform, username, stories = false)
        dao.update(page.noted(profile, posts, null).visited(posts))
        return page.newIn(posts).mapTo(mutableSetOf()) { it.id }
    }

    override suspend fun visitStories(platform: Platform, username: String, stories: List<MediaPost>): Set<String> {
        val page = dao.get(platform, username) ?: return emptySet()
        dao.see(platform, username, stories = true)
        dao.update(page.visitedStories(stories))
        return page.newStories(stories).mapTo(mutableSetOf()) { it.id }
    }

    override suspend fun check(stories: Boolean, before: Long, onPage: (done: Int, of: Int) -> Unit): AppException? =
        if (before == Long.MAX_VALUE) round(stories, before, onPage)
        // Started by itself: a page that wants to be shown to somebody has to wait until that person asks.
        else withContext(WebHost.Unasked()) { round(stories, before, onPage) }

    private suspend fun round(stories: Boolean, before: Long, onPage: (done: Int, of: Int) -> Unit): AppException? {
        val asked = before == Long.MAX_VALUE
        val due = pages.first().filter { it.checkedAt < before }.let { if (asked) it else it.sortedBy { page -> page.checkedAt } }
        if (due.isEmpty()) return null
        dao.forgetBefore(System.currentTimeMillis() - KEPT_MS)
        var problem: AppException? = null
        val tray = if (due.none { it.platform == Platform.INSTAGRAM } || (!asked && System.currentTimeMillis() < trayRest)) null else try {
            social.tray(fresh = asked).associateBy { it.username.lowercase() }
        } catch (e: AppException) {
            if (e.kind == ErrorKind.NETWORK) return e
            trayRest = System.currentTimeMillis() + TRAY_REST_MS
            if (e.kind == ErrorKind.RATE_LIMITED || e.kind == ErrorKind.CHECKPOINT) problem = e
            null
        }
        if (tray != null) due.filter { it.platform == Platform.INSTAGRAM }.forEach { page ->
            val person = tray[page.username.lowercase()]
            if (person != null) hear(page, person.avatarUrl) { newStories(person) } else if (!stories) change(page) { copy(freshStories = 0) } // gone after a day
        }
        // Told to slow down, everything else on Instagram has to wait as well.
        val rest = if (problem == null) due else due.filter { it.platform != Platform.INSTAGRAM }
        return look(rest, stories, tray?.keys.orEmpty(), onPage) ?: problem
    }

    /** Counts the stories that [new] names and tells them. */
    private suspend fun hear(page: PinnedPage, picture: String?, new: PinnedPage.() -> List<String>) {
        val now = dao.get(page.platform, page.username) ?: return
        val ids = now.new()
        val at = System.currentTimeMillis()
        dao.tell(ids.map { PageChange(page.platform, page.username, ChangeKind.STORY, it, at, picture = picture) })
        dao.update(now.copy(freshStories = ids.size))
    }

    /** Tells what is different on [page] and remembers how it is now. [posts] is null where they are kept from us. */
    private suspend fun learn(page: PinnedPage, profile: Profile, posts: List<MediaPost>?, highlights: List<Highlight>?) {
        val now = dao.get(page.platform, page.username) ?: return // unpinned while the answer was on its way
        val at = System.currentTimeMillis()
        val new = posts?.let(now::newIn).orEmpty()
        dao.tell(new.map { PageChange(page.platform, page.username, ChangeKind.POST, it.id, at, after = it.caption, picture = it.thumbnailUrl) } + now.changesTo(profile, posts.orEmpty(), highlights, at))
        dao.update(now.noted(profile, posts.orEmpty(), highlights).run { if (posts == null) this else if (seen == null) visited(posts) else copy(fresh = new.size) }.copy(checkedAt = at))
    }

    override suspend fun news(onPage: (done: Int, of: Int) -> Unit): News {
        val waiting = pages.first().filter { it.fresh + it.freshStories > 0 }
        // Looked at since without the stories, it has to be asked for them again.
        val unknown = waiting.filter { page -> looks[page.key].let { it == null || (page.freshStories > 0 && it.stories == null) } }
        val problem = look(unknown, stories = waiting.any { it.freshStories > 0 }, emptySet(), onPage)
        return News(pages.first().flatMap { page -> looks[page.key]?.run { page.newIn(posts) + page.newStories(stories.orEmpty()) }.orEmpty() }, problem)
    }

    override suspend fun visitAll() = pages.first().forEach { page ->
        val look = looks[page.key] ?: return@forEach
        if (page.fresh > 0) dao.see(page.platform, page.username, stories = false)
        if (page.freshStories > 0 && look.stories != null) dao.see(page.platform, page.username, stories = true)
        // A page that was opened since has been seen in a later state than this.
        val seen = if (page.fresh > 0) page.visited(look.posts) else page
        // What could not be read has not been fetched either, so it stays new.
        dao.update(if (page.freshStories > 0 && look.stories != null) seen.visitedStories(look.stories) else seen)
    }

    /** Of the Instagram pages in [heard] it is known already whether they have new stories. */
    private suspend fun look(pages: List<PinnedPage>, stories: Boolean, heard: Set<String>, onPage: (done: Int, of: Int) -> Unit): AppException? {
        val closed = mutableSetOf<Platform>()
        val withoutAccount = mutableSetOf<Platform>()
        var problem: AppException? = null
        pages.forEachIndexed { index, page ->
            onPage(index, pages.size)
            if (page.platform in closed) return@forEachIndexed
            try {
                val profile = media.profile(page.platform, page.username)
                if (profile.isPrivate) {
                    learn(page, profile, null, null)
                    return@forEachIndexed
                }
                val posts = media.page(profile, ProfileTab.POSTS, null).posts
                looks[page.key] = Look(posts, null)
                learn(page, profile, posts, media.highlightsAtHand(profile))
                if (!stories || page.platform in withoutAccount || (page.platform == Platform.INSTAGRAM && page.username.lowercase() in heard)) return@forEachIndexed
                val told = try {
                    media.page(profile, ProfileTab.STORY, null).posts
                } catch (e: AppException) {
                    if (e.kind !in NO_ACCOUNT) throw e
                    withoutAccount += page.platform // posts can still be seen
                    problem = problem ?: e
                    return@forEachIndexed
                }
                looks[page.key] = Look(posts, told)
                hear(page, told.lastOrNull()?.thumbnailUrl) { newStories(told).map { it.id } }
            } catch (e: AppException) {
                if (e.kind == ErrorKind.NETWORK) return e
                // One page that is gone says nothing about the others. Anything else would only be asked for in vain, or cost the account.
                if (e.kind in ONLY_THIS_PAGE) {
                    change(page) { copy(checkedAt = System.currentTimeMillis()) }
                    return@forEachIndexed
                }
                closed += page.platform
                problem = problem ?: e
            }
        }
        return problem
    }

    /** Reads it again: it may have been opened or unpinned while the answer was on its way. */
    private suspend fun change(page: PinnedPage, edit: PinnedPage.() -> PinnedPage) {
        dao.get(page.platform, page.username)?.let { dao.update(it.edit()) }
    }

    private companion object {
        const val KEPT_MS = 60 * 86_400_000L
        const val TRAY_REST_MS = 60 * 60_000L
        val NO_ACCOUNT = setOf(ErrorKind.LOGIN_REQUIRED, ErrorKind.LOGGED_OUT)
        val ONLY_THIS_PAGE = setOf(ErrorKind.DELETED, ErrorKind.PRIVATE, ErrorKind.PARSE, ErrorKind.UNKNOWN, ErrorKind.BAD_LINK)
    }
}
