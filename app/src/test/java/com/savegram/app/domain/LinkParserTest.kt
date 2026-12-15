package com.savegram.app.domain

import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.link.LinkTarget.Handle
import com.savegram.app.domain.link.LinkTarget.Highlight
import com.savegram.app.domain.link.LinkTarget.Post
import com.savegram.app.domain.link.LinkTarget.Profile
import com.savegram.app.domain.link.LinkTarget.ShortLink
import com.savegram.app.domain.link.LinkTarget.Story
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
    }
}
