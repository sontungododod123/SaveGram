package com.savegram.app.domain.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

enum class ChangeKind { POST, STORY, HIGHLIGHT, HIGHLIGHT_TITLE, CAPTION, BIO, NAME, PICTURE }

/** Something that is different on a pinned page. [ref] tells the same news apart from other news, so that nothing is told twice. */
@Serializable
@Entity(tableName = "changes", indices = [Index("platform", "username", "kind", "ref", unique = true)])
data class PageChange(
    val platform: Platform,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val username: String,
    val kind: ChangeKind,
    val ref: String,
    /** When the app found it, in epoch milliseconds. What was found in one look has the same time. */
    val at: Long,
    val before: String = "",
    val after: String = "",
    val picture: String? = null,
    val seen: Boolean = false,
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
)
