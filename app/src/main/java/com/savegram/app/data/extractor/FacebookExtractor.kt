package com.savegram.app.data.extractor

import android.util.LruCache
import com.savegram.app.data.account.AccountStore
import com.savegram.app.data.log.AppLog
import com.savegram.app.data.net.RequestGate
import com.savegram.app.data.net.WebHost
import com.savegram.app.data.net.homeUrl
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.Highlight
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPage
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.MediaVariant
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.domain.repository.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import okhttp3.CookieJar
import okhttp3.Headers.Companion.toHeaders
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Reads the pages facebook.com shows in a browser: as a guest first, which cannot get an account blocked, and as the
 * logged-in person only for what guests do not get.
 */
@Singleton
internal class FacebookExtractor @Inject constructor(
    private val accounts: AccountStore,
    private val gate: RequestGate,
    private val web: WebHost,
    private val settings: SettingsRepository,
    private val client: OkHttpClient,
) : ProfileExtractor {
    private val guest = client.newBuilder().cookieJar(CookieJar.NO_COOKIES).build()
    override val platform = Platform.FACEBOOK

    /** What came along with the last few profiles, by their ids, so that showing them takes no further request. */
    private val seen = LruCache<String, FacebookParser.ProfilePage>(8)

    override fun supports(target: LinkTarget) = when (target) {
        is LinkTarget.Post -> target.platform == platform
        is LinkTarget.Story -> target.platform == platform
        else -> false
    }

    override suspend fun extract(target: LinkTarget): List<MediaPost> = when (target) {
        is LinkTarget.Post -> listOf(post(target))
        is LinkTarget.Story -> (stories(target.username, null) ?: throw AppException(ErrorKind.PARSE, "no such tray"))
            .filter { target.id == null || it.id == target.id }
        else -> throw AppException(ErrorKind.BAD_LINK)
    }.ifEmpty { throw AppException(ErrorKind.DELETED) }

    private suspend fun post(target: LinkTarget.Post): MediaPost {
        target.url.substringAfter("set=pcb.", "").takeIf { it.isNotEmpty() }?.let { return album(target) }
        val path = path(target.url)
        val found = FacebookParser.post(guestPage(path), target) ?: FacebookParser.post(memberPage(path), target)
            ?: throw AppException(ErrorKind.PARSE, "no post data")
        if (found.count <= found.post.items.size || found.album == null) return found.post
        // The page of a large post shows its first few files; the rest is in its album, one page per file.
        val known = found.post.items.size
        return FacebookParser.extend(found.post, files(found.album).drop(known).mapNotNull { file(it) })
            .also { AppLog.d("facebook", "album: ${it.items.size} of ${found.count} files") }
    }

    private suspend fun album(target: LinkTarget.Post): MediaPost {
        val files = files("pcb." + target.id).mapNotNull { file(it) }
        val first = files.firstOrNull() ?: throw AppException(ErrorKind.PARSE, "empty album")
        return FacebookParser.extend(first.copy(id = target.id, sourceUrl = target.url, items = emptyList()), files)
    }

    private suspend fun files(album: String): List<LinkTarget.Post> {
        val path = "media/set/?set=$album"
        return FacebookParser.album(guestPage(path)).ifEmpty { FacebookParser.album(memberPage(path)) }
            .mapNotNull { (LinkParser.parse(it) as? LinkTarget.Post)?.takeIf { p -> p.platform == platform } }
    }

    /** One file of an album. A file that has been taken out since must not spoil the others. */
    private suspend fun file(target: LinkTarget.Post): MediaPost? {
        val path = path(target.url)
        FacebookParser.post(guestPage(path), target)?.let { return it.post }
        return try {
            FacebookParser.post(memberPage(path), target)?.post
        } catch (e: AppException) {
            if (e.kind != ErrorKind.DELETED) throw e
            null
        }
    }

    override suspend fun profile(username: String, onGlimpse: (Profile) -> Unit): Profile {
        val path = "$username/photos"
        val page = FacebookParser.profilePage(guestPage(path)) ?: FacebookParser.profilePage(memberPage(path))
            ?: throw AppException(ErrorKind.PARSE, "no profile data")
        seen.put(page.profile.id, page)
        return page.profile
    }

    override suspend fun page(profile: Profile, tab: ProfileTab, cursor: String?): MediaPage {
        val user = profile.username
        if (tab == ProfileTab.STORY) return MediaPage(profile.secUid?.let { stories(it, user) }.orEmpty(), null)
        if (cursor == null) {
            val first = if (tab == ProfileTab.POSTS) seen[profile.id]?.photos
            else guestPage("$user/videos")?.let { FacebookParser.list(it, "videos", user) }
            if (!first?.posts.isNullOrEmpty()) return first
        }
        requireAccount()
        val path = cursor ?: if (tab == ProfileTab.POSTS) "photos" else "reels"
        return FacebookParser.list(watch("$user/$path", FacebookParser.LISTS, scroll = true), path, user)
            ?: throw AppException(ErrorKind.PARSE, "no list")
    }

    override suspend fun highlights(profile: Profile): List<Highlight> {
        requireLogin()
        gate.await(platform, RequestGate.PROFILE_PAGE)
        return FacebookParser.highlights(web.readHighlights(platform.homeUrl + profile.username))
            .also { AppLog.d("facebook", "${it.size} highlights") }
    }

    override suspend fun avatar(profile: Profile): MediaItem? {
        val photo = seen[profile.id]?.photoId
        val full = photo?.let { file(LinkTarget.Post(platform, it, profile.username, "${platform.homeUrl}photo/?fbid=$it")) }
        val variants = full?.items?.firstOrNull()?.variants ?: listOf(MediaVariant(profile.avatarUrl ?: return null))
        return MediaItem(
            platform, "avatar_${profile.id}", 0, profile.username, MediaType.IMAGE, variants,
            platform.homeUrl + profile.username, thumbnailUrl = profile.avatarUrl,
        )
    }

    /**
     * Guests are sent to the login page. The page itself only brings the trays of friends and loads any other one later, so
     * mostly the browser has to open it. It is closed as soon as the stories have arrived, before they play.
     */
    private suspend fun stories(bucket: String, username: String?): List<MediaPost>? {
        requireLogin()
        val path = "stories/$bucket/"
        fun read(page: String) = FacebookParser.stories(page, bucket, username)
            .also { if (it == null) FacebookParser.describeTrays(page, bucket).forEach { line -> AppLog.d("facebook", line) } }
        val found = read(page(path)) ?: limited { web.readUntil(platform.homeUrl + path, FacebookParser.STORIES, ::read) }
        AppLog.d("facebook", "${found?.size} stories")
        return found
    }

    private fun path(url: String) = url.removePrefix(platform.homeUrl)

    /** Null when Facebook does not want to show the page to a guest. */
    private suspend fun guestPage(path: String): String? {
        gate.await(platform, guest = true)
        return guest.newCall(request(path)).execute().use {
            AppLog.d("facebook", "guest page: HTTP ${it.code}")
            if (it.isSuccessful) it.body.string() else null
        }
    }

    /** A page as the logged-in person sees it, for content that is public as a rule. */
    private suspend fun memberPage(path: String): String {
        requireAccount()
        return page(path).also { if (FacebookParser.isMissing(it)) throw AppException(ErrorKind.DELETED, "not available") }
    }

    private suspend fun page(path: String): String {
        gate.await(platform, RequestGate.PROFILE_PAGE)
        return client.newCall(request(path)).execute().use {
            val end = it.request.url.encodedPath
            val body = it.body.string()
            val problem = when {
                end.startsWith("/checkpoint") -> ErrorKind.CHECKPOINT
                end.startsWith("/login") -> ErrorKind.LOGGED_OUT
                it.code == 429 || "Temporarily Blocked" in body -> ErrorKind.RATE_LIMITED
                it.code == 404 -> ErrorKind.DELETED
                it.code >= 500 -> ErrorKind.NETWORK
                else -> return@use body
            }
            AppLog.d("facebook", "$end: HTTP ${it.code} -> $problem")
            if (problem == ErrorKind.LOGGED_OUT) accounts.expire(platform)
            throw if (problem == ErrorKind.RATE_LIMITED || problem == ErrorKind.CHECKPOINT) gate.block(platform, problem) else AppException(problem, "HTTP ${it.code}")
        }
    }

    private fun request(path: String) = Request.Builder().url(platform.homeUrl + path).headers(PAGE_HEADERS.toHeaders()).build()

    private suspend fun watch(path: String, keys: List<String>, scroll: Boolean): String =
        limited { web.readPage(platform.homeUrl + path, keys, scroll) }

    private suspend fun <T> limited(read: suspend () -> T): T {
        gate.await(platform, RequestGate.PROFILE_PAGE)
        try {
            return read()
        } catch (e: AppException) {
            if (e.kind != ErrorKind.LOGIN_REQUIRED) throw if (e.kind == ErrorKind.RATE_LIMITED || e.kind == ErrorKind.CHECKPOINT) gate.block(platform, e.kind) else e
            accounts.expire(platform)
            throw AppException(ErrorKind.LOGGED_OUT)
        }
    }

    private fun requireLogin() {
        if (accounts.active(platform) == null) throw AppException(ErrorKind.LOGIN_REQUIRED)
    }

    private suspend fun requireAccount() {
        requireLogin()
        if (settings.settings.first().guestOnly) throw AppException(ErrorKind.ACCOUNT_OFF)
    }
}
