package com.savegram.app.data.extractor

import com.savegram.app.domain.model.Highlight
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPage
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.MediaVariant
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.WHOLE_POST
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
            id = user.str("pk") ?: user.str("id") ?: return null, // web pages put another number under "id"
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

    /** The first posts embedded in the profile response. */
    fun embeddedPosts(json: JsonElement?): MediaPage =
        firstPage(json.at("data", "user", "edge_owner_to_timeline_media"), json.str("data", "user", "id"), ::graphPost)

    /** What anybody sees on a profile's web page. [highlights] is null when the page does not list all of them. */
    class ProfilePage(val profile: Profile, val posts: MediaPage, val highlights: List<Highlight>?)

    fun profilePage(html: String?): ProfilePage? {
        val users = blocks(html, "\"xig_user_by_username\"").mapNotNull { block ->
            find(block) { it.at("xig_user_by_username") is JsonObject }?.at("xig_user_by_username")
        }.toList()
        val user = users.find { it.str("username") != null } ?: return null
        val profile = profile(JsonObject(mapOf("user" to user))) ?: return null
        val timeline = users.firstNotNullOfOrNull { it.at("polaris_ordered_timeline_connection") }
        val highlights = user.at("lox_highlights_connection")?.takeIf { !it.bool("page_info", "has_next_page") }
        return ProfilePage(
            profile.copy(posts = POSTS.find(html.orEmpty())?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull() ?: -1),
            firstPage(timeline, profile.id) { preview(it, profile.username) },
            highlights?.list("edges")?.mapNotNull { it.at("node") }?.mapNotNull { node ->
                Highlight(node.str("id") ?: return@mapNotNull null, node.str("title").orEmpty(), node.str("cover_media_cropped_thumbnail_url"), 0)
            },
        )
    }

    /** The feed continues after "media id_user id". */
    private fun firstPage(connection: JsonElement?, userId: String?, read: (JsonElement?) -> MediaPost?): MediaPage {
        val posts = connection.list("edges").mapNotNull { read(it.at("node")) }
        val last = posts.lastOrNull()?.takeIf { connection.bool("page_info", "has_next_page") }
        return MediaPage(posts, last?.let { "${mediaId(it.id)}_$userId" })
    }

    /** A post as listed on the profile page: one small picture and no file addresses, those are looked up on download. */
    private fun preview(node: JsonElement?, username: String): MediaPost? {
        val code = node.str("code") ?: return null
        val album = node.int("media_type") == 8
        val caption = node.str("caption", "text").orEmpty()
        val url = "https://www.instagram.com/${if (node.str("product_type") == "clips") "reel" else "p"}/$code/"
        // The page leaves out the date, but media ids start with it: milliseconds since Instagram's own epoch.
        val takenAt = (((mediaId(code).toLongOrNull() ?: 0) shr 23) + 1_314_220_021_721) / 1000
        val item = MediaItem(
            platform = Platform.INSTAGRAM, postId = code, index = if (album) WHOLE_POST else 0, username = username,
            type = if (node.int("media_type") == 2) MediaType.VIDEO else MediaType.IMAGE, variants = emptyList(),
            sourceUrl = url, thumbnailUrl = node.str("display_uri"), takenAt = takenAt, caption = caption,
            files = if (album) node.int("carousel_media_count").coerceAtLeast(1) else 1,
        )
        return MediaPost(Platform.INSTAGRAM, code, username, "", caption, takenAt, url, listOf(item))
    }

    /** A list the profile page received while it was scrolled. Such answers can hold several JSON objects, one per line. */
    fun timelinePage(body: String, username: String): MediaPage? {
        val list = body.lineSequence().filter { "\"$TIMELINE\"" in it }
            .firstNotNullOfOrNull { line -> parseJsonObject(line)?.let { find(it) { o -> o.at(TIMELINE) is JsonObject } } }
            ?.at(TIMELINE) ?: return null
        return MediaPage(
            list.list("edges").mapNotNull { post(it.at("node"), username) },
            SCROLL.takeIf { list.bool("page_info", "has_next_page") },
        )
    }

    const val TIMELINE = "xdt_api__v1__feed__user_timeline_graphql_connection"

    /** Cursor of lists that continue by scrolling the open page. */
    const val SCROLL = "scroll"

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
        blocks(html, "\"code\":\"$code\"").firstNotNullOfOrNull { block ->
            find(block) { it.str("code") == code && it.str("user", "username") != null && ("image_versions2" in it || "carousel_media" in it) }
        }

    /** The JSON in those scripts of a web page that contain [text]. */
    private fun blocks(html: String?, text: String): Sequence<JsonObject> =
        html.orEmpty().splitToSequence("</script>").filter { text in it }
            .mapNotNull { parseJsonObject(it.substring(it.indexOf('>', it.lastIndexOf("<script")) + 1)) }

    private fun find(node: JsonElement, matches: (JsonObject) -> Boolean): JsonObject? = when (node) {
        is JsonObject -> if (matches(node)) node else node.values.firstNotNullOfOrNull { find(it, matches) }
        is JsonArray -> node.firstNotNullOfOrNull { find(it, matches) }
        else -> null
    }

    fun profileId(html: String?): String? = PROFILE_ID.find(html.orEmpty())?.groupValues?.get(1)

    private val SIZE = Regex("""_([ps])(\d{2,5})x\d""")
    private val POSTS = Regex("""([\d,]+) Posts""")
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
