package com.savegram.app.data.extractor

import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPage
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.MediaVariant
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import kotlinx.serialization.json.JsonElement

/** Pure mapping of the data TikTok embeds in its pages. Video pages and profile lists use the same item shape. */
internal object TikTokParser {
    const val DATA_ELEMENT = "__UNIVERSAL_DATA_FOR_REHYDRATION__"
    private val DATA = Regex("""<script[^>]*id="$DATA_ELEMENT"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)

    /** Null when the page carries no data, which is what TikTok serves while it checks the browser. */
    fun embeddedData(html: String): String? = DATA.find(html)?.groupValues?.get(1)

    fun scope(data: String?): JsonElement? = data?.let(::parseJsonObject).at("__DEFAULT_SCOPE__")

    /** Name of the account the page was opened with, null for guests. */
    fun viewer(scope: JsonElement?): String? = scope.str("webapp.app-context", "user", "uniqueId")?.ifEmpty { null }

    fun videoPage(scope: JsonElement?): MediaPost {
        val detail = scope.at("webapp.video-detail") ?: throw AppException(ErrorKind.PARSE, "no video-detail")
        val item = detail.at("itemInfo", "itemStruct")
        if (item == null) {
            throw AppException(
                when (detail.int("statusCode")) {
                    10216, 10222 -> ErrorKind.PRIVATE
                    10204, 10215, 10231 -> ErrorKind.DELETED
                    0 -> ErrorKind.PARSE
                    else -> ErrorKind.UNKNOWN
                },
                "TikTok status ${detail.int("statusCode")} ${detail.str("statusMsg").orEmpty()}",
            )
        }
        if (item.bool("author", "privateAccount") && item.str("author", "uniqueId") != viewer(scope) && !follows(item.at("author"))) throw AppException(ErrorKind.PRIVATE)
        return post(item) ?: throw AppException(ErrorKind.PARSE, "itemStruct")
    }

    /** "relation" is how the logged-in person stands to [user]: 1 follows, 2 both follow each other. */
    private fun follows(user: JsonElement?) = user.int("relation") in 1..2

    fun profilePage(scope: JsonElement?): Profile {
        val detail = scope.at("webapp.user-detail") ?: throw AppException(ErrorKind.PARSE, "no user-detail")
        val user = detail.at("userInfo", "user")
        val id = user.str("id")
        if (id == null) {
            throw AppException(if (detail.int("statusCode") == 10222) ErrorKind.PRIVATE else ErrorKind.DELETED, "no such user")
        }
        val stats = detail.at("userInfo", "statsV2") ?: detail.at("userInfo", "stats")
        val own = user.str("uniqueId") == viewer(scope)
        return Profile(
            platform = Platform.TIKTOK, id = id, username = user.str("uniqueId").orEmpty(),
            fullName = user.str("nickname").orEmpty(), bio = user.str("signature").orEmpty(),
            avatarUrl = user.str("avatarLarger") ?: user.str("avatarMedium"),
            posts = stats.long("videoCount"), followers = stats.long("followerCount"), following = stats.long("followingCount"),
            isPrivate = !own && !follows(user) && (user.bool("privateAccount") || detail.int("statusCode") == 10222),
            secUid = user.str("secUid"),
        )
    }

    /** Body of an item_list response. [NEXT] only means "there is more": the page itself keeps the real cursor. */
    fun listPage(json: JsonElement?): MediaPage = MediaPage(
        posts = (json ?: throw AppException(ErrorKind.PARSE, "no list")).list("itemList").mapNotNull(::post),
        nextCursor = NEXT.takeIf { json.bool("hasMore") || json.bool("hasMorePrevious") || json.bool("HasMoreAfter") },
    )

    const val NEXT = "next"

    fun post(item: JsonElement?): MediaPost? {
        val id = item.str("id") ?: return null
        // Old pages put the name directly under "author".
        val user = item.str("author", "uniqueId") ?: item.str("author") ?: return null
        val caption = item.str("desc").orEmpty()
        val takenAt = item.long("createTime")
        val url = "https://www.tiktok.com/@$user/video/$id"
        val images = item.list("imagePost", "images")
        val items = if (images.isNotEmpty()) {
            images.mapIndexedNotNull { index, image ->
                val src = image.list("imageURL", "urlList").firstNotNullOfOrNull { it.str() } ?: return@mapIndexedNotNull null
                MediaItem(
                    Platform.TIKTOK, id, index, user, MediaType.IMAGE,
                    listOf(MediaVariant(src, image.int("imageWidth"), image.int("imageHeight"))),
                    url, thumbnailUrl = src, takenAt = takenAt, caption = caption,
                )
            }
        } else {
            val video = item.at("video")
            listOf(
                MediaItem(
                    Platform.TIKTOK, id, 0, user, MediaType.VIDEO, videoVariants(video), url,
                    thumbnailUrl = video.str("cover") ?: video.str("originCover"),
                    durationSec = video.int("duration"), takenAt = takenAt, caption = caption,
                ),
            )
        }
        if (items.isEmpty()) return null
        val music = item.str("music", "playUrl")?.takeIf { images.isNotEmpty() }?.let {
            MediaItem(
                Platform.TIKTOK, id, 0, user, MediaType.AUDIO, listOf(MediaVariant(it)), url,
                durationSec = item.int("music", "duration"), takenAt = takenAt, caption = caption,
            )
        }
        return MediaPost(Platform.TIKTOK, id, user, item.str("author", "nickname").orEmpty(), caption, takenAt, url, items, music, maxOf(item.long("statsV2", "playCount"), item.long("stats", "playCount")))
    }

    /** May be empty: the download then reads the URL from the video page. */
    private fun videoVariants(video: JsonElement?): List<MediaVariant> {
        val width = video.int("width")
        val height = video.int("height")
        val clean = video.list("bitrateInfo").mapNotNull { info ->
            val src = info.list("PlayAddr", "UrlList").firstNotNullOfOrNull { it.str() } ?: return@mapNotNull null
            val variant = MediaVariant(
                src, info.int("PlayAddr", "Width"), info.int("PlayAddr", "Height"), info.long("Bitrate"), info.long("PlayAddr", "DataSize"),
            )
            variant to info.str("CodecType").orEmpty().startsWith("h264")
        }.sortedWith(
            // H.264 first at equal size: every phone and editor can open it.
            compareByDescending<Pair<MediaVariant, Boolean>> { it.first.width.toLong() * it.first.height }
                .thenByDescending { it.second }.thenByDescending { it.first.bitrate },
        ).map { it.first }.distinctBy { it.width to it.height }
        val play = video.str("playAddr")?.let { MediaVariant(it, width, height, video.long("bitrate"), video.long("size")) }
        val marked = video.str("downloadAddr")?.let { MediaVariant(it, width, height, watermark = true) }
        return clean.ifEmpty { listOfNotNull(play) } + listOfNotNull(marked)
    }
}
