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
import com.savegram.app.domain.repository.PageRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PageRepositoryImpl @Inject constructor(private val dao: PageDao, private val media: MediaRepository) : PageRepository {
    override val pages = dao.all()

    override suspend fun pin(username: String, profile: Profile, posts: List<MediaPost>?): Boolean {
        if (dao.count() >= PinnedPage.MAX) return false
        val page = PinnedPage(profile.platform, username, profile.fullName, profile.avatarUrl, System.currentTimeMillis())
        dao.put(if (posts == null) page else page.visited(posts))
        return true
    }

    override suspend fun unpin(platform: Platform, username: String) = dao.delete(platform, username)

    override suspend fun visit(username: String, profile: Profile, posts: List<MediaPost>): Set<String> {
        val page = dao.get(profile.platform, username) ?: return emptySet()
        dao.update(page.of(profile).visited(posts))
        return page.newIn(posts).mapTo(mutableSetOf()) { it.id }
    }

    override suspend fun check(onPage: (done: Int, of: Int) -> Unit): AppException? {
        val pages = pages.first()
        val closed = mutableSetOf<Platform>()
        var problem: AppException? = null
        pages.forEachIndexed { index, page ->
            onPage(index, pages.size)
            if (page.platform in closed) return@forEachIndexed
            try {
                val profile = media.profile(page.platform, page.username)
                if (profile.isPrivate) return@forEachIndexed
                val posts = media.page(profile, ProfileTab.POSTS, null).posts
                // Read again: it may have been opened or unpinned while the answer was on its way.
                val now = dao.get(page.platform, page.username) ?: return@forEachIndexed
                dao.update(now.of(profile).run { if (seen == null) visited(posts) else copy(fresh = newIn(posts).size) })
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

    private fun PinnedPage.of(profile: Profile) = copy(name = profile.fullName, avatarUrl = profile.avatarUrl ?: avatarUrl)

    private companion object {
        val ONLY_THIS_PAGE = setOf(ErrorKind.DELETED, ErrorKind.PRIVATE, ErrorKind.PARSE, ErrorKind.UNKNOWN, ErrorKind.BAD_LINK)
    }
}
