package com.savegram.app.domain.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import kotlinx.serialization.Serializable

/** A page the person wants to come back to, and what it showed the last time. */
@Serializable
@Entity(tableName = "pages", primaryKeys = ["platform", "username"])
data class PinnedPage(
    val platform: Platform,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val username: String,
    val name: String,
    val avatarUrl: String?,
    val pinnedAt: Long,
    /** Ids of the first posts at the last visit, one per line. Null until the list has been seen. */
    val seen: String? = null,
    /** When the latest of them was published, in epoch seconds. 0 where the platform does not tell. */
    val newest: Long = 0,
    /** Posts the last check found that nobody has looked at yet. It only sees the first page of the list. */
    val fresh: Int = 0,
    /** Ids of the stories somebody has looked at, one per line. They are gone after a day, so only those of the last look are kept. */
    val stories: String? = null,
    /** Stories the last check found that nobody has looked at yet. */
    @ColumnInfo(defaultValue = "0") val freshStories: Int = 0,
) {
    fun isOf(platform: Platform, username: String) = platform == this.platform && username.equals(this.username, ignoreCase = true)

    /** Those of [posts], the start of the list, that were not there at the last visit. */
    fun newIn(posts: List<MediaPost>): List<MediaPost> {
        val known = seen?.lines()?.toSet() ?: return emptyList()
        // Dates come first: old posts can be stuck to the top of a page, and deleted ones make older posts move up.
        return if (posts.any { it.takenAt > 0 }) posts.filter { it.takenAt > newest && it.id !in known }
        else posts.takeWhile { it.id !in known }
    }

    fun visited(posts: List<MediaPost>) = copy(
        // An empty answer is more often a hiccup than an empty page, and would make everything look new the next time.
        seen = if (posts.isEmpty()) seen else posts.take(REMEMBERED).joinToString("\n") { it.id },
        newest = maxOf(newest, posts.maxOfOrNull { it.takenAt } ?: 0),
        fresh = 0,
    )

    fun newStories(stories: List<MediaPost>): List<MediaPost> {
        val known = this.stories?.lines()?.toSet().orEmpty()
        return stories.filter { it.id !in known }
    }

    fun visitedStories(stories: List<MediaPost>) = copy(stories = stories.joinToString("\n") { it.id }, freshStories = 0)

    companion object {
        const val MAX = 20
        private const val REMEMBERED = 50
    }
}
