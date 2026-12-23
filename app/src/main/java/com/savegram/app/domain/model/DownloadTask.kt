package com.savegram.app.domain.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

enum class DownloadStatus { QUEUED, RUNNING, PAUSED, DONE, FAILED, CANCELED }

/** A row of the download queue. Finished rows double as the history, so there is no second table to keep in sync. */
@Serializable
@Entity(tableName = "downloads", indices = [Index("status", "finishedAt"), Index("status", "mediaKey"), Index("mediaKey")])
data class DownloadTask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mediaKey: String,
    val platform: Platform,
    val username: String,
    val postId: String,
    val itemIndex: Int,
    val type: MediaType,
    /** The URL is a video and only its soundtrack should be kept. */
    val extractAudio: Boolean,
    val url: String,
    val sourceUrl: String,
    val thumbnailUrl: String?,
    val caption: String,
    val takenAt: Long,
    val createdAt: Long,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val error: ErrorKind? = null,
    val totalBytes: Long = 0,
    val fileName: String? = null,
    val mime: String? = null,
    val outputUri: String? = null,
    val finishedAt: Long = 0,
    /** Set when [url] is a video without sound: both files are joined after the download. */
    val audioUrl: String? = null,
    /** [MediaVariant.name] of the size that was chosen. */
    val variant: String? = null,
    /** Goes before what is waiting already. */
    @ColumnInfo(defaultValue = "0") val ahead: Boolean = false,
    /** The history was cleared since. The row still knows what the file is, and that it was saved. */
    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
    /** The person deleted the file in the app. It still counts as saved, or the next look at the whole page would bring it back. */
    @ColumnInfo(defaultValue = "0") val thrown: Boolean = false,
    /** What a search goes through: name, caption and file name without accents and capitals. Null until that was worked out. */
    val words: String? = null,
)

/** What its download tells about a saved file: which post it belongs to, and which place it has there. */
data class Origin(val outputUri: String, val platform: Platform, val username: String, val postId: String, val itemIndex: Int, val type: MediaType, val takenAt: Long)

/** A saved file the person likes, by its address in the gallery. */
@Entity(tableName = "favourites")
data class Favourite(@PrimaryKey val uri: String, val addedAt: Long)

data class Progress(val bytes: Long, val total: Long) {
    val fraction: Float? get() = if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else null
}

/** What the queue needs before it can go on. */
enum class Waiting { NETWORK, WIFI }

/** Everything the notification and the home screen need to know about the queue right now. */
data class QueueSnapshot(
    val progress: Map<Long, Progress> = emptyMap(),
    val bytesPerSecond: Long = 0,
    /** Platforms that asked to slow down, and when their files go on, in epoch milliseconds. */
    val resting: Map<Platform, Long> = emptyMap(),
    /** How many files were saved or given up since the queue was empty the last time. */
    val done: Int = 0,
) {
    /** How much of the queue is done, 0 to 1, with [left] files still to come. Null when there are none. */
    fun share(left: Int): Float? = if (left == 0) null else ((done + progress.values.sumOf { (it.fraction ?: 0f).toDouble() }) / (done + left)).toFloat().coerceIn(0f, 1f)
}
