package com.savegram.app.domain.model

/** Somebody on Instagram the way lists name them. */
data class Person(
    val id: String,
    val username: String,
    val fullName: String,
    val avatarUrl: String?,
    val isPrivate: Boolean = false,
    /** When their latest story was published, and the latest one this account has watched on Instagram itself. Epoch seconds, 0 for none. */
    val storyAt: Long = 0,
    val watchedAt: Long = 0,
    /** Ids of their stories, where Instagram tells. */
    val storyIds: List<String> = emptyList(),
)

data class PeoplePage(val people: List<Person>, val nextCursor: String?)
