package com.savegram.app.data.extractor

import android.util.LruCache
import com.savegram.app.data.account.AccountStore
import com.savegram.app.data.log.AppLog
import com.savegram.app.data.net.RequestGate
import com.savegram.app.data.net.RequestGate.Area
import com.savegram.app.data.net.SessionCookieJar
import com.savegram.app.data.net.WebHost
import com.savegram.app.data.net.homeUrl
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.Highlight
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPage
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.MediaVariant
import com.savegram.app.domain.model.PeoplePage
import com.savegram.app.domain.model.Person
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.domain.repository.SocialRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.CookieJar
import okhttp3.Headers.Companion.toHeaders
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.HeaderMap
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Url

/** Id of the Instagram website, sent with every call it makes. */
internal const val INSTAGRAM_WEB_APP_ID = "936619743392459"

/** Marks a request as opening a page. Without it Instagram and Facebook leave the data out of the page. */
internal val PAGE_HEADERS =
    mapOf("Accept" to "text/html", "Accept-Language" to "en-US,en;q=0.9", "Sec-Fetch-Mode" to "navigate")

/** The endpoints instagram.com itself calls. Bodies stay raw because errors often arrive as HTML. */
internal interface InstagramApi {
    @GET("api/v1/media/{id}/info/")
    suspend fun media(@HeaderMap headers: Map<String, String>, @Path("id") id: String): Response<ResponseBody>

    @GET
    suspend fun page(@HeaderMap headers: Map<String, String>, @Url path: String): Response<ResponseBody>

    @GET("api/v1/feed/user/{id}/")
    suspend fun feed(
        @HeaderMap headers: Map<String, String>,
        @Path("id") userId: String,
        @Query("count") count: Int,
        @Query("max_id") maxId: String?,
    ): Response<ResponseBody>

    @GET("api/v1/feed/reels_tray/")
    suspend fun tray(@HeaderMap headers: Map<String, String>): Response<ResponseBody>

    /** [list] is "following" or "followers". */
    @GET("api/v1/friendships/{id}/{list}/")
    suspend fun people(
        @HeaderMap headers: Map<String, String>,
        @Path("id") userId: String,
        @Path("list") list: String,
        @Query("count") count: Int,
        @Query("max_id") maxId: String?,
        @Query("query") query: String?,
        @Query("search_surface") surface: String?,
    ): Response<ResponseBody>
}

@Singleton
internal class InstagramExtractor @Inject constructor(
    private val api: InstagramApi,
    private val accounts: AccountStore,
    private val cookies: SessionCookieJar,
    private val gate: RequestGate,
    private val web: WebHost,
    private val settings: SettingsRepository,
    client: OkHttpClient,
) : ProfileExtractor, SocialRepository {
    private val guest = client.newBuilder().cookieJar(CookieJar.NO_COOKIES).build()
    override val platform = Platform.INSTAGRAM

    /** What came along with a profile, so that showing it takes no further request. [hidden]: guests see nothing of it. */
    private class Seen(val posts: MediaPage, val highlights: List<Highlight>?, val hidden: Boolean)

    /** By the id of the profile. More than one, because looking for new posts can go on while another page is open. */
    private val seen = LruCache<String, Seen>(8)

    /** The address for lists answers 404 to everybody by now. Once it has done so it is left alone, as each try is a request in vain. */
    @Volatile private var feedClosed = false
    @Volatile private var trayClosed = false

    /** Whose tray it was, when it was read, and who was in it. */
    @Volatile private var lastTray: Triple<String, Long, List<Person>>? = null

    /** Stories that came along with those of somebody else, and when. */
    private val neighbours = LruCache<String, Pair<Long, List<MediaPost>>>(30)

    private val loggedIn get() = accounts.active(platform) != null

    override fun supports(target: LinkTarget) = when (target) {
        is LinkTarget.Post -> target.platform == platform
        is LinkTarget.Story -> target.platform == platform
        is LinkTarget.Highlight -> true
        else -> false
    }

    override suspend fun extract(target: LinkTarget): List<MediaPost> = when (target) {
        is LinkTarget.Post -> listOf(post(target.id))
        is LinkTarget.Story -> {
            val all = stories(profile(target.username).also(::requirePublic))
            target.id?.let { id -> all.filter { it.id == id }.ifEmpty { null } } ?: all
        }
        is LinkTarget.Highlight -> {
            reels("stories/highlights/${target.id}/") { InstagramParser.reels(it, highlightId = target.id) }
        }
        else -> throw AppException(ErrorKind.BAD_LINK)
    }.ifEmpty { throw AppException(ErrorKind.DELETED) }

    /**
     * The public page comes first: it needs no account, so it cannot get one blocked. The address that returns a post as
     * JSON is being shut down and then answers with the home page, hence the page again, this time as the logged-in user.
     */
    private suspend fun post(code: String): MediaPost {
        val path = "p/$code/"
        InstagramParser.embeddedPost(guestPage(path), code)?.takeUnless(InstagramParser::isPrivate)?.let(::read)?.let { return it }
        // Guests see the same empty page for deleted and for restricted posts; logging in tells them apart.
        requireAccount()
        val item = unlessUnreadable { call { api.media(it, InstagramParser.mediaId(code)) } }.list("items").firstOrNull()
        return read(item)
            ?: read(InstagramParser.embeddedPost(fetch { api.page(PAGE_HEADERS, path) }.text, code))
            ?: throw AppException(ErrorKind.PARSE, "no post data")
    }

    private fun read(item: JsonElement?): MediaPost? {
        val post = InstagramParser.post(item)?.takeIf { post -> post.items.all { it.variants.isNotEmpty() } }
        // Instagram hands the files of a private account to its followers only.
        if (InstagramParser.isPrivate(item) && item.str("user", "pk") != accounts.active(platform)?.userId &&
            (post == null || InstagramParser.follows(item.at("user")) == false)
        ) throw AppException(ErrorKind.PRIVATE)
        return post
    }

    /** Null when Instagram does not want to show the page to a guest; that says nothing about the account in use. */
    private suspend fun guestPage(path: String): String? {
        gate.await(platform, guest = true)
        val request = Request.Builder().url(platform.homeUrl + path).headers(PAGE_HEADERS.toHeaders()).build()
        return guest.newCall(request).execute().use {
            AppLog.d("instagram", "guest page: HTTP ${it.code}")
            if (it.isSuccessful) it.body.string() else null
        }
    }

    private inline fun unlessUnreadable(request: () -> JsonObject): JsonObject? = try {
        request()
    } catch (e: AppException) {
        if (e.kind != ErrorKind.PARSE) throw e
        null
    }

    /** The public page first, as with posts. The addresses that return a profile as JSON answer 429 at once, so they are not used. */
    override suspend fun profile(username: String, onGlimpse: (Profile) -> Unit): Profile {
        val page = InstagramParser.profilePage(guestPage("$username/"))
        page?.run { seen.put(profile.id, Seen(posts, highlights.takeIf { !profile.isPrivate }, profile.isPrivate)) }
        if (page != null) {
            if (page.profile.id == accounts.active(platform)?.userId) return page.profile.copy(isPrivate = false)
            if (!page.profile.isPrivate || !loggedIn) return page.profile
        } else {
            requireAccount()
        }
        // Only the logged-in page tells whether this person follows a private account, and it does so once it runs in a browser.
        // It brings the posts along, so it stays open for them.
        page?.run { onGlimpse(profile) }
        val member = try {
            if (page == null) member(username, Area.ACCOUNT)
            else InstagramParser.member(watch("$username/", InstagramParser.MEMBER, scroll = false, keep = InstagramParser.POST_LISTS + InstagramParser.HIGHLIGHT_LISTS), username)
        } catch (e: AppException) {
            if (page == null || e.kind != ErrorKind.PARSE) throw e
            null
        }
        val profile = page?.profile ?: InstagramParser.profile(member) ?: throw AppException(ErrorKind.DELETED, "no such user")
        val follows = InstagramParser.follows(member)
        if (profile.isPrivate) AppLog.d("instagram", "private account, followed: $follows")
        // Where the page does not tell, the list of posts will: Instagram leaves it empty for strangers, see [page].
        if (follows != false || profile.id == accounts.active(platform)?.userId) return profile.copy(isPrivate = false)
        web.leave()
        return profile
    }

    /** What the profile page tells the logged-in user about [username]. */
    private suspend fun member(username: String, area: Area): JsonObject? =
        InstagramParser.member(fetch(RequestGate.PROFILE_PAGE, area) { api.page(PAGE_HEADERS, "$username/") }.text, username)
            ?: InstagramParser.member(watch("$username/", InstagramParser.MEMBER, scroll = false, area), username)

    override suspend fun page(profile: Profile, tab: ProfileTab, cursor: String?): MediaPage {
        requirePublic(profile)
        if (tab == ProfileTab.POSTS && cursor == null) {
            seen[profile.id]?.posts?.takeIf { it.posts.isNotEmpty() }?.let { return it }
        }
        val hidden = seen[profile.id]?.hidden == true
        if (tab == ProfileTab.REELS && cursor == null && !hidden) {
            InstagramParser.reelsTab(guestPage("${profile.username}/reels/"), profile.username)?.let { return it }
        }
        if (hidden || tab == ProfileTab.STORY || profile.id == accounts.active(platform)?.userId) requireLogin() else requireAccount()
        return when (tab) {
            ProfileTab.POSTS -> (if (hidden) scrolled("${profile.username}/", InstagramParser.POST_LISTS, profile) else posts(profile, cursor)).also {
                if (hidden && cursor == null && it.posts.isEmpty() && profile.posts != 0L) throw AppException(ErrorKind.PRIVATE, "empty list")
            }
            ProfileTab.REELS -> scrolled("${profile.username}/reels/", InstagramParser.REEL_LISTS, profile)
            ProfileTab.STORY -> MediaPage(stories(profile), null)
            ProfileTab.HIGHLIGHTS -> MediaPage(emptyList(), null)
        }
    }

    /** Where the address for lists is closed as well, the real page is opened and scrolled. A 429 is never worked around. */
    private suspend fun posts(profile: Profile, cursor: String?): MediaPage {
        if (cursor != InstagramParser.SCROLL && !feedClosed) {
            try {
                return InstagramParser.feedPage(call(RequestGate.PROFILE_PAGE, Area.LISTS) { api.feed(it, profile.id, 30, cursor) }, profile.username)
            } catch (e: AppException) {
                if (e.kind != ErrorKind.DELETED && e.kind != ErrorKind.PARSE) throw e
                feedClosed = true
            }
        }
        return scrolled("${profile.username}/", InstagramParser.POST_LISTS, profile)
    }

    private suspend fun scrolled(path: String, lists: List<String>, profile: Profile): MediaPage =
        InstagramParser.listPage(watch(path, lists, scroll = true, Area.LISTS), lists, profile.username)
            ?: throw AppException(ErrorKind.PARSE, "no list")

    /** Opens the page in the browser engine, as the logged-in user, and returns what it received under one of [keys]. */
    private suspend fun watch(path: String, keys: List<String>, scroll: Boolean, area: Area = Area.ACCOUNT, keep: List<String> = emptyList()): String {
        val url = platform.homeUrl + path
        if (!web.holds(url, keys)) gate.await(platform, RequestGate.PROFILE_PAGE, area = area)
        try {
            return web.readPage(url, keys, scroll, keep)
        } catch (e: AppException) {
            throw when {
                e.kind == ErrorKind.RATE_LIMITED || e.kind == ErrorKind.CHECKPOINT -> gate.block(platform, e.kind, area)
                e.kind == ErrorKind.LOGIN_REQUIRED && loggedIn -> loggedOut()
                else -> e
            }
        }
    }

    /**
     * Stories and highlights come inside their own web page; the address that used to list them only answers 500. The page
     * is merely read: nothing is played, so nobody is reported as a viewer.
     */
    private suspend fun reels(path: String, read: (String) -> List<MediaPost>?): List<MediaPost> {
        requireLogin()
        val page = fetch(RequestGate.PROFILE_PAGE) { api.page(PAGE_HEADERS, path) }
        read(page.text)?.let { return it }
        // Whoever has no story is shown with their profile instead.
        if (!page.path.startsWith("/stories/")) return emptyList()
        AppLog.d("instagram", "story page without data, opening it in WebView")
        return read(watch(path, InstagramParser.STORY_LISTS, scroll = false)) ?: throw AppException(ErrorKind.PARSE, "no reels")
    }

    override suspend fun highlights(profile: Profile): List<Highlight> {
        requirePublic(profile)
        seen[profile.id]?.highlights?.let { return it }
        requireLogin()
        return InstagramParser.highlights(watch("${profile.username}/", InstagramParser.HIGHLIGHT_LISTS, scroll = false))
            ?: throw AppException(ErrorKind.PARSE, "no highlights")
    }

    override suspend fun highlightsAtHand(profile: Profile): List<Highlight>? {
        seen[profile.id]?.highlights?.let { return it }
        if (!web.holds("${platform.homeUrl}${profile.username}/", InstagramParser.HIGHLIGHT_LISTS)) return null
        return try {
            highlights(profile)
        } catch (e: AppException) {
            if (e.kind != ErrorKind.PARSE) throw e
            null
        }
    }

    /** One answer names everybody with a story, which spares looking at each of them. */
    override suspend fun tray(fresh: Boolean): List<Person> {
        requireLogin()
        val me = accounts.active(platform)?.userId.orEmpty()
        lastTray?.takeIf { (whose, at, _) -> !fresh && whose == me && System.currentTimeMillis() - at in 0..TRAY_MS }?.let { return it.third }
        val short = if (trayClosed) null else try {
            InstagramParser.tray(fetch { api.tray(it) }.text)
        } catch (e: AppException) {
            // An address that was closed answers with anything, even that the server is broken. These would be true for every other one as well.
            if (e.kind == ErrorKind.RATE_LIMITED || e.kind == ErrorKind.CHECKPOINT || e.kind == ErrorKind.LOGGED_OUT) throw e
            null
        }
        if (short == null) trayClosed = true
        // The home page brings the posts along, so it stays open for them.
        val people = short ?: InstagramParser.tray(watch("", InstagramParser.TRAY, scroll = false, keep = InstagramParser.HOME_LISTS)) ?: throw AppException(ErrorKind.PARSE, "no tray")
        lastTray = Triple(me, System.currentTimeMillis(), people)
        return people
    }

    override suspend fun stories(username: String): List<MediaPost> {
        neighbours[username.lowercase()]?.takeIf { System.currentTimeMillis() - it.first in 0..TRAY_MS }?.let { return it.second }
        return reels("stories/$username/") { page ->
            InstagramParser.reelsByUser(page).forEach { (name, posts) -> neighbours.put(name.lowercase(), System.currentTimeMillis() to posts) }
            InstagramParser.reels(page, username = username)
        }
    }

    override suspend fun feed(more: Boolean): MediaPage {
        requireLogin()
        repeat(FEED_TRIES) { round ->
            val body = watch("", InstagramParser.HOME_LISTS, scroll = more || round > 0, keep = InstagramParser.TRAY)
            val posts = InstagramParser.timeline(body)
            // An answer may hold nothing but advertisements.
            if (posts.isNotEmpty()) return MediaPage(posts, InstagramParser.SCROLL)
        }
        return MediaPage(emptyList(), null)
    }

    override suspend fun people(followers: Boolean, query: String, cursor: String?): PeoplePage {
        requireLogin()
        val me = accounts.active(platform)?.userId ?: throw AppException(ErrorKind.LOGIN_REQUIRED)
        val answer = call(RequestGate.PROFILE_PAGE, Area.LISTS) {
            api.people(it, me, if (followers) "followers" else "following", 50, cursor, query.ifBlank { null }, "follow_list_page".takeIf { followers })
        }
        return InstagramParser.people(answer) ?: throw AppException(ErrorKind.PARSE, "no list of people")
    }

    override suspend fun avatar(profile: Profile): MediaItem? {
        val full = if (!loggedIn || guestOnly()) null else try {
            InstagramParser.avatarUrl(member(profile.username, Area.AVATAR))
        } catch (e: AppException) {
            if (e.kind == ErrorKind.CHECKPOINT) throw e
            AppLog.d("instagram", "only the small avatar: ${e.kind}")
            null
        }
        val url = full ?: profile.avatarUrl ?: return null
        return MediaItem(
            platform, "avatar_${profile.id}", 0, profile.username, MediaType.IMAGE,
            listOf(MediaVariant(url)), "https://www.instagram.com/${profile.username}/", thumbnailUrl = url,
        )
    }

    private suspend fun stories(profile: Profile) =
        reels("stories/${profile.username}/") { InstagramParser.reels(it, username = profile.username) }

    private fun loggedOut(): AppException {
        accounts.expire(platform)
        return AppException(ErrorKind.LOGGED_OUT)
    }

    private fun requireLogin() {
        if (!loggedIn) throw AppException(ErrorKind.LOGIN_REQUIRED)
    }

    private suspend fun guestOnly() = settings.settings.first().guestOnly

    /** For content that is public as a rule: the user may have decided that the account stays out of it. */
    private suspend fun requireAccount() {
        requireLogin()
        if (guestOnly()) throw AppException(ErrorKind.ACCOUNT_OFF)
    }

    private fun requirePublic(profile: Profile) {
        if (profile.isPrivate) throw AppException(ErrorKind.PRIVATE)
    }

    private suspend fun call(
        gapMs: LongRange = RequestGate.NORMAL,
        area: Area = Area.ACCOUNT,
        request: suspend (Map<String, String>) -> Response<ResponseBody>,
    ): JsonObject = fetch(gapMs, area, request).run {
        json ?: throw AppException(ErrorKind.PARSE, "not JSON").also { AppLog.d("instagram", "$path: a page of ${text.length} characters instead of JSON") }
    }

    /** An answer as text and, if it is that, as JSON. [path] is where redirects ended. */
    private class Answer(val text: String, val json: JsonObject?, val path: String)

    private suspend fun fetch(
        gapMs: LongRange = RequestGate.NORMAL,
        area: Area = Area.ACCOUNT,
        request: suspend (Map<String, String>) -> Response<ResponseBody>,
    ): Answer {
        gate.await(platform, gapMs, area = area)
        val headers = mapOf(
            "X-IG-App-ID" to INSTAGRAM_WEB_APP_ID,
            "X-Requested-With" to "XMLHttpRequest",
            "X-CSRFToken" to cookies.all(platform)["csrftoken"].orEmpty(),
            "Accept" to "*/*",
            // Without the following Instagram takes the request for the opening of a page: it answers 200 with its home page.
            "X-ASBD-ID" to "359341",
            "X-IG-WWW-Claim" to "0",
            "Sec-Fetch-Site" to "same-origin",
            "Sec-Fetch-Mode" to "cors",
            "Sec-Fetch-Dest" to "empty",
        )
        val response = request(headers)
        val body = (if (response.isSuccessful) response.body() else response.errorBody())?.string().orEmpty()
        val json = parseJsonObject(body)
        val path = response.raw().request.url.encodedPath
        val problem = problem(response.code(), path, json)
        if (problem != null) {
            AppLog.d("instagram", "$path: HTTP ${response.code()} ${json.str("message").orEmpty()} -> $problem")
            if (problem == ErrorKind.RATE_LIMITED || problem == ErrorKind.CHECKPOINT) throw gate.block(platform, problem, area)
            // With a session that is still good, Instagram neither leads to the login page nor names this reason.
            if (loggedIn && ("/accounts/login" in path || "login_required" in json.str("message").orEmpty())) throw loggedOut()
            throw AppException(problem, "HTTP ${response.code()}")
        }
        return Answer(body, json, path)
    }

    private fun problem(code: Int, finalPath: String, json: JsonObject?): ErrorKind? {
        val message = json.str("message").orEmpty()
        return when {
            "checkpoint" in message || "challenge" in message || "/challenge/" in finalPath || "/checkpoint/" in finalPath ->
                ErrorKind.CHECKPOINT
            json.bool("require_login") || "login_required" in message || "/accounts/login" in finalPath -> ErrorKind.LOGIN_REQUIRED
            // Instagram throttles guests so hard that waiting does not help, while logging in does.
            code == 429 || "few minutes" in message || "feedback_required" in message ->
                if (loggedIn) ErrorKind.RATE_LIMITED else ErrorKind.LOGIN_REQUIRED
            code == 401 || code == 403 -> ErrorKind.LOGIN_REQUIRED
            code == 404 || code == 400 -> ErrorKind.DELETED
            code >= 500 -> ErrorKind.NETWORK
            else -> null
        }
    }

    private companion object {
        const val TRAY_MS = 10 * 60_000L
        const val FEED_TRIES = 3
    }
}
