package com.savegram.app.domain

import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.link.LinkTarget.Handle
import com.savegram.app.domain.link.LinkTarget.Highlight
import com.savegram.app.domain.link.LinkTarget.Post
import com.savegram.app.domain.link.LinkTarget.Profile
import com.savegram.app.domain.link.LinkTarget.ShortLink
import com.savegram.app.domain.link.LinkTarget.Story
import com.savegram.app.domain.model.Platform.FACEBOOK
import com.savegram.app.domain.model.Platform.INSTAGRAM
import com.savegram.app.domain.model.Platform.TIKTOK
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkParserTest {
    private fun check(vararg cases: Pair<String, LinkTarget?>) =
        cases.forEach { (link, expected) -> assertEquals(link, expected, LinkParser.parse(link)) }

    private fun tt(id: String, user: String?) = Post(TIKTOK, id, user, "https://www.tiktok.com/@${user ?: "_"}/video/$id")
    private fun ig(code: String, kind: String = "p", user: String? = null) =
        Post(INSTAGRAM, code, user, "https://www.instagram.com/$kind/$code/")

    @Test fun tiktokPosts() = check(
        "https://www.tiktok.com/@some.user_1/video/7301234567890123456" to tt("7301234567890123456", "some.user_1"),
        "https://www.tiktok.com/@user/photo/7301234567890123456?is_from_webapp=1&sender_device=pc" to tt("7301234567890123456", "user"),
        "https://m.tiktok.com/v/7301234567890123456.html" to tt("7301234567890123456", null),
        "https://www.tiktok.com/embed/v2/7301234567890123456" to tt("7301234567890123456", null),
        "www.tiktok.com/@user/video/7301234567890123456" to tt("7301234567890123456", "user"),
        "https://www.tiktok.com/@/video/7301234567890123456?_r=1" to tt("7301234567890123456", null),
        "https://www.tiktok.com/@/" to null,
    )

    @Test fun tiktokOther() = check(
        "https://vm.tiktok.com/ZMabc123/" to ShortLink(TIKTOK, "https://vm.tiktok.com/ZMabc123/"),
        "https://vt.tiktok.com/ZSabc123/?k=1" to ShortLink(TIKTOK, "https://vt.tiktok.com/ZSabc123/"),
        "https://www.tiktok.com/t/ZTabc123/" to ShortLink(TIKTOK, "https://www.tiktok.com/t/ZTabc123/"),
        "https://www.tiktok.com/@user" to Profile(TIKTOK, "user"),
        "https://www.tiktok.com/@user?lang=vi-VN" to Profile(TIKTOK, "user"),
        "https://www.tiktok.com/@user/story/7301234567890123456" to Story(TIKTOK, "user", "7301234567890123456"),
        "https://www.tiktok.com/@user/live" to null,
        "https://www.tiktok.com/foryou" to null,
    )

    private fun fb(id: String, path: String, user: String? = null) = Post(FACEBOOK, id, user, "https://www.facebook.com/$path")

    @Test fun facebookPosts() = check(
        "https://www.facebook.com/reel/1167305395752889/?s=1" to fb("1167305395752889", "reel/1167305395752889/"),
        "https://m.facebook.com/watch/?v=1167305395752889&ref=sharing" to fb("1167305395752889", "watch/?v=1167305395752889"),
        "https://www.facebook.com/NASA/videos/a-title/1167305395752889/" to fb("1167305395752889", "watch/?v=1167305395752889", "NASA"),
        "https://www.facebook.com/photo.php?fbid=1720325992796103&set=a.41666&type=3" to fb("1720325992796103", "photo/?fbid=1720325992796103"),
        "https://www.facebook.com/NASA/photos/a.416661/1720325992796103" to fb("1720325992796103", "photo/?fbid=1720325992796103", "NASA"),
        "https://www.facebook.com/some.one/posts/pfbid06KXuP67UybqmBGmdSN8n?rdid=x" to
            fb("pfbid06KXuP67UybqmBGmdSN8n", "some.one/posts/pfbid06KXuP67UybqmBGmdSN8n", "some.one"),
        "https://www.facebook.com/permalink.php?story_fbid=171155583700&id=100044561550831" to
            fb("171155583700", "permalink.php?story_fbid=171155583700&id=100044561550831", "100044561550831"),
        "https://www.facebook.com/groups/some.group/permalink/171155583700/" to fb("171155583700", "groups/some.group/posts/171155583700/"),
        "https://www.facebook.com/groups/123456/?multi_permalinks=171155583700&hoisted_section_header_type=x" to fb("171155583700", "groups/123456/posts/171155583700/"),
        "https://www.facebook.com/media/set/?set=pcb.171155583700" to fb("171155583700", "media/set/?set=pcb.171155583700"),
    )

    @Test fun facebookOther() = check(
        "https://www.facebook.com/share/r/1AbCdEfG/?mibextid=x" to ShortLink(FACEBOOK, "https://www.facebook.com/share/r/1AbCdEfG/"),
        "https://fb.watch/abC-12_x/" to ShortLink(FACEBOOK, "https://fb.watch/abC-12_x/"),
        // base64("S:_ISC:750911882449630")
        "https://www.facebook.com/stories/103929181171706/UzpfSVNDOjc1MDkxMTg4MjQ0OTYzMA==/?source=profile_highlight" to
            Story(FACEBOOK, "103929181171706", "750911882449630"),
        "https://www.facebook.com/stories/103929181171706/" to Story(FACEBOOK, "103929181171706", null),
        "https://www.facebook.com/NASA" to Profile(FACEBOOK, "NASA"),
        "https://www.facebook.com/NASA/photos" to Profile(FACEBOOK, "NASA"),
        "https://www.facebook.com/profile.php?id=100044561550831&sk=photos" to Profile(FACEBOOK, "100044561550831"),
        "https://www.facebook.com/people/Some-One/100044561550831/" to Profile(FACEBOOK, "100044561550831"),
        "https://www.facebook.com/marketplace/item/123456/" to null,
        "https://www.facebook.com/groups/some.group/" to null,
        "https://notfacebook.com/NASA" to null,
    )

    @Test fun instagramPosts() = check(
        "https://www.instagram.com/p/C1aB2c3D4e5/" to ig("C1aB2c3D4e5"),
        "https://www.instagram.com/p/C1aB2c3D4e5/?igsh=MzRlODBiNWFlZA==&img_index=2" to ig("C1aB2c3D4e5"),
        "https://www.instagram.com/reel/C1aB2c3D4e5/?utm_source=ig_web_copy_link" to ig("C1aB2c3D4e5", "reel"),
        "https://www.instagram.com/reels/C1aB2c3D4e5/" to ig("C1aB2c3D4e5", "reel"),
        "https://www.instagram.com/tv/C1aB2c3D4e5/" to ig("C1aB2c3D4e5", "tv"),
        "https://www.instagram.com/some.user/reel/C1aB2c3D4e5/" to ig("C1aB2c3D4e5", "reel", "some.user"),
        "https://instagr.am/p/C1aB2c3D4e5" to ig("C1aB2c3D4e5"),
    )

    @Test fun instagramOther() = check(
        "https://www.instagram.com/stories/some.user/3301234567890123456/?igsh=x" to
            Story(INSTAGRAM, "some.user", "3301234567890123456"),
        "https://www.instagram.com/stories/some.user/" to Story(INSTAGRAM, "some.user", null),
        "https://www.instagram.com/stories/highlights/17912345678901234/" to Highlight("17912345678901234"),
        // base64("highlight:17912345678901234")
        "https://www.instagram.com/s/aGlnaGxpZ2h0OjE3OTEyMzQ1Njc4OTAxMjM0?story_media_id=1_2" to Highlight("17912345678901234"),
        "https://www.instagram.com/share/p/BAabc123" to ShortLink(INSTAGRAM, "https://www.instagram.com/share/p/BAabc123"),
        "https://www.instagram.com/some.user?igsh=abc" to Profile(INSTAGRAM, "some.user"),
        "https://www.instagram.com/some.user/reels/" to Profile(INSTAGRAM, "some.user"),
        "https://www.instagram.com/reels/audio/1234567890123456/" to null,
        "https://www.instagram.com/explore/tags/cat/" to null,
        "https://www.instagram.com/accounts/login/" to null,
        "https://www.instagram.com/" to null,
    )

    @Test fun handlesAndForeignLinks() {
        check("@abc" to Handle("abc"), "some.user_1" to Handle("some.user_1"))
        assertNull(LinkParser.parse("https://youtube.com/watch?v=1"))
        assertNull(LinkParser.parse("https://eviltiktok.com/@user/video/7301234567890123456"))
        assertNull(LinkParser.parse("https://tiktok.com.evil.com/@user"))
        assertNull(LinkParser.parse("javascript:alert(1)"))
        assertNull(LinkParser.parse(""))
    }

    @Test fun findsManyLinksInSharedText() {
        val text = """
            Xem video này https://vm.tiktok.com/ZMabc123/ nhé! và https://www.instagram.com/p/C1aB2c3D4e5/.
            @abc
            https://vm.tiktok.com/ZMabc123/
            một dòng chữ bình thường
            https://eviltiktok.com/@user
        """.trimIndent()
        assertEquals(
            listOf("https://vm.tiktok.com/ZMabc123/", "https://www.instagram.com/p/C1aB2c3D4e5/", "@abc"),
            LinkParser.findAll(text),
        )
        assertEquals(2, LinkParser.findLinks(text).size)
        assertEquals(emptyList<String>(), LinkParser.findLinks("xinchao"))
        val lite = "https://vt.tiktok.com/ZSabc/ Bài đăng này được chia sẻ qua TikTok Lite. Tải TikTok Lite: https://www.tiktok.com/tiktoklite"
        assertEquals("the advertisement is not a second link", listOf("https://vt.tiktok.com/ZSabc/"), LinkParser.findAll(lite))
        assertEquals("alone it is still there to be explained", listOf("https://www.tiktok.com/tiktoklite"), LinkParser.findAll("https://www.tiktok.com/tiktoklite"))
    }
}
