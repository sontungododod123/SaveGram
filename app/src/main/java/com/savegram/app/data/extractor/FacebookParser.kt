package com.savegram.app.data.extractor

import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.Highlight
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPage
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.MediaVariant
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Pure page-to-model mapping for Facebook, whose pages carry their data as JSON in script elements. */
internal object FacebookParser {
    /** Names of the lists on the Photos, Videos and Reels tabs of a profile. */
    val LISTS = listOf("pageItems", "all_videos", "aggregated_fb_shorts")
    const val STORIES = "unified_stories"

    private val VIDEO_LINK = Regex("""facebook\.com/(?:(reel)/|watch/?\?v=|[^/]+/videos/(?:[^/]+/)?)(\d{5,25})""")
    private val USER_ID = Regex(""""userID":"(\d+)"""")
    private val VIEWER = Regex(""""NAME":("(?:[^"\\]|\\.)+")""")
    private val COUNT = Regex("""([\d.,]+)\s*(K|M|B|nghìn|triệu|tỷ)?""", RegexOption.IGNORE_CASE)

    /** Shown for content that is gone as well as for content this visitor may not see. Every page names this component, only such a page uses it. */
    fun isMissing(html: String) = """"resource":{"__dr":"CometErrorRoot.react"}""" in html

    /** Name of the person who is logged in, from any page. */
    fun viewer(html: String?): String? =
        VIEWER.find(html.orEmpty())?.let { parseJsonObject("""{"n":${it.groupValues[1]}}""").str("n") }

    /** [photoId] is the picture behind the avatar. */
    class ProfilePage(val profile: Profile, val photoId: String?, val photos: MediaPage?)

    fun profilePage(html: String?): ProfilePage? {
        val user = blocks(html, "\"profile_header_renderer\"").flatMap(::walk)
            .firstNotNullOfOrNull { it.at("profile_header_renderer", "user") as? JsonObject } ?: return null
        // Some people get a scrambled id there; the page names the plain one elsewhere.
        val id = user.str("id")?.takeIf { !it.startsWith("pfbid") } ?: USER_ID.find(html.orEmpty())?.groupValues?.get(1) ?: return null
        val username = vanity(user.str("url")) ?: id
        val counts = walk(user.at("profile_social_context")).toList()
        return ProfilePage(
            Profile(
                platform = Platform.FACEBOOK, id = id, username = username, fullName = user.str("name").orEmpty(), bio = "",
                avatarUrl = user.str("profilePicLarge", "uri") ?: user.str("profilePicMedium", "uri"),
                posts = -1, followers = count(counts, "/followers"), following = count(counts, "/following"), isPrivate = false,
                secUid = user.list("story_bucket", "nodes").firstOrNull().str("id"),
            ),
            user.str("profilePhoto", "id"),
            list(html.orEmpty(), "photos", username),
        )
    }

    private fun count(context: List<JsonObject>, link: String): Long {
        val text = context.find { link in it.str("uri").orEmpty() }.str("text", "text") ?: return -1
        val (number, unit) = COUNT.find(text)?.destructured ?: return -1
        val factor = when (unit.lowercase()) {
            "k", "nghìn" -> 1e3
            "m", "triệu" -> 1e6
            "b", "tỷ" -> 1e9
            else -> return number.filter(Char::isDigit).toLongOrNull() ?: -1
        }
        return number.replace(',', '.').toDoubleOrNull()?.let { (it * factor).toLong() } ?: -1
    }

    /** The name in a profile's address, or the number where there is none. */
    private fun vanity(url: String?) = (url?.let(LinkParser::parse) as? LinkTarget.Profile)?.username

    /** A list from a tab's page or from what it received while scrolling. [tab] comes back as the cursor of the next page. */
    fun list(body: String, tab: String, username: String): MediaPage? {
        val list = LISTS.firstNotNullOfOrNull { key ->
            objects(body, key).flatMap(::walk).firstNotNullOfOrNull { o -> o.at(key)?.takeIf { it.at("edges") is JsonArray } }
        } ?: return null
        return MediaPage(
            list.list("edges").mapNotNull { card(it.at("node"), username) }.distinctBy { it.id },
            tab.takeIf { list.bool("page_info", "has_next_page") },
        )
    }

    /** Photos are listed with their file, videos with little more than a cover: their files are looked up on download. */
    private fun card(node: JsonElement?, username: String): MediaPost? {
        val link = walk(node).flatMap { it.values }.mapNotNull { it.str() }.firstNotNullOfOrNull(VIDEO_LINK::find)
        if (link != null) {
            val (reel, id) = link.destructured
            val url = "https://www.facebook.com/" + if (reel.isEmpty()) "watch/?v=$id" else "reel/$id/"
            val cover = walk(node).firstNotNullOfOrNull(::cover)
            val seconds = walk(node).map { it.int("playable_duration_in_ms") }.firstOrNull { it > 0 } ?: 0
            return post(id, username, "", "", 0, url, listOf(Media(MediaType.VIDEO, emptyList(), cover, seconds / 1000)))
        }
        val photo = walk(node).firstOrNull { it.str("__typename") == "Photo" && it.str("id") != null } ?: return null
        val media = media(photo) ?: return null
        val id = photo.str("id")!!
        return post(id, username, "", "", 0, "https://www.facebook.com/photo/?fbid=$id", listOf(media.copy(thumbnail = cover(node) ?: media.thumbnail)))
    }

    private fun cover(node: JsonElement?): String? =
        listOf("thumbnailImage", "image", "previewImage").firstNotNullOfOrNull { node.str(it, "uri") } ?: node.str("preferred_thumbnail", "image", "uri")

    private data class Media(val type: MediaType, val variants: List<MediaVariant>, val thumbnail: String?, val seconds: Int = 0)

    /** A "Photo" or "Video" object. Only ready-made video files are used: larger sizes come without sound. */
    private fun media(json: JsonElement?): Media? = when (json.str("__typename")) {
        "Photo" -> {
            val sizes = listOf("viewer_image", "photo_image", "full_image", "image").mapNotNull { json.at(it) }
                .mapNotNull { size -> size.str("uri")?.let { MediaVariant(it, size.int("width"), size.int("height")) } }
                .distinctBy { it.url }.sortedByDescending { it.width }
            sizes.ifEmpty { null }?.let { Media(MediaType.IMAGE, it, it.last().url) }
        }
        "Video" -> video(json)
        else -> null
    }

    private fun video(json: JsonElement?): Media {
        val files = json.at("videoDeliveryLegacyFields") ?: json
        val ready = json.list("videoDeliveryResponseFragment", "videoDeliveryResponseResult", "progressive_urls")
        fun url(quality: String, vararg names: String) = names.firstNotNullOfOrNull { files.str(it) }
            ?: ready.find { it.str("metadata", "quality") == quality }.str("progressive_url")
        val width = json.long("width")
        val height = json.long("height")
        // The page gives the size of the original. The files are 720 and 360 pixels on the short side.
        fun variant(url: String?, short: Int): MediaVariant? = when {
            url == null -> null
            width <= 0 || height <= 0 -> MediaVariant(url)
            width < height -> MediaVariant(url, short, (short * height / width).toInt())
            else -> MediaVariant(url, (short * width / height).toInt(), short)
        }
        return Media(
            MediaType.VIDEO,
            listOfNotNull(
                variant(url("HD", "browser_native_hd_url", "playable_url_quality_hd"), 720),
                variant(url("SD", "browser_native_sd_url", "playable_url"), 360),
            ).distinctBy { it.url },
            cover(json), (json.int("playable_duration_in_ms") / 1000).takeIf { it > 0 } ?: json.int("length_in_second"),
        )
    }

    private fun post(
        id: String, username: String, name: String, caption: String, takenAt: Long, url: String, media: List<Media>,
    ) = MediaPost(
        Platform.FACEBOOK, id, username, name, caption, takenAt, url,
        media.mapIndexed { index, m ->
            MediaItem(Platform.FACEBOOK, id, index, username, m.type, m.variants, url, m.thumbnail, m.seconds, takenAt, caption)
        },
    )

    /** [album] holds the rest when the page shows only the first few of [count] files. */
    class Found(val post: MediaPost, val count: Int, val album: String?)

    /** The photo, video or post that [target] points at, from its own page. */
    fun post(html: String?, target: LinkTarget.Post): Found? {
        val page = blocks(html, "\"__typename\"").toList()
        return single(page, target) ?: feedPost(page, target)
    }

    private fun single(page: List<JsonObject>, target: LinkTarget.Post): Found? {
        val (block, json) = page.asSequence().flatMap { block -> walk(block).filter { it.str("id") == target.id }.map { block to it } }
            .mapNotNull { (block, json) ->
                // Reels leave the type out.
                val media = if (json.str("__typename") == "Photo") media(json) else video(json)
                media?.takeIf { it.variants.isNotEmpty() }?.let { Triple(block, json, it) }
            }
            .maxByOrNull { it.third.variants.first().width }?.let { it.first to (it.second to it.third) } ?: return null
        val (source, media) = json
        // Other pictures and videos on the page belong to other stories, so the one in the same block is asked first.
        val nearby = sequenceOf(source).flatMap(::walk) + walk(block) + page.asSequence().flatMap(::walk)
        val owner = source.str("owner", "id")
        val people = nearby.filter { it.str("name") != null && (owner == null || it.str("id") == owner) && "url" in it }.firstOrNull()
            ?: nearby.firstOrNull { owner != null && it.str("id") == owner && it.str("name") != null }
        return Found(
            post(
                target.id, vanity(people.str("url")) ?: target.username ?: owner ?: "facebook", people.str("name").orEmpty(),
                caption(nearby), date(nearby), target.url, listOf(media),
            ),
            1, null,
        )
    }

    private fun feedPost(page: List<JsonObject>, target: LinkTarget.Post): Found? {
        val story = page.asSequence().flatMap(::walk).firstNotNullOfOrNull { o ->
            listOf("node_v2", "node").firstNotNullOfOrNull { key -> o.at(key)?.takeIf { it.at("comet_sections") != null || it.at("attachments") != null } }
        } ?: return null
        // Comments can have pictures too, so only these two places are searched.
        val attachment = sequenceOf(story.at("attachments"), story.at("comet_sections", "content")).flatMap(::walk)
            .mapNotNull { it.at("attachment") }
            .firstOrNull { it.list("all_subattachments", "nodes").isNotEmpty() || media(it.at("media")) != null } ?: return null
        val several = attachment.list("all_subattachments", "nodes")
        val media = several.map { it.at("media") }.ifEmpty { listOf(attachment.at("media")) }.mapNotNull(::media)
        val actor = walk(story).firstNotNullOfOrNull { o -> o.list("actors").firstOrNull()?.takeIf { it.str("name") != null && it.str("url") != null } }
            ?: story.list("actors").firstOrNull()
        val post = post(
            story.str("post_id") ?: target.id, vanity(actor.str("url")) ?: target.username ?: actor.str("id") ?: "facebook",
            actor.str("name").orEmpty(), caption(walk(story)), date(walk(story)), target.url, media,
        )
        return Found(post, maxOf(attachment.int("all_subattachments", "count"), media.size), attachment.str("mediaset_token"))
    }

    /** Headings have messages as well; those of stories are told apart by the id, base64 of "S:". */
    private fun caption(objects: Sequence<JsonObject>) =
        objects.firstOrNull { it.str("message", "text") != null && it.str("id").orEmpty().startsWith("Uzp") }.str("message", "text").orEmpty()

    private fun date(objects: Sequence<JsonObject>): Long =
        objects.flatMap { o -> sequenceOf("creation_time", "publish_time", "created_time").map { o.long(it) } }.firstOrNull { it > 0 } ?: 0

    /** Links to everything on an album page. */
    fun album(html: String?): List<String> = blocks(html, "\"album\"").flatMap(::walk).mapNotNull { it.at("album", "media") }.firstOrNull()
        .list("edges").mapNotNull { it.at("node") }.mapNotNull { node ->
            node.str("id")?.let { if (node.str("__typename") == "Video") "https://www.facebook.com/watch/?v=$it" else "https://www.facebook.com/photo/?fbid=$it" }
        }

    /** Adds [more] to the files of [post], which keep their place. */
    fun extend(post: MediaPost, more: List<MediaPost>) = post.copy(
        items = (post.items + more.flatMap { it.items }).mapIndexed { index, item ->
            item.copy(postId = post.id, index = index, username = post.username, sourceUrl = post.sourceUrl, takenAt = post.takenAt, caption = post.caption)
        },
    )

    /** The stories of the tray [bucket], which is what highlights are as well; null when [page] holds no stories at all. */
    fun stories(page: String, bucket: String, username: String?): List<MediaPost>? {
        val trays = objects(page, STORIES).flatMap(::walk).filter { it.at(STORIES, "edges") is JsonArray }.toList().ifEmpty { return null }
        // The page also loads the trays of other people, to go on with them.
        val tray = trays.filter { it.str("id") == bucket }.maxByOrNull { it.list(STORIES, "edges").size } ?: return emptyList()
        val owner = walk(tray).mapNotNull { it.at("story_bucket_owner") ?: it.at("owner") }.firstOrNull { it.str("name") != null }
        val user = username ?: vanity(owner.str("url")) ?: owner.str("id") ?: bucket
        return tray.list(STORIES, "edges").mapNotNull { edge ->
            val node = edge.at("node")
            val raw = node.str("id") ?: return@mapNotNull null
            val media = walk(node.at("attachments")).mapNotNull(::media).firstOrNull { it.variants.isNotEmpty() } ?: return@mapNotNull null
            post(
                LinkParser.facebookStoryId(raw) ?: raw, user, owner.str("name").orEmpty(), "", date(walk(node)),
                "https://www.facebook.com/stories/$bucket/$raw/", listOf(media),
            )
        }
    }

    fun highlights(json: String?): List<Highlight> = json?.let(::parseJsonObject).list("list").mapNotNull {
        Highlight(it.str("id") ?: return@mapNotNull null, it.str("title").orEmpty().lines().first(), it.str("cover"), 0)
    }
}
