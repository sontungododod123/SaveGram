package com.savegram.app.data

import com.savegram.app.data.extractor.FacebookExtractor
import com.savegram.app.data.extractor.InstagramExtractor
import com.savegram.app.data.extractor.MediaExtractor
import com.savegram.app.data.extractor.PAGE_HEADERS
import com.savegram.app.data.extractor.ProfileExtractor
import com.savegram.app.data.extractor.TikTokExtractor
import com.savegram.app.data.extractor.YtDlpFallbackExtractor
import com.savegram.app.data.log.AppLog
import com.savegram.app.data.net.RequestGate
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.Highlight
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPage
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.PeoplePage
import com.savegram.app.domain.model.Person
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.domain.repository.MediaRepository
import com.savegram.app.domain.repository.SocialRepository
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.Headers.Companion.toHeaders
import okhttp3.OkHttpClient
import okhttp3.Request

@Singleton
internal class MediaRepositoryImpl @Inject constructor(
    client: OkHttpClient,
    tiktok: TikTokExtractor,
    private val instagram: InstagramExtractor,
    facebook: FacebookExtractor,
    private val fallback: YtDlpFallbackExtractor,
    private val gate: RequestGate,
) : MediaRepository, SocialRepository {
    private val extractors: List<ProfileExtractor> = listOf(tiktok, instagram, facebook)
    private val noRedirects = client.newBuilder().cookieJar(CookieJar.NO_COOKIES).followRedirects(false).followSslRedirects(false).build()

    override suspend fun resolve(input: String): LinkTarget = guarded {
        var target = LinkParser.parse(input) ?: throw AppException(ErrorKind.BAD_LINK)
        var hops = 0
        while (target is LinkTarget.ShortLink) {
            if (hops++ == MAX_HOPS) throw AppException(ErrorKind.BAD_LINK, "too many redirects")
            gate.await(target.platform)
            val location = location(target.url) ?: throw AppException(ErrorKind.BAD_LINK, "no redirect")
            if ("/accounts/login" in location || "facebook.com/login" in location) throw AppException(ErrorKind.LOGIN_REQUIRED)
            // parse() only knows the hosts of the platforms, so a redirect cannot lead anywhere else.
            target = LinkParser.parse(location) ?: throw AppException(ErrorKind.BAD_LINK, "unknown redirect")
        }
        target
    }

    private suspend fun location(url: String): String? = withContext(Dispatchers.IO) {
        noRedirects.newCall(Request.Builder().url(url).headers(PAGE_HEADERS.toHeaders()).build()).execute().use { response ->
            response.header("Location")?.let { response.request.url.resolve(it)?.toString() }
        }
    }

    override suspend fun extract(target: LinkTarget): List<MediaPost> = guarded {
        val primary: MediaExtractor = extractors.find { it.supports(target) } ?: throw AppException(ErrorKind.BAD_LINK)
        try {
            guarded { primary.extract(target) }
        } catch (e: AppException) {
            if (e.kind !in WORTH_A_SECOND_TRY || !fallback.supports(target)) throw e
            AppLog.d("extract", "${e.kind}, trying yt-dlp", e)
            // The first error says more to the user than whatever yt-dlp stumbled over.
            runCatching { fallback.extract(target) }.getOrElse { throw if (it is CancellationException) it else e }
        }
    }

    override suspend fun profile(platform: Platform, username: String, onGlimpse: (Profile) -> Unit): Profile = guarded { of(platform).profile(username, onGlimpse) }

    override suspend fun page(profile: Profile, tab: ProfileTab, cursor: String?): MediaPage =
        guarded { of(profile.platform).page(profile, tab, cursor).also { page -> page.posts.forEach { it.plainCaption } } } // a search would work all of them out at once

    override suspend fun highlights(profile: Profile): List<Highlight> = guarded { of(profile.platform).highlights(profile) }

    override suspend fun highlightsAtHand(profile: Profile): List<Highlight>? = guarded { of(profile.platform).highlightsAtHand(profile) }
    override suspend fun tray(fresh: Boolean): List<Person> = guarded { instagram.tray(fresh) }
    override suspend fun stories(username: String): List<MediaPost> = guarded { instagram.stories(username) }
    override suspend fun feed(more: Boolean): MediaPage = guarded { instagram.feed(more) }
    override suspend fun people(followers: Boolean, query: String, cursor: String?): PeoplePage = guarded { instagram.people(followers, query, cursor) }

    override suspend fun avatar(profile: Profile): MediaItem? = guarded { of(profile.platform).avatar(profile) }

    private fun of(platform: Platform) = extractors.first { it.platform == platform }

    /** Single place where stray exceptions become something the UI can explain. */
    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        withContext(Dispatchers.IO) { block() } // callers sit on the main thread, and responses can be megabytes of JSON
    } catch (e: CancellationException) {
        throw e
    } catch (e: AppException) {
        AppLog.d("media", "${e.kind}: ${e.message}")
        throw e
    } catch (e: IOException) {
        throw AppException(ErrorKind.NETWORK, e.message, e)
    } catch (e: Exception) {
        AppLog.d("media", "unexpected", e)
        throw AppException(ErrorKind.UNKNOWN, e.message, e)
    }

    private companion object {
        const val MAX_HOPS = 5

        /** Not: deleted, private, login, rate limit. Asking again would be pointless or look like spam. */
        val WORTH_A_SECOND_TRY = setOf(ErrorKind.PARSE, ErrorKind.VERIFY, ErrorKind.UNKNOWN)
    }
}
