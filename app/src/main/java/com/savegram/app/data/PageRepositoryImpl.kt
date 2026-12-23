package com.savegram.app.data

import com.savegram.app.data.db.PageDao
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.domain.repository.MediaRepository
import com.savegram.app.domain.repository.News
import com.savegram.app.domain.repository.PageRepository
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

@Singleton
class PageRepositoryImpl @Inject constructor(private val dao: PageDao, private val media: MediaRepository) : PageRepository {
    override val pages = dao.all()

    /** The top of a page's list as the last check saw it, and its stories if those were wanted. */
    private class Look(val posts: List<MediaPost>, val stories: List<MediaPost>?)

    private val looks: MutableMap<String, Look> = ConcurrentHashMap()
    private val PinnedPage.key get() = "$platform:${username.lowercase()}"

    override suspend fun pin(username: String, profile: Profile, posts: List<MediaPost>?): Boolean {
        if (dao.count() >= PinnedPage.MAX) return false
        val page = PinnedPage(profile.platform, username, profile.fullName, profile.avatarUrl, System.currentTimeMillis())
        dao.put(if (posts == null) page else page.visited(posts))
        return true
    }

    override suspend fun unpin(platform: Platform, username: String) {
        dao.get(platform, username)?.let { looks.remove(it.key) }
        dao.delete(platform, username)
    }

    override suspend fun visit(username: String, profile: Profile, posts: List<MediaPost>): Set<String> {
        val page = dao.get(profile.platform, username) ?: return emptySet()
        dao.update(page.of(profile).visited(posts))
        return page.newIn(posts).mapTo(mutableSetOf()) { it.id }
    }

    override suspend fun visitStories(platform: Platform, username: String, stories: List<MediaPost>): Set<String> {
        val page = dao.get(platform, username) ?: return emptySet()
        dao.update(page.visitedStories(stories))
        return page.newStories(stories).mapTo(mutableSetOf()) { it.id }
    }

    override suspend fun check(stories: Boolean, onPage: (done: Int, of: Int) -> Unit): AppException? = look(pages.first(), stories, onPage)

    override suspend fun news(onPage: (done: Int, of: Int) -> Unit): News {
        val waiting = pages.first().filter { it.fresh + it.freshStories > 0 }
        // Looked at since without the stories, it has to be asked for them again.
        val unknown = waiting.filter { page -> looks[page.key].let { it == null || (page.freshStories > 0 && it.stories == null) } }
        val problem = look(unknown, stories = waiting.any { it.freshStories > 0 }, onPage)
        return News(pages.first().flatMap { page -> looks[page.key]?.run { page.newIn(posts) + page.newStories(stories.orEmpty()) }.orEmpty() }, problem)
    }

    override suspend fun visitAll() = pages.first().forEach { page ->
        val look = looks[page.key] ?: return@forEach
        // A page that was opened since has been seen in a later state than this.
        val seen = if (page.fresh > 0) page.visited(look.posts) else page
        // What could not be read has not been fetched either, so it stays new.
        dao.update(if (page.freshStories > 0 && look.stories != null) seen.visitedStories(look.stories) else seen)
    }

    private suspend fun look(pages: List<PinnedPage>, stories: Boolean, onPage: (done: Int, of: Int) -> Unit): AppException? {
        val closed = mutableSetOf<Platform>()
        val withoutAccount = mutableSetOf<Platform>()
        var problem: AppException? = null
        pages.forEachIndexed { index, page ->
            onPage(index, pages.size)
            if (page.platform in closed) return@forEachIndexed
            try {
                val profile = media.profile(page.platform, page.username)
                if (profile.isPrivate) return@forEachIndexed
                val posts = media.page(profile, ProfileTab.POSTS, null).posts
                looks[page.key] = Look(posts, null)
                change(page) { of(profile).run { if (seen == null) visited(posts) else copy(fresh = newIn(posts).size) } }
                if (!stories || page.platform in withoutAccount) return@forEachIndexed
                val told = try {
                    media.page(profile, ProfileTab.STORY, null).posts
                } catch (e: AppException) {
                    if (e.kind !in NO_ACCOUNT) throw e
                    withoutAccount += page.platform // posts can still be seen
                    problem = problem ?: e
                    return@forEachIndexed
                }
                looks[page.key] = Look(posts, told)
                change(page) { copy(freshStories = newStories(told).size) }
            } catch (e: AppException) {
                if (e.kind == ErrorKind.NETWORK) return e
                // One page that is gone says nothing about the others. Anything else would only be asked for in vain, or cost the account.
                if (e.kind in ONLY_THIS_PAGE) return@forEachIndexed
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

    private fun PinnedPage.of(profile: Profile) = copy(name = profile.fullName, avatarUrl = profile.avatarUrl ?: avatarUrl)

    private companion object {
        val NO_ACCOUNT = setOf(ErrorKind.LOGIN_REQUIRED, ErrorKind.LOGGED_OUT)
        val ONLY_THIS_PAGE = setOf(ErrorKind.DELETED, ErrorKind.PRIVATE, ErrorKind.PARSE, ErrorKind.UNKNOWN, ErrorKind.BAD_LINK)
    }
}
