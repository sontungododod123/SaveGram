package com.savegram.app.data.extractor

import com.savegram.app.domain.model.Highlight
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPage
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.MediaVariant
import com.savegram.app.domain.model.PeoplePage
import com.savegram.app.domain.model.Person
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.WHOLE_POST
import java.math.BigInteger
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Pure JSON-to-model mapping for Instagram. */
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
        val user = json as? JsonObject ?: return null
        return Profile(
            platform = Platform.INSTAGRAM,
            id = user.str("pk") ?: user.str("id") ?: return null, // web pages put another number under "id"
            username = user.str("username") ?: return null,
            fullName = user.str("full_name").orEmpty(),
            bio = user.str("biography").orEmpty(),
            avatarUrl = avatarUrl(user) ?: user.str("profile_pic_url"),
            posts = user.long("media_count"),
            followers = user.long("follower_count"),
            following = user.long("following_count"),
            isPrivate = user.bool("is_private"),
        )
    }

    /** What anybody sees on a profile's web page. [highlights] is null when the page leaves them out. */
    class ProfilePage(val profile: Profile, val posts: MediaPage, val highlights: List<Highlight>?)

    fun profilePage(html: String?): ProfilePage? {
        val users = users(html)
        val user = users.find { it.str("username") != null } ?: return null
        val profile = profile(user) ?: return null
        val timeline = users.firstNotNullOfOrNull { it.at("polaris_ordered_timeline_connection") }
        val highlights = user.at("lox_highlights_connection")
        return ProfilePage(
            profile.copy(posts = POSTS.find(html.orEmpty())?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull() ?: -1),
            firstPage(timeline, profile.id) { preview(it, profile.username) },
            highlights?.list("edges")?.mapNotNull { it.at("node") }?.mapNotNull { node ->
                Highlight(node.str("id") ?: return@mapNotNull null, node.str("title").orEmpty(), node.str("cover_media_cropped_thumbnail_url"), 0)
            },
        )
    }

    /** The page splits a profile over several answers, each with some of its fields. */
    private fun users(html: String?): List<JsonElement> = blocks(html, "\"xig_user_by_username\"").mapNotNull { block ->
        find(block) { it.at("xig_user_by_username") is JsonObject }?.at("xig_user_by_username")
    }.toList()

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
        val takenAt = date(mediaId(code))
        val item = MediaItem(
            platform = Platform.INSTAGRAM, postId = code, index = if (album) WHOLE_POST else 0, username = username,
            type = if (isVideo(node) || node.str("__typename") == "XIGPolarisVideoMedia") MediaType.VIDEO else MediaType.IMAGE, variants = emptyList(),
            sourceUrl = url, thumbnailUrl = node.str("display_uri"), takenAt = takenAt, caption = caption,
            files = if (album) node.int("carousel_media_count").coerceAtLeast(1) else 1,
        )
        return MediaPost(Platform.INSTAGRAM, code, username, "", caption, takenAt, url, listOf(item))
    }

    private fun isVideo(json: JsonElement?) = json.int("media_type") == 2 || json.str("product_type") == "clips"

    /** Some lists leave out the date, but media ids start with it: milliseconds since Instagram's own epoch. */
    private fun date(mediaId: String?): Long =
        mediaId?.toLongOrNull()?.let { ((it shr 23) + 1_314_220_021_721) / 1000 } ?: 0

    /** A list the profile page received while it was scrolled, with whole posts or, for reels, with little more than a cover. */
    fun listPage(body: String, keys: List<String>, username: String): MediaPage? {
        val list = received(body, keys) ?: return null
        return MediaPage(
            list.list("edges").mapNotNull { edge ->
                val node = edge.at("node").let { it.at("media") ?: it }
                post(node, username) ?: preview(node, username)
            },
            SCROLL.takeIf { list.bool("page_info", "has_next_page") },
        )
    }

    /** The object under one of [keys]. Answers can hold several JSON objects, one per line. */
    private fun received(body: String, keys: List<String>): JsonObject? =
        body.lineSequence().filter { line -> keys.any { "\"$it\"" in line } }.mapNotNull(::parseJsonObject)
            .firstNotNullOfOrNull { block -> find(block) { o -> keys.any { o.at(it) is JsonObject } } }
            ?.let { o -> keys.firstNotNullOf { o.at(it) as? JsonObject } }

    val POST_LISTS = listOf("xdt_api__v1__feed__user_timeline_graphql_connection")
    val REEL_LISTS = listOf("clips_connection", "xdt_api__v1__clips__user__connection_v2")
    val STORY_LISTS = listOf("xdt_api__v1__feed__reels_media", "xdt_api__v1__feed__reels_media__connection")
    val HIGHLIGHT_LISTS = listOf("highlights")
    val MEMBER = listOf("hd_profile_pic_url_info")

    /** The home page. Marks of what is in there instead of names of lists, as those are only known from other pages. */
    val HOME_LISTS = listOf("image_versions2")
    val TRAY = listOf("xdt_api__v1__feed__reels_tray", "\"reel_type\":")

    /** What else on the home page holds pictures: advertisements, suggestions, stories and the parts of an album. */
    private val NOT_POSTS = setOf("ad", "explore_story", "suggested_users", "items", "tray", "reels_media", "carousel_media")

    /** The posts of the home page in their order. */
    fun timeline(body: String): List<MediaPost> {
        val found = mutableListOf<MediaPost>()
        fun look(node: JsonElement?) {
            when (node) {
                is JsonObject ->
                    if (node.str("code") != null && node.str("user", "username") != null && ("image_versions2" in node || "carousel_media" in node)) {
                        if (node.str("ad_id") == null) post(node)?.let { found += it.copy(avatarUrl = node.str("user", "profile_pic_url")) }
                    } else node.forEach { (key, value) -> if (key !in NOT_POSTS) look(value) }
                is JsonArray -> node.forEach(::look)
                else -> Unit
            }
        }
        answers(body).forEach(::look)
        return found.distinctBy { it.id }
    }

    /** Those with a story. Null when [body] does not have the list. */
    fun tray(body: String): List<Person>? {
        val reels = answers(body).flatMap(::walk).filter { it.str("latest_reel_media") != null && it.str("user", "username") != null }.toList()
        if (reels.isEmpty() && "\"tray\"" !in body) return null
        return reels.mapNotNull { reel ->
            person(reel.at("user"))?.copy(storyAt = reel.long("latest_reel_media"), watchedAt = reel.long("seen"), storyIds = reel.list("media_ids").mapNotNull { (it as? JsonPrimitive)?.contentOrNull })
        }.filter { it.storyAt > 0 }.distinctBy { it.id }
    }

    fun people(json: JsonElement?): PeoplePage? = (json.at("users") as? JsonArray)?.let { PeoplePage(it.mapNotNull(::person), json.str("next_max_id")) }

    private fun person(user: JsonElement?): Person? {
        val name = user.str("username") ?: return null
        return Person(user.str("pk") ?: user.str("id") ?: name, name, user.str("full_name").orEmpty(), user.str("profile_pic_url"), user.bool("is_private"))
    }

    /** The JSON in [body], which is an answer, several of them one per line, or a data block of a page. */
    private fun answers(body: String): Sequence<JsonObject> =
        parseJsonObject(body)?.let { sequenceOf(it) } ?: body.lineSequence().mapNotNull { parseJsonObject(it.removePrefix("for (;;);")) }

    /** Everybody's stories on a story page: it brings those along that a swipe would lead to. */
    fun reelsByUser(page: String): Map<String, List<MediaPost>> =
        reels(page).orEmpty().groupBy { it.username }.filterValues { it.isNotEmpty() }

    /** Cursor of lists that continue by scrolling the open page. */
    const val SCROLL = "scroll"

    fun avatarUrl(json: JsonElement?): String? =
        json.str("hd_profile_pic_url_info", "url") ?: json.list("hd_profile_pic_versions").maxByOrNull { it.long("width") }.str("url")

    /** The user [username] as the logged-in profile page describes them; the same page may also describe the viewer. */
    fun member(page: String, username: String): JsonObject? = objects(page, MEMBER[0]).firstNotNullOfOrNull { block ->
        find(block) { it.str("username").equals(username, ignoreCase = true) && it.at(MEMBER[0]) is JsonObject }
    }

    /** Name of the logged-in user [userId] on any page of the site. */
    fun viewer(page: String, userId: String): String? = objects(page, userId).firstNotNullOfOrNull { block ->
        find(block) { userId in listOf(it.str("id"), it.str("pk")) && it.str("username") != null }
    }.str("username")

    fun feedPage(json: JsonElement?, username: String): MediaPage = MediaPage(
        posts = json.list("items").mapNotNull { post(it, username) },
        nextCursor = json.str("next_max_id")?.takeIf { json.bool("more_available") },
    )

    /** The first reels on the public Reels tab of a profile. */
    fun reelsTab(html: String?, username: String): MediaPage? {
        val list = users(html).firstNotNullOfOrNull { it.at("polaris_clips_connection") } ?: return null
        return firstPage(list, null) { preview(it, username) }.let { page -> page.copy(nextCursor = page.nextCursor?.let { SCROLL }) }
    }

    /** The row of highlights as the logged-in profile page receives it. */
    fun highlights(body: String): List<Highlight>? = received(body, HIGHLIGHT_LISTS)?.list("edges")?.mapNotNull { edge ->
        val node = edge.at("node")
        Highlight(
            id = node.str("id")?.substringAfter("highlight:") ?: return@mapNotNull null,
            title = node.str("title").orEmpty(),
            coverUrl = node.str("cover_media", "cropped_image_version", "url") ?: node.str("cover_media", "full_image_version", "url"),
            count = node.int("media_count"),
        )
    }

    /** The stories of [username], or the content of a highlight, from their web page. Null when the page holds neither. */
    fun reels(page: String, username: String = "", highlightId: String? = null): List<MediaPost>? {
        // The same answer may bring the neighbours along that a swipe would lead to.
        fun wanted(reel: JsonElement) =
            if (highlightId != null) reel.str("id")?.substringAfter("highlight:") == highlightId
            else username.isEmpty() || reel.str("user", "username")?.equals(username, ignoreCase = true) ?: true
        val lists = objects(page, STORY_LISTS[0])
            .mapNotNull { block -> find(block) { o -> STORY_LISTS.any { o.at(it) is JsonObject } } }.toList().ifEmpty { return null }
        val reels = lists.flatMap { list -> list.list(STORY_LISTS[0], "reels_media") + list.list(STORY_LISTS[1], "edges").mapNotNull { it.at("node") } }
        return stories(JsonObject(mapOf("reels_media" to JsonArray(reels.filter(::wanted)))), highlightId, username).distinctBy { it.id }
    }

    /** Stories and highlights share one shape; every story becomes its own post. [highlightId] is null for stories. */
    fun stories(json: JsonElement?, highlightId: String?, username: String = ""): List<MediaPost> {
        val reels = json.list("reels_media").ifEmpty {
            (json.at("reels") as? JsonObject)?.values?.toList().orEmpty()
        }
        return reels.flatMap { reel ->
            val owner = reel.str("user", "username") ?: username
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

    private val SIZE = Regex("""_([ps])(\d{2,5})x\d""")
    private val POSTS = Regex("""([\d,]+) Posts""")

    /** Whether the logged-in person follows [user], or null when the answer leaves that out. */
    fun follows(user: JsonElement?): Boolean? = user.str("friendship_status", "following")?.toBooleanStrictOrNull()

    fun isPrivate(json: JsonElement?) = json.bool("user", "is_private") || json.bool("owner", "is_private")

    private fun build(json: JsonElement?, parts: List<JsonElement>, id: String, user: String, url: String): MediaPost? {
        val caption = json.str("caption", "text").orEmpty()
        val takenAt = json.long("taken_at").takeIf { it > 0 } ?: date(json.str("pk"))
        val items = parts.mapIndexedNotNull { index, part ->
            val images = part.list("image_versions2", "candidates").mapNotNull { image(it, part) }.sortedByDescending { it.width }
            val videos = part.list("video_versions").mapNotNull(::variant).distinctBy { it.url }.sortedByDescending { it.width }
            // A video listed without its address is looked up on download; its cover must not be taken for a photo.
            val video = videos.isNotEmpty() || isVideo(part)
            MediaItem(
                platform = Platform.INSTAGRAM, postId = id, index = index, username = user,
                type = if (video) MediaType.VIDEO else MediaType.IMAGE,
                variants = if (video) videos else images.ifEmpty { return@mapIndexedNotNull null },
                sourceUrl = url, thumbnailUrl = thumbnail(images), posterUrl = thumbnail(images, 640), durationSec = part.int("video_duration"),
                takenAt = takenAt, caption = caption,
            )
        }
        if (items.isEmpty()) return null
        return MediaPost(Platform.INSTAGRAM, id, user, json.str("user", "full_name").orEmpty(), caption, takenAt, url, items, popularity = json.long("like_count").coerceAtLeast(0))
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

    /** 320 is big enough for a three-column grid and small enough to scroll smoothly. */
    private fun thumbnail(images: List<MediaVariant>, width: Int = 320): String? =
        (images.lastOrNull { it.width >= width } ?: images.firstOrNull())?.url
}
