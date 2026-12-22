package com.savegram.app.data

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaFormat
import androidx.test.core.app.ApplicationProvider
import com.savegram.app.data.account.AccountStore
import com.savegram.app.data.account.StoredAccount
import com.savegram.app.data.extractor.FacebookExtractor
import com.savegram.app.data.extractor.FacebookParser
import com.savegram.app.data.net.RequestGate
import com.savegram.app.data.net.SessionCookieJar
import com.savegram.app.data.net.WebHost
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodecList

/** Pages are cut down from real ones; an interceptor plays Facebook. Keys of requests made with the session start with "me ". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class FacebookExtractorTest {
    private val asked = mutableListOf<String>()
    private val answers = mutableMapOf<String, String>()
    private val settings = object : SettingsRepository {
        override val settings = MutableStateFlow(AppSettings())
        override suspend fun update(change: (AppSettings) -> AppSettings) = settings.update(change)
    }

    /** Ordinary pages name the error component as well. */
    private fun html(json: String) = """<html><script>["CometErrorRoot.react"]</script><script type="application/json" data-sjs>{"x":[$json]}</script></html>"""
    private val missing = html("""{"rootView":{"resource":{"__dr":"CometErrorRoot.react"}}}""")

    private fun extractor(loggedIn: Boolean): FacebookExtractor {
        val store = AccountStore(ApplicationProvider.getApplicationContext<Context>())
        if (loggedIn) {
            // Saving would need the Android Keystore, which does not exist here.
            AccountStore::class.java.getDeclaredField("state\$delegate").apply { isAccessible = true }
                .set(store, lazyOf(MutableStateFlow(listOf(StoredAccount(Platform.FACEBOOK, "1", "me", "c_user=1; xs=s", true)))))
        }
        val jar = SessionCookieJar(store)
        val client = OkHttpClient.Builder().cookieJar(jar).addInterceptor { chain ->
            val url = chain.request().url
            val key = (if (chain.cookieJar is SessionCookieJar) "me " else "") + url.encodedPath + (url.query?.let { "?$it" } ?: "")
            asked += key
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_2).code(200).message("")
                .body((answers[key] ?: html("{}")).toResponseBody()).build()
        }.build()
        return FacebookExtractor(store, RequestGate(settings, ApplicationProvider.getApplicationContext()), WebHost(ApplicationProvider.getApplicationContext(), store, jar), settings, client)
    }

    private fun FacebookExtractor.open(url: String) = runBlocking { extract(LinkParser.parse(url)!!) }
    private fun FacebookExtractor.kind(url: String) = (runCatching { open(url) }.exceptionOrNull() as AppException).kind

    private val actor = """{"name":"Demo Page","id":"77777","url":"https://www.facebook.com/demo"}"""
    private fun photo(id: String) =
        """{"__typename":"Photo","id":"$id","image":{"uri":"https://c/$id-s.jpg","width":590,"height":393},"viewer_image":{"uri":"https://c/$id.jpg","width":1920,"height":1280}}"""
    private fun video(id: String) = """{"__typename":"Video","id":"$id","width":1080,"height":1920,"playable_duration_in_ms":33770,"owner":{"id":"77777"},
        "thumbnailImage":{"uri":"https://c/$id.jpg"},"videoDeliveryLegacyFields":{"browser_native_sd_url":"https://v/$id-sd.mp4","browser_native_hd_url":"https://v/$id-hd.mp4"}}"""
    private fun photoPage(id: String) = html("""{"currMedia":${photo(id)}},{"creation_story":{"id":"UzpfS","actors":[$actor]}}""")

    @Test fun videosAndReels() {
        answers["/reel/555555/"] = html(
            """{"section_header":{"message":{"text":"Related"}}},
            {"video":{"creation_story":{"id":"UzpfS","creation_time":99,"message":{"text":"Hi #x"},"short_form_video_context":{"playback_video":${video("555555")},"video_owner":$actor}}}}""",
        )
        val post = extractor(loggedIn = true).open("https://www.facebook.com/reel/555555").single()
        assertEquals(listOf("555555", "demo", "Demo Page", "Hi #x", 99L), listOf(post.id, post.username, post.displayName, post.caption, post.takenAt))
        val file = post.items.single()
        assertEquals(listOf("https://v/555555-hd.mp4", "https://v/555555-sd.mp4"), file.variants.map { it.url })
        assertEquals(Triple(720, 1280, 33), Triple(file.variants[0].width, file.variants[0].height, file.durationSec))
        assertEquals("the account was not needed", listOf("/reel/555555/"), asked)
    }

    /** The page shows the first files only, and pictures in comments are not part of the post. */
    @Test fun largePostsAreCompletedFromTheirAlbum() {
        answers["/demo/posts/900001"] = html(
            """{"node":{"post_id":"900001","comet_sections":{"feedback":{"attachments":[{"styles":{"attachment":{"media":${photo("999999")}}}}]},
            "content":{"story":{"id":"UzpfS","actors":[$actor],"message":{"text":"Trip"},"attachments":[{"styles":{"attachment":{"mediaset_token":"pcb.900001",
            "all_subattachments":{"count":4,"nodes":[{"media":${photo("100001")}},{"media":${video("100002")}}]}}}}]}}}}}""",
        )
        answers["/media/set/?set=pcb.900001"] = html(
            """{"album":{"media":{"edges":[{"node":${photo("100001")}},{"node":{"__typename":"Video","id":"100002"}},{"node":${photo("100003")}},{"node":${photo("100004")}}]}}}""",
        )
        answers["/photo/?fbid=100003"] = photoPage("100003")
        answers["me /photo/?fbid=100004"] = missing
        val post = extractor(loggedIn = true).open("https://www.facebook.com/demo/posts/900001").single()
        assertEquals(listOf("https://c/100001.jpg", "https://v/100002-hd.mp4", "https://c/100003.jpg"), post.items.map { it.variants.first().url })
        assertEquals(listOf(0, 1, 2), post.items.map { it.index })
        assertEquals(setOf("demo" to "Trip"), post.items.map { it.username to it.caption }.toSet())
    }

    @Test fun theAccountIsOnlyAskedWhenGuestsSeeNothing() {
        val link = "https://www.facebook.com/photo/?fbid=100003"
        assertEquals(ErrorKind.LOGIN_REQUIRED, extractor(loggedIn = false).kind(link))
        answers["me /photo/?fbid=100003"] = photoPage("100003")
        assertEquals("https://c/100003.jpg", extractor(loggedIn = true).open(link).single().items.single().variants.first().url)
        answers["me /photo/?fbid=100003"] = missing
        assertEquals(ErrorKind.DELETED, extractor(loggedIn = true).kind(link))
        settings.settings.update { it.copy(guestOnly = true) }
        asked.clear()
        assertEquals(ErrorKind.ACCOUNT_OFF, extractor(loggedIn = true).kind(link))
        assertEquals(listOf("/photo/?fbid=100003"), asked)
    }

    @Test fun profiles() = runBlocking {
        answers["/demo/photos"] = html(
            """{"profile_header_renderer":{"user":{"id":"77777","name":"Demo Page","url":"https://www.facebook.com/demo","profilePicLarge":{"uri":"https://c/a.jpg"},
            "profilePhoto":{"id":"100009"},"story_bucket":{"nodes":[{"id":"444444"}]},"profile_social_context":{"content":[
            {"text":{"text":"1.2K followers"},"uri":"https://www.facebook.com/demo/followers/"},{"text":{"text":"1,052 following"},"uri":"https://www.facebook.com/demo/following/"}]}}}},
            {"pageItems":{"edges":[{"node":{"node":${photo("100001")},"image":{"uri":"https://c/t.jpg"},"url":"https://www.facebook.com/photo.php?fbid=100001"}}],"page_info":{"has_next_page":true}}}""",
        )
        answers["/demo/videos"] = html(
            """{"all_videos":{"edges":[{"node":{"id":"200001","image":{"uri":"https://c/v.jpg"},"u":"https://www.facebook.com/demo/videos/200001/"}},
            {"node":{"id":"200002","u":"https://www.facebook.com/reel/200002/"}}],"page_info":{"has_next_page":false}}}""",
        )
        answers["/photo/?fbid=100009"] = photoPage("100009")
        val facebook = extractor(loggedIn = false)
        val profile = facebook.profile("demo")
        assertEquals(listOf("77777", "demo", 1200L, 1052L, "444444"), listOf(profile.id, profile.username, profile.followers, profile.following, profile.secUid))
        val photos = facebook.page(profile, ProfileTab.POSTS, null)
        assertEquals("photos", photos.nextCursor)
        assertEquals("https://c/100001.jpg" to "https://c/t.jpg", photos.posts.single().items.single().let { it.variants.first().url to it.thumbnailUrl })
        val videos = facebook.page(profile, ProfileTab.REELS, null)
        assertNull(videos.nextCursor)
        assertEquals(listOf("https://www.facebook.com/watch/?v=200001", "https://www.facebook.com/reel/200002/"), videos.posts.map { it.sourceUrl })
        assertEquals(setOf(MediaType.VIDEO), videos.posts.map { it.items.single().type }.toSet())
        assertEquals("https://c/100009.jpg", facebook.avatar(profile)!!.variants.first().url)
        val older = runCatching { facebook.page(profile, ProfileTab.POSTS, photos.nextCursor) }.exceptionOrNull() as AppException
        assertEquals(ErrorKind.LOGIN_REQUIRED, older.kind)
    }

    /** Highlights have the same address as stories. */
    @Test fun stories() {
        // base64("S:_ISC:750911882449630") and the same with 1 at the end
        fun story(id: String, media: String) = """{"node":{"id":"$id","creation_time":88,"attachments":[{"media":$media}]}}"""
        answers["me /stories/444444/"] = html(
            """{"bucket":{"id":"333333","unified_stories":{"edges":[${story("UzpfSVNDOjE=", photo("300001"))}]}}},
            {"bucket":{"id":"444444","story_bucket_owner":$actor,"unified_stories_with_notes":{"edges":[${story("UzpfSVNDOjc1MDkxMTg4MjQ0OTYzMA==", photo("100001"))},
            ${story("UzpfSVNDOjc1MDkxMTg4MjQ0OTYzMQ==", video("100002"))}]}}}""",
        )
        assertEquals(ErrorKind.LOGIN_REQUIRED, extractor(loggedIn = false).kind("https://www.facebook.com/stories/444444/"))
        settings.settings.update { it.copy(guestOnly = true) } // is about public content
        val facebook = extractor(loggedIn = true)
        val all = facebook.open("https://www.facebook.com/stories/444444/")
        assertEquals("nothing of other people", listOf("750911882449630", "750911882449631"), all.map { it.id })
        assertEquals(listOf("demo", 88L, MediaType.VIDEO), all[1].let { listOf(it.username, it.takenAt, it.items.single().type) })
        assertEquals(all[1], facebook.open(all[1].sourceUrl).single())
    }

    /** At first a story page brings the trays of friends only. That was once taken for "the story is gone". */
    @Test fun aTrayThatIsNotThereYetIsNotEmpty() {
        fun tray(id: String, stories: String) = """{"data":{"nodes":[{"id":"$id","unified_stories":{"edges":[$stories]}}]}}"""
        val story = """{"node":{"id":"750911882449630","attachments":[{"media":${photo("100001")}}]}}"""
        assertNull(FacebookParser.stories(html(tray("333333", story)), "444444", "demo"))
        assertNull("known, but still without files", FacebookParser.stories(tray("444444", """{"node":{"id":"750911882449630"}}"""), "444444", "demo"))
        assertEquals(0, FacebookParser.stories(tray("444444", ""), "444444", "demo")!!.size)
        val answer = "for (;;);" + tray("333333", story) + "\n" + tray("444444", story)
        assertEquals("750911882449630", FacebookParser.stories(answer, "444444", "demo")!!.single().id)
        val log = FacebookParser.describeTrays(answer, "444444").joinToString()
        assertEquals("no content in the log", false, "https" in log || "750911882449630" in log)
    }

    @Test fun largeVideosComeWithTheirSound() {
        fun file(kind: String, codec: String, size: String, url: String) =
            """<Representation id="1" mimeType="$kind/mp4" codecs="$codec" bandwidth="900" $size FBQualityLabel="x"><BaseURL>$url?a=1&amp;b=2</BaseURL></Representation>"""
        val manifest = "<MPD>" + file("video", "vp09.00.40", """width="1080" height="1920"""", "https://v/1080.mp4") +
            file("video", "vp09.00.40", """width="720" height="1280"""", "https://v/720.mp4") +
            file("video", "av01.0.12M", """width="1440" height="2560"""", "https://v/1440.mp4") + file("audio", "mp4a.40.5", "", "https://v/sound.mp4") + "</MPD>"
        // Seen on real pages: one place has the ready-made files, another one the manifest.
        answers["/reel/555555/"] = html("""{"video":{"id":"555555","width":1080,"height":1920,"dash_manifest_xml_string":${JsonPrimitive(manifest)}}},{"video":${video("555555")}}""")
        fun variants() = extractor(loggedIn = false).open("https://www.facebook.com/reel/555555").single().items.single().variants
        assertEquals("nothing this phone cannot play", listOf(720, 360), variants().map { it.width })
        val format = MediaFormat.createVideoFormat("video/x-vnd.on2.vp9", 4096, 4096)
        ShadowMediaCodecList.reset() // the list is read once
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder.newBuilder().setName("vp9").setCapabilities(
                MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder().setMediaFormat(format)
                    .setProfileLevels(arrayOf(MediaCodecInfo.CodecProfileLevel().apply { profile = 1; level = 0x2000 })).setColorFormats(intArrayOf(1)).build(),
            ).build(),
        )
        assertEquals(listOf(1080 to true, 720 to false, 360 to false), variants().map { it.width to (it.audioUrl != null) })
        val best = variants().first()
        assertEquals(listOf(1080, 1920, "https://v/1080.mp4?a=1&b=2", "https://v/sound.mp4?a=1&b=2"), listOf(best.width, best.height, best.url, best.audioUrl))
        ShadowMediaCodecList.reset()
    }

    @Test fun smallParts() {
        assertEquals("Sơn \"S\"", FacebookParser.viewer("""..."USER_ID":"1","NAME":"S\u01a1n \"S\"","SHORT_NAME":"x""""))
        val found = FacebookParser.highlights("""{"list":[{"id":"1","title":"Trip\n3 new","cover":""}]}""").single()
        assertEquals(listOf("1", "Trip", null), listOf(found.id, found.title, found.coverUrl))
    }
}
