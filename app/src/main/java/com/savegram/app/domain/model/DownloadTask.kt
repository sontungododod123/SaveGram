package com.savegram.app.domain.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

enum class DownloadStatus { QUEUED, RUNNING, PAUSED, DONE, FAILED, CANCELED }

/** A row of the download queue. Finished rows double as the history, so there is no second table to keep in sync. */
@Serializable
@Entity(tableName = "downloads", indices = [Index("status"), Index("mediaKey")])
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
)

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
)
