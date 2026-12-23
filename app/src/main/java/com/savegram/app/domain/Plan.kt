package com.savegram.app.domain

import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.WHOLE_POST_ONE_TYPE
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.DownloadRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What a tap on "download" would fetch, shown before anything starts. [again] was saved before, but its files, [gone], are no longer on the phone. */
data class Plan(val requests: List<DownloadRequest>, val again: List<DownloadRequest> = emptyList(), val gone: Set<String> = emptySet())

val List<DownloadRequest>.files: Int get() = sumOf { it.item.files }
val List<DownloadRequest>.bytes: Long get() = sumOf { it.item.estimatedBytes(it.variant) * it.item.files }

/** The files of [posts] that are not saved yet, only those of one [type] if that is given. */
suspend fun DownloadRepository.plan(posts: List<MediaPost>, config: AppSettings, type: MediaType? = null): Plan = withContext(Dispatchers.Default) {
    val saved = savedKeys()
    val requests = requests(posts, saved, config, type)
    val gone = missing(posts.flatMapTo(mutableSetOf()) { post -> post.keys.filter { it in saved } })
    val again = if (gone.isEmpty()) emptyList() else requests(posts, saved - gone, config, type) - requests.toSet()
    Plan(requests, again, gone)
}

private fun requests(posts: List<MediaPost>, saved: Set<String>, config: AppSettings, type: MediaType?): List<DownloadRequest> = posts.flatMap { post ->
    post.items.filterNot { it.index < 0 && post.savedIn(saved) }
        .map { if (it.index < 0 && type != null) it.copy(index = WHOLE_POST_ONE_TYPE, type = type) else it }
        .filter { type == null || it.type == type } + listOfNotNull(post.audio.takeIf { type == null })
}.filter { it.key !in saved }.map { DownloadRequest(it, it.pick(config.quality, config.watermark)) }

/** Queues it and returns the number of files. */
suspend fun DownloadRepository.start(plan: Plan, again: Boolean): Int = withContext(Dispatchers.Default) {
    if (again) forget(plan.gone)
    enqueue(if (again) plan.requests + plan.again else plan.requests, skipExisting = true)
}
