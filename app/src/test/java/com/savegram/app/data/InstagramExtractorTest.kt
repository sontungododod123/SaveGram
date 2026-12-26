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
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.domain.model.WHOLE_POST
import com.savegram.app.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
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
    private val withSession = mutableListOf<String>()
    private val home = 200 to "<!DOCTYPE html><html>home</html>" // what closed addresses answer with
    private val settings = object : SettingsRepository {
        override val settings = MutableStateFlow(AppSettings())
        override suspend fun update(change: (AppSettings) -> AppSettings) = settings.update(change)
    }
    private val gate = RequestGate(settings, ApplicationProvider.getApplicationContext())
    private val answers = mutableMapOf<String, Pair<Int, String>>()

    private fun item(private: Boolean = false, following: Boolean = false) =
        """{"code":"AbC","taken_at":5,"user":{"pk":"7","username":"demo","is_private":$private,"friendship_status":{"following":$following}},"caption":{"text":"Hi"},
        "carousel_media":[{"code":"x1","image_versions2":{"candidates":[{"url":"https://c/1.jpg","width":1080,"height":1350}]}},
        {"code":"x2","image_versions2":{"candidates":[{"url":"https://c/2.jpg"}]},"video_versions":[{"type":101,"url":"https://c/2.mp4"}]}]}"""

    private fun page(item: String) = 200 to
        """<html><script type="application/json">{"other":1}</script><script type="application/json" data-sjs>
        {"require":[["x",[{"__bbox":{"anything":{"media":$item}}}]]]}</script></html>"""

    private lateinit var store: AccountStore
    private fun extractor(loggedIn: Boolean): InstagramExtractor {
        store = AccountStore(ApplicationProvider.getApplicationContext<Context>())
        if (loggedIn) {
            // Saving would need the Android Keystore, which does not exist here.
            AccountStore::class.java.getDeclaredField("state\$delegate").apply { isAccessible = true }
                .set(store, lazyOf(MutableStateFlow(listOf(StoredAccount(Platform.INSTAGRAM, "1", "me", "sessionid=s", true)))))
        }
        val jar = SessionCookieJar(store)
        val client = OkHttpClient.Builder().cookieJar(jar).answering().build()
        val api = Retrofit.Builder().baseUrl("https://www.instagram.com/").client(client).build().create(InstagramApi::class.java)
        return InstagramExtractor(api, store, jar, gate, Browser(store, jar), settings, client)
    }

    /** What a page brings when it runs in the browser engine, by the first key somebody looks for. */
    private val brought = mutableMapOf<String, String>()

    /** Every opening of a page is a request with the account. */
    private val opened = mutableListOf<String>()

    private inner class Browser(store: AccountStore, jar: SessionCookieJar) : WebHost(ApplicationProvider.getApplicationContext(), store, jar) {
        var kept: Pair<String, List<String>>? = null
        override fun holds(url: String, keys: List<String>) = kept?.let { it.first == url && it.second.containsAll(keys) } == true
        override suspend fun leave() { kept = null }
        override suspend fun readPage(url: String, keys: List<String>, scroll: Boolean, keep: List<String>): String {
            if (!holds(url, keys)) {
                opened += url.substringAfter("instagram.com")
                kept = url to keep
            }
            return brought[keys.first()] ?: throw AppException(ErrorKind.PARSE, "nothing received")
        }
    }

    private fun OkHttpClient.Builder.answering() = addInterceptor { chain ->
        val request = chain.request()
        val key = request.url.encodedPath
        asked += key
        if (SessionCookieJar::class.java.isInstance(chain.cookieJar)) withSession += key
        // Instagram takes a request without these for the opening of a page, and answers it with one.
        val fromPage = request.header("Sec-Fetch-Site") == "same-origin" && request.header("Sec-Fetch-Mode") == "cors" && request.header("Sec-Fetch-Dest") == "empty" &&
            request.header("X-ASBD-ID") != null && request.header("X-IG-WWW-Claim") != null
        val (code, body) = if (key.startsWith("/api/v1/") && !fromPage) home else answers["$key#${asked.count { it == key }}"] ?: answers[key] ?: home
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
        asked.clear()
        answers["/p/AbC/#2"] = page(item(private = true, following = true))
        assertEquals("followers may see it", 2, extractor(loggedIn = true).post().items.size)
    }

    @Test fun aSessionThatIsOverIsNoticed() {
        answers["/api/v1/media/1730/info/"] = 401 to """{"message":"Please wait a few minutes before you try again.","require_login":true}"""
        assertEquals("a limit for visitors, not the end of the session", ErrorKind.LOGIN_REQUIRED, kind(loggedIn = true))
        assertEquals(false, store.active(Platform.INSTAGRAM)!!.expired)
        answers["/api/v1/media/1730/info/"] = 403 to """{"message":"login_required"}"""
        assertEquals(ErrorKind.LOGGED_OUT, kind(loggedIn = true))
        assertEquals(true, store.active(Platform.INSTAGRAM)!!.expired)
        assertEquals("nobody was logged in", ErrorKind.LOGIN_REQUIRED, kind(loggedIn = false))
    }

    private val listed =
        """{"node":{"code":"Dg-eE9FGJgF","media_type":8,"carousel_media_count":9,"display_uri":"https://c/t1.jpg","caption":{"text":"Hi"}}},
        {"node":{"code":"AbC","media_type":2,"product_type":"clips","display_uri":"https://c/t2.jpg","caption":null}}"""

    private fun profilePage(private: Boolean = false) = 200 to
        """<html><meta property="og:description" content="966 Followers, 219 Following, 1,055 Posts - See" />
        <script type="application/json">{"a":{"xig_user_by_username":{"pk":"7","id":"1784","username":"demo","full_name":"Demo","is_private":$private,
        "follower_count":966,"profile_pic_url":"https://c/a.jpg","lox_highlights_connection":{"edges":[{"node":{"id":"55","title":"Trip",
        "cover_media_cropped_thumbnail_url":"https://c/h.jpg"}}],"page_info":{"has_next_page":false}}}}}</script>
        <script type="application/json">{"b":[{"xig_user_by_username":{"pk":"7","id":"1784","polaris_ordered_timeline_connection":{"edges":[
        ${if (private) "" else listed}],
        "page_info":{"has_next_page":${!private},"end_cursor":"x"}}}}]}</script></html>"""

    @Test fun profilesAreShownWithoutTheAccount() = runBlocking {
        answers["/demo/"] = profilePage()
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

    /** Looking for new posts goes on while the person opens a page. */
    @Test fun anotherPageInBetweenChangesNothing() = runBlocking {
        answers["/demo/"] = profilePage()
        answers["/other/"] = 200 to profilePage().second.replace("\"pk\":\"7\"", "\"pk\":\"8\"").replace("\"demo\"", "\"other\"")
        val instagram = extractor(loggedIn = false)
        val demo = instagram.profile("demo")
        assertEquals("8" to "other", instagram.profile("other").run { id to username })
        assertEquals("guests get these only along with the page", "55", instagram.highlights(demo).single().id)
        assertEquals(2, instagram.page(demo, ProfileTab.POSTS, null).posts.size)
        assertEquals(listOf("/demo/", "/other/"), asked)
    }

    /** Android ends an app in the background after a few minutes, and the account would get no rest. */
    @Test fun aPauseGoesOnAfterARestart() = runBlocking {
        gate.block(Platform.INSTAGRAM, ErrorKind.CHECKPOINT)
        val restarted = RequestGate(settings, ApplicationProvider.getApplicationContext())
        val error = runCatching { restarted.await(Platform.INSTAGRAM) }.exceptionOrNull() as AppException
        assertEquals(ErrorKind.CHECKPOINT, error.kind)
        assertTrue(error.retryAt - System.currentTimeMillis() in 590_000..600_000)
        restarted.await(Platform.FACEBOOK)
        restarted.await(Platform.INSTAGRAM, guest = true)
        restarted.reset(Platform.INSTAGRAM)
        RequestGate(settings, ApplicationProvider.getApplicationContext()).await(Platform.INSTAGRAM)
    }

    @Test fun theLengthOfThePauseCanBeChanged() = runBlocking {
        val realNow = System.currentTimeMillis()
        gate.block(Platform.INSTAGRAM, ErrorKind.RATE_LIMITED)
        assertEquals(ErrorKind.RATE_LIMITED, (runCatching { gate.await(Platform.INSTAGRAM) }.exceptionOrNull() as AppException).kind)
        settings.update { it.copy(coolDownMinutes = 0) } // the settings screen starts at 1, which would take a minute here
        gate.await(Platform.INSTAGRAM)
        assertTrue(System.currentTimeMillis() - realNow < 10_000)
    }

    @Test fun aLimitedListLeavesStoriesAlone() = runBlocking {
        answers["/demo/"] = profilePage()
        answers["/api/v1/friendships/1/following/"] = 429 to ""
        brought["xdt_api__v1__feed__user_timeline_graphql_connection"] = """{"xdt_api__v1__feed__user_timeline_graphql_connection":{"edges":[{"node":${item().replace("\n", "")}}]}}"""
        answers["/stories/highlights/55/"] = 200 to """<script type="application/json">{"d":{"xdt_api__v1__feed__reels_media__connection":
            {"edges":[{"node":{"id":"highlight:55","user":{"username":"demo"},"items":[${storyItem("2")}]}}]}}}</script>"""
        val instagram = extractor(loggedIn = true)
        val profile = instagram.profile("demo")
        suspend fun people() = runCatching { instagram.people(followers = false, "", null) }.exceptionOrNull() as AppException
        val error = people()
        assertEquals(ErrorKind.RATE_LIMITED, error.kind)
        assertTrue("tells when the 10 minutes are over", error.retryAt - System.currentTimeMillis() in 590_000..600_000)
        assertEquals(error.retryAt, people().retryAt)
        assertEquals("the second try was not sent", 1, asked.count { it.endsWith("/following/") })
        assertEquals("AbC", instagram.page(profile, ProfileTab.POSTS, "1730_7").posts.single().id)
        assertEquals("2", instagram.extract(LinkTarget.Highlight("55")).single().id)

        // The other way round everything stops, as it does when the account itself has to be verified.
        gate.reset(Platform.INSTAGRAM)
        gate.block(Platform.INSTAGRAM, ErrorKind.CHECKPOINT, RequestGate.Area.LISTS)
        val blocked = runCatching { instagram.extract(LinkTarget.Highlight("55")) }.exceptionOrNull() as AppException
        assertEquals(ErrorKind.CHECKPOINT, blocked.kind)
    }

    @Test fun reelsAreListedWithoutTheAccount() = runBlocking {
        answers["/demo/"] = profilePage()
        answers["/demo/reels/"] = 200 to """<script type="application/json">{"x":{"xig_user_by_username":{"pk":"7","polaris_clips_connection":{"edges":[
            {"node":{"__typename":"XIGPolarisVideoMedia","product_type":"clips","code":"CXbXbpbrBza","display_uri":"https://c/r.jpg"}}],
            "page_info":{"has_next_page":false}}}}}</script>"""
        val instagram = extractor(loggedIn = true)
        val page = instagram.page(instagram.profile("demo"), ProfileTab.REELS, null)
        val reel = page.posts.single().items.single()
        assertEquals(listOf(MediaType.VIDEO, "https://c/r.jpg", null), listOf(reel.type, reel.thumbnailUrl, page.nextCursor))
        assertEquals(listOf("/demo/", "/demo/reels/"), asked)
    }

    private fun storyItem(id: String) =
        """{"pk":"$id","media_type":2,"taken_at":5,"image_versions2":{"candidates":[{"url":"https://c/$id.jpg","width":640,"height":1136}]},
        "video_versions":[{"url":"https://c/$id.mp4","width":720,"height":1280}]}"""

    @Test fun storiesAreReadFromTheirPage() = runBlocking {
        answers["/demo/"] = profilePage()
        answers["/stories/demo/"] = 200 to """<script type="application/json" data-sjs>{"r":{"data":{"xdt_api__v1__feed__reels_media":{"reels_media":[
            {"id":"7","user":{"username":"demo"},"items":[${storyItem("501")},${storyItem("502")}]}]}}}}</script>"""
        val instagram = extractor(loggedIn = true)
        val page = instagram.page(instagram.profile("demo"), ProfileTab.STORY, null)
        assertEquals(listOf("501", "502"), page.posts.map { it.id })
        assertEquals("https://c/501.mp4" to "demo", page.posts[0].items.single().let { it.variants.single().url to it.username })
        val one = instagram.extract(LinkTarget.Story(Platform.INSTAGRAM, "demo", "502")).single()
        assertEquals("502", one.id)
    }

    @Test fun oneAnswerNamesEverybodyWithAStory() = runBlocking {
        brought["xdt_api__v1__feed__reels_tray"] = """{"tray":[{"id":"7","latest_reel_media":50,"seen":10,"media_ids":["501",502],"user":{"pk":"7","username":"demo","profile_pic_url":"https://c/a.jpg"}},
            {"id":"8","latest_reel_media":0,"user":{"pk":"8","username":"nothing"}}]}""".replace("\n", "")
        val instagram = extractor(loggedIn = true)
        val person = instagram.tray().single()
        assertEquals(listOf("7", "demo", 50L, 10L, listOf("501", "502")), listOf(person.id, person.username, person.storyAt, person.watchedAt, person.storyIds))
        instagram.tray()
        assertEquals("known for a while", listOf("/"), opened)
        assertEquals("the old address may pause the account", emptyList<String>(), asked)
        assertEquals(ErrorKind.LOGIN_REQUIRED, (runCatching { extractor(loggedIn = false).tray() }.exceptionOrNull() as AppException).kind)
    }

    @Test fun theHomePageTellsWhoHasAStoryAndWhatIsNew() = runBlocking {
        brought["xdt_api__v1__feed__reels_tray"] = """{"data":{"xdt_api__v1__feed__reels_tray":{"tray":[{"id":"7","reel_type":"user_reel","latest_reel_media":50,"user":{"pk":"7","username":"demo"}}]}}}"""
        fun post(code: String, more: String = "") = """{"code":"$code","taken_at":5,"user":{"pk":"7","username":"demo","profile_pic_url":"https://c/a.jpg"},"image_versions2":{"candidates":[{"url":"https://c/$code.jpg","width":1080,"height":1350}]}$more}"""
        brought["image_versions2"] = """{"data":{"feed":{"edges":[{"node":{"media":${post("AbC")},"ad":null}},{"node":{"ad":{"items":[${post("AdA")}]}}},{"node":{"media":${post("AdB", ""","ad_id":"3"""")}}},
            {"node":{"suggested_users":{"x":[${post("Sug")}]}}},{"node":{"media":${item().replace("AbC", "AbD").replace("\n", "")}}}]}}}""".replace("\n", "")
        val instagram = extractor(loggedIn = true)
        assertEquals("demo", instagram.tray().single().username)
        val page = instagram.feed(more = false)
        assertEquals("neither advertisements nor suggestions", listOf("AbC" to 1, "AbD" to 2), page.posts.map { it.id to it.items.size })
        assertEquals("https://c/a.jpg", page.posts[0].avatarUrl)
        assertEquals("one page for both", listOf("/"), opened)
    }

    @Test fun storiesOfTheNeighboursComeAlong() = runBlocking {
        answers["/stories/demo/"] = 200 to """<script type="application/json" data-sjs>{"r":{"data":{"xdt_api__v1__feed__reels_media":{"reels_media":[
            {"id":"7","user":{"username":"demo"},"items":[${storyItem("501")}]},{"id":"8","user":{"username":"Other"},"items":[${storyItem("601")}]}]}}}}</script>"""
        val instagram = extractor(loggedIn = true)
        assertEquals(listOf("501"), instagram.stories("demo").map { it.id })
        assertEquals(listOf("601"), instagram.stories("other").map { it.id })
        assertEquals(listOf("/stories/demo/"), asked)
    }

    @Test fun followersComePageByPage() = runBlocking {
        answers["/api/v1/friendships/1/followers/"] = 200 to """{"users":[{"pk":"7","username":"demo","full_name":"Demo","is_private":true},{"broken":1}],"next_max_id":"50"}"""
        answers["/api/v1/friendships/1/following/"] = 429 to ""
        val instagram = extractor(loggedIn = true)
        val page = instagram.people(followers = true, "", null)
        assertEquals(Triple("demo", true, "50"), page.people.single().run { Triple(username, isPrivate, page.nextCursor) })
        assertEquals(page, instagram.people(followers = true, "", null))
        assertEquals("known for a while", 1, asked.count { it.endsWith("followers/") })
        repeat(2) { assertEquals(ErrorKind.RATE_LIMITED, (runCatching { instagram.people(followers = false, "", null) }.exceptionOrNull() as AppException).kind) }
        assertEquals("not asked again before the pause is over", 1, asked.count { it.endsWith("following/") })
    }

    @Test fun onlyTheWantedHighlightIsRead() = runBlocking {
        fun reel(id: String, item: String) = """{"node":{"__typename":"XDTReelDict","id":"highlight:$id","user":{"username":"demo"},"items":[${storyItem(item)}]}}"""
        answers["/stories/highlights/55/"] = 200 to """<script type="application/json">{"d":{"xdt_api__v1__feed__reels_media__connection":
            {"edges":[${reel("54", "1")},${reel("55", "2")}]}}}</script>"""
        assertEquals("2", extractor(loggedIn = true).extract(LinkTarget.Highlight("55")).single().id)
        assertEquals(ErrorKind.LOGIN_REQUIRED, (runCatching { extractor(loggedIn = false).extract(LinkTarget.Highlight("55")) }.exceptionOrNull() as AppException).kind)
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

    private fun member(name: String, following: Boolean? = null) =
        """{"data":{"user":{"pk":"42","username":"$name","media_count":9,"friendship_status":{"following":$following},"hd_profile_pic_url_info":{"url":"https://c/hd.jpg"}}}}"""

    private fun memberPage(name: String) = 200 to """<script type="application/json">${member(name)}</script>"""

    @Test fun theLoggedInPageHelpsWhenGuestsSeeNoProfile() = runBlocking {
        answers["/shop/#2"] = memberPage("shop")
        val profile = extractor(loggedIn = true).profile("shop")
        assertEquals("42" to 9L, profile.id to profile.posts)
        assertEquals(listOf("/shop/", "/shop/"), asked)
    }

    /** Guests are only told that an account is private, not whether the person using the app follows it. */
    @Test fun privateAccountsAreOpenToTheirFollowers() = runBlocking {
        settings.update { it.copy(guestOnly = true) } // is about public content
        answers["/demo/"] = profilePage(private = true)
        brought["hd_profile_pic_url_info"] = member("demo", following = true)
        brought["xdt_api__v1__feed__user_timeline_graphql_connection"] =
            """{"xdt_api__v1__feed__user_timeline_graphql_connection":{"edges":[{"node":${item(private = true, following = true)}}],"page_info":{"has_next_page":true}}}""".replace("\n", "")
        brought["highlights"] = """{"highlights":{"edges":[{"node":{"id":"highlight:5","title":"Trip"}}]}}"""
        val instagram = extractor(loggedIn = true)
        val glimpses = mutableListOf<Profile>()
        val profile = instagram.profile("demo", glimpses::add)
        assertEquals("7" to false, profile.id to profile.isPrivate)
        assertEquals("the name is there before the answer", listOf("demo" to true), glimpses.map { it.username to it.isPrivate })
        val began = System.currentTimeMillis()
        assertEquals(2, instagram.page(profile, ProfileTab.POSTS, null).posts.single().items.size)
        assertEquals("5", instagram.highlights(profile).single().id)
        assertEquals("one page tells everything, so nothing has to wait", true, System.currentTimeMillis() - began < 1_500)
        assertEquals(listOf("/demo/"), opened)
        assertEquals("no request in vain", listOf("/demo/"), asked)
    }

    @Test fun privateAccountsStayClosedToOthers() = runBlocking {
        answers["/demo/"] = profilePage(private = true)
        brought["hd_profile_pic_url_info"] = member("demo", following = false)
        val instagram = extractor(loggedIn = true)
        assertEquals(true, instagram.profile("demo").isPrivate)
        // Where the page does not tell, an empty list does.
        brought["hd_profile_pic_url_info"] = member("demo")
        brought["xdt_api__v1__feed__user_timeline_graphql_connection"] = """{"xdt_api__v1__feed__user_timeline_graphql_connection":{"edges":[]}}"""
        val profile = instagram.profile("demo")
        val error = runCatching { instagram.page(profile, ProfileTab.POSTS, null) }.exceptionOrNull() as AppException
        assertEquals(ErrorKind.PRIVATE, error.kind)
        assertEquals(listOf("/demo/", "/demo/") to listOf("/demo/", "/demo/"), asked to opened)
    }

    /** The address once used for avatars answered 429 every time, and that pause then blocked stories and highlights. */
    @Test fun avatarsComeFromTheProfilePage() = runBlocking {
        answers["/demo/"] = profilePage()
        answers["/demo/#2"] = memberPage("demo")
        val instagram = extractor(loggedIn = true)
        val profile = instagram.profile("demo")
        assertEquals("https://c/hd.jpg", instagram.avatar(profile)!!.variants.single().url)
        answers["/demo/#3"] = 429 to ""
        assertEquals("the small one is better than none", "https://c/a.jpg", instagram.avatar(profile)!!.variants.single().url)
        gate.await(Platform.INSTAGRAM) // would throw if the account were paused
    }

    @Test fun theAccountStaysOutOfPublicContentIfTheUserWants() = runBlocking {
        settings.update { it.copy(guestOnly = true) }
        answers["/demo/"] = profilePage()
        answers["/stories/demo/"] = 200 to """<script type="application/json">{"xdt_api__v1__feed__reels_media":{"reels_media":[
            {"user":{"username":"demo"},"items":[${storyItem("501")}]}]}}</script>"""
        val instagram = extractor(loggedIn = true)
        suspend fun kind(request: suspend () -> Any?) = (runCatching { request() }.exceptionOrNull() as AppException).kind
        val profile = instagram.profile("demo")
        assertEquals("https://c/a.jpg", instagram.avatar(profile)!!.variants.single().url)
        assertEquals(ErrorKind.ACCOUNT_OFF, kind { instagram.page(profile, ProfileTab.POSTS, "1730_7") })
        assertEquals(ErrorKind.ACCOUNT_OFF, kind { instagram.page(profile, ProfileTab.REELS, "scroll") })
        assertEquals(ErrorKind.ACCOUNT_OFF, kind { instagram.post() })
        assertEquals(ErrorKind.ACCOUNT_OFF, kind { instagram.profile("nobody") })
        assertEquals("only guest requests so far", emptyList<String>(), withSession)
        assertEquals("501", instagram.page(profile, ProfileTab.STORY, null).posts.single().id)
        assertEquals(listOf("/stories/demo/"), withSession)
    }
}
