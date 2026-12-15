package com.savegram.app.data.extractor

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
import java.math.BigInteger

/** Pure JSON-to-model mapping for Instagram. Handles the REST shape ("items") and the older GraphQL shape ("edges"). */
internal object InstagramParser {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    /** Post codes are the numeric media id in base 64; codes of private posts carry a 28-character key at the end. */
    fun mediaId(code: String): String {
        val id = if (code.length > 28) code.dropLast(28) else code
        return id.fold(BigInteger.ZERO) { acc, c ->
            acc.shiftLeft(6) + BigInteger.valueOf(ALPHABET.indexOf(c).coerceAtLeast(0).toLong())
        }.toString()
    }

    fun profile(json: JsonElement?): Profile? {
        val user = json.at("data", "user") ?: json.at("user") ?: return null
        return Profile(
            platform = Platform.INSTAGRAM,
            id = user.str("id") ?: user.str("pk") ?: return null,
            username = user.str("username") ?: return null,
            fullName = user.str("full_name").orEmpty(),
            bio = user.str("biography").orEmpty(),
            avatarUrl = user.str("profile_pic_url_hd") ?: user.str("profile_pic_url"),
            posts = user.long("edge_owner_to_timeline_media", "count") + user.long("media_count"),
            followers = user.long("edge_followed_by", "count") + user.long("follower_count"),
            following = user.long("edge_follow", "count") + user.long("following_count"),
            isPrivate = user.bool("is_private"),
        )
    }

    /** The first posts embedded in the profile response, the only list available without an account. */
    fun embeddedPosts(json: JsonElement?): List<MediaPost> =
        json.list("data", "user", "edge_owner_to_timeline_media", "edges").mapNotNull { graphPost(it.at("node")) }

    fun avatarUrl(json: JsonElement?): String? =
        json.str("user", "hd_profile_pic_url_info", "url")
            ?: json.list("user", "hd_profile_pic_versions").maxByOrNull { it.long("width") }.str("url")
            ?: json.str("user", "profile_pic_url")

    fun feedPage(json: JsonElement?, username: String): MediaPage = MediaPage(
        posts = json.list("items").mapNotNull { post(it, username) },
        nextCursor = json.str("next_max_id")?.takeIf { json.bool("more_available") },
    )

    fun reelsPage(json: JsonElement?, username: String): MediaPage = MediaPage(
        posts = json.list("items").mapNotNull { post(it.at("media"), username) },
        nextCursor = json.str("paging_info", "max_id")?.takeIf { json.bool("paging_info", "more_available") },
    )

    fun highlights(json: JsonElement?): List<Highlight> = json.list("tray").mapNotNull { item ->
        Highlight(
            id = item.str("id")?.substringAfter("highlight:") ?: return@mapNotNull null,
            title = item.str("title").orEmpty(),
            coverUrl = item.str("cover_media", "cropped_image_version", "url")
                ?: item.str("cover_media", "full_image_version", "url"),
            count = item.int("media_count"),
        )
    }

    /** Stories and highlights share one shape; every story becomes its own post. [highlightId] is null for stories. */
    fun stories(json: JsonElement?, highlightId: String?): List<MediaPost> {
        val reels = json.list("reels_media").ifEmpty {
            (json.at("reels") as? JsonObject)?.values?.toList().orEmpty()
        }
        return reels.flatMap { reel ->
            val owner = reel.str("user", "username").orEmpty()
            reel.list("items").mapNotNull { item ->
                val id = item.str("pk") ?: item.str("id")?.substringBefore('_') ?: return@mapNotNull null
                val user = item.str("user", "username") ?: owner.ifEmpty { return@mapNotNull null }
                val url = if (highlightId != null) "https://www.instagram.com/stories/highlights/$highlightId/"
                    else "https://www.instagram.com/stories/$user/$id/"
                build(item, listOf(item), id, user, url)
            }
        }
    }

    /** One entry of "items": a photo, a video or a carousel. */
    fun post(json: JsonElement?, fallbackUser: String = ""): MediaPost? {
        val code = json.str("code") ?: return null
        val user = json.str("user", "username") ?: fallbackUser.ifEmpty { return null }
        val kind = if (json.str("product_type") == "clips") "reel" else "p"
        return build(json, json.list("carousel_media").ifEmpty { listOf(json!!) }, code, user, "https://www.instagram.com/$kind/$code/")
    }

    /** Finds a post in the data blocks of its web page by its code, since the names around it change with every redesign. */
    fun embeddedPost(html: String?, code: String): JsonElement? =
        html.orEmpty().splitToSequence("</script>").filter { "\"code\":\"$code\"" in it }
            .mapNotNull { parseJsonObject(it.substring(it.indexOf('>', it.lastIndexOf("<script")) + 1)) }
            .firstNotNullOfOrNull { block ->
                find(block) { it.str("code") == code && it.str("user", "username") != null && ("image_versions2" in it || "carousel_media" in it) }
            }

    private fun find(node: JsonElement, matches: (JsonObject) -> Boolean): JsonObject? = when (node) {
        is JsonObject -> if (matches(node)) node else node.values.firstNotNullOfOrNull { find(it, matches) }
        is JsonArray -> node.firstNotNullOfOrNull { find(it, matches) }
        else -> null
    }

    fun profileId(html: String?): String? = PROFILE_ID.find(html.orEmpty())?.groupValues?.get(1)

    private val SIZE = Regex("""_([ps])(\d{2,5})x\d""")
    private val PROFILE_ID = Regex(""""profile_id":"(\d+)"""")

    fun isPrivate(json: JsonElement?) = json.bool("user", "is_private") || json.bool("owner", "is_private")

    private fun build(json: JsonElement?, parts: List<JsonElement>, id: String, user: String, url: String): MediaPost? {
        val caption = json.str("caption", "text").orEmpty()
        val takenAt = json.long("taken_at")
        val items = parts.mapIndexedNotNull { index, part ->
            val images = part.list("image_versions2", "candidates").mapNotNull { image(it, part) }.sortedByDescending { it.width }
            val videos = part.list("video_versions").mapNotNull(::variant).distinctBy { it.url }.sortedByDescending { it.width }
            MediaItem(
                platform = Platform.INSTAGRAM, postId = id, index = index, username = user,
                type = if (videos.isNotEmpty()) MediaType.VIDEO else MediaType.IMAGE,
                variants = videos.ifEmpty { images }.ifEmpty { return@mapIndexedNotNull null },
                sourceUrl = url, thumbnailUrl = thumbnail(images), durationSec = part.int("video_duration"),
                takenAt = takenAt, caption = caption,
            )
        }
        if (items.isEmpty()) return null
        return MediaPost(Platform.INSTAGRAM, id, user, json.str("user", "full_name").orEmpty(), caption, takenAt, url, items)
    }

    /**
     * Web pages list images without sizes. Their address tells: "_p720x720" is 720 wide, no size is the original. The rest,
     * square crops ("stp=c") and "_s" duplicates, is of no use.
     */
    private fun image(json: JsonElement, part: JsonElement): MediaVariant? {
        val listed = variant(json)?.takeIf { it.width == 0 } ?: return variant(json)
        val size = SIZE.find(listed.url)?.groupValues
        if (size?.get(1) == "s" || "stp=c" in listed.url) return null
        val fullWidth = part.int("original_width")
        val width = size?.get(2)?.toInt() ?: fullWidth
        return listed.copy(width = width, height = if (fullWidth > 0) width * part.int("original_height") / fullWidth else 0)
    }

    private fun variant(json: JsonElement) =
        json.str("url")?.let { MediaVariant(it, json.int("width"), json.int("height"), json.long("bandwidth")) }

    /** Big enough for a three-column grid, small enough to scroll smoothly. */
    private fun thumbnail(images: List<MediaVariant>): String? =
        (images.lastOrNull { it.width >= 320 } ?: images.firstOrNull())?.url

    /** GraphQL shape: "xdt_shortcode_media" for single posts, "node" inside a profile. */
    fun graphPost(node: JsonElement?): MediaPost? {
        val code = node.str("shortcode") ?: return null
        val user = node.str("owner", "username") ?: return null
        val caption = node.list("edge_media_to_caption", "edges").firstOrNull().str("node", "text").orEmpty()
        val takenAt = node.long("taken_at_timestamp")
        val url = "https://www.instagram.com/${if (node.str("product_type") == "clips") "reel" else "p"}/$code/"
        val parts = node.list("edge_sidecar_to_children", "edges").mapNotNull { it.at("node") }.ifEmpty { listOf(node!!) }
        val items = parts.mapIndexedNotNull { index, part ->
            val width = part.int("dimensions", "width")
            val height = part.int("dimensions", "height")
            val images = (
                part.list("display_resources").mapNotNull { r ->
                    r.str("src")?.let { MediaVariant(it, r.int("config_width"), r.int("config_height")) }
                } + listOfNotNull(part.str("display_url")?.let { MediaVariant(it, width, height) })
                ).distinctBy { it.url }.sortedByDescending { it.width }
            val isVideo = part.bool("is_video")
            val video = part.str("video_url")?.let { MediaVariant(it, width, height) }
            MediaItem(
                platform = Platform.INSTAGRAM, postId = code, index = index, username = user,
                type = if (isVideo) MediaType.VIDEO else MediaType.IMAGE,
                // A video listed without its URL is resolved from the post page when the download starts.
                variants = if (isVideo) listOfNotNull(video) else images.ifEmpty { return@mapIndexedNotNull null },
                sourceUrl = url,
                thumbnailUrl = part.str("thumbnail_src") ?: thumbnail(images),
                durationSec = part.int("video_duration"), takenAt = takenAt, caption = caption,
            )
        }
        if (items.isEmpty()) return null
        return MediaPost(Platform.INSTAGRAM, code, user, node.str("owner", "full_name").orEmpty(), caption, takenAt, url, items)
    }
}
