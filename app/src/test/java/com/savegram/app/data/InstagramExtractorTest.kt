package com.savegram.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.savegram.app.data.account.AccountStore
import com.savegram.app.data.account.StoredAccount
import com.savegram.app.data.extractor.InstagramApi
import com.savegram.app.data.extractor.InstagramExtractor
import com.savegram.app.data.net.RequestGate
import com.savegram.app.data.net.SessionCookieJar
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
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
        return InstagramExtractor(api, store, jar, RequestGate(), client)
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

    @Test fun businessProfilesAreFoundThroughTheirPage() {
        answers["/api/v1/users/web_profile_info/"] = 400 to """{"message":"Asset has been deleted","status":"fail"}"""
        answers["/shop/"] = 200 to """<html>{"params":{"profile_id":"42"}}</html>"""
        answers["/api/v1/users/42/info/"] = 200 to """{"user":{"pk":"42","username":"shop","media_count":9}}"""
        val profile = runBlocking { extractor(loggedIn = true).profile("shop") }
        assertEquals("42" to 9L, profile.id to profile.posts)
    }
}
