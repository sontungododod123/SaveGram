package com.savegram.app.data.extractor

import com.savegram.app.data.account.AccountStore
import com.savegram.app.data.log.AppLog
import com.savegram.app.data.net.RequestGate
import com.savegram.app.data.net.SessionCookieJar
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.HeaderMap
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import javax.inject.Inject
import javax.inject.Singleton

/** Id of the Instagram website, sent with every call it makes. */
internal const val INSTAGRAM_WEB_APP_ID = "936619743392459"

/** The endpoints instagram.com itself calls. Bodies stay raw because errors often arrive as HTML. */
internal interface InstagramApi {
    @GET("api/v1/users/web_profile_info/")
    suspend fun profile(@HeaderMap headers: Map<String, String>, @Query("username") username: String): Response<ResponseBody>

    @GET("api/v1/users/{id}/info/")
    suspend fun user(@HeaderMap headers: Map<String, String>, @Path("id") id: String): Response<ResponseBody>

    @GET("api/v1/media/{id}/info/")
    suspend fun media(@HeaderMap headers: Map<String, String>, @Path("id") id: String): Response<ResponseBody>

    @GET("graphql/query/")
    suspend fun graphql(
        @HeaderMap headers: Map<String, String>,
        @Query("doc_id") docId: String,
        @Query("variables") variables: String,
    ): Response<ResponseBody>

    @GET("api/v1/feed/user/{id}/")
    suspend fun feed(
        @HeaderMap headers: Map<String, String>,
        @Path("id") userId: String,
        @Query("count") count: Int,
        @Query("max_id") maxId: String?,
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST("api/v1/clips/user/")
    suspend fun reels(
        @HeaderMap headers: Map<String, String>,
        @Field("target_user_id") userId: String,
        @Field("page_size") pageSize: Int,
        @Field("include_feed_video") includeFeedVideo: Boolean,
        @Field("max_id") maxId: String?,
    ): Response<ResponseBody>

    @GET("api/v1/feed/reels_media/")
    suspend fun stories(@HeaderMap headers: Map<String, String>, @Query("reel_ids") reelId: String): Response<ResponseBody>

    @GET("api/v1/highlights/{id}/highlights_tray/")
    suspend fun highlights(@HeaderMap headers: Map<String, String>, @Path("id") userId: String): Response<ResponseBody>
}

@Singleton
internal class InstagramExtractor @Inject constructor(
    private val api: InstagramApi,
    private val accounts: AccountStore,
    private val cookies: SessionCookieJar,
    private val gate: RequestGate,
) : ProfileExtractor {
    override val platform = Platform.INSTAGRAM

    /** Posts that came with the last profile response, for users who are not logged in. */
    @Volatile private var embedded: Pair<String, List<MediaPost>>? = null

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
            requireLogin()
            val all = stories(profile(target.username).also(::requirePublic))
            target.id?.let { id -> all.filter { it.id == id }.ifEmpty { null } } ?: all
        }
        is LinkTarget.Highlight -> {
            requireLogin()
            InstagramParser.stories(call { api.stories(it, "highlight:${target.id}") }, target.id)
        }
        else -> throw AppException(ErrorKind.BAD_LINK)
    }.ifEmpty { throw AppException(ErrorKind.DELETED) }

    private suspend fun post(code: String): MediaPost {
        if (loggedIn) {
            val item = call { api.media(it, InstagramParser.mediaId(code)) }.list("items").firstOrNull()
                ?: throw AppException(ErrorKind.DELETED)
            if (InstagramParser.isPrivate(item) && item.str("user", "pk") != accounts.active(platform)?.userId) {
                throw AppException(ErrorKind.PRIVATE)
            }
            return InstagramParser.post(item) ?: throw AppException(ErrorKind.PARSE, "media info")
        }
        val variables = buildJsonObject { put("shortcode", code) }.toString()
        val json = call { api.graphql(it, POST_DOC_ID, variables) }
        val node = json.at("data", "xdt_shortcode_media") ?: json.at("data", "shortcode_media")
        if (InstagramParser.isPrivate(node)) throw AppException(ErrorKind.PRIVATE)
        // Guests get an empty node both for deleted and for restricted posts; logging in tells them apart.
        return InstagramParser.graphPost(node) ?: throw AppException(ErrorKind.LOGIN_REQUIRED)
    }

    override suspend fun profile(username: String): Profile {
        val json = call { api.profile(it, username) }
        val profile = InstagramParser.profile(json) ?: throw AppException(ErrorKind.DELETED, "no such user")
        embedded = profile.id to InstagramParser.embeddedPosts(json)
        return if (profile.id == accounts.active(platform)?.userId) profile.copy(isPrivate = false) else profile
    }

    override suspend fun page(profile: Profile, tab: ProfileTab, cursor: String?): MediaPage {
        requirePublic(profile)
        if (!loggedIn) {
            val posts = embedded?.takeIf { it.first == profile.id && tab == ProfileTab.POSTS && cursor == null }?.second
            return MediaPage(posts?.ifEmpty { null } ?: throw AppException(ErrorKind.LOGIN_REQUIRED), null)
        }
        return when (tab) {
            ProfileTab.POSTS ->
                InstagramParser.feedPage(call(RequestGate.PROFILE_PAGE) { api.feed(it, profile.id, 30, cursor) }, profile.username)
            ProfileTab.REELS ->
                InstagramParser.reelsPage(call(RequestGate.PROFILE_PAGE) { api.reels(it, profile.id, 30, true, cursor) }, profile.username)
            ProfileTab.STORY -> MediaPage(stories(profile), null)
            ProfileTab.HIGHLIGHTS -> MediaPage(emptyList(), null)
        }
    }

    override suspend fun highlights(profile: Profile): List<Highlight> {
        requireLogin()
        requirePublic(profile)
        return InstagramParser.highlights(call { api.highlights(it, profile.id) })
    }

    override suspend fun avatar(profile: Profile): MediaItem? {
        val full = if (loggedIn) InstagramParser.avatarUrl(call { api.user(it, profile.id) }) else null
        val url = full ?: profile.avatarUrl ?: return null
        return MediaItem(
            platform, "avatar_${profile.id}", 0, profile.username, MediaType.IMAGE,
            listOf(MediaVariant(url)), "https://www.instagram.com/${profile.username}/", thumbnailUrl = url,
        )
    }

    private suspend fun stories(profile: Profile) =
        InstagramParser.stories(call { api.stories(it, profile.id) }, null)

    private fun requireLogin() {
        if (!loggedIn) throw AppException(ErrorKind.LOGIN_REQUIRED)
    }

    private fun requirePublic(profile: Profile) {
        if (profile.isPrivate) throw AppException(ErrorKind.PRIVATE)
    }

    private suspend fun call(
        gapMs: LongRange = RequestGate.NORMAL,
        request: suspend (Map<String, String>) -> Response<ResponseBody>,
    ): JsonObject {
        gate.await(platform, gapMs)
        val headers = mapOf(
            "X-IG-App-ID" to INSTAGRAM_WEB_APP_ID,
            "X-Requested-With" to "XMLHttpRequest",
            "X-CSRFToken" to cookies.all(platform)["csrftoken"].orEmpty(),
            "Accept" to "*/*",
        )
        val response = request(headers)
        val body = (if (response.isSuccessful) response.body() else response.errorBody())?.string().orEmpty()
        val json = parseJsonObject(body)
        val problem = problem(response.code(), response.raw().request.url.encodedPath, json)
        if (problem != null) {
            AppLog.d("instagram", "HTTP ${response.code()} ${json.str("message").orEmpty()} -> $problem")
            if (problem == ErrorKind.RATE_LIMITED || problem == ErrorKind.CHECKPOINT) gate.block(platform, problem)
            throw AppException(problem, "HTTP ${response.code()}")
        }
        return json ?: throw AppException(ErrorKind.PARSE, "not JSON")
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
        /** Query id of the public post page. Instagram replaces it now and then. */
        const val POST_DOC_ID = "8845758582119845"
    }
}
