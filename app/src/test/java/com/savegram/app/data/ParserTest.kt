package com.savegram.app.data

import com.savegram.app.data.extractor.InstagramParser
import com.savegram.app.data.extractor.TikTokParser
import com.savegram.app.data.extractor.YtDlpParser
import com.savegram.app.data.extractor.parseJsonObject
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Quality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The samples are written by hand after the real response shapes; they hold no real user's data. */
class ParserTest {
    private fun text(name: String) = javaClass.getResource("/$name")!!.readText()
    private fun json(name: String) = parseJsonObject(text(name))!!
    private fun scope(json: String) = TikTokParser.scope("""{"__DEFAULT_SCOPE__":$json}""")

    @Test fun instagramMediaId() {
        assertEquals("0", InstagramParser.mediaId("A"))
        assertEquals("64", InstagramParser.mediaId("BA"))
        assertEquals("4095", InstagramParser.mediaId("__"))
        // Codes of private posts carry an extra key that is not part of the id.
        assertEquals(InstagramParser.mediaId("CarouselAAA"), InstagramParser.mediaId("CarouselAAA" + "x".repeat(28)))
    }

    @Test fun instagramProfile() {
        val profile = InstagramParser.profile(InstagramParser.member(text("ig_profile.json"), "Demo.User"))!!
        assertEquals("demo.user", profile.username)
        assertEquals(1_234_567, profile.followers)
        assertEquals("https://cdn.example/hd.jpg", profile.avatarUrl)
        assertFalse(profile.isPrivate)
    }

    @Test fun instagramViewer() {
        val page = """<script type="application/json">{"a":[{"id":"9","username":"other"},{"v":{"id":"77","username":"me"}}]}</script>"""
        assertEquals("me", InstagramParser.viewer(page, "77"))
        assertNull(InstagramParser.viewer(page, "78"))
    }

    @Test fun instagramFeed() {
        val page = InstagramParser.feedPage(json("ig_feed.json"), "demo.user")
        assertEquals("CURSOR_1", page.nextCursor)
        val (album, reel) = page.posts.also { assertEquals(2, it.size) }
        assertEquals(listOf(0, 1), album.items.map { it.index })
        assertEquals("https://cdn.example/a_1440.jpg", album.items[0].variants.first().url)
        assertEquals("https://cdn.example/a_320.jpg", album.items[0].thumbnailUrl)
        assertEquals(listOf("https://cdn.example/b_720.mp4", "https://cdn.example/b_480.mp4"), album.items[1].variants.map { it.url })
        assertEquals(12, album.items[1].durationSec)
        assertEquals("https://www.instagram.com/reel/ReelBBBBBBB/", reel.sourceUrl)
    }

    /** As embedded in web pages: no sizes, and square crops mixed in. */
    @Test fun instagramImagesWithoutSizes() {
        val urls = listOf("dst-jpg_e35_tt6", "dst-jpg_e35_p1080x1080_tt6", "dst-jpg_e35_p720x720_tt6", "dst-jpg_e35_p320x320_tt6",
            "dst-jpg_e35_s320x320_tt6", "c0.512.3071.3071a_dst-jpg_e35_s1080x1080_tt6", "c0.5.6.7a_dst-jpg_e35_s150x150_tt6")
        val item = InstagramParser.post(
            parseJsonObject(
                """{"code":"A","user":{"username":"u"},"original_width":3000,"original_height":4000,"image_versions2":{"candidates":[
                ${urls.joinToString { """{"url":"https://c/1.jpg?stp=$it"}""" }}]}}""",
            ),
        )!!.items.single()
        assertEquals(listOf(3000 to 4000, 1080 to 1440, 720 to 960, 320 to 426), item.variants.map { it.width to it.height })
        assertEquals(720, item.pick(Quality.HD720, false)!!.width)
        assertTrue("_p320x320" in item.thumbnailUrl!!)
        assertTrue("for the whole width of the screen", "_p720x720" in item.posterUrl!!)
    }

    /** What the page receives while it is scrolled: several objects, one per line. */
    @Test fun instagramScrolledList() {
        fun body(more: Boolean) = """{"label":"first"}
            {"data":{"${InstagramParser.POST_LISTS[0]}":{"edges":[{"node":{"code":"A","user":{"username":"u"},
            "image_versions2":{"candidates":[{"url":"https://c/1.jpg","width":1080,"height":1080}]}}}],"page_info":{"has_next_page":$more}}}}"""
            .replace(",\n", ",")
        val page = InstagramParser.listPage(body(true), InstagramParser.POST_LISTS, "u")!!
        assertEquals("A" to InstagramParser.SCROLL, page.posts.single().id to page.nextCursor)
        assertNull(InstagramParser.listPage(body(false), InstagramParser.POST_LISTS, "u")!!.nextCursor)
        assertNull(InstagramParser.listPage("<html>", InstagramParser.POST_LISTS, "u"))

        // Reels come with a cover only: still a video, whose address the download looks up.
        val reel = InstagramParser.listPage(
            """{"data":{"fetch__XDTUserDict":{"clips_connection":{"edges":[{"node":{"media":{"code":"CXbXbpbrBza","pk":"2727877054286273754",
            "product_type":"clips","image_versions2":{"candidates":[{"url":"https://c/r.jpg","width":640,"height":1136}]}}}}],
            "page_info":{"has_next_page":true}}}}}""".replace("\n", ""),
            InstagramParser.REEL_LISTS, "u",
        )!!.posts.single()
        assertEquals(listOf(MediaType.VIDEO, "https://c/r.jpg", 0), reel.items.single().let { listOf(it.type, it.thumbnailUrl, it.variants.size) })
        assertTrue("the date comes from the id", reel.takenAt in 1_639_000_000..1_640_000_000)
    }

    @Test fun instagramLastPageHasNoCursor() =
        assertNull(InstagramParser.feedPage(parseJsonObject("""{"items":[],"more_available":false,"next_max_id":"x"}"""), "a").nextCursor)

    @Test fun instagramStoriesAndHighlights() {
        val stories = InstagramParser.stories(json("ig_stories.json"), null)
        assertEquals(listOf("501", "502"), stories.map { it.id })
        assertEquals("https://www.instagram.com/stories/demo.user/502/", stories[1].sourceUrl)
        assertEquals(MediaType.VIDEO, stories[1].items.single().type)
        assertEquals("https://www.instagram.com/stories/highlights/77/", InstagramParser.stories(json("ig_stories.json"), "77")[0].sourceUrl)

        val highlights = InstagramParser.highlights(text("ig_highlights.json"))!!
        assertEquals(listOf("17900000000000001", "17900000000000002"), highlights.map { it.id })
        assertEquals(7, highlights[0].count)
    }

    @Test fun tiktokVideo() {
        val post = TikTokParser.videoPage(TikTokParser.scope(TikTokParser.embeddedData(text("tiktok_video.html"))))
        assertEquals("demo_tt", post.username)
        assertEquals(1_700_000_000, post.takenAt)
        assertEquals(listOf("#dance", "#xuhuong"), post.hashtags)
        val variants = post.items.single().variants
        assertEquals(
            listOf("https://cdn.example/720_264.mp4", "https://cdn.example/540.mp4", "https://cdn.example/wm.mp4"), variants.map { it.url },
        )
        assertEquals(listOf(false, false, true), variants.map { it.watermark })
        assertEquals(1_700_000, variants[1].sizeBytes)
        assertNull("the video carries its own sound", post.audio)
    }

    @Test fun tiktokList() {
        val page = TikTokParser.listPage(json("tiktok_list.json"))
        assertEquals(TikTokParser.NEXT, page.nextCursor)
        val (photos, video) = page.posts.also { assertEquals(2, it.size) }
        assertEquals(listOf("https://cdn.example/p1.jpeg", "https://cdn.example/p2.jpeg"), photos.items.map { it.variants.single().url })
        assertEquals("https://cdn.example/photo.mp3", photos.audio!!.variants.single().url)
        assertEquals("https://cdn.example/v2.mp4", video.items.single().variants.single().url)
    }

    /** What TikTok sends when it takes the visitor for a robot. Read as an empty list it said "nothing here" about a full profile. */
    @Test fun tiktokNoAnswerIsNotAnEmptyList() {
        assertEquals(ErrorKind.PARSE, assertThrows(AppException::class.java) { TikTokParser.listPage(null) }.kind)
    }

    @Test fun tiktokProblems() {
        assertNull(TikTokParser.embeddedData("<html>Please wait...</html>"))
        fun kind(scope: String) = assertThrows(AppException::class.java) { TikTokParser.videoPage(scope(scope)) }.kind
        assertEquals(ErrorKind.DELETED, kind("""{"webapp.video-detail":{"statusCode":10204}}"""))
        assertEquals(ErrorKind.PRIVATE, kind("""{"webapp.video-detail":{"statusCode":10216}}"""))
        assertEquals(ErrorKind.PARSE, kind("{}"))
    }

    /** Private stays private for everybody but the account that is logged in. */
    @Test fun tiktokOwnPrivateAccount() {
        fun page(viewer: String) = scope(
            """{"webapp.app-context":{"user":{"uniqueId":"$viewer"}},
            "webapp.user-detail":{"statusCode":0,"userInfo":{"user":{"id":"9","uniqueId":"me","privateAccount":true}}},
            "webapp.video-detail":{"itemInfo":{"itemStruct":{"id":"1","author":{"uniqueId":"me","privateAccount":true},
            "video":{"playAddr":"https://v/1.mp4"}}}}}""",
        )
        assertFalse(TikTokParser.profilePage(page("me")).isPrivate)
        assertEquals("1", TikTokParser.videoPage(page("me")).id)
        listOf("friend", "").forEach { other ->
            assertTrue(TikTokParser.profilePage(page(other)).isPrivate)
            assertEquals(ErrorKind.PRIVATE, assertThrows(AppException::class.java) { TikTokParser.videoPage(page(other)) }.kind)
        }
    }

    @Test fun tiktokFollowedPrivateAccount() {
        fun profile(relation: Int) = TikTokParser.profilePage(
            scope("""{"webapp.user-detail":{"userInfo":{"user":{"id":"9","uniqueId":"a","privateAccount":true,"relation":$relation}}}}"""),
        )
        assertEquals(listOf(true, false, false), (0..2).map { profile(it).isPrivate })
    }

    @Test fun tiktokProfile() {
        val profile = TikTokParser.profilePage(
            scope(
                """{"webapp.user-detail":{"statusCode":0,"userInfo":{"user":{"id":"9","uniqueId":"demo_tt","nickname":"Demo",
                "secUid":"MS4","privateAccount":true},"stats":{"followerCount":5,"videoCount":3}}}}""",
            ),
        )
        assertTrue(profile.isPrivate)
        assertEquals(3, profile.posts)
    }

    @Test fun ytDlpKeepsOnlyCompleteFiles() {
        val target = LinkTarget.Post(Platform.TIKTOK, "1", "demo", "https://www.tiktok.com/@demo/video/1")
        val item = YtDlpParser.post(json("ytdlp.json"), target)!!.items.single()
        assertEquals(listOf("720", "540", "wm").map { "https://cdn.example/$it.mp4" }, item.variants.map { it.url })
        assertEquals(
            mapOf("tt_chain_token" to "abc=="),
            YtDlpParser.cookies("""tt_chain_token="abc=="; Domain=.tiktok.com; Path=/; Secure; Expires=1800000000"""),
        )
    }

    @Test fun junkNeverCrashes() {
        listOf("{}", """{"items":3}""", """{"items":[null,1,"x",[]]}""", """{"data":{"user":[]}}""", """{"itemList":[{"id":1,"author":5}]}""").forEach {
            val json = parseJsonObject(it)
            InstagramParser.profile(json)
            InstagramParser.feedPage(json, "a")
            InstagramParser.reelsTab(it, "a")
            InstagramParser.reels(it, "a")
            InstagramParser.stories(json, null)
            InstagramParser.highlights(it)
            TikTokParser.listPage(json)
        }
        assertNull(parseJsonObject("<html>"))
    }
}
