package com.savegram.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.savegram.app.data.account.AccountStore
import com.savegram.app.data.account.StoredAccount
import com.savegram.app.data.extractor.InstagramApi
import com.savegram.app.data.extractor.InstagramExtractor
import com.savegram.app.data.net.RequestGate
import com.savegram.app.data.net.SessionCookieJar
import com.savegram.app.data.net.WebHost
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.domain.model.WHOLE_POST
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Retrofit

/** Which source a post is read from, with Instagram played by an interceptor. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class InstagramExtractorTest {
    private val asked = mutableListOf<String>()
    private val home = 200 to "<!DOCTYPE html><html>home</html>" // what closed addresses answer with
    private val gate = RequestGate()
    private val answers = mutableMapOf<String, Pair<Int, String>>()

    private fun item(private: Boolean = false) =
        """{"code":"AbC","taken_at":5,"user":{"pk":"7","username":"demo","is_private":$private},"caption":{"text":"Hi"},
        "carousel_media":[{"code":"x1","image_versions2":{"candidates":[{"url":"https://c/1.jpg","width":1080,"height":1350}]}},
        {"code":"x2","image_versions2":{"candidates":[{"url":"https://c/2.jpg"}]},"video_versions":[{"type":101,"url":"https://c/2.mp4"}]}]}"""

    private fun page(item: String) = 200 to
        """<html><script type="application/json">{"other":1}</script><script type="application/json" data-sjs>
        {"require":[["x",[{"__bbox":{"anything":{"media":$item}}}]]]}</script></html>"""

    private fun extractor(loggedIn: Boolean): InstagramExtractor {
        val store = AccountStore(ApplicationProvider.getApplicationContext<Context>())
        if (loggedIn) {
            // Saving would need the Android Keystore, which does not exist here.
            AccountStore::class.java.getDeclaredField("state\$delegate").apply { isAccessible = true }
                .set(store, lazyOf(MutableStateFlow(listOf(StoredAccount(Platform.INSTAGRAM, "1", "me", "sessionid=s", true)))))
        }
        val jar = SessionCookieJar(store)
        val client = OkHttpClient.Builder().cookieJar(jar).answering().build()
        val api = Retrofit.Builder().baseUrl("https://www.instagram.com/").client(client).build().create(InstagramApi::class.java)
        return InstagramExtractor(api, store, jar, gate, WebHost(ApplicationProvider.getApplicationContext(), store, jar), client)
    }

    private fun OkHttpClient.Builder.answering() = addInterceptor { chain ->
        val request = chain.request()
        val key = request.url.encodedPath
        asked += key
        val (code, body) = answers["$key#${asked.count { it == key }}"] ?: answers[key] ?: home
        Response.Builder().request(request).protocol(Protocol.HTTP_2).code(code).message("").body(body.toResponseBody()).build()
    }

    private fun InstagramExtractor.post(): MediaPost =
        runBlocking { extract(LinkTarget.Post(Platform.INSTAGRAM, "AbC", null, "https://www.instagram.com/p/AbC/")).single() }

    private fun kind(loggedIn: Boolean) = assertThrows(AppException::class.java) { extractor(loggedIn).post() }.kind

    @Test fun publicPostsNeedOnlyTheirPage() {
        answers["/p/AbC/"] = page(item())
        val post = extractor(loggedIn = true).post()
        assertEquals(listOf("/p/AbC/"), asked)
        assertEquals("demo" to "Hi", post.username to post.caption)
        assertEquals(listOf(MediaType.IMAGE, MediaType.VIDEO), post.items.map { it.type })
        assertEquals("https://c/2.mp4", post.items[1].variants.single().url)
    }

    @Test fun theSessionIsUsedWhenGuestsSeeNothing() {
        answers["/api/v1/media/1730/info/"] = 200 to """{"items":[${item()}]}"""
        assertEquals(2, extractor(loggedIn = true).post().items.size)
    }

    @Test fun theLoggedInPageReplacesTheClosedAddress() {
        answers["/p/AbC/#2"] = page(item())
        assertEquals(2, extractor(loggedIn = true).post().items.size)
        assertEquals(listOf("/p/AbC/", "/api/v1/media/1730/info/", "/p/AbC/"), asked)
    }

    @Test fun failuresAreNamed() {
        assertEquals(ErrorKind.LOGIN_REQUIRED, kind(loggedIn = false))
        assertEquals(ErrorKind.PARSE, kind(loggedIn = true))
        asked.clear()
        answers["/p/AbC/#2"] = page(item(private = true))
        assertEquals(ErrorKind.PRIVATE, kind(loggedIn = true))
    }

    private fun profilePage(private: Boolean = false) = 200 to
        """<html><meta property="og:description" content="966 Followers, 219 Following, 1,055 Posts - See" />
        <script type="application/json">{"a":{"xig_user_by_username":{"pk":"7","id":"1784","username":"demo","full_name":"Demo","is_private":$private,
        "follower_count":966,"profile_pic_url":"https://c/a.jpg","lox_highlights_connection":{"edges":[{"node":{"id":"55","title":"Trip",
        "cover_media_cropped_thumbnail_url":"https://c/h.jpg"}}],"page_info":{"has_next_page":false}}}}}</script>
        <script type="application/json">{"b":[{"xig_user_by_username":{"pk":"7","id":"1784","polaris_ordered_timeline_connection":{"edges":[
        {"node":{"code":"Dg-eE9FGJgF","media_type":8,"carousel_media_count":9,"display_uri":"https://c/t1.jpg","caption":{"text":"Hi"}}},
        {"node":{"code":"AbC","media_type":2,"product_type":"clips","display_uri":"https://c/t2.jpg","caption":null}}],
        "page_info":{"has_next_page":true,"end_cursor":"x"}}}}]}</script></html>"""

    @Test fun profilesAreShownWithoutTheAccount() = runBlocking {
        answers["/demo/"] = profilePage()
        answers["/api/v1/feed/user/7/"] = 429 to ""
        val instagram = extractor(loggedIn = true)
        gate.block(Platform.INSTAGRAM, ErrorKind.RATE_LIMITED) // even while the account has to rest
        val profile = instagram.profile("demo")
        assertEquals(listOf("7", 1055L, 966L), listOf(profile.id, profile.posts, profile.followers))
        val page = instagram.page(profile, ProfileTab.POSTS, null)
        assertEquals("55", instagram.highlights(profile).single().id)
        assertEquals(listOf("/demo/"), asked)

        val (album, reel) = page.posts.map { it.items.single() }
        assertEquals(listOf(WHOLE_POST, 9, "https://c/t1.jpg"), listOf(album.index, album.files, album.thumbnailUrl))
        assertEquals("2026-12-15T16:35:02Z", java.time.Instant.ofEpochSecond(album.takenAt).toString())
        assertEquals(MediaType.VIDEO to "https://www.instagram.com/reel/AbC/", reel.type to reel.sourceUrl)
        assertEquals("the feed goes on after the last listed post", "1730_7", page.nextCursor)

        val error = runCatching { instagram.page(profile, ProfileTab.POSTS, page.nextCursor) }.exceptionOrNull() as AppException
        assertEquals("the pause still protects the account", ErrorKind.RATE_LIMITED, error.kind)
        assertEquals(listOf("/demo/"), asked)
    }

    @Test fun guestsAreAskedToLogInForOlderPosts() = runBlocking {
        answers["/demo/"] = profilePage()
        val instagram = extractor(loggedIn = false)
        val profile = instagram.profile("demo")
        val cursor = instagram.page(profile, ProfileTab.POSTS, null).nextCursor
        val error = runCatching { instagram.page(profile, ProfileTab.POSTS, cursor) }.exceptionOrNull() as AppException
        assertEquals(ErrorKind.LOGIN_REQUIRED, error.kind)
        answers["/demo/"] = profilePage(private = true)
        assertEquals(true, instagram.profile("demo").isPrivate)
    }

    @Test fun businessProfilesAreFoundThroughTheirPage() {
        answers["/api/v1/users/web_profile_info/"] = 400 to """{"message":"Asset has been deleted","status":"fail"}"""
        answers["/shop/"] = 200 to """<html>{"params":{"profile_id":"42"}}</html>"""
        answers["/api/v1/users/42/info/"] = 200 to """{"user":{"pk":"42","username":"shop","media_count":9}}"""
        val profile = runBlocking { extractor(loggedIn = true).profile("shop") }
        assertEquals("42" to 9L, profile.id to profile.posts)
    }
}
