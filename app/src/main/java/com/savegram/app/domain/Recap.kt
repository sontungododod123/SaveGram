package com.savegram.app.domain

import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A month, or with [year] a whole one, beginning on [from]. */
data class Period(val from: LocalDate, val year: Boolean) {
    /** Tells one from the other in the settings. */
    val key: String get() = if (year) "${from.year}" else "$from"
    val end: LocalDate get() = if (year) from.plusYears(1) else from.plusMonths(1)
    fun millis(zone: ZoneId = ZoneId.systemDefault()): LongRange = from.atStartOfDay(zone).toInstant().toEpochMilli() until end.atStartOfDay(zone).toInstant().toEpochMilli()

    companion object {
        /** What is worth looking back at [today]: the year while it ends, otherwise the month before. */
        fun at(today: LocalDate): Period = when {
            today.monthValue == 12 && today.dayOfMonth >= 10 -> Period(today.withDayOfYear(1), year = true)
            today.monthValue == 1 && today.dayOfMonth <= 20 -> Period(today.minusYears(1).withDayOfYear(1), year = true)
            else -> Period(today.minusMonths(1).withDayOfMonth(1), year = false)
        }
    }
}

/** Whose files somebody has saved, and how many. */
data class PageCount(val platform: Platform, val username: String, val files: Int)

/** What was saved in a [period], all of it from the list of downloads. */
class Recap(
    val period: Period, val files: Int, val bytes: Long, val kinds: Map<MediaType, Int>,
    /** The ones with most files first. */
    val pages: List<PageCount>,
    /** Files in each month of the year, or on each day of the month. */
    val steps: List<Int>,
    val hashtags: List<Pair<String, Int>>,
    /** Addresses of pictures and videos to look at, the liked ones first. */
    val pictures: List<String>,
) {
    /** Place of the busiest one among [steps]. */
    val best: Int get() = steps.indices.maxByOrNull { steps[it] } ?: 0

    companion object {
        /** Fewer files are not worth looking back at. */
        const val ENOUGH = 10

        /** Of [rows], the files saved in [period]. Null when there are not [ENOUGH]. */
        fun of(rows: List<DownloadTask>, period: Period, liked: Set<String>, zone: ZoneId = ZoneId.systemDefault()): Recap? {
            if (rows.size < ENOUGH) return null
            val steps = IntArray(if (period.year) 12 else period.from.lengthOfMonth())
            rows.forEach { row ->
                val day = Instant.ofEpochMilli(row.finishedAt).atZone(zone).toLocalDate()
                steps[if (period.year) day.monthValue - 1 else day.dayOfMonth - 1]++
            }
            val tags = rows.distinctBy { it.platform to it.postId }.flatMap { row -> hashtags(row.caption).distinctBy { it.lowercase() } }.groupingBy { it.lowercase() }.eachCount()
            return Recap(
                period, rows.size, rows.sumOf { it.totalBytes }, rows.groupingBy { it.type }.eachCount(),
                rows.groupBy { it.platform to it.username.lowercase() }.values.map { PageCount(it[0].platform, it[0].username, it.size) }.sortedByDescending { it.files },
                steps.toList(), tags.entries.sortedByDescending { it.value }.map { it.key to it.value }.take(8),
                rows.filter { it.type != MediaType.AUDIO }.mapNotNull { it.outputUri }.let { all -> all.filter { it in liked } + all.filter { it !in liked }.asReversed() },
            )
        }
    }
}
