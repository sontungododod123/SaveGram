package com.savegram.app.domain.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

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
    /** When the latest story somebody has looked at was published, in epoch seconds. */
    @ColumnInfo(defaultValue = "0") val newestStory: Long = 0,
    /** When the page was looked at last without being opened, in epoch milliseconds. */
    @ColumnInfo(defaultValue = "0") val checkedAt: Long = 0,
    /** What the page said about itself. Null until it was seen. */
    val bio: String? = null,
    /** The highlights, one per line: id, space, title. */
    val highlights: String? = null,
    /** Captions of the first posts by their ids, as JSON. */
    val captions: String? = null,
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

    fun visitedStories(stories: List<MediaPost>) =
        copy(stories = stories.joinToString("\n") { it.id }, freshStories = 0, newestStory = maxOf(newestStory, stories.maxOfOrNull { it.takenAt } ?: 0))

    /** How many stories [person] has that nobody has looked at. Where only the time of the latest is known, that one counts. */
    fun newStories(person: Person): List<String> {
        val known = stories?.lines()?.toSet().orEmpty()
        return if (person.storyIds.isNotEmpty()) person.storyIds.filter { it !in known }
        else if (person.storyAt > newestStory) listOf(person.storyAt.toString()) else emptyList()
    }

    /**
     * What the page says differently from the last time. Something that is empty now is not told: an answer without it is more often incomplete than
     * the truth. The same goes for whatever was not known before.
     */
    fun changesTo(profile: Profile, posts: List<MediaPost>, highlights: List<Highlight>?, at: Long): List<PageChange> = buildList {
        fun words(kind: ChangeKind, before: String?, after: String, ref: String = "", picture: String? = null) {
            if (before.isNullOrBlank() || after.isBlank() || before.trim() == after.trim()) return
            // The same step back and forth is told once: two sources of a page may spell something differently.
            add(PageChange(platform, username, kind, "$ref${before.trim().hashCode()}>${after.trim().hashCode()}", at, before.trim(), after.trim(), picture))
        }
        words(ChangeKind.NAME, name, profile.fullName)
        words(ChangeKind.BIO, bio, profile.bio)
        val picture = pictureKey(profile.avatarUrl)
        if (picture != null && pictureKey(avatarUrl).let { it != null && it != picture }) {
            add(PageChange(platform, username, ChangeKind.PICTURE, picture, at, picture = profile.avatarUrl))
        }
        val texts = texts()
        posts.forEach { post -> words(ChangeKind.CAPTION, texts[post.id], post.caption, post.id + " ", post.thumbnailUrl) }
        val known = this@PinnedPage.highlights?.lines()?.filter { it.isNotEmpty() }?.associate { it.substringBefore(' ') to it.substringAfter(' ', "") } ?: return@buildList
        // New ones come first. When one is deleted, an old one may move up into the part of the list that is told.
        highlights.orEmpty().takeWhile { it.id !in known }.forEach { add(PageChange(platform, username, ChangeKind.HIGHLIGHT, it.id, at, after = it.title, picture = it.coverUrl)) }
        highlights.orEmpty().forEach { words(ChangeKind.HIGHLIGHT_TITLE, known[it.id], it.title.oneLine(), it.id + " ", it.coverUrl) }
    }

    /** Remembers what [changesTo] compares with. */
    fun noted(profile: Profile, posts: List<MediaPost>, highlights: List<Highlight>?) = copy(
        name = profile.fullName.ifBlank { name },
        avatarUrl = profile.avatarUrl ?: avatarUrl,
        bio = profile.bio.ifBlank { bio.orEmpty() },
        highlights = if (highlights.isNullOrEmpty()) this.highlights ?: highlights?.let { "" } else highlights.joinToString("\n") { "${it.id} ${it.title.oneLine()}" },
        captions = if (posts.isEmpty()) captions else Json.encodeToString(posts.take(CAPTIONS).associate { it.id to it.caption }),
    )

    private fun texts(): Map<String, String> = captions?.let { runCatching { Json.decodeFromString<Map<String, String>>(it) }.getOrNull() }.orEmpty()
    private fun String.oneLine() = replace('\n', ' ').trim()

    /** The address of a picture is a new one every time, but the name of the file in it stays. */
    private fun pictureKey(url: String?) = url?.substringBefore('?')?.substringAfterLast('/')?.substringBefore('~')?.takeIf { it.isNotEmpty() }

    companion object {
        const val MAX = 20
        private const val REMEMBERED = 50
        private const val CAPTIONS = 12
    }
}
