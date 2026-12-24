package com.savegram.app.domain.model

import com.savegram.app.domain.hashtags
import com.savegram.app.domain.plain

enum class Platform(val label: String) { TIKTOK("TikTok"), INSTAGRAM("Instagram"), FACEBOOK("Facebook") }

enum class MediaType { IMAGE, VIDEO, AUDIO }

enum class Quality { BEST, HD720, SMALLEST }

/** One concrete URL of a media item. Sizes are 0 when the platform does not tell. */
data class MediaVariant(
    val url: String,
    val width: Int = 0,
    val height: Int = 0,
    val bitrate: Long = 0,
    val sizeBytes: Long = 0,
    val watermark: Boolean = false,
    /** Where the sound is, for a video file that comes without it. */
    val audioUrl: String? = null,
) {
    /** Tells the sizes of a file apart, also after their addresses have changed. Null when the platform does not tell. */
    val name: String? get() = if (width > 0) "$width×$height" + (if (watermark) " watermark" else "") else null
}

/** [MediaItem.index] of a stand-in for all files of a post, for lists that do not tell what is inside. */
const val WHOLE_POST = -1

/** Like [WHOLE_POST], but only the files of [MediaItem.type] are wanted. */
const val WHOLE_POST_ONE_TYPE = -2

/** One downloadable file: a photo, a video, or a soundtrack. [variants] is sorted best first. */
data class MediaItem(
    val platform: Platform,
    val postId: String,
    val index: Int,
    val username: String,
    val type: MediaType,
    val variants: List<MediaVariant>,
    val sourceUrl: String,
    val thumbnailUrl: String? = null,
    val durationSec: Int = 0,
    val takenAt: Long = 0,
    val caption: String = "",
    /** More than one only for [WHOLE_POST]. */
    val files: Int = 1,
    /** The picture of [thumbnailUrl] larger, where the platform offers that. */
    val posterUrl: String? = null,
) {
    val key: String get() = mediaKey(platform, postId, index, type)

    fun pick(quality: Quality, watermark: Boolean): MediaVariant? {
        val wanted = variants.filter { it.watermark == watermark }.ifEmpty { variants }
        return when (quality) {
            Quality.BEST -> wanted.firstOrNull()
            // The short side is what "720p" means for portrait clips.
            Quality.HD720 -> wanted.firstOrNull { minOf(it.width, it.height) in 1..720 } ?: wanted.lastOrNull()
            Quality.SMALLEST -> wanted.lastOrNull()
        }
    }

    /** Real size when known, otherwise a rough guess used only for the confirmation dialog. */
    fun estimatedBytes(variant: MediaVariant?): Long = when {
        variant != null && variant.sizeBytes > 0 -> variant.sizeBytes
        type == MediaType.IMAGE -> 350_000L
        type == MediaType.AUDIO -> maxOf(durationSec, 30) * 16_000L
        variant != null && variant.bitrate > 0 && durationSec > 0 -> variant.bitrate / 8 * durationSec
        else -> (if (durationSec > 0) durationSec else 20) * 300_000L
    }
}

fun mediaKey(platform: Platform, postId: String, index: Int, type: MediaType) = "$platform:$postId:$index:$type"

data class MediaPost(
    val platform: Platform,
    val id: String,
    val username: String,
    val displayName: String,
    val caption: String,
    val takenAt: Long,
    val sourceUrl: String,
    val items: List<MediaItem>,
    /** Separate soundtrack, e.g. the music of a TikTok photo post. */
    val audio: MediaItem? = null,
    /** How often it was played or liked, whichever the platform tells for all of its posts. 0 when it does not. */
    val popularity: Long = 0,
    /** The picture of whoever published it, where a list has posts of many. */
    val avatarUrl: String? = null,
) {
    val thumbnailUrl: String? get() = items.firstOrNull()?.let { it.thumbnailUrl ?: it.variants.firstOrNull()?.url }
    val fileCount: Int get() = items.sumOf { it.files }

    /** Whether every file is among the saved [keys]. A stand-in does not know its files' types, so either counts. */
    fun savedIn(keys: Set<String>): Boolean = items.all { item ->
        if (item.index >= 0) item.key in keys
        else (0 until item.files).all { i ->
            mediaKey(platform, id, i, MediaType.IMAGE) in keys || mediaKey(platform, id, i, MediaType.VIDEO) in keys
        }
    }

    /** What its files may be saved as. A stand-in does not know their types, so there both are named. */
    val keys: List<String> get() = items.flatMap { item ->
        if (item.index >= 0) listOf(item.key)
        else (0 until item.files).flatMap { i -> listOf(MediaType.IMAGE, MediaType.VIDEO).map { mediaKey(platform, id, i, it) } }
    } + listOfNotNull(audio?.key)

    /** Kept, because a search goes through thousands of posts with every letter. */
    val plainCaption: String by lazy { caption.plain() }

    val hashtags: List<String> get() = hashtags(caption)
}

data class Profile(
    val platform: Platform,
    val id: String,
    val username: String,
    val fullName: String,
    val bio: String,
    val avatarUrl: String?,
    /** -1 when the platform does not tell. */
    val posts: Long,
    val followers: Long,
    val following: Long,
    val isPrivate: Boolean,
    /** A second id some pages need: TikTok's opaque user id, or where Facebook keeps the stories. */
    val secUid: String? = null,
)

data class Highlight(val id: String, val title: String, val coverUrl: String?, val count: Int)

fun Platform.highlightUrl(id: String): String =
    if (this == Platform.FACEBOOK) "https://www.facebook.com/stories/$id/" else "https://www.instagram.com/stories/highlights/$id/"

data class MediaPage(val posts: List<MediaPost>, val nextCursor: String?)

enum class ProfileTab { POSTS, REELS, STORY, HIGHLIGHTS }

val Platform.tabs: List<ProfileTab>
    get() = when (this) {
        Platform.TIKTOK -> listOf(ProfileTab.POSTS, ProfileTab.STORY)
        Platform.INSTAGRAM, Platform.FACEBOOK -> ProfileTab.entries
    }
