package com.savegram.app.data.extractor

import com.savegram.app.data.log.AppLog
import com.savegram.app.data.net.RequestGate
import com.savegram.app.data.net.WebHost
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPage
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.MediaVariant
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab
import kotlinx.serialization.json.JsonElement
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Url
import javax.inject.Inject
import javax.inject.Singleton

internal interface TikTokApi {
    @GET
    suspend fun page(@Url url: String): Response<ResponseBody>
}

@Singleton
internal class TikTokExtractor @Inject constructor(
    private val api: TikTokApi,
    private val web: WebHost,
    private val gate: RequestGate,
) : ProfileExtractor {
    override val platform = Platform.TIKTOK

    override fun supports(target: LinkTarget) = when (target) {
        is LinkTarget.Post -> target.platform == platform
        is LinkTarget.Story -> target.platform == platform
        else -> false
    }

    override suspend fun extract(target: LinkTarget): List<MediaPost> = when (target) {
        is LinkTarget.Post -> listOf(TikTokParser.videoPage(scope(target.url)))
        is LinkTarget.Story -> stories(target.username).let { all ->
            target.id?.let { id -> all.filter { it.id == id }.ifEmpty { null } } ?: all
        }.ifEmpty { throw AppException(ErrorKind.DELETED, "no story") }
        else -> throw AppException(ErrorKind.BAD_LINK)
    }

    /** Plain HTTP first because it is fast; the browser engine when TikTok wants to see one. */
    private suspend fun scope(url: String): JsonElement? {
        gate.await(platform)
        val response = api.page(url)
        if (response.code() == 429) {
            throw gate.block(platform, ErrorKind.RATE_LIMITED)
        }
        val html = (if (response.isSuccessful) response.body() else response.errorBody())?.string().orEmpty()
        TikTokParser.scope(TikTokParser.embeddedData(html))?.let { return it }
        AppLog.d("tiktok", "HTTP ${response.code()} without data, opening the page in WebView")
        return TikTokParser.scope(web.readData(url))
    }

    override suspend fun profile(username: String, onGlimpse: (Profile) -> Unit): Profile {
        gate.await(platform)
        return TikTokParser.profilePage(TikTokParser.scope(web.openFeed(url(username))))
    }

    override suspend fun page(profile: Profile, tab: ProfileTab, cursor: String?): MediaPage {
        if (profile.isPrivate) throw AppException(ErrorKind.PRIVATE)
        if (tab == ProfileTab.STORY) return MediaPage(stories(profile.username), null)
        if (tab != ProfileTab.POSTS || profile.posts == 0L) return MediaPage(emptyList(), null)
        val url = url(profile.username)
        gate.await(platform, RequestGate.PROFILE_PAGE)
        // Another screen may have replaced the page, or it was closed for lack of use. It then starts with the first list again,
        // which is known already, and the next calls scroll on from there.
        val open = web.isFeedOpen(url)
        if (!open) web.openFeed(url)
        return TikTokParser.listPage(parseJsonObject(web.nextList(url, scroll = open && cursor != null)))
    }

    override suspend fun avatar(profile: Profile): MediaItem? = profile.avatarUrl?.let {
        MediaItem(
            platform, "avatar_${profile.id}", 0, profile.username, MediaType.IMAGE,
            listOf(MediaVariant(it)), url(profile.username), thumbnailUrl = it,
        )
    }

    private suspend fun stories(username: String): List<MediaPost> {
        gate.await(platform, RequestGate.PROFILE_PAGE)
        return web.readStories(url(username))?.let { TikTokParser.listPage(parseJsonObject(it)).posts }.orEmpty()
    }

    private fun url(username: String) = "https://www.tiktok.com/@$username"
}
